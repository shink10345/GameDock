#!/usr/bin/env bash
# 发布：版本名按「修改号 → 次版本 → 主版本」升级，括号里的 versionCode 保持不变，构建后上传 GitHub。
#
#   bash tools/publish.sh 0.45.31 --reviewed          # 普通发布：修改号 +1
#   bash tools/publish.sh 0.46.0  --reviewed --minor  # 重大更新：次版本 +1，修改号归 0
#   bash tools/publish.sh 1.0.0   --reviewed --major  # 颠覆性更新：主版本 +1，其余归 0
#
# 版本级别由用户拍板，默认（不带开关）按修改号 +1。
# 加 --preview 时 GitHub Release 会标成 Pre-release（用户明确要求预览版时才用）。
#
# 前提（缺一不可，见 docs/记忆.md §2.5）：
#   1. 代码二次审查：tools/check.sh 全绿 + 人工通读本次 diff
#   2. 用户真机验收：安装后由用户确认功能正常
#   3. 没有已知未解决问题
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VER=""
REVIEWED=0
DRY=0
BUMP="patch"
PREVIEW=0
while [ $# -gt 0 ]; do
  case "$1" in
    --reviewed) REVIEWED=1; shift ;;
    --dry-run) DRY=1; shift ;;
    --minor) BUMP="minor"; shift ;;
    --major) BUMP="major"; shift ;;
    --preview) PREVIEW=1; shift ;;
    -h|--help) sed -n '2,13p' "$0"; exit 0 ;;
    -*) echo "未知选项: $1" >&2; exit 2 ;;
    *) VER="$1"; shift ;;
  esac
done

[ -n "$VER" ] || { echo "用法: bash tools/publish.sh <新版本名> --reviewed [--minor|--major]" >&2; exit 2; }
echo "$VER" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$' || { echo "版本名格式应为 x.y.z" >&2; exit 2; }

if [ "$REVIEWED" != 1 ]; then
  cat >&2 <<'EOF'
拒绝发布：还没有声明完成两道验收。

  1. 代码二次审查：bash tools/check.sh 全绿 + 人工通读本次 diff
  2. 用户真机验收：安装后由用户确认功能正常
  3. 没有已知未解决问题

确认后：bash tools/publish.sh <新版本名> --reviewed
EOF
  exit 1
fi

CUR_NAME=$(grep -oE '^VERSION_NAME=[0-9.]+' build.sh | cut -d= -f2)
CUR_CODE=$(grep -oE '^VERSION_CODE=[0-9]+' build.sh | cut -d= -f2)
# 版本名格式：主版本.次版本.修改号，修改号不设上限。
echo "$CUR_NAME" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$' \
  || { echo "当前版本名 $CUR_NAME 不符合 主版本.次版本.修改号" >&2; exit 1; }
EXPECT=$(echo "$CUR_NAME" | awk -F. -v bump="$BUMP" '{
  major=$1+0; minor=$2+0; patch=$3+0;
  if (bump == "major") { print (major+1)".0.0" }
  else if (bump == "minor") { print major"."(minor+1)".0" }
  else { print major"."minor"."(patch+1) }
}')

if [ "$VER" != "$EXPECT" ]; then
  echo "当前版本名是 $CUR_NAME，" >&2
  case "$BUMP" in
    major) echo "颠覆性更新应发布 $EXPECT（主版本 +1，其余归 0，需带 --major）。" >&2 ;;
    minor) echo "重大更新应发布 $EXPECT（次版本 +1，修改号归 0，需带 --minor）。" >&2 ;;
    *)     echo "普通发布应为 $EXPECT（修改号 +1）。" >&2 ;;
  esac
  echo "版本级别由用户拍板，不能跳号或自编。" >&2
  exit 1
fi

# 同一个版本名不能发布两次
if git -C "$ROOT" rev-parse -q --verify "refs/tags/v$VER" >/dev/null; then
  echo "v$VER 已经打过标签，不能重复发布" >&2
  exit 1
fi

# 要发布的版本必须有 Changelog 条目（迭代时已累积到当前版本名下）
if [ "$DRY" = 1 ]; then
  if [ "$PREVIEW" = 1 ]; then
    echo "[dry] 将把版本名 $CUR_NAME -> $VER（级别 $BUMP，预览版，versionCode 保持 $CUR_CODE）、构建并上传"
  else
    echo "[dry] 将把版本名 $CUR_NAME -> $VER（级别 $BUMP，versionCode 保持 $CUR_CODE）、构建并上传"
  fi
  echo "[dry] 待发布说明："
  sed -n 's/^- /  · /p' docs/待发布说明.md 2>/dev/null || echo "  （空）"
  exit 0
fi

# 用「待发布说明」生成该版本的新 Changelog 条目
python3 - "$VER" "$(TZ=Asia/Shanghai date +%Y-%m-%d)" "$CUR_CODE" <<'PY' || exit 1
import io, os, sys
ver, date, code = sys.argv[1], sys.argv[2], sys.argv[3]
pending = "docs/待发布说明.md"
notes = []
if os.path.exists(pending):
    for line in io.open(pending, encoding="utf-8"):
        line = line.strip()
        if line.startswith("- "):
            notes.append(line[2:].strip())
if not notes:
    print("待发布说明为空：没有任何用户可见改动，拒绝发布", file=sys.stderr)
    sys.exit(1)
path = "src/com/dsh/gamedock/core/Changelog.java"
src = io.open(path, encoding="utf-8").read()
anchor = '        list.add(new Entry("'
i = src.index(anchor)
body = ",\n".join('                "' + n.replace('\\', '\\\\').replace('"', '\\"') + '"' for n in notes)
entry = '        list.add(new Entry("%s", "%s", %s,\n%s));\n' % (ver, date, code, body)
io.open(path, "w", encoding="utf-8").write(src[:i] + entry + src[i:])
io.open(pending, "w", encoding="utf-8").write(
    "# 待发布说明\n\n> 迭代过程中累积的用户可读改动；发布时写进 Changelog 新条目并清空。\n\n")
print("Changelog：已为 %s 新建条目（%d 条说明）" % (ver, len(notes)))
PY

sed -i "s/^VERSION_NAME=.*/VERSION_NAME=$VER/" build.sh
echo "发布：$VER （versionCode 保持 $CUR_CODE）"

if [ "$DRY" = 1 ]; then
  echo "[dry] 将构建 $VER ($CUR_CODE) 并上传"
  exit 0
fi

bash build.sh

APK="$ROOT/dist/GameDock.apk"
COPY="/sdcard/Download/DSH/游迹-GameTrace-$VER.apk"
cp "$APK" "$COPY"
A=$(sha256sum "$APK" | cut -d' ' -f1)
B=$(sha256sum "$COPY" | cut -d' ' -f1)
[ "$A" = "$B" ] || { echo "副本哈希不一致" >&2; exit 1; }

python3 tools/sync_docs.py "$VER" "$CUR_CODE" "$A" "$(TZ=Asia/Shanghai date '+%Y-%m-%d %H:%M')"

git add -A
git commit -q -m "release: $VER ($CUR_CODE)"
git tag -f "v$VER" >/dev/null

UPLOAD_ARGS=(--repo shink10345/GameDock
  --token "$(cat "$ROOT/DSH-GameDock")"
  --start "$VER")
if [ "$PREVIEW" = 1 ]; then
  UPLOAD_ARGS+=(--prerelease)
fi
python3 /sdcard/Download/DSH/releases/upload_releases.py "${UPLOAD_ARGS[@]}"

bash tools/check.sh || true

echo
echo "已发布 $VER ($CUR_CODE)"
echo "注意：脚本不推送源码与标签，记得手动推（否则远端 tag 会停在发布前的提交）："
echo "  GIT_ASKPASS=... git push origin main && GIT_ASKPASS=... git push -f origin v$VER"
echo "  APK : $COPY"
echo "  SHA : $A"
echo "  下一次迭代：bash tools/release.sh --note \"...\"   # 只加括号数字"
