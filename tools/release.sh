#!/usr/bin/env bash
# 一键发版：版本号 + Changelog + 构建 + APK 副本 + 文档同步 + git 提交打标 + 上传 GitHub。
#
#   bash tools/release.sh 0.45.14 --note "修复 xxx" --note "新增 yyy"
#
# 选项：
#   --note "..."     写进 Changelog 的一条（可重复；不写则要求 Changelog 里已有该版本）
#   --publish        审核通过后上传 GitHub（必须同时给 --reviewed）
#   --reviewed       确认已完成「代码二次审查 + 用户真机验收」
#   --no-upload      不上传 GitHub（默认就是不上传）
#   --no-commit      不提交 git（默认提交并打 tag）
#   --yes            跳过交互确认
#   --dry-run        只打印将要做什么
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

DIST_DIR="/sdcard/Download/DSH"
TOKEN_FILE="$ROOT/DSH-GameDock"
UPLOADER="$DIST_DIR/releases/upload_releases.py"

VER=""
NOTES=()
DO_UPLOAD=0
REVIEWED=0
DO_COMMIT=1
ASSUME_YES=0
DRY=0

while [ $# -gt 0 ]; do
  case "$1" in
    --note) NOTES+=("$2"); shift 2 ;;
    --publish) DO_UPLOAD=1; shift ;;
    --reviewed) REVIEWED=1; shift ;;
    --no-upload) DO_UPLOAD=0; shift ;;
    --no-commit) DO_COMMIT=0; shift ;;
    --yes) ASSUME_YES=1; shift ;;
    --dry-run) DRY=1; shift ;;
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    -*) echo "未知选项: $1" >&2; exit 2 ;;
    *) VER="$1"; shift ;;
  esac
done

[ -n "$VER" ] || { echo "用法: bash tools/release.sh <版本> --note \"...\"" >&2; exit 2; }
echo "$VER" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$' || { echo "版本号格式应为 x.y.z" >&2; exit 2; }

if [ "$DO_UPLOAD" = 1 ] && [ "$REVIEWED" != 1 ]; then
  cat >&2 <<'EOF'
拒绝上传：本次发布还没有完成两道验收。

发布前提（缺一不可）：
  1. 代码二次审查：bash tools/check.sh 全绿 + 人工通读本次改动
  2. 用户真机验收：安装后由用户确认功能正常
  3. 没有已知未解决问题；拿不准的按「有问题」处理

确认后重新执行并带上 --publish --reviewed。
EOF
  exit 1
fi

CUR_VER=$(grep -oE '^VERSION_NAME=[0-9.]+' build.sh | cut -d= -f2)
CUR_CODE=$(grep -oE '^VERSION_CODE=[0-9]+' build.sh | cut -d= -f2)
NEW_CODE=$((CUR_CODE + 1))
python3 - "$CUR_VER" "$VER" <<'PY' || exit 2
import sys
cur, new = sys.argv[1], sys.argv[2]
k = lambda v: tuple(int(x) for x in v.split('.'))
if k(new) <= k(cur):
    print(f"新版本 {new} 必须大于当前 {cur}", file=sys.stderr); sys.exit(1)
PY

echo "当前: $CUR_VER ($CUR_CODE)  ->  新版本: $VER ($NEW_CODE)"

if [ "$DO_COMMIT" = 1 ] && ! git diff --quiet; then
  echo "工作区有未提交改动，先提交或还原，避免把无关改动混进发版提交。" >&2
  git status --short | head -20 >&2
  exit 1
fi

if [ ${#NOTES[@]} -eq 0 ] && ! grep -q "new Entry(\"$VER\"" src/com/dsh/gamedock/core/Changelog.java; then
  echo "Changelog 里没有 $VER，且没给 --note。至少要一条用户看得懂的说明。" >&2
  exit 1
fi

if [ "$DRY" = 1 ]; then
  echo "[dry] bump build.sh -> $VER / $NEW_CODE"
  echo "[dry] changelog: ${NOTES[*]:-沿用已有条目}"
  echo "[dry] build + 复制 APK + 同步 docs + git commit/tag $( [ $DO_UPLOAD = 1 ] && echo '+ 上传（已声明审核通过）' || echo '（仅本地，不发布）' )"
  exit 0
fi

# ---- 1. 版本号 ----
sed -i "s/^VERSION_CODE=.*/VERSION_CODE=$NEW_CODE/; s/^VERSION_NAME=.*/VERSION_NAME=$VER/" build.sh

# ---- 2. Changelog ----
if [ ${#NOTES[@]} -gt 0 ] && ! grep -q "new Entry(\"$VER\"" src/com/dsh/gamedock/core/Changelog.java; then
  TODAY=$(TZ=Asia/Shanghai date +%Y-%m-%d)
  python3 - "$VER" "$TODAY" "${NOTES[@]}" <<'PY'
import io, sys
ver, date, notes = sys.argv[1], sys.argv[2], sys.argv[3:]
path = "src/com/dsh/gamedock/core/Changelog.java"
src = io.open(path, encoding="utf-8").read()
anchor = "        list.add(new Entry("
i = src.index(anchor)
body = ",\n".join('                ' + '"' + n.replace('\\', '\\\\').replace('"', '\\"') + '"' for n in notes)
entry = f'        list.add(new Entry("{ver}", "{date}",\n{body}));\n'
io.open(path, "w", encoding="utf-8").write(src[:i] + entry + src[i:])
print("Changelog 已插入", ver)
PY
fi

# ---- 3. 构建 ----
bash build.sh

APK="$ROOT/dist/GameDock.apk"
[ -f "$APK" ] || { echo "构建产物缺失" >&2; exit 1; }
SHA=$(sha256sum "$APK" | cut -d' ' -f1)

# ---- 4. APK 副本 ----
DIST_APK="$DIST_DIR/游迹-GameTrace-$VER.apk"
cp "$APK" "$DIST_APK"
[ "$(sha256sum "$DIST_APK" | cut -d' ' -f1)" = "$SHA" ] || { echo "副本哈希不一致" >&2; exit 1; }
echo "副本: $DIST_APK"

# ---- 5. 文档同步 ----
python3 tools/sync_docs.py "$VER" "$NEW_CODE" "$SHA" \
  "$(TZ=Asia/Shanghai date '+%Y-%m-%d %H:%M')"

# ---- 6. git ----
if [ "$DO_COMMIT" = 1 ]; then
  git add -A
  git commit -q -m "release: $VER ($NEW_CODE)"
  git tag -f "v$VER" >/dev/null
  echo "已提交并打标 v$VER"
fi

# ---- 7. 上传 ----
if [ "$DO_UPLOAD" = 1 ]; then
  if [ -f "$TOKEN_FILE" ] && [ -f "$UPLOADER" ]; then
    python3 "$UPLOADER" --repo shink10345/GameDock \
      --token "$(cat "$TOKEN_FILE")" --start "$VER"
  else
    echo "跳过上传：缺少 $TOKEN_FILE 或 $UPLOADER" >&2
  fi
fi

# ---- 8. 收尾自检 ----
echo
bash tools/check.sh || true

echo
if [ "$DO_UPLOAD" != 1 ]; then
  echo "本轮只在本地：APK 已构建、文档已同步。"
  echo "  下一步 1：bash tools/check.sh 全绿 + 自审改动"
  echo "  下一步 2：装到真机，由用户验收"
  echo "  下一步 3（两道验收都通过后）：bash tools/publish.sh $VER --reviewed"
fi
echo "完成：$VER ($NEW_CODE)"
echo "  APK  : $DIST_APK"
echo "  SHA  : $SHA"
