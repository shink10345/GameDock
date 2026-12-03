#!/usr/bin/env bash
# 构建 LSPosed 模块：stub 只用于编译，dex 只打包 com/dsh/sysproc/hook（框架类由 LSPosed 提供）。
set -euo pipefail
cd "$(dirname "$0")"

BT="${GD_BT:-/opt/android-sdk/build-tools-37-arm64}"
AJ="${GD_AJAR:-/opt/android-sdk/platforms/android-36/android.jar}"
R8="${GD_R8:-/opt/r8/r8.jar}"
APKSIGNER_BT="${GD_APKSIGNER_BT:-/usr/lib/android-sdk/build-tools/29.0.3}"
GS="$(cd ../.. && pwd)"
KS="$GS/gamedock.keystore"
OUT=build
DIST=dist

mkdir -p "$DIST" "$OUT/classes" "$OUT/dex" "$OUT/gen"

echo "==> aapt2 compile"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
echo "==> aapt2 link"
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" \
  -I "$AJ" --manifest AndroidManifest.xml \
  -R "$OUT/res.zip" -A assets --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 35 --auto-add-overlay
echo "==> javac"
find src stub -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 11 -target 11 -nowarn -classpath "$AJ" \
  -d "$OUT/classes" @"$OUT/sources.txt"
echo "==> d8"
rm -rf "$OUT/dex" && mkdir -p "$OUT/dex"
java -cp "$R8" com.android.tools.r8.D8 --min-api 26 --lib "$AJ" \
  --output "$OUT/dex" $(find "$OUT/classes/com/dsh/sysproc/hook" -name '*.class')
echo "==> package"
cp "$OUT/app-unsigned.apk" "$OUT/app-packed.apk"
(cd "$OUT/dex" && zip -q -j "$PWD/../app-packed.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/app-packed.apk" "$OUT/aligned.apk"
"$APKSIGNER_BT/apksigner" sign \
  --ks "$KS" --ks-key-alias gamedock \
  --ks-pass pass:gamedock-local --key-pass pass:gamedock-local \
  --min-sdk-version 26 \
  --out "$DIST/SysProcHook.apk" "$OUT/aligned.apk"
echo "==> done"
ls -l "$DIST/SysProcHook.apk"
