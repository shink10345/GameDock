#!/usr/bin/env bash
# 发布：把已经通过两道验收的版本上传到 GitHub。
#
#   bash tools/publish.sh 0.45.27 --reviewed
#
# 前提（缺一不可）：
#   1. 代码二次审查：tools/check.sh 全绿 + 人工通读本次 diff
#   2. 用户真机验收：安装后由用户确认功能正常
#   3. 没有已知未解决问题；拿不准的按「有问题」处理
#
# 不带 --reviewed 会直接拒绝——这是刻意的闸门，不是提示。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VER=""
REVIEWED=0
DRY=0
for a in "$@"; do
  case "$a" in
    --reviewed) REVIEWED=1 ;;
    --dry-run) DRY=1 ;;
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    -*) echo "未知选项: $a" >&2; exit 2 ;;
    *) VER="$a" ;;
  esac
done

[ -n "$VER" ] || { echo "用法: bash tools/publish.sh <版本> --reviewed" >&2; exit 2; }

if [ "$REVIEWED" != 1 ]; then
  cat >&2 <<'EOF'
拒绝发布：还没有声明完成两道验收。

  1. 代码二次审查：bash tools/check.sh 全绿 + 人工通读本次 diff
  2. 用户真机验收：安装后由用户确认功能正常
  3. 没有已知未解决问题

确认后：bash tools/publish.sh <版本> --reviewed
EOF
  exit 1
fi

# 本地副本必须存在，且与 dist 一致（否则发布的不是这次构建的东西）
APK="$ROOT/dist/GameDock.apk"
COPY="/sdcard/Download/DSH/游迹-GameTrace-$VER.apk"
[ -f "$APK" ] || { echo "缺少构建产物: $APK" >&2; exit 1; }
[ -f "$COPY" ] || { echo "缺少版本副本: $COPY（先在 release.sh 里构建/复制）" >&2; exit 1; }
A=$(sha256sum "$APK" | cut -d' ' -f1)
B=$(sha256sum "$COPY" | cut -d' ' -f1)
[ "$A" = "$B" ] || { echo "dist 与副本哈希不一致，拒绝发布" >&2; exit 1; }

# 构建里的版本号必须就是这次要发的版本
BV=$(grep -oE '^VERSION_NAME=[0-9.]+' build.sh | cut -d= -f2)
[ "$BV" = "$VER" ] || { echo "build.sh 版本是 $BV，与要发布的 $VER 不一致" >&2; exit 1; }

# 规则自检必须全绿
bash tools/check.sh --strict

if [ "$DRY" = 1 ]; then
  echo "[dry] 会发布 $VER（$A）"
  exit 0
fi

python3 /sdcard/Download/DSH/releases/upload_releases.py \
  --repo shink10345/GameDock \
  --token "$(cat "$ROOT/DSH-GameDock")" \
  --start "$VER"

echo "已发布 $VER（正式版本）"
