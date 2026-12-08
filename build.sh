#!/usr/bin/env bash
# GameDock / GameTrace 无 Gradle 构建脚本。
#
# 工具链（全部 aarch64 原生，不再用 qemu 模拟）：
#   - build-tools 37.0.0：来自 lzhiyong/android-sdk-tools（AOSP 源码构建、静态链接）
#   - apksigner：SDK 29.0.3 的 Java 版（jar）
#   - d8：r8.jar
#
# 用法：
#   bash build.sh            增量构建（内容没变的阶段直接复用缓存）
#   bash build.sh --clean    强制全量重建
#   bash build.sh --no-verify 跳过产物校验
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"

BT="${GD_BT:-/opt/android-sdk/build-tools-37-arm64}"
APKSIGNER_BT="${GD_APKSIGNER_BT:-/usr/lib/android-sdk/build-tools/29.0.3}"
AJAR="${GD_AJAR:-/opt/android-sdk/platforms/android-36/android.jar}"
R8="${GD_R8:-/opt/r8/r8.jar}"
BUILD="$ROOT/build"
DIST="$ROOT/dist"
KS="$ROOT/gamedock.keystore"
KS_PASS=gamedock-local
VERSION_CODE=395
VERSION_NAME=0.47.6

CLEAN=0
VERIFY=1
for a in "$@"; do
  case "$a" in
    --clean) CLEAN=1 ;;
    --no-verify) VERIFY=0 ;;
    *) echo "未知参数: $a" >&2; exit 2 ;;
  esac
done

for f in "$BT/aapt2" "$AJAR" "$R8"; do
  [ -e "$f" ] || { echo "缺少工具: $f" >&2; exit 1; }
done

if [ "$CLEAN" = 1 ]; then
  echo "==> clean"
  rm -rf "$BUILD"
fi
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$DIST"

# 内容哈希：只有输入真的变了才重跑对应阶段
short_hash() {
  ( cd "$ROOT" && for p in "$@"; do
      if [ -e "$p" ]; then find "$p" -type f -print0; fi
    done ) | sort -z | xargs -0 -r sha256sum | sha256sum | cut -c1-16
}
now_ms() { date +%s%N; }
ms_since() { echo $(( ( $(now_ms) - $1 ) / 1000000 )); }

RES_HASH=$(short_hash res)
SRC_HASH=$(short_hash src AndroidManifest.xml)
ASSET_HASH=$(short_hash assets)
LINK_HASH=$(printf '%s|%s|%s|%s|%s' "$RES_HASH" "$ASSET_HASH" \
  "$(sha256sum "$ROOT/AndroidManifest.xml" | cut -c1-16)" "$VERSION_CODE" "$VERSION_NAME" | sha256sum | cut -c1-16)

cached() { [ -f "$1" ] && [ "$(cat "$1" 2>/dev/null)" = "$2" ]; }

T0=$(now_ms)

# ---- 1. 资源编译 ----
if [ ! -f "$BUILD/res.zip" ] || ! cached "$BUILD/.res.hash" "$RES_HASH"; then
  echo "==> aapt2 compile"
  "$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res.zip"
  echo "$RES_HASH" > "$BUILD/.res.hash"
else
  echo "==> aapt2 compile (缓存)"
fi

# ---- 2. 资源链接 + 生成 R.java ----
if [ ! -f "$BUILD/app-unsigned.apk" ] || ! cached "$BUILD/.link.hash" "$LINK_HASH"; then
  echo "==> aapt2 link"
  rm -rf "$BUILD/gen" && mkdir -p "$BUILD/gen"
  "$BT/aapt2" link \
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
  echo "$LINK_HASH" > "$BUILD/.link.hash"
else
  echo "==> aapt2 link (缓存)"
fi

# ---- 3. javac ----
GEN_HASH=$(short_hash build/gen)
JAVAC_HASH=$(printf '%s|%s|%s' "$SRC_HASH" "$GEN_HASH" "$VERSION_NAME" | sha256sum | cut -c1-16)
if [ -z "$(ls -A "$BUILD/classes" 2>/dev/null)" ] || ! cached "$BUILD/.javac.hash" "$JAVAC_HASH"; then
  echo "==> javac"
  find "$ROOT/src" -name '*.java' > "$BUILD/sources.txt"
  find "$BUILD/gen" -name '*.java' >> "$BUILD/sources.txt"
  rm -rf "$BUILD/classes" && mkdir -p "$BUILD/classes"
  javac -encoding UTF-8 -source 11 -target 11 -Xlint:-options \
    -cp "$AJAR" -d "$BUILD/classes" @"$BUILD/sources.txt"
  ( cd "$BUILD/classes" && jar cf "$BUILD/classes.jar" . )
  echo "$JAVAC_HASH" > "$BUILD/.javac.hash"
else
  echo "==> javac (缓存)"
fi

# ---- 4. d8 ----
JAR_HASH=$(sha256sum "$BUILD/classes.jar" | cut -c1-16)
if [ ! -f "$BUILD/dex/classes.dex" ] || ! cached "$BUILD/.jar.hash" "$JAR_HASH"; then
  echo "==> d8"
  rm -rf "$BUILD/dex" && mkdir -p "$BUILD/dex"
  java -cp "$R8" com.android.tools.r8.D8 \
    --release --min-api 26 --lib "$AJAR" \
    --output "$BUILD/dex" "$BUILD/classes.jar"
  echo "$JAR_HASH" > "$BUILD/.jar.hash"
else
  echo "==> d8 (缓存)"
fi

# ---- 5. 打包（每次必做，很快）----
echo "==> package dex"
cp "$BUILD/app-unsigned.apk" "$BUILD/app-packed.apk"
( cd "$BUILD/dex" && touch -d '1980-01-01 00:00:00' classes.dex && zip -q -j "$BUILD/app-packed.apk" classes.dex )

echo "==> zipalign"
"$BT/zipalign" -f -p 4 "$BUILD/app-packed.apk" "$BUILD/aligned.apk"

if [ ! -f "$KS" ]; then
  echo "==> keystore"
  keytool -genkeypair -v -keystore "$KS" -alias gamedock \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=GameDock, O=DSH, C=CN" >/dev/null
fi

echo "==> sign"
"$APKSIGNER_BT/apksigner" sign \
  --ks "$KS" --ks-key-alias gamedock \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --min-sdk-version 26 \
  --v1-signing-enabled false \
  --out "$DIST/GameDock.apk" "$BUILD/aligned.apk"

# ---- 6. 产物自检：签名有效 + 包名/版本与 build.sh 一致 ----
if [ "$VERIFY" = 1 ]; then
  echo "==> verify"
  "$APKSIGNER_BT/apksigner" verify --print-certs "$DIST/GameDock.apk" >/dev/null
  BADGING=$("$BT/aapt2" dump badging "$DIST/GameDock.apk" | head -1)
  PKG=$(printf '%s' "$BADGING" | sed -n "s/.*package: name='\([^']*\)'.*/\1/p")
  VC=$(printf '%s' "$BADGING" | sed -n "s/.*versionCode='\([^']*\)'.*/\1/p")
  VN=$(printf '%s' "$BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")
  [ "$PKG" = "com.dsh.gamedock" ] || { echo "包名不符: $PKG" >&2; exit 1; }
  [ "$VC" = "$VERSION_CODE" ] || { echo "versionCode 不符: $VC != $VERSION_CODE" >&2; exit 1; }
  [ "$VN" = "$VERSION_NAME" ] || { echo "versionName 不符: $VN != $VERSION_NAME" >&2; exit 1; }
  echo "    $PKG $VN ($VC) 校验通过"
fi

echo "==> done  ${VERSION_NAME} (${VERSION_CODE})  用时 $(( ( $(now_ms) - T0 ) / 1000000 ))ms"
ls -lh "$DIST/GameDock.apk"
