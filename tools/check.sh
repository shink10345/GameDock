#!/usr/bin/env bash
# 项目规则自检：把 docs 里"踩过的坑"变成可执行的检查，避免靠肉眼回归。
#
#   bash tools/check.sh          只报告，退出码 0
#   bash tools/check.sh --strict 有发现就退出码 1
#
# 规则来源：docs/记忆.md §6 踩过的坑、docs/开始这里.md §4 硬性规则、docs/对接文档.md §10 已知边界。
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/src"
STRICT=0
[ "${1:-}" = "--strict" ] && STRICT=1

HITS=0
hit() { HITS=$((HITS + 1)); }
# 扫描源码；行内含 lint-allow: 的视为已豁免（需在同处写明理由）
scan() { grep -rnE "$1" --include='*.java' "$SRC" 2>/dev/null | grep -v 'lint-allow:'; }
sec() { printf '\n\033[1m%s\033[0m\n' "$1"; }

sec "1. 动画时长必须走 Motion.duration()（禁止字面量）"
while IFS= read -r line; do
  [ -z "$line" ] && continue
  echo "   $line"; hit
done < <(scan '\.setDuration\([0-9]+\)')

sec "2. 不要用 Activity.recreate() 切主题"
while IFS= read -r line; do
  [ -z "$line" ] && continue
  echo "   $line"; hit
done < <(scan '\.recreate\(\)')

sec "3. 转场动画不要用 XML overridePendingTransition（只允许 0, 0 占位）"
while IFS= read -r line; do
  [ -z "$line" ] && continue
  echo "   $line"; hit
done < <(scan 'overridePendingTransition\(' | grep -vE 'overridePendingTransition\(\s*0\s*,\s*0\s*\)')

sec "4. 卡片/列表时间用 TimeText.duration()/steam()，不用 clock()"
while IFS= read -r line; do
  [ -z "$line" ] && continue
  echo "   $line"; hit
done < <(scan 'TimeText\.clock\(')

sec "5. SwipePager 子页不要 bringChildToFront"
while IFS= read -r line; do
  [ -z "$line" ] && continue
  echo "   $line"; hit
done < <(scan 'bringChildToFront\(')

sec "6. 圆角必须是 M3E 刻度（禁止 11/14/18/26dp 这类非刻度值）"
while IFS= read -r line; do
  [ -z "$line" ] && continue
  echo "   $line"; hit
done < <(scan '(setCornerRadius|cornerRadius\s*=|RADIUS_)[^;]*\b(11|14|18|26)\b')

sec "7. 纵向滚动页面统一用 FadingScrollView（禁止直接 new ScrollView）"
while IFS= read -r line; do
  [ -z "$line" ] && continue
  echo "   $line"; hit
done < <(scan 'new ScrollView\(' | grep -v 'FadingScrollView.java')

sec "8. 版本号一致性"
BV=$(grep -oE '^VERSION_NAME=[0-9.]+' "$ROOT/build.sh" | cut -d= -f2)
BC=$(grep -oE '^VERSION_CODE=[0-9]+' "$ROOT/build.sh" | cut -d= -f2)
CL=$(grep -oE 'new Entry\("([0-9.]+)"' "$ROOT/src/com/dsh/gamedock/core/Changelog.java" | head -1 | grep -oE '[0-9.]+')
echo "   build.sh      : $BV ($BC)"
echo "   Changelog 首条: $CL"
if [ "$BV" != "$CL" ]; then
  echo "   ✗ build.sh 与 Changelog 首条版本不一致"; hit
fi
# 版本号规范：主版本.次版本.修改号，修改号不设上限
if echo "$BV" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  echo "   ✓ 版本名格式"
else
  echo "   ✗ 版本名应为 主版本.次版本.修改号（当前 $BV）"; hit
fi
for f in docs/DEVELOPMENT.md docs/开始这里.md docs/CONTEXT.md docs/记忆.md; do
  [ -f "$ROOT/$f" ] || continue
  if grep -qF "$BV" "$ROOT/$f"; then
    echo "   ✓ $f"
  else
    echo "   ✗ $f 里没有当前版本 $BV"; hit
  fi
done

printf '\n'
if [ "$HITS" -eq 0 ]; then
  printf '\033[32m全部通过\033[0m\n'
else
  printf '\033[33m发现 %d 处，逐条确认是否为有意为之\033[0m\n' "$HITS"
  [ "$STRICT" = 1 ] && exit 1
fi
exit 0
