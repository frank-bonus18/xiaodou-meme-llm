#!/usr/bin/env bash
# 手动打包 APK：aapt2 编译资源 + javac + d8 转 dex + zipalign + apksigner
# 不用 Gradle / AndroidX，纯 framework API，2 核 4G 的机器也能出包
set -euo pipefail

SDK=${SDK:-/home/user/android-sdk}
# 系统自带只有 JRE 11，没有 javac；这里用单独解压的 JDK 17
export JAVA_HOME=${JAVA_HOME:-/home/user/jdk17}
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
APP=com.xiaodou.app
OUT=build

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "[1/6] 编译资源"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"

echo "[2/6] 链接资源 + 生成 R.java"
"$BT/aapt2" link \
  -o "$OUT/app.unsigned.apk" \
  -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --auto-add-overlay

echo "[3/6] 编译 Java"
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -source 8 -target 8 -XDignore.symbol.file -encoding UTF-8 \
  -bootclasspath "$PLATFORM" \
  -d "$OUT/classes" @"$OUT/sources.txt" 2>&1 | grep -v 'bootstrap class path' || true

echo "[4/6] 转 dex"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --lib "$PLATFORM" --min-api 23 --output "$OUT/dex" @"$OUT/classes.txt"

echo "[5/6] 合并 dex 进 APK"
cp "$OUT/app.unsigned.apk" "$OUT/app.merged.apk"
(cd "$OUT/dex" && zip -q -X ../app.merged.apk classes.dex)

echo "[6/6] 对齐 + 签名"
"$BT/zipalign" -f -p 4 "$OUT/app.merged.apk" "$OUT/app.aligned.apk"

if [ ! -f debug.keystore ]; then
  keytool -genkeypair -v -keystore debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi

"$BT/apksigner" sign \
  --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out xiaodou.apk "$OUT/app.aligned.apk"

"$BT/apksigner" verify --print-certs xiaodou.apk | head -3
ls -lh xiaodou.apk
echo "DONE: $(pwd)/xiaodou.apk"
