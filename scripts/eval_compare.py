#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""基座 vs LoRA 微调后 对比生成，输出 markdown 表格 + 原始 json。
两个模型分两次加载，避免 4G 内存 OOM。"""
import argparse, json, torch
from transformers import AutoModelForCausalLM, AutoTokenizer
from peft import PeftModel

SYS_MEME = "你叫小豆，一个爱玩梗的网友。说话自然、接地气，喜欢用网络热梗，但不会硬凑。"
SYS_FORMAL = "你是一个专业严谨的助手，请用简洁、正式的语言回答，不使用网络用语。"

PROMPTS = [
    ("在干嘛", SYS_MEME),
    ("我今天被老板骂了", SYS_MEME),
    ("我失恋了，好难过", SYS_MEME),
    ("推荐点吃的，预算三十", SYS_MEME),
    ("我明天要考试，好紧张", SYS_MEME),
    ("啥叫大结果", SYS_MEME),
    ("我攒了三个月的钱买了个手机", SYS_MEME),
    ("什么是光合作用", SYS_FORMAL),
]


def run(model_dir, adapter, prompts, max_new, temp, threads):
    torch.set_num_threads(threads)
    tok = AutoTokenizer.from_pretrained(model_dir)
    model = AutoModelForCausalLM.from_pretrained(model_dir, dtype=torch.float32,
                                                 low_cpu_mem_usage=True)
    if adapter:
        model = PeftModel.from_pretrained(model, adapter)
    model.eval()
    outs = []
    for q, sys_p in prompts:
        msgs = [{"role": "system", "content": sys_p}, {"role": "user", "content": q}]
        text = tok.apply_chat_template(msgs, tokenize=False, add_generation_prompt=True)
        ids = tok(text, return_tensors="pt").input_ids
        with torch.no_grad():
            o = model.generate(ids, max_new_tokens=max_new, do_sample=True,
                               temperature=temp, top_p=0.9, repetition_penalty=1.05,
                               no_repeat_ngram_size=4,
                               pad_token_id=tok.pad_token_id or tok.eos_token_id or 0)
        outs.append(tok.decode(o[0][ids.shape[1]:], skip_special_tokens=True).strip())
        print(f"  done: {q}", flush=True)
    del model
    return outs


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="model")
    ap.add_argument("--adapter", default="out/lora_adapter")
    ap.add_argument("--max_new", type=int, default=100)
    ap.add_argument("--temp", type=float, default=0.75)
    ap.add_argument("--threads", type=int, default=2)
    ap.add_argument("--out", default="out/eval_compare.json")
    a = ap.parse_args()

    print("[1/2] 基座模型", flush=True)
    base = run(a.model, None, PROMPTS, a.max_new, a.temp, a.threads)
    print("[2/2] LoRA 微调后", flush=True)
    ft = run(a.model, a.adapter, PROMPTS, a.max_new, a.temp, a.threads)

    rows = [{"prompt": q, "system": "玩梗模式" if s == SYS_MEME else "正式模式",
             "base": b, "finetuned": f} for (q, s), b, f in zip(PROMPTS, base, ft)]
    json.dump(rows, open(a.out, "w", encoding="utf-8"), ensure_ascii=False, indent=2)

    lines = ["| 用户输入 | 基座 Qwen2.5-0.5B | 微调后（小豆） |", "| --- | --- | --- |"]
    for r in rows:
        cb = r["base"].replace("\n", " ").replace("|", "｜")
        cf = r["finetuned"].replace("\n", " ").replace("|", "｜")
        lines.append(f"| {r['prompt']} | {cb} | {cf} |")
    md = "\n".join(lines)
    open("out/eval_compare.md", "w", encoding="utf-8").write(md + "\n")
    print(md)
