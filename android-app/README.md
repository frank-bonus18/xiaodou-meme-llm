# 小豆 · 安卓 App（端侧推理）

模型在自己手机上跑，不联网也能聊。2.7MB 的 App + 507MB 的 GGUF 权重。

## 原理

```
Qwen2.5-0.5B-Instruct + 热梗 LoRA
        │  peft 合并
        ▼
   merged (fp16, 942MB) ──convert_hf_to_gguf.py──► GGUF f16 (949MB)
        │  llama-quantize
        ▼
   Q8_0 GGUF (507MB)  ──首次打开下载──►  手机 /data/data/com.xiaodou.app/files/
        │
        ▼
   llama.cpp（NDK 交叉编译 arm64-v8a）── libxiaodou.so (7MB, strip 后)
        │  JNI
        ▼
   原生 Java UI（深色，无 AndroidX、无 Gradle）
```

- 包名 `com.xiaodou.app` v1.1，minSdk 23 / targetSdk 34
- 只带 arm64-v8a（现在手机都是 64 位）
- 线程数按 CPU 核数自适应，上下文 1024 token，温度 0.45（玩梗）/ 0.35（正经）

## 编译

```bash
export ANDROID_HOME=/path/to/android-sdk        # build-tools 34 + platforms;android-34
export NDK=/path/to/android-ndk-r26b
export LLAMA_CPP_DIR=/path/to/llama.cpp
./build-native.sh          # 产物 xiaodou.apk
```

`build-native.sh` 做两件事：CMake 交叉编译 `libxiaodou.so`，然后 aapt2 → javac → d8 → zipalign → apksigner 手动出包（不需要 Gradle）。

## 验证方式

`jni/xiaodou_core.h` 是唯一的推理实现，JNI 层只是类型转换。桌面端测试程序用同一份头文件：

```bash
g++ -O2 -std=c++17 -I$LLAMA_CPP_DIR/include -I$LLAMA_CPP_DIR/ggml/include \
    -o test_core jni/test_core.cpp -L$LLAMA_CPP_DIR/build/bin -lllama -lggml -lggml-cpu -lggml-base
./test_core xiaodou-q8.gguf "今天考试考砸了"
```

---

## 已知限制（说在前面）

1. **没有真机回归**。构建机没 KVM、没有安卓设备，只能保证：aapt2 清单/资源正常、`apksigner verify` 通过、`.so` 是 aarch64 且 4 个 JNI 符号都导出、推理核心在同版本 GGUF 上跑通。装到手机上如果白屏或闪退，就是这一层的问题，需要看 `logcat`。
2. **Q4 会让 0.5B 说断句**，所以选 Q8，代价是 507MB。
3. **速度**：桌面 2 核实测 29.5 t/s，手机大核会快一点，老机型可能 10~15 t/s。
4. **内存**：模型常驻约 600MB，加 `largeHeap`，6G 以上机型没压力。
5. 签名用的是通用 debug 证书，自己发布要换 keystore。
