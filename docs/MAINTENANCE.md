# 维护与扩展指南

## 构建

本项目不使用 Gradle / AndroidX / Compose，全部界面为自绘 Java + 原生资源：

```sh
bash build.sh
```

脚本使用 aapt2、javac、D8、zipalign、apksigner；D8 只做 dex 转换，**没有 R8 minify/混淆**，
`src/` 中的类名、方法名与注释会保留在 APK 中。`build/` 与 `dist/` 是生成目录，可删除重建。

## 版本号只有一个来源

- APK 的 `versionCode/versionName` 在 `build.sh` 顶部；
- 设置 → 关于的版本文字由 `PackageManager` 读取，不再硬编码；
- 发布时更新 `build.sh`，再在 `core/Changelog.java` 追加一条记录；
- README 的安装包与 SHA-256 同步更新。

## 数据结构（v5）

- `games`：识别结果 + 用户元数据（收藏/置顶/标签/备注/标题渠道覆盖/非游戏/忽略商店版本）；
- `sessions`：真实游玩区间，主键 `(pkg, start_ms)`；
- `launches`：启动事件；
- `updates`：版本变化历史；
- 备份 JSON schema 5，导入时会拒绝更高 schema。

数据库升级写在 `Db.onUpgrade`，不要删库迁移。

## 主要扩展点

| 目标 | 位置 |
| --- | --- |
| 游戏识别评分/非游戏包 | `scan/GameScanner.java` |
| 渠道识别 | `scan/ChannelResolver.java` |
| 商店版本来源 | `track/StoreVersionSource.java` |
| 更新检查/忽略 | `track/UpdateCenter.java`、`StoreUpdateChecker.java` |
| 统计窗口 | `core/StatRange.java`、`StatsPage.java` |
| 游戏库筛选/批量 | `LibraryPage.java`、`BatchSheet.java`、`TagFilterSheet.java` |
| 版本历史 | `core/Changelog.java` |
| 桌面组件/快捷方式 | `widget/`、`ui/Shortcuts.java` |

## 验证基线

1. `bash build.sh` 成功；
2. 覆盖安装后 `dumpsys package` 的 versionName/versionCode 正确；
3. 冷启动无 crash；游戏库、统计、设置三页可切换；
4. 修改数据/主题/筛选后无异常；备份恢复与 CSV 可写入；
5. 主题切换后当前滚动位置保留。

目前没有 instrumentation/单元测试；新增算法（版本比较、统计窗口、扫描评分）建议补纯 Java 测试。
