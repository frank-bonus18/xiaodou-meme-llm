#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
在 CPU / 小内存环境上对 Qwen2.5-0.5B-Instruct 做 LoRA 微调，注入网络热梗说话风格。

设计要点（都是为 2 核 / 4G 内存 / 无 GPU 服务的）：
1. 底座全部冻结，只训练 LoRA（可训练参数约 1%），优化器状态极小。
2. 语言模型头不在全词表上一次性算 logits，而是只取 assistant 位置的隐状态分块计算交叉熵，
   避免 (seq_len, 151936) 的巨大张量。
3. gradient checkpointing + 梯度累积，压低激活内存。
4. 训练集/验证集按 9:1 切分，打印每轮 loss，验证集只算不反传。
"""
import argparse, gc, json, math, os, random, time
import torch
import torch.nn.functional as F
from transformers import AutoModelForCausalLM, AutoTokenizer
from peft import LoraConfig, PeftModel, get_peft_model

IGNORE = -100


def _render(tokenizer, messages, add_generation_prompt):
    """兼容不同 transformers 版本 apply_chat_template 的返回形式。"""
    out = tokenizer.apply_chat_template(
        messages, tokenize=True, add_generation_prompt=add_generation_prompt
    )
    if hasattr(out, "keys") and "input_ids" in out.keys():   # v5 返回 BatchEncoding
        out = out["input_ids"]
    if out and isinstance(out[0], list):
        out = out[0]
    return list(out)


def build_example(tokenizer, messages, max_len):
    """把多轮 messages 拼成一条训练序列，只对 assistant 回复部分计算 loss。"""
    input_ids, labels = [], []
    for i, m in enumerate(messages):
        if m["role"] != "assistant":
            continue
        prefix_ids = _render(tokenizer, messages[:i], True)
        full_ids = _render(tokenizer, messages[:i + 1], False)
        cut = len(prefix_ids)
        input_ids.extend(full_ids)
        labels.extend([IGNORE] * cut + full_ids[cut:])
    if len(input_ids) > max_len:
        input_ids = input_ids[:max_len]
        labels = labels[:max_len]
    return input_ids, labels


def collate(batch, pad_id):
    L = max(len(x[0]) for x in batch)
    ids = torch.full((len(batch), L), pad_id, dtype=torch.long)
    lab = torch.full((len(batch), L), IGNORE, dtype=torch.long)
    att = torch.zeros((len(batch), L), dtype=torch.long)
    for r, (i, l) in enumerate(batch):
        ids[r, :len(i)] = torch.tensor(i)
        lab[r, :len(l)] = torch.tensor(l)
        att[r, :len(i)] = 1
    return ids, lab, att


def chunked_lm_loss(lm_head, hidden, labels, chunk=192):
    """自回归 loss：位置 t 的隐状态预测 t+1 位的 token（这里做右移对齐）。
    只对非 IGNORE 位置分块过 lm_head，显著降低峰值内存。"""
    h = hidden[:, :-1, :].reshape(-1, hidden.size(-1))   # 预测位
    l = labels[:, 1:].reshape(-1)                        # 目标位
    idx = (l != IGNORE).nonzero(as_tuple=True)[0]
    if idx.numel() == 0:
        return hidden.sum() * 0
    total = 0.0
    for s in range(0, idx.numel(), chunk):
        sel = idx[s:s + chunk]
        logits = lm_head(h[sel]).float()
        total = total + F.cross_entropy(logits, l[sel], reduction="sum",
                                      label_smoothing=0.03)
    return total / idx.numel()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="model")
    ap.add_argument("--data", default="data/meme_sft.jsonl")
    ap.add_argument("--out", default="out/lora_adapter")
    ap.add_argument("--max_len", type=int, default=512)
    ap.add_argument("--epochs", type=float, default=4)
    ap.add_argument("--bs", type=int, default=1)
    ap.add_argument("--accum", type=int, default=4)
    ap.add_argument("--lr", type=float, default=3e-4)
    ap.add_argument("--r", type=int, default=16)
    ap.add_argument("--alpha", type=int, default=32)
    ap.add_argument("--threads", type=int, default=2)
    ap.add_argument("--seed", type=int, default=42)
    ap.add_argument("--resume", action="store_true")
    args = ap.parse_args()

    torch.set_num_threads(args.threads)
    random.seed(args.seed); torch.manual_seed(args.seed)

    tok = AutoTokenizer.from_pretrained(args.model)
    model = AutoModelForCausalLM.from_pretrained(
        args.model, dtype=torch.float32, low_cpu_mem_usage=True
    )
    model.config.use_cache = False
    model.gradient_checkpointing_enable(gradient_checkpointing_kwargs={"use_reentrant": False})
    model.enable_input_require_grads()

    lora = LoraConfig(
        r=args.r, lora_alpha=args.alpha, lora_dropout=0.1,
        target_modules=["q_proj", "k_proj", "v_proj", "o_proj",
                        "gate_proj", "up_proj", "down_proj"],
        task_type="CAUSAL_LM",
    )
    resume_path = os.path.join(args.out, "adapter_config.json")
    if args.resume and os.path.exists(resume_path):
        model = PeftModel.from_pretrained(model, args.out, is_trainable=True)
        print(f"resumed from {args.out}", flush=True)
    else:
        model = get_peft_model(model, lora)
    model.print_trainable_parameters()
    base = model.get_base_model()
    trunk, lm_head = base.model, base.lm_head   # 取裸 transformer，跳过全词表 logits

    rows = [json.loads(l) for l in open(args.data, encoding="utf-8") if l.strip()]
    random.shuffle(rows)
    n_val = max(4, int(len(rows) * 0.1))
    val_rows, train_rows = rows[:n_val], rows[n_val:]
    print(f"train={len(train_rows)} val={len(val_rows)}", flush=True)

    def prep(r):
        return build_example(tok, r["messages"], args.max_len)

    train_data = [prep(r) for r in train_rows]
    val_data = [prep(r) for r in val_rows]

    trainable = [p for p in model.parameters() if p.requires_grad]
    opt = torch.optim.AdamW(trainable, lr=args.lr, weight_decay=0.0)

    steps_per_epoch = math.ceil(len(train_data) / (args.bs * args.accum))
    total_steps = int(steps_per_epoch * args.epochs)
    sched = torch.optim.lr_scheduler.OneCycleLR(
        opt, max_lr=args.lr, total_steps=max(1, total_steps), pct_start=0.1
    )
    print(f"steps/epoch={steps_per_epoch} total_steps={total_steps}", flush=True)

    model.train()
    gstep, seen, t0 = 0, 0, time.time()
    stop = False
    for ep in range(math.ceil(args.epochs)):
        random.shuffle(train_data)
        for i in range(0, len(train_data), args.bs):
            batch = train_data[i:i + args.bs]
            ids, lab, att = collate(batch, tok.pad_token_id or 0)
            hidden = trunk(input_ids=ids, attention_mask=att).last_hidden_state
            loss = chunked_lm_loss(lm_head, hidden, lab)
            (loss / args.accum).backward()
            seen += 1
            if seen % args.accum == 0:
                torch.nn.utils.clip_grad_norm_(trainable, 1.0)
                opt.step(); sched.step(); opt.zero_grad(set_to_none=True)
                gstep += 1
                if gstep % 10 == 0:
                    gc.collect()          # 小内存机器防碎片化
                if gstep % 5 == 0 or gstep == 1:
                    el = time.time() - t0
                    print(f"ep{ep+1} step {gstep}/{total_steps} loss {loss.item():.4f} "
                          f"lr {sched.get_last_lr()[0]:.2e} {el/gstep:.2f}s/step", flush=True)
                if gstep >= total_steps:
                    stop = True
                    break
        # 每轮结束先存一次，防止后面被 OOM 杀掉前功尽弃
        os.makedirs(args.out, exist_ok=True)
        model.save_pretrained(args.out)
        print(f"checkpoint saved after epoch {ep+1}", flush=True)
        if stop:
            break

    # 验证
    model.eval()
    vl, vn = 0.0, 0
    with torch.no_grad():
        for ex in val_data:
            ids, lab, att = collate([ex], tok.pad_token_id or 0)
            hidden = trunk(input_ids=ids, attention_mask=att).last_hidden_state
            vl += chunked_lm_loss(lm_head, hidden, lab).item(); vn += 1
    print(f"VAL loss {vl/max(1,vn):.4f}", flush=True)

    os.makedirs(args.out, exist_ok=True)
    model.save_pretrained(args.out)
    tok.save_pretrained(args.out)
    print("saved ->", args.out, flush=True)


if __name__ == "__main__":
    main()
