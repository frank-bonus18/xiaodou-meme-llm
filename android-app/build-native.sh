#!/usr/bin/env bash
# 小豆 App 打包：先交叉编译 llama.cpp 成 arm64 的 libxiaodou.so，再走 aapt2/d8 手动流程
set -euo pipefail

SDK=${SDK:-/home/user/android-sdk}
NDK=${NDK:-/home/user/android-ndk-r26b}
LLAMA_CPP_DIR=${LLAMA_CPP_DIR:-/home/user/llama.cpp}
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
OUT=build

export JAVA_HOME=${JAVA_HOME:-/home/user/jdk17}
export PATH="$JAVA_HOME/bin:$PATH"
export LLAMA_CPP_DIR

echo "[1/7] 交叉编译 llama.cpp (arm64-v8a)"
if [ ! -f "$OUT/native/lib/arm64-v8a/libxiaodou.so" ]; then
  cmake -B "$OUT/native" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-24 \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_LIBRARY_OUTPUT_DIRECTORY="$PWD/$OUT/native/lib/arm64-v8a" \
    > "$OUT/native.log" 2>&1
  cmake --build "$OUT/native" -j2 --target xiaodou >> "$OUT/native.log" 2>&1
fi
[ -x "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" ] && \
  "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
  "$OUT/native/lib/arm64-v8a/libxiaodou.so"
ls -lh "$OUT/native/lib/arm64-v8a/"

echo "[2/7] 编译资源"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"

echo "[3/7] 链接资源 + R.java"
"$BT/aapt2" link \
  -o "$OUT/app.unsigned.apk" \
  -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --auto-add-overlay

echo "[4/7] 编译 Java"
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -source 8 -target 8 -XDignore.symbol.file -encoding UTF-8 \
  -bootclasspath "$PLATFORM" \
  -d "$OUT/classes" @"$OUT/sources.txt" 2>&1 | grep -vE 'bootstrap class path|deprecated|Recompile' || true

echo "[5/7] 转 dex"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --lib "$PLATFORM" --min-api 23 --output "$OUT/dex" @"$OUT/classes.txt"

echo "[6/7] 打包 so + dex"
cp "$OUT/app.unsigned.apk" "$OUT/app.merged.apk"
(cd "$OUT/dex" && zip -q -X ../app.merged.apk classes.dex)
(cd "$OUT/native/lib" && zip -q -X -r "../../app.merged.apk" arm64-v8a)

echo "[7/7] 对齐 + 签名"
"$BT/zipalign" -f -p 4 "$OUT/app.merged.apk" "$OUT/app.aligned.apk"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -v -keystore debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out xiaodou.apk "$OUT/app.aligned.apk"

"$BT/aapt2" dump badging xiaodou.apk | head -4
ls -lh xiaodou.apk
echo "DONE: $(pwd)/xiaodou.apk"
