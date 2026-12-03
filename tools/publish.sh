#!/usr/bin/env bash
# 发布：把已经通过两道验收的版本上传到 GitHub。
#
#   bash tools/publish.sh 0.45.27 --reviewed [--allow-older]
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
ALLOW_OLDER=0
DRY=0
for a in "$@"; do
  case "$a" in
    --reviewed) REVIEWED=1 ;;
    --allow-older) ALLOW_OLDER=1 ;;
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

# 版本号可能已经推进到更新的版本（未验证的版本不发布，见 记忆.md §2.5.2）。
# 默认要求一致，避免把「旧版本」和「新构建」错配；确认无误时用 --allow-older。
BV=$(grep -oE '^VERSION_NAME=[0-9.]+' build.sh | cut -d= -f2)
if [ "$BV" != "$VER" ]; then
  if [ "$ALLOW_OLDER" != 1 ]; then
    echo "build.sh 版本是 $BV，与要发布的 $VER 不一致。" >&2
    echo "若 $VER 才是验证通过的那一版，加 --allow-older 重新执行。" >&2
    exit 1
  fi
  echo "注意：发布 $VER（build.sh 已是 $BV）——按 --allow-older 处理。"
fi

# 规则自检：非 strict（文档跟的是最新构建版本，可能是未发布的下一版，不该因此挡住已验收版本）
bash tools/check.sh

# 但要发的这一版必须有 Changelog 条目，否则更新历史里查不到
if ! grep -q "new Entry(\"$VER\"" src/com/dsh/gamedock/core/Changelog.java; then
  echo "Changelog 里没有 $VER，拒绝发布" >&2
  exit 1
fi

if [ "$DRY" = 1 ]; then
  echo "[dry] 会发布 $VER（$A）"
  exit 0
fi

python3 /sdcard/Download/DSH/releases/upload_releases.py \
  --repo shink10345/GameDock \
  --token "$(cat "$ROOT/DSH-GameDock")" \
  --start "$VER"

echo "已发布 $VER（正式版本）"
