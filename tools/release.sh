#!/usr/bin/env bash
# 迭代构建（未发布）：版本名不动，只把括号里的 versionCode（修改次数）+1。
#
#   bash tools/release.sh --note "这一轮做了什么"
#
# 规则（见 docs/记忆.md §2.5.2）：
#   - 括号数字 = 修改次数，每次改动 +1，不管发不发布
#   - 版本名只在**发布**时 +1（用 tools/publish.sh）
#   - 未通过验证的版本不发布，改动顺延进之后发布的版本
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

NOTES=()
while [ $# -gt 0 ]; do
  case "$1" in
    --note) NOTES+=("$2"); shift 2 ;;
    -h|--help) sed -n '2,10p' "$0"; exit 0 ;;
    *) echo "未知参数: $1" >&2; exit 2 ;;
  esac
done

CUR_NAME=$(grep -oE '^VERSION_NAME=[0-9.]+' build.sh | cut -d= -f2)
CUR_CODE=$(grep -oE '^VERSION_CODE=[0-9]+' build.sh | cut -d= -f2)
NEW_CODE=$((CUR_CODE + 1))

echo "迭代构建：$CUR_NAME ($CUR_CODE) -> $CUR_NAME ($NEW_CODE)"

# 说明先攒在「待发布说明」里：迭代不改已发布版本的 Changelog 条目，发布时才生成新条目。
PENDING="docs/待发布说明.md"
if [ ${#NOTES[@]} -gt 0 ]; then
  [ -f "$PENDING" ] || printf '# 待发布说明\n\n> 迭代过程中累积的用户可读改动；发布时写进 Changelog 新条目并清空。\n\n' > "$PENDING"
  for n in "${NOTES[@]}"; do
    printf -- '- %s\n' "$n" >> "$PENDING"
  done
  echo "已记录到 $PENDING（发布时才写进 Changelog）"
fi

sed -i "s/^VERSION_CODE=.*/VERSION_CODE=$NEW_CODE/" build.sh

bash build.sh

echo
echo "完成：$CUR_NAME ($NEW_CODE) —— 未发布"
echo "  验收通过后发布：bash tools/publish.sh $(echo "$CUR_NAME" | awk -F. '{print $1"."$2"."$3+1}') --reviewed"
