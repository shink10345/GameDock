#!/usr/bin/env bash
# GameDock 无 Gradle 构建脚本（便于在仅有 Android SDK 的环境复现）。
# 需要：JDK 11+、Android SDK platform android-36、build-tools 35、r8。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
BT=/opt/android-sdk/build-tools-35
ARM_BT=/usr/lib/android-sdk/build-tools/29.0.3
AAPT2_RUN="qemu-x86_64-static"
AJAR=/opt/android-sdk/platforms/android-36/android.jar
R8=/opt/r8/r8.jar
BUILD="$ROOT/build"
DIST="$ROOT/dist"
KS="$ROOT/gamedock.keystore"
KS_PASS=gamedock-local
VERSION_CODE=151
VERSION_NAME=0.45.13

mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$DIST"
rm -rf "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$BUILD/res.zip" \
       "$BUILD/app-unsigned.apk" "$BUILD/aligned.apk" "$BUILD/classes.jar"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

echo "==> aapt2 compile resources"
QEMU_CPU=max "$AAPT2_RUN" "$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res.zip"

echo "==> aapt2 link"
QEMU_CPU=max "$AAPT2_RUN" "$BT/aapt2" link \
  -o "$BUILD/app-unsigned.apk" \
  -I "$AJAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  -R "$BUILD/res.zip" \
  -A "$ROOT/assets" \
  --java "$BUILD/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay

echo "==> javac"
find "$ROOT/src" -name '*.java' > "$BUILD/sources.txt"
find "$BUILD/gen" -name '*.java' >> "$BUILD/sources.txt"
javac -encoding UTF-8 -source 11 -target 11 -Xlint:-options \
  -cp "$AJAR" -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "==> d8"
(cd "$BUILD/classes" && jar cf "$BUILD/classes.jar" .)
java -cp "$R8" com.android.tools.r8.D8 \
  --release --min-api 26 --lib "$AJAR" \
  --output "$BUILD/dex" "$BUILD/classes.jar"

echo "==> package dex"
(cd "$BUILD/dex" && zip -q -j "$BUILD/app-unsigned.apk" classes.dex)

echo "==> zipalign"
"$ARM_BT/zipalign" -f -p 4 "$BUILD/app-unsigned.apk" "$BUILD/aligned.apk"

if [ ! -f "$KS" ]; then
  echo "==> keystore"
  keytool -genkeypair -v -keystore "$KS" -alias gamedock \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=GameDock, O=DSH, C=CN" >/dev/null
fi

echo "==> sign"
"$ARM_BT/apksigner" sign \
  --ks "$KS" --ks-key-alias gamedock \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --min-sdk-version 26 \
  --out "$DIST/GameDock.apk" "$BUILD/aligned.apk"

"$ARM_BT/apksigner" verify --print-certs "$DIST/GameDock.apk" >/dev/null
ls -lh "$DIST/GameDock.apk"
