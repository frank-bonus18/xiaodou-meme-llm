#!/usr/bin/env python3
"""把 LoRA adapter 合并回 Qwen2.5-0.5B-Instruct 基座，存成完整的 HF 模型目录。"""
import os, torch
from transformers import AutoModelForCausalLM, AutoTokenizer
from peft import PeftModel

BASE = "/home/user/Doubao/chats/38460581330671106/small-meme-llm/model"
ADAPTER = "/home/user/Doubao/chats/38460581330671106/small-meme-llm/out/lora_adapter"
OUT = "/home/user/merged"

torch.set_num_threads(2)
print("load base ...", flush=True)
model = AutoModelForCausalLM.from_pretrained(BASE, dtype=torch.float32, low_cpu_mem_usage=True)
print("load adapter ...", flush=True)
model = PeftModel.from_pretrained(model, ADAPTER)
print("merge ...", flush=True)
model = model.merge_and_unload()
model = model.half()
os.makedirs(OUT, exist_ok=True)
model.save_pretrained(OUT, safe_serialization=True)
tok = AutoTokenizer.from_pretrained(BASE)
tok.save_pretrained(OUT)
print("saved ->", OUT, flush=True)
for f in sorted(os.listdir(OUT)):
    print(" ", f, os.path.getsize(os.path.join(OUT, f)) // 1024 // 1024, "MB")
