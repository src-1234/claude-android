#!/usr/bin/env bash
# Builds the Claude Android APK without Gradle (aapt2 + javac + d8 + apksigner).
set -euo pipefail

JDK="${JAVA_HOME:-/home/user/jdk/jdk-17.0.21.1+2}"
export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$PATH"

SDK="${ANDROID_SDK:-/home/user/android-sdk}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
ROOT="$(cd "$(dirname "$0")" && pwd)"
SRC="$ROOT/app/src/main"
OUT="$ROOT/build"
NAME="Claude-v1.3.apk"

AAPT2="$BT/aapt2"
ZIPALIGN="$BT/zipalign"
APKSIGNER="$BT/apksigner"
D8="$BT/d8"
AAPT="$BT/aapt"

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "==> aapt2 compile"
"$AAPT2" compile --dir "$SRC/res" -o "$OUT/res/resources.zip"

echo "==> aapt2 link"
"$AAPT2" link \
  -o "$OUT/base.apk" \
  -I "$PLATFORM" \
  --manifest "$SRC/AndroidManifest.xml" \
  -A "$SRC/assets" \
  --java "$OUT/gen" \
  --min-sdk-version 21 \
  --target-sdk-version 34 \
  --version-code 4 \
  --version-name 1.3 \
  --auto-add-overlay \
  "$OUT/res/resources.zip"

echo "==> javac"
javac -source 8 -target 8 -Xlint:-options -nowarn \
  -bootclasspath "$PLATFORM:$BT/core-lambda-stubs.jar" \
  -classpath "$PLATFORM" \
  -d "$OUT/classes" \
  "$OUT/gen/com/claudeintl/app/R.java" \
  $(find "$SRC/java" -name '*.java')

echo "==> d8"
"$D8" --release --min-api 21 --lib "$PLATFORM" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "==> package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -X "$OUT/unsigned.apk" classes.dex)

echo "==> zipalign"
"$ZIPALIGN" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "==> sign"
KS="$ROOT/keys/release.jks"
if [ ! -f "$KS" ]; then
  mkdir -p "$ROOT/keys"
  keytool -genkeypair -v -keystore "$KS" -alias claude \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass claude2026 -keypass claude2026 \
    -dname "CN=Claude, OU=Mobile, O=Claude, L=Singapore, S=Singapore, C=SG" >/dev/null
fi
"$APKSIGNER" sign --ks "$KS" --ks-pass pass:claude2026 --key-pass pass:claude2026 \
  --ks-key-alias claude --min-sdk-version 21 \
  --out "$ROOT/$NAME" "$OUT/aligned.apk"

"$APKSIGNER" verify --print-certs "$ROOT/$NAME" | head -4
echo "==> done: $ROOT/$NAME"
ls -lh "$ROOT/$NAME"