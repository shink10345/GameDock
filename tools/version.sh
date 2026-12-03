#!/usr/bin/env bash
# 打印当前版本、下一次迭代的括号数字、下一次发布的版本名。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
NAME=$(grep -oE '^VERSION_NAME=[0-9.]+' build.sh | cut -d= -f2)
CODE=$(grep -oE '^VERSION_CODE=[0-9]+' build.sh | cut -d= -f2)
NEXT_CODE=$((CODE + 1))
NEXT_PATCH=$(echo "$NAME" | awk -F. '{print $1"."$2"."($3+1)}')
NEXT_MINOR=$(echo "$NAME" | awk -F. '{print $1"."($2+1)".0"}')
NEXT_MAJOR=$(echo "$NAME" | awk -F. '{print ($1+1)".0.0"}')
printf '当前版本       : %s (%s)\n' "$NAME" "$CODE"
printf '下一次迭代     : %s (%s)   ← release.sh，版本名不变\n' "$NAME" "$NEXT_CODE"
printf '下一次普通发布 : %s (%s)   ← publish.sh，修改号 +1，括号不变\n' "$NEXT_PATCH" "$CODE"
printf '下一次重大更新 : %s (%s)   ← publish.sh --minor，次版本 +1，括号不变\n' "$NEXT_MINOR" "$CODE"
printf '下一次颠覆更新 : %s (%s)   ← publish.sh --major，主版本 +1，括号不变\n' "$NEXT_MAJOR" "$CODE"
