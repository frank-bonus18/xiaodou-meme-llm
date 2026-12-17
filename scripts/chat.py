#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""加载基座 + LoRA adapter，跑几轮对话看效果。"""
import argparse, sys, torch
from transformers import AutoModelForCausalLM, AutoTokenizer
from peft import PeftModel

SYS_MEME = "你叫小豆，一个爱玩梗的网友。说话自然、接地气，喜欢用网络热梗，但不会硬凑。"
SYS_FORMAL = "你是一个专业严谨的助手，请用简洁、正式的语言回答，不使用网络用语。"


def load(model_dir, adapter, threads=2):
    torch.set_num_threads(threads)
    tok = AutoTokenizer.from_pretrained(model_dir)
    model = AutoModelForCausalLM.from_pretrained(model_dir, dtype=torch.float32, low_cpu_mem_usage=True)
    if adapter:
        model = PeftModel.from_pretrained(model, adapter)
    model.eval()
    return tok, model


def chat(tok, model, msgs, max_new=120, temp=0.7):
    text = tok.apply_chat_template(msgs, tokenize=False, add_generation_prompt=True)
    ids = tok(text, return_tensors="pt").input_ids
    with torch.no_grad():
        out = model.generate(
            ids, max_new_tokens=max_new, do_sample=temp > 0,
            temperature=temp, top_p=0.9, repetition_penalty=1.1,
            pad_token_id=tok.pad_token_id or tok.eos_token_id or 0,
        )
    return tok.decode(out[0][ids.shape[1]:], skip_special_tokens=True).strip()


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="model")
    ap.add_argument("--adapter", default="out/lora_adapter")
    ap.add_argument("--max_new", type=int, default=120)
    ap.add_argument("--temp", type=float, default=0.7)
    ap.add_argument("--formal", action="store_true")
    ap.add_argument("prompt", nargs="*")
    a = ap.parse_args()
    tok, model = load(a.model, a.adapter)
    sys_p = SYS_FORMAL if a.formal else SYS_MEME
    if a.prompt:
        print(chat(tok, model, [{"role": "system", "content": sys_p},
                                {"role": "user", "content": " ".join(a.prompt)}],
                   a.max_new, a.temp))
    else:
        tests = ["在干嘛", "我今天上班被老板骂了", "我失恋了", "推荐点吃的", "我明天要考试好紧张"]
        for q in tests:
            print("用户：", q)
            print("小豆：", chat(tok, model, [{"role": "system", "content": sys_p},
                                              {"role": "user", "content": q}], a.max_new, a.temp))
            print("-" * 40, flush=True)
