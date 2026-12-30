#!/usr/bin/env bash
# 纯逻辑自动化测试（桌面 JVM，不需要 Android SDK）。
# 退出码：0 通过；1 失败；77 本机没有 javac/java，跳过。
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
if ! command -v javac >/dev/null 2>&1 || ! command -v java >/dev/null 2>&1; then
  echo "未找到 javac/java，跳过纯逻辑测试"
  exit 77
fi
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
javac -encoding UTF-8 -d "$OUT" \
  "$ROOT/tests/stubs/android/app/usage/UsageEvents.java" \
  "$ROOT/tests/stubs/com/dsh/gamedock/data/Prefs.java" \
  "$ROOT/src/com/dsh/gamedock/core/RecordRules.java" \
  "$ROOT/src/com/dsh/gamedock/core/SessionRow.java" \
  "$ROOT/src/com/dsh/gamedock/core/SessionIndex.java" \
  "$ROOT/src/com/dsh/gamedock/core/StatRange.java" \
  "$ROOT/src/com/dsh/gamedock/core/TimeText.java" \
  "$ROOT/src/com/dsh/gamedock/core/VersionText.java" \
  "$ROOT/src/com/dsh/gamedock/core/ErrorLog.java" \
  "$ROOT/src/com/dsh/gamedock/track/TrackingEngine.java" \
  "$ROOT/tests/java/com/dsh/gamedock/TestMain.java" || exit 1
java -cp "$OUT" com.dsh.gamedock.TestMain
