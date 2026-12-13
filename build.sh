#!/usr/bin/env bash
# Claude Android 打包脚本（无需 Gradle，直接调用 Android SDK 工具链）
set -e
export JAVA_HOME=${JAVA_HOME:-/home/user/jdk-17.0.21.1+2}
export PATH="$JAVA_HOME/bin:$PATH"
SDK=${ANDROID_HOME:-/home/user/android-sdk}
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="$ROOT/Claude-v1.1.apk"
KS="$ROOT/keystore/claude.jks"

cd "$ROOT"
rm -rf build && mkdir -p build/gen build/classes build/dex

# 0) 还原 Logo / 生成图标（依赖 Pillow）
if command -v python3 >/dev/null 2>&1; then
  python3 tools/prepare_assets.py
fi

# 1) 编译资源
"$BT/aapt2" compile --dir app/res -o build/res.zip

# 2) 链接资源 + 打包 assets
"$BT/aapt2" link -o build/base.apk \
  -I "$PLATFORM" \
  --manifest app/AndroidManifest.xml \
  -R build/res.zip \
  --java build/gen \
  -A app/assets \
  --auto-add-overlay \
  --min-sdk-version 23 --target-sdk-version 34

# 3) 编译 Java
javac -source 8 -target 8 -bootclasspath "$PLATFORM" -d build/classes \
  app/java/com/claudeintl/app/MainActivity.java \
  build/gen/com/claudeintl/app/R.java

# 4) dex
"$BT/d8" --release --min-api 23 --lib "$PLATFORM" --output build/dex build/classes/com/claudeintl/app/*.class

# 5) 组装 APK
cp build/base.apk build/unaligned.apk
(cd build/dex && zip -q -X ../unaligned.apk classes.dex)
"$BT/zipalign" -p -f 4 build/unaligned.apk build/aligned.apk

# 6) 签名
if [ ! -f "$KS" ]; then
  mkdir -p "$ROOT/keystore"
  keytool -genkeypair -keystore "$KS" -alias claude \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass claude2026 -keypass claude2026 \
    -dname "CN=Claude App, OU=Mobile, O=Claude, L=Singapore, S=Singapore, C=SG"
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:claude2026 --key-pass pass:claude2026 \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$OUT" build/aligned.apk

"$BT/apksigner" verify --print-certs "$OUT" | head -3
ls -lh "$OUT"