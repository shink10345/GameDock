#!/bin/sh
# 构建 LSPosed 模块：用 stub 编译，dex 只打包 com/dsh/gamedock/hook（框架类运行时由 LSPosed 提供）
set -e
cd "$(dirname "$0")"
ROOT=/sdcard/Download/DSH/gamedock
BT=/opt/android-sdk/build-tools-35
AJ=/opt/android-sdk/platforms/android-36/android.jar
KS=/sdcard/Download/DSH/gamedock/gamedock.keystore
OUT=build
rm -rf $OUT && mkdir -p $OUT/classes $OUT/gen $OUT/dex
echo "==> aapt2 compile"
QEMU_CPU=max qemu-x86_64-static $BT/aapt2 compile --dir res -o $OUT/res.zip >/dev/null
echo "==> aapt2 link"
QEMU_CPU=max qemu-x86_64-static $BT/aapt2 link -o $OUT/app-unsigned.apk \
  -I $AJ --manifest AndroidManifest.xml \
  -R $OUT/res.zip --java $OUT/gen --auto-add-overlay
echo "==> javac"
find src stub -name "*.java" > $OUT/sources.txt
javac -source 11 -target 11 -encoding UTF-8 -nowarn \
  -classpath $AJ -d $OUT/classes @$OUT/sources.txt 2>&1 | grep -v "^Note" || true
echo "==> dex（只打包 Entry）"
QEMU_CPU=max # 本机 d8 不产出 dex，改用主工程同款 r8 的 D8 实现
java -cp /opt/r8/r8.jar com.android.tools.r8.D8 --min-api 26 --lib $AJ \
  --classpath $OUT/classes --output $OUT/dex \
  $OUT/classes/com/dsh/gamedock/hook/*.class
echo "==> package"
rm -rf pkg && mkdir -p pkg/assets
cp $OUT/app-unsigned.apk pkg/base.apk
cp $OUT/dex/classes.dex pkg/
cp xposed_init pkg/assets/
(cd pkg && zip -q base.apk classes.dex assets/xposed_init)
QEMU_CPU=max qemu-x86_64-static $BT/zipalign -p -f 4 pkg/base.apk pkg/aligned.apk
# 本机 build-tools-35 的 apksigner 静默失败，改用 ARM 版 29.0.3
/usr/lib/android-sdk/build-tools/29.0.3/apksigner sign --ks $KS --ks-key-alias gamedock \
  --ks-pass pass:gamedock-local --key-pass pass:gamedock-local --min-sdk-version 26 \
  --out dist/GameDockHook.apk pkg/aligned.apk
echo "==> done: dist/GameDockHook.apk"
ls -l dist/GameDockHook.apk
