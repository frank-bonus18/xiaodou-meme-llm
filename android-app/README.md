# 小豆 · 安卓 App

极简原生壳：把 `https://frank-bonus18.github.io/xiaodou-meme-llm/` 装进手机。
自绘深色标题栏（与网页同色系 `#0A0A0C` / `#FF7A45`），带加载进度条、离线兜底页、返回键回退、站外链接跳系统浏览器。

- 包名 `com.xiaodou.app`，versionName 1.0
- minSdk 23（安卓 6.0）/ targetSdk 34
- 不依赖 AndroidX 和 Gradle，纯 framework API

## 编译

```bash
# 依赖：JDK 17 + Android SDK（build-tools 34.0.0、platforms;android-34）
export ANDROID_HOME=/path/to/android-sdk
./build.sh          # 产物：xiaodou.apk
```

`build.sh` 走的是 aapt2 → javac → d8 → zipalign → apksigner 的手动流程，
不需要 Gradle 联网拉依赖，2 核 4G 的机器十来秒就能出包。

## 说明

App 本身不含模型推理 —— 0.5B 参数在手机上端侧跑不动，
所以界面和推理都在网页端，App 只负责壳和体验。
签名用的是通用 debug 证书，正式发布需要换成自己的 keystore。
