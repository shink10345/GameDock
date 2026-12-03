#!/usr/bin/env python3
"""把版本号 / SHA-256 / APK 副本路径同步进四份文档的「状态行」。

只改锚定到字段名的整行，不碰各处历史记录，跑几次结果都一样（幂等）。
找不到的行会明确报出来，绝不静默跳过。

用法:
    python3 tools/sync_docs.py <版本> <versionCode> <sha256> [日期]
"""
import io
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def main():
    if len(sys.argv) < 4:
        print(__doc__)
        return 2
    ver, code, sha = sys.argv[1], sys.argv[2], sys.argv[3]
    date = sys.argv[4] if len(sys.argv) > 4 else ""
    apk = f"游迹-GameTrace-{ver}.apk"

    # (文件, 行锚点正则, 新整行或 None=只校验不改, 说明)
    rules = [
        ("docs/DEVELOPMENT.md", r"^面向多平台的游戏管理器，\*\*手机板块 [\d.]+\*\*.*$",
         f"面向多平台的游戏管理器，**手机板块 {ver}**。本地优先、无第三方依赖，仅更新检查时", "README 概要行"),
        ("docs/DEVELOPMENT.md", r"^- 版本：`[\d.]+ \(\d+\)`$",
         f"- 版本：`{ver} ({code})`", "README 版本行"),
        ("docs/DEVELOPMENT.md", r"^- SHA-256：`[0-9a-f]{64}`$",
         f"- SHA-256：`{sha}`", "README SHA 行"),

        ("README.md", r"^\*\*当前版本：[\d.]+（versionCode \d+）\*\*.*$",
         f"**当前版本：{ver}（versionCode {code}）** · 最低 Android 8.0（API 26） · 目标 Android 15（API 35）",
         "发布页 README 版本"),
        ("docs/GITHUB_README.md", r"^\*\*当前版本：[\d.]+（versionCode \d+）\*\*.*$",
         f"**当前版本：{ver}（versionCode {code}）** · 最低 Android 8.0（API 26） · 目标 Android 15（API 35）",
         "GITHUB_README 版本"),

        ("docs/开始这里.md", r"^\| 版本 \|.*$",
         f"| 版本 | `{ver}`（versionCode `{code}`） |", "开始这里 版本"),
        ("docs/开始这里.md", r"^\| SHA-256 \|.*$",
         f"| SHA-256 | `{sha}` |", "开始这里 SHA"),
        ("docs/开始这里.md", r"^\| 副本 \|.*$",
         f"| 副本 | `/sdcard/Download/DSH/{apk}` |", "开始这里 副本"),

        ("docs/CONTEXT.md", r"^- 版本：`[\d.]+ \(\d+\)`$",
         f"- 版本：`{ver} ({code})`", "CONTEXT 版本"),
        ("docs/CONTEXT.md", r"^- 副本：`.*$",
         f"- 副本：`/sdcard/Download/DSH/{apk}`", "CONTEXT 副本"),
        ("docs/CONTEXT.md", r"^- SHA-256：`[0-9a-f]{64}`$",
         f"- SHA-256：`{sha}`", "CONTEXT SHA"),

        ("docs/记忆.md", r"^\| 版本 \|.*$",
         f"| 版本 | `{ver}（versionCode {code}）` |", "记忆 版本"),
        ("docs/记忆.md", r"^\| SHA-256 \|.*$",
         f"| SHA-256 | `{sha}` |", "记忆 SHA"),
        ("docs/记忆.md", r"^\| 本地产物 \|.*$",
         f"| 本地产物 | `dist/GameDock.apk` 与 `/sdcard/Download/DSH/{apk}`（哈希一致） |", "记忆 产物"),
    ]
    if date:
        rules.append(("docs/记忆.md", r"^> 最后更新：.*$",
                      f"> 最后更新：{date}（发版同步）", "记忆 更新时间"))

    changed, missed = 0, []
    for name, pattern, new_line, label in rules:
        path = os.path.join(ROOT, name)
        if not os.path.exists(path):
            missed.append(f"{name}: 文件不存在（{label}）")
            continue
        text = io.open(path, encoding="utf-8").read()
        lines = text.split("\n")
        idx = next((i for i, line in enumerate(lines) if re.match(pattern, line)), None)
        if idx is None:
            missed.append(f"{name}: 未匹配 /{pattern}/（{label}）")
            continue
        if lines[idx] != new_line:
            lines[idx] = new_line
            io.open(path, "w", encoding="utf-8").write("\n".join(lines))
            changed += 1

    print(f"已更新 {changed} 行")
    for m in missed:
        print(f"  ! {m}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
