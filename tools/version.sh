#!/usr/bin/env bash
# 打印当前版本、下一次迭代的括号数字、下一次发布的版本名。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
NAME=$(grep -oE '^VERSION_NAME=[0-9.]+' build.sh | cut -d= -f2)
CODE=$(grep -oE '^VERSION_CODE=[0-9]+' build.sh | cut -d= -f2)
NEXT_CODE=$((CODE + 1))
NEXT_NAME=$(echo "$NAME" | awk -F. '{
  major=$1; minor=$2; patch=$3+1;
  if (patch > 99) { minor+=1; patch=0 }
  print major"."minor"."patch
}')
printf '当前版本     : %s (%s)\n' "$NAME" "$CODE"
printf '下一次迭代   : %s (%s)   ← release.sh，版本名不变\n' "$NAME" "$NEXT_CODE"
printf '下一次发布   : %s (%s)   ← publish.sh，括号不变\n' "$NEXT_NAME" "$NEXT_CODE"
