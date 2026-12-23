# 游迹 GameTrace · 会话交接上下文

> 更新：2026-12-01 18:05 左右（Asia/Shanghai），对应 0.19.2 (61)
> 入口：**先读 `docs/开始这里.md`**（状态 / 上手 / 硬性规则 / 风险），本文件补充架构与决策细节，
> 再按需读 `docs/对接文档.md`（交接契约）、`docs/MAINTENANCE.md`（扩展点）、`docs/DEVELOPMENT.md`（功能与验收）。

## 1. 当前状态

- 应用名：GameDock / 游戏坞
- 包名：`com.dsh.gamedock`
- 版本：`0.47.8 (430)`
- APK：`/sdcard/Download/DSH/gamedock/dist/GameDock.apk`
- 副本：`/sdcard/Download/DSH/游迹-GameTrace-0.47.8.apk`
- 大小：约 406 KB
- SHA-256：`51992ab39c3690b12f05ee5bfe786d2b8dff16868884927987d2bfc2f7438a0c`
- 最近安装：2026-12-23（0.47.8 (430) 覆盖安装）
- 已安装并验证可启动。

工程根：`/sdcard/Download/DSH/gamedock`

- Java 源文件：120 个
- Java 总行数：29143 行
- minSdk 26，targetSdk 35，compileSdk 36
- 测试设备：Xiaomi M098FE，Android 17 (SDK 37)

## 2. 产品定位

跨平台游戏管理器，先做手机板块：

- 自动识别游戏与渠道；
- 启动游戏；
- 真实前台游玩时长、启动次数；
- 周/月/半年/年统计与洞察；
- 应用版本变化、商店可更新检查；
- 标签、批量管理、收藏、置顶、备注；
- 备份/恢复、CSV、数据体检；
- 桌面快捷方式、Widget、QS Tile；
- 外观配色、Monet、桌面图标跟随配色。

未来 PC/主机板块共用领域层，但目前只有手机模块。

## 3. 用户偏好与协作方式

- 中文交流，回复默认简体中文。
- 重视视觉细节、Material 3、动效、真实数据，不接受“只做教程”。
- 直接改代码、构建、安装、实测，再简短汇报。
- 遇到过多次主题切换/动效返工，**不要再用截图遮罩、软件 clipPath、Activity recreate 这些方案**。
- 如果某个效果无法确认是设计还是渲染 bug，不要继续猜；明确说明并回退。
- 每次发版：改 `build.sh` 版本、追加 Changelog、更新 README hash；APK 文件名带版本号。
- 组件必须可重复调用：列表行用 `ListRow`，卡片底色/圆角用 `Ui.card()`，不要在页面里再写一套。

## 4. 构建与安装

构建脚本：

```sh
cd /sdcard/Download/DSH/gamedock
bash build.sh
```

脚本使用：

- `/opt/android-sdk/build-tools-35` 的 aapt2（qemu 运行）
- `/opt/android-sdk/platforms/android-36/android.jar`
- `javac -source 11 -target 11`
- D8 `--release --min-api 26`，**没有 R8 minify/混淆**
- `/usr/lib/android-sdk/build-tools/29.0.3` 的 zipalign/apksigner
- keystore：工程根 `gamedock.keystore`，密码 `gamedock-local`
- 资源/源码压缩包：`build/`
- 输出：`dist/GameDock.apk`

安装：

```sh
curl -s -H @/root/.dsh/.bridge_headers \
  "http://127.0.0.1:3091/app/install?path=/sdcard/Download/DSH/gamedock/dist/GameDock.apk"
```

安装有时需要第二次请求或等待 20–30 秒；不要因一次没生效就改代码。验证：

```sh
/root/dsh-bin/adb-shell dumpsys package com.dsh.gamedock | grep -a -E "versionName|lastUpdateTime"
```

## 5. 目录与关键文件

```
gamedock/
├── AndroidManifest.xml
├── build.sh
├── README.md               ← GitHub 发布页（由 docs/GITHUB_README.md 维护）
├── docs/
│   ├── DEVELOPMENT.md      ← 开发/功能/验收文档（原根 README）
│   ├── GITHUB_README.md
│   ├── ARCHITECTURE.md
│   ├── MAINTENANCE.md
│   ├── OFFICIAL_REFERENCES.md
│   └── CONTEXT.md          ← 本文件
├── src/com/dsh/gamedock/
│   ├── App.java
│   ├── core/               领域模型、统计、版本历史
│   ├── data/               DB、Prefs、Repository
│   ├── scan/               游戏/渠道识别
│   ├── track/              使用记录、更新检查
│   ├── ui/                 页面、Sheet、主题、图标
│   └── widget/             Widget / QS Tile
├── tests/                  纯逻辑自动化测试（桌面 JDK，tools/test.sh）
├── tools/                  check.sh / test.sh / release.sh / publish.sh / sync_docs.py
├── res/                    values / drawable / mipmap
└── dist/GameDock.apk
```

重点文件：

| 文件 | 作用 |
| --- | --- |
| `src/.../ui/MainActivity.java` | 单 Activity、场景切换、页面动效、主题切换、备份流程 |
| `src/.../ui/page/LibraryPage.java` | 游戏库、筛选、标签、批量 | 
| `src/.../ui/page/StatsPage.java` | 统计、洞察、时间范围 |
| `src/.../ui/page/SettingsPage.java` | 设置、外观、数据、关于 |
| `src/.../ui/theme/Theme.java` | Monet/内置色板生成与缓存 |
| `src/.../ui/theme/ThemeColor.java` | 8 套内置色定义 |
| `src/.../ui/widget/SegmentedControl.java` | 共享弹性选中框 |
| `src/.../ui/widget/NavBar.java` | 底栏共享弹性选中框 |
| `src/.../ui/widget/SwipePager.java` | 三页横向滑动容器 |
| `src/.../ui/widget/HeroCarousel.java` | 首页常玩大卡翻页 |
| `src/.../util/IconColors.java` | 图标取色（头版渐变） |
| `src/.../data/Db.java` | SQLite schema v11、迁移、备份（日记委托给 DiaryDao） |
| `src/.../data/DiaryDao.java` | 游戏日记与提醒状态存储 |
| `src/.../core/DiaryEntry.java` / `DiaryReminderState.java` | 日记与提醒状态模型 |
| `src/.../core/ErrorLog.java` | 关键路径异常留痕（最近 50 条，诊断页可见） |
| `src/.../core/SessionIndex.java` | 会话归属二分索引（截图按游玩时间归组） |
| `src/.../ui/DiaryActivity.java` | 游戏日记时间线（60 条/页增量渲染） |
| `src/.../track/DiaryReminder.java` | 日记提醒（45 分钟门槛，结束即提醒） |
| `src/.../ui/page/GameScreenshotsActivity.java` | 截图列表（日期分组、捏合缩放、120 张/页） |
| `tests/java/com/dsh/gamedock/TestMain.java` | 5017 项纯逻辑测试入口 |
| `tools/test.sh` | 运行测试（check.sh 第 8 节自动执行） |
| `src/.../data/LibraryRepository.java` | UI 与数据层入口 |
| `src/.../scan/GameScanner.java` | 游戏识别评分 |
| `src/.../ui/AppIcons.java` | 桌面图标 alias 切换 |
| `src/.../core/Changelog.java` | 版本历史数据 |

## 6. 架构

- 无 Gradle / AndroidX / Compose / Material Components。
- 全部 UI 用原生 Java + 自定义绘制（`Ui`、`M3Button`、`SegmentedControl`、`Sheet` 等）。
- 单 Activity + 三个 Page：游戏库、统计、设置。
- `MainActivity` 实现 `Host` 接口，页面通过 Host 访问仓库、启动、权限、主题等。
- 数据层通过 `LibraryRepository` 统一访问 SQLite，页面不直接写 SQL。
- 自定义 SQLite 数据库 `gamedock.db`，schema **v5**。
- 备份 JSON schema **v5**。

## 6.1 性能约定（0.9.9）

- 游戏库卡片按 `pkg` 缓存在 `LibraryPage.cards`，刷新只 `bind()` 数据，不重建视图、不重复解码图标；
- 首页“常玩”大卡由 `LibraryRepository.topPlayed(3)` 提供（近 7 天时长）；数据签名不变不重建卡片；
- 常玩大卡固定高度 200dp（内容约 188dp），压缩高度会导致“继续游玩”底部被裁切；卡片主体 = 详情，按钮 = 启动，长按 = 菜单。
- 大卡样式：`surfaceContainerHigh` 实心块 + 24dp 圆角 + 无描边；图标底色 `surfaceContainerLowest`；CTA 为 primary/onPrimary 填充按钮（40dp、20dp 圆角）；分隔线 `outlineVariant @35%`。
- 常玩大卡只在“继续游玩”按钮上启动游戏（按钮 38dp 高、内边距加大）；卡片主体点按 = 查看详情，长按 = 操作菜单，避免误触启动。
- 头版背景用 `IconColors`（12 色相桶、按饱和度×明度加权），明度压到 0.30–0.52，前景按亮度取黑/白；
- 0.10.4 起图标色会与主题 `primaryContainer/tertiaryContainer` 混合 22%，并支持 `heroStyle=1` 纯跟随主题；
- 网格顺序不变时不动子 View，只有筛选结果变化才重排；
- 搜索输入 120ms 防抖；`setActive` 只更新对应卡片的“正在游玩”文案；
- `reloadLibrary()` 同一时刻只跑一次，期间请求合并；`UpdateCenter.checkInstalled` 30 秒节流（手动检查用 `force=true`）；
- 自绘控件不要在 `onDraw` 里创建 `Typeface`/`Paint`；`HourBars` 已移除软件层。
- 0.11.3 起：`StatsPage` 有 30 秒查询缓存（`invalidate()` 由写操作/`onResume` 触发）+ 列表签名复用，`onShown` 不再每次全量查询；
  `HourBars`/`BarChart` 在构造时缓存密度，`onDraw` 里不再反复取 `DisplayMetrics`。
- 设置页行统一 `ListRow`（58dp 行高 / 21dp 图标 / 14sp 标题 / 11sp 副标题 / 11.5sp 状态），面板动作行同源；
  新增设置项只调 `statusRow/switchRow/toggleRow`，不要再手写行布局。

## 6.1 版本号与发布规则

- 版本名：`MAJOR.MINOR.PATCH`（当前 `0.10.8`）。
  - MAJOR：不兼容的数据结构或接口变更（预览期保持 0）。
  - MINOR：一批用户可见的功能/交互改版（如 0.10 的头版、滑动、扩散）。
  - PATCH：同一批功能内的修复、微调、补充（0.10.1–0.10.8）。
- versionCode：每次发布 `+1`，只增不减，与版本名同步递增，不跳号（当前 41）。
- 发布清单：现在由脚本完成，不手改——`tools/release.sh`（迭代，括号+1）与 `tools/publish.sh <版本> --reviewed`（发布，版本名+1）。脚本会同步 `DEVELOPMENT.md` 版本与 SHA-256、本文件版本/安装时间、APK 副本 `游迹-GameTrace-<ver>.apk`，并校验 hash 一致。
- 更新历史 UI：按 MINOR 分组（`v0.10 系列`…），当前组默认展开，历史组默认收起，点击组标题切换。

## 6.1.1 自动备份与报告（0.11.0）

- 自动备份目录：`Prefs.backupTree()` 存 SAF tree uri；写入走 `DocumentsContract.createDocument`，文件名前缀 `gamedock-auto-`，保留 7 份（`AutoBackup.prune`）。
- 调度：`JobScheduler` + `BackupJobService`（`setPersisted(true)`，每天 24h / 每周 7d）；`mode=0` 或未选目录时取消任务；`App.onCreate` 与设置变更时重新安排。
- 报告：`ReportSheet` 用 `StatRange.MONTH/YEAR`（过去 30 天 / 12 个月），统计页顶部卡片进入；分享长图渲染到 cache，经 `com.dsh.gamedock.share`（`ShareProvider`）只读暴露，不申请存储权限。
  0.16.0 起先后台取数再 `present()` 打开面板：窗口高度一次成型，避免打开过程中换内容造成“卡一半后闪一下”；
  面板内切范围仍是「压暗旧内容 → 一次性替换」，`applied` 记录已显示范围避免重复查询。

## 6.2 布局与动效硬性规则

- **卡片间距 ≥ 12dp**：设置页统一 `cardLp.topMargin = dp(12)`，一级常用卡与菜单卡必须分开；新增卡片时沿用同一常量，禁止贴边。
- 所有可见动效时长必须走 `Motion.duration(base)`（`Prefs.animSpeed()` 全局倍率），不要直接写死毫秒。
- **滑块位移只用 `Motion.SLIDE`（无过冲）**：`Motion.ELASTIC` 有 1.5 的控制点，只允许用于图标弹跳，禁止再用在滑块/胶囊位移上。
- 分段控件的滑块动画不能被状态刷新打断：`setSelected()` 同值直接 return，`positionIndicator` 目标未变时不 cancel。
- **手动布局指示器时必须带 4dp 内边距**：`indicator.layout(pad, pad, pad + segmentWidth, pad + height)`；
  写成 `layout(0, 0, …)` 会让滑块上移 4dp、上缘贴顶被裁切（0.12.1 修的就是这个）。
- 分段控件（SegmentedControl）不要 `setClipToOutline(true)`；滑块用 `ValueAnimator` + 位置夹取，弹性过冲不得超出 `[pad, width-pad-segmentWidth]`，否则首/尾滑块会被控件边界裁切。滑块宽度用浮点分段，动画进行中不要因父容器 relayout 重置位置。
- 报告切换范围时保留旧内容并压暗，等数据到齐再一次性替换，避免 Sheet 高度塌缩露出下层页面。
- 通知：`GameWatchService` 与 `UpdateCenter` 必须 `setColor(theme.primary)`，否则系统会用 `android:colorAccent`（品牌紫）给小图标着色；修改主题后 `Theme.invalidate()` 会让下一次构建使用新色。
- 卡片背景统一用实心色块 `surfaceContainerHigh`（浅色 92 / 深色 17），**不加描边**；层级靠色块明度差、圆角与间距表达。图标底色块用 `surfaceContainerLowest`，渠道标签用 `secondaryContainer` 填充块（10.10 起）。
- 0.11.3 起卡片一律走 `Ui.card(ctx, theme)`（`surfaceContainerHigh` + 24dp），小卡用 `Ui.RADIUS_CARD`（16dp）；设置/统计/详情/数据体检已全部改齐，不要再出现 `surfaceContainerLow + 22` 这类组合。
- 底栏点击反馈（**泛白圆角涟漪** + 图标弹跳）只在 `NavBar.select(..., notify=true)` 触发；滑动切页走 `updateSelection`，不得出现涟漪。
- 涟漪形状与选中胶囊一致（62×32dp、16dp 圆角），填充白色（深色主题）/ onSurface（浅色主题），alpha 0.30 → 0 扩散。
- 动画速率设置：快速 0.7× / 标准 1.0× / 舒缓 1.6× / 自定义 0.5–2.0×（外观 → 动画速率）；`Motion.duration` 是唯一时长入口，头版翻页也已接入。

## 6.2.1 底栏与头版动效（0.13.0）

- **悬浮底栏**：`Prefs.floatingNav()` 默认 true；`MainActivity.applyNavStyle()` 是唯一入口——
  悬浮时左右 14dp、底部 `navInset + 10dp`、`NavBar.setFloating(true)`（surfaceContainerHigh + 28dp 圆角 + 8dp 阴影），
  贴底时 margin 归零、背景回 `surfaceContainer`。切页/选中胶囊/涟漪都在 NavBar 自身坐标系内，与外边距无关。
  页面底部留白 86dp 不变（76dp 底栏 + 10dp 间距）。
- **大卡灵动动效**：`HeroCarousel` 用 `Holder` 保存每张卡的 iconBox / stats / cta；吸附动画结束后 `playFocus()`
  做回弹 + 图标缩放 + 数据行淡入上浮 + CTA 弹性归位；翻页被取消时用 `cancelled` 标记跳过，避免给旧目标播动效。

## 6.3 记录规则与通知（0.12.0）

- **记录规则**集中在 `core/RecordRules`：`MIN_SESSION_MS=30_000`（误触会话丢弃）、`MERGE_GAP_MS=5_000`
  （同一游戏 5 秒内回到前台 → 沿用 `lastEndedStart` 合并为同一段，不新增行、不重复计启动）、`PAUSE_GRACE_MS=2_500`。
  实时记录（`TrackingEngine`）与历史回填（`Db.insertBackfillSession`）共用同一阈值。
- **不记录时间**：`Prefs.noTrack()` 逗号分隔集合；`LibraryRepository.trackablePackages()` 过滤；`TrackingEngine.setGames`
  发现当前游戏被移出集合会立刻 `closeAt` 收尾。入口：游戏长按菜单 / 详情页「更多」。
- **通知操作**：`GameWatchService` 三个 action —— `ACTION_PAUSE`（`Prefs.pauseUntil = now + 1h`，`engine.finish` 收尾后
  暂停期间直接丢弃 UsageEvents，到点 `primeState` 恢复）、`ACTION_STOP`、`ACTION_RESUME`；
  「打开详情」用 `DetailActivity.EXTRA_PKG`，无正在玩的游戏时回 `MainActivity`。
- **搜索**：`util/Pinyin`（ICU Han-Latin 逐字转写 + LRU 缓存）给标题/标签/备注生成首字母与全拼。

## 7. 数据模型（v11）

表：

- `games`
  - `pkg`, `title`, `channel`, `installed`, `launchable`, `hidden`, `not_game`
  - `version_name`, `version_code`
  - `favorite`, `pinned`, `tags`, `note`
  - `title_override`, `channel_override`
  - `available_version`, `available_source`, `available_checked_at`
  - `ignored_version`
  - `added_at`, `last_played`
- `sessions`
  - 主键 `(pkg, start_ms)`；`end_ms`, `heartbeat_ms`, `source`
  - 表示**游戏级前台游玩区间**，不拆分游戏内对局
- `launches`
- `updates`
- `news`（资讯，含 `image_url` 封面）
- `diary_entries`（主键 `(pkg, session_start_ms)`，`body`、`created_at`、`updated_at`）
- `diary_reminders`（主键 `(pkg, session_start_ms)`，`state` 0 待发/1 已通知/2 已划掉/3 已写，`day_key`）
- `kv`
- 备份 JSON schema 7：`games` / `sessions` / `launches` / `updates` / `diary`

## 8. 外观 / 主题 / 图标（重点）

### 8.1 配色来源

`Prefs`：

- `themeMode`: 0 跟随系统、1 浅色、2 深色
- `dynamicColor`: 是否 Monet（Android 12+）
- `colorSeed`: `ThemeColor` 索引
- 内置 8 套：品牌紫、湖蓝、青绿、森林、琥珀、珊瑚、玫瑰、靛蓝
- 莫奈：读取 `system_accent1/2/3`、`system_neutral1/2`

`Theme.get()` 使用缓存，缓存键包括 mode/dark/dynamic/colorSeed。

### 8.2 当前主题切换架构（0.9.x）

**不要改回 Activity.recreate、截图遮罩、RevealMaskView、软件 clipPath。**

`MainActivity`：

- 常驻 `sceneHost`（FrameLayout）。
- 首次 `onCreate` 调用 `buildScene(...)` 创建第一个场景。
- 切换主题/配色：
  1. 记录当前 Tab、滚动位置、旧场景 `root`；
  2. `Theme.invalidate()`；
  3. `buildScene(...)` 构建新场景；
  4. 新场景先 `INVISIBLE`，构建完成并布局后 `setVisibility(VISIBLE)`；
  5. 用 `ViewAnimationUtils.createCircularReveal(newScene, cx, cy, 0, maxRadius)` 揭示；
  6. 动画结束移除旧场景，dispose 旧 `StatsPage` executor；
  7. 窗口/根背景在动画结束才切到新底色。

关键约束：

- **不要对新场景做 translationX**：会造成左侧露出底层/白线。
- **不要在遮罩建立前把窗口背景切成新主题色**：会闪一下新底色。
- 颜色切换从用户点击的色块中心扩散；主题模式切换从页面中心扩散。
- 当前没有叠加水波纹环（0.9.2 的叠加环已回退）。
- `switchIconColor` 只触发主题重建；桌面图标 alias 延迟到 `onStop` 更新。

### 8.3 桌面图标（Activity Alias）

- 9 个 launcher alias：
  - `LauncherPurple/Blue/Cyan/Green/Amber/Coral/Rose/Indigo/Monet`
- MainActivity 自身不再声明 LAUNCHER intent-filter；桌面入口由 alias 提供。
- 任一时刻只启用一个 alias。
- `ui/AppIcons`：
  - `enable/apply` 使用**完整 ComponentName**（不能再用 `.ui.LauncherBlue` 这种相对类名，会崩）。
  - 当前在 `MainActivity.onStop` 才切换 alias，避免收掉正在显示的 task；因此桌面图标会在**返回桌面后**更新。
- 当前启用 alias：`com.dsh.gamedock.ui.LauncherBlue`（湖蓝）。
- Monet 图标使用系统 accent 背景 + `monochrome` 层。

## 9. 动效 / 导航（重点）

### 9.1 分段控件

`SegmentedControl`：

- 共享 `indicator` View，而不是每个文本自己设背景。
- 位置：
  - `segment = (width - 2*pad) / count`
  - `x = selected * segment`
  - **不要**再加 `pad`，FrameLayout 已经通过 padding 位移了一次。
  - `topMargin=0`，同样不要重复加 padding。
- 曲线（0.11.4 起）：
  - `Motion.SLIDE = PathInterpolator(0.2, 0, 0, 1)`，**无过冲**；滑块 300ms 从旧选项滑到新选项，滑到即停。
  - `Motion.ELASTIC = PathInterpolator(0.34, 1.5, 0.64, 1)` 只用于底栏图标弹跳（90ms 放大 + 260ms 回弹）。
  - 用户明确要求“取消滑块反弹”，不要再把 ELASTIC 用回滑块位移。
- 首次布局 `indicator` 宽度可能为 0，必须等 `onLayout`/`post` 后再定位。
- 使用位置：主题模式、统计时间范围、页面切换方式。

### 9.2 底栏

`NavBar` 已重构为 `FrameLayout + row`：

- 共享 indicator 胶囊；
- 三个 item 的 pill 只是透明占位，indicator 在下方；
- 同样 420ms ELASTIC；
- 不能有矩形 ripple/焦点白框；当前无 foreground ripple，保留 pressScale；
- `positionIndicator` 的 `setX/setY` 用父容器坐标：直接使用 `row.getLeft()+item.getLeft()+pill.getLeft()`，**不要再减 `getPaddingLeft/Top`**（0.9.7 修的就是这里：多减一次会让胶囊整体左上偏移并被 `clipToPadding` 切掉顶部）。
- `SegmentedControl` 同理：`setX` 是绝对坐标，目标必须写成 `pad + selected*segment`（0.9.8 修正；漏掉 pad 会让首项贴左缘、末项被圆角轮廓裁切）。
- 分段选中框配色：深色用 `secondaryContainer/onSecondaryContainer`，浅色用主题主色 `primary/onPrimary`（0.9.9 起；反色方案已弃用）。

### 9.2.1 设置页两级结构（0.10.3 / 0.10.4）

- 一级页：常用项外露（主题、使用情况访问、通知权限）+ 5 个入口（记录/外观/更新/数据/关于）。
- 二级页：记录=电池优化/后台记录/实时通知；外观=配色/页面切换/常玩头版/头版背景；更新、数据、关于同前。
- `showPage(index)` 切换并带 180ms 淡入位移。
- 二级页不再重复 `section()` 标题；`section(null)` 时卡片只保留 8dp 顶距。
- `MainActivity.handleBack()`：设置页二级页优先返回菜单，再返回游戏库。
- 主题重建时 `settingsPage.subPage()` 被带到新场景，`setSubPage` 恢复，不会跳回菜单。

### 9.3 页面切换与左右滑动

**0.11.3 起的硬规则（SwipePager）**：

- 吸附动画有代次 `animGeneration`：取消动画时 `removeAllListeners()` + 代次自增，旧动画的 `onAnimationEnd` 一律作废，
  **绝不能**让旧动画把 `offset/current` 写回旧终点。
- `ACTION_DOWN` 只“冻结”在视觉位置（`gestureBase = offset`），不修改 `current`；松手时按 `anchorPage ± 1` 或“最近一页”吸附，
  并在 `onAnimationEnd` 里用 `current != target` 判断是否回调 `onPageSettled`（快速往返不重复触发）。
- `setCurrent(index, animate)` 先取消动画再赋 `current`，程序切页用 `notify=false`，由调用方负责 `onPageShown`。

三大页面放在 `SwipePager`（`ui/widget/SwipePager.java`）里横向并排：

- 左右拖动跟手，松手按距离/速度吸附；与底栏共享选中框联动（停稳后 `navBar.select(index, true)`）。
- `Prefs.pageMotion`：0 滑动（pager 动画）；1 淡入、2 缩放（pager 立即就位，只对目标页做透明度/缩放）。
- 纵向滚动仍由各页 ScrollView 负责，pager 只在横向优先且超过 slop 时拦截。
- 非当前页设置 `IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS`，避免读屏读到屏幕外内容。
### 9.3.1 底栏“扩散”切页（0.10.4）

- `Prefs.pageMotion` 新增 3=扩散，老安装一次性迁移为 3（可在外观改回）。
- `MainActivity.revealSwitch(index)`：把目标页 `draw()` 成 Bitmap，覆盖在 scene 上，从最近触摸点做 `CircularReveal`（320ms），结束后再 `pager.setCurrent(index,false)` 并回收 Bitmap。
- 扩散目标点在 `dispatchTouchEvent` 记录的 DOWN 坐标；来自返回键时退回页面中心。
- **扩散被打断必须定格**：`cancelReveal()` 会检查未完成的 `revealTarget` 并 `setCurrent(target,false)`，否则下一次切页的背景会露出旧设置页。

- 底栏选中框跟随 `SwipePager.Listener#onPageScrolled(position)`：拖动/吸附过程中调 `NavBar.showFraction`，松手后 `updateSelection` 只换颜色；不要再在松手时才 `select(..., true)`。
- 首页“常玩”是 `HeroCarousel`（HorizontalScrollView + 圆点），`SwipePager.setTouchExclusion(heroView())` 让从头版开始的横滑只翻卡，不切主页面。
- 头版卡片宽度 = 视口 - 30dp（露出下一张），间距 10dp；snap 用“拖动 >14% 或速度 >480”判定，`fling()` 置空避免与吸附打架；拖动手势的起点在 `onInterceptTouchEvent` 的 DOWN 里记录（DOWN 被子卡片消费）。
- 外观“常玩头版”开关存 `Prefs.heroEnabled()`，`Host.setHeroEnabled` 即时生效；关闭后 `LibraryPage` 直接以“全部游戏”开头。
- **不要**再用 `bringChildToFront`/`GONE` 做切页，会打乱 pager 的子 View 顺序。

### 9.3.2 同色主题切换（0.11.4）

- `Theme.sameScheme(other)` 逐项比较全部色 token + 明暗。
- `MainActivity.onThemeChangedAt`：先 `Theme.invalidate()` 取新主题，若与旧主题 `sameScheme` 则**不重建场景、不播放 CircularReveal**，
  只把 `theme` 指向新对象并 `settingsPage.refreshState()`（让主题分段滑块滑到新选项）。
- 典型场景：系统在深色时“跟随系统 ↔ 深色”、系统在浅色时“跟随系统 ↔ 浅色”——以前会整屏揭示一次相同内容，看起来像闪一下。

### 9.4 主题揭示起点

- `MainActivity.dispatchTouchEvent` 记录 ACTION_DOWN 的窗口坐标，1500ms 内的主题切换用该点作为 `CircularReveal` 中心；没有触摸时退回页面中心。
- 配色色块与主题模式分段都必须走这条路径，不要再从控件中心或页面中心取点。

### 9.4 主题切换水波纹

- 0.8.x 曾用 `RevealMaskView`/截图遮罩，用户体验问题多，已删除。
- 0.9.2 曾叠加三层环，用户确认“不是这个波纹”，已回退。
- 当前只有系统 CircularReveal，没有额外交互环。
- **整屏“浪花”效果无法确认是设计还是 0.9.0 场景横移的渲染副作用**，用户已接受撤回；不要自行复刻成另一种效果。

## 10. 功能清单

- 游戏库：自动识别、图标、渠道徽标、搜索、排序、收藏/置顶/可更新/标签筛选、长按操作。
- 详情：启动、总时长、启动次数、7 日曲线、最近游玩、编辑、忽略商店版本/取消忽略。
- 统计：周/月/半年/年；总时长、启动、活跃日均、最常玩；洞察（连续活跃、最长单次、游玩次数、24 小时分布、单次时长分布、上期对比）。
- 标签：标签筛选 Sheet、批量加标签。
- 批量：收藏、加标签、移出库。
- 更新：应用版本变化通知、应用宝/Google Play 页面检查、忽略版本、更新历史。
- 数据：JSON 备份/恢复、CSV、数据体检、异常清理、识别诊断、已隐藏游戏。
- 入口：动态快捷方式、Widget、QS Tile。
- 外观：浅/深/跟随系统、Monet、8 色、桌面图标、页面动效。

## 11. 当前设备/测试数据

- 当前 App 数据：6 款游戏。
- 统计（最近一次观察）：总游玩约 40 分钟、53 次启动、55 段游玩。
- 无测试标签/收藏/置顶。
- 当前设置（按最后一次操作）：
  - 主题模式：跟随系统（2026-11-30 19:0x 观察）
  - 配色：莫奈取色（dynamicColor=true）
  - 页面切换：缩放
- 需要时读 Prefs 或打开设置确认，不要假设。

## 12. 已修问题 / 不要再踩的坑

1. **底栏 unselected 图标消失**：选中 pill alpha 0 不能影响 icon；未选中背景透明、icon 保留。
2. **空态按钮底部裁切**：`topMargin` 不能放在固定高度按钮上；放 row。
3. **主题切换闪屏**：
   - 不要 `Activity.recreate`；
   - 不要截图 overlay + clipPath；
   - 不要先显示 page 0 再切 Tab；
   - 不要提前换窗口/根背景。
4. **左侧白线**：
   - 新场景横向位移会露底；场景必须全宽静止。
5. **遮罩圆形孔被忽略**：
   - 硬件加速不支持非凸 clipPath；0.9.0 后改用真实场景 + 系统 CircularReveal。
6. **分段选中框错位/裁切**：
   - indicator 不能重复加父 padding（`x = selected*segment`，`topMargin=0`）。
   - indicator 宽度为 0 时要等布局。
7. **统计暗色遮罩**：
   - 不要设置 `content.setAlpha(0.4)`；已移除，只保留总时长数字递增。
8. **图标 alias 崩溃**：
   - ComponentName 必须完整包名，不能用 `.ui.LauncherX`。
9. **底栏胶囊左上偏移/顶部裁切（0.9.7 已修）**：
   - `setX/setY` 是父容器坐标，不能再减一次 `getPaddingLeft/Top`；
   - 多减会让胶囊左上移动 8dp，并被 `clipToPadding` 切掉顶部 8dp。
10. **图标切换收掉当前 task**：
   - 不要在前台切换当前 alias；延迟到 `onStop`。
11. **标签滑动回弹过猛**：
    - 已改 `14dp / 180ms / Motion.STANDARD`。
12. **整屏浪花**：
    - 不再尝试；不要引入新遮罩/环。
13. **快速滑回上一页闪屏（0.11.3 已修）**：
    - `ValueAnimator.cancel()` 会触发 `onAnimationEnd`，旧代码会把 `offset` 拉回旧动画终点并改写 `current`；
    - DOWN 只冻结视觉位置、动画加代次、`setCurrent` 先取消后赋值，三步缺一都会复现闪帧/底栏与页面对不上。
14. **自动备份静默失败（0.11.3 已修）**：
    - `AutoBackup.runNow` 失败会写 `Prefs.backupError()`，设置页“上次备份”显示红色原因；成功后清空；
    - `BootReceiver` 会补排一次备份任务，`setPersisted(true)` 之外多一层兜底。

## 12.1 无障碍（0.18.0）的关键决策

- **不用 AndroidX**：`A11y.VirtualNodes` 自己实现 `AccessibilityNodeProvider`（`obtain(host, id)` +
  `setSource(host, id)`，这两个 API 在 API 23 的 stub 里就是公开的，minSdk 26 可直接用）。
- **宿主节点 + 虚拟子节点**：宿主用 `contentDescription` 给汇总（“合计 …，最多的是 …”），子节点给单项，
  读屏先听汇总再逐项 —— 不要只在宿主上写一句概括。
- **事件必须判开关**：无障碍关闭时 `ViewGroup.requestSendAccessibilityEvent` 在 Android 15+ 直接抛
  `IllegalStateException("Accessibility off…")`，普通用户（从没开过读屏）点柱子就会闪退；
  所有 `TYPE_VIEW_*` 事件与 `announceForAccessibility` 都先过 `A11y.enabled()`。
- **装饰别进树**：`SegmentedControl`/`NavBar` 的指示条、头版底色这类纯装饰用 `A11y.decorative()`，
  否则读屏会多出无名空节点。
- **选中态用 `setSelected`**：`View.onInitializeAccessibilityNodeInfo` 会把 `isSelected()` 映射成
  `info.setSelected`，分段按钮与底栏 Tab 只差这一句就能念“已选择”。
- **验证方法**（设备无障碍关闭时也能跑）：在宿主里遍历视图树，对 `getAccessibilityNodeProvider()!=null`
  的视图调用 `provider.createAccessibilityNodeInfo(i)` 与 `performAction(i, ACTION_CLICK/ACTION_SCROLL_FORWARD)`，
  打印文字/类名/选中态；临时探针打完要删掉再出包。

## 12.2 详情页转场与卡片样式（0.19.0）

- **详情页必须是半透明窗口**（`Theme.GameDock.Detail`）：窗口不透明时，代码动画把整页 alpha 淡出后，
  露出的是窗口底色（一块空白），`finish()` 后才硬切回游戏库 —— 肉眼就是“缩一下 → 空白停顿 → 列表突然出现”。
  半透明窗口（`windowIsTranslucent` + `windowBackground=@android:color/transparent`）让淡出过程直接看见下层游戏库；
  验证方法：`dumpsys window windows | grep -A4 ui.DetailActivity` 应为 `fmt=TRANSPARENT`。
- 动画仍是代码动画（alpha + scale 0.94，`Motion.duration`），不要改成 XML `overridePendingTransition`（会绕过“动画速率”）。
- **卡片基础信息**（0.19.1）：`GameCard.updateInfo()` 显示 `v版本 · 累计 时长`；
  累计时长在 `MainActivity.reloadLibrary()` 的后台线程用 `repo().playTotals()` 取（一次 `GROUP BY`），
  再 `libraryPage.setPlayTotals(map)` —— 不要在 UI 线程查库。
- **样式入口不要用图标**（0.19.1）：四角括号图标在小尺寸下像被裁切，改为文字胶囊显示当前样式名。
- **卡片样式**：`Prefs.card_style`（0 标准 / 1 大图标 / 2 紧凑列表）。`GameCard` 一套 `bind()`、三种 `buildXxx()` 布局，
  列数是 `LibraryPage.columns()`；切样式要 `cards.clear()` + `grid.setColumnCount()` + 重排（布局不同不能复用视图）。
  非 final 字段（iconView/titleView/chip/metaView…）是因为它们由 `buildXxx()` 分支配对创建，final 字段无法在构造器外赋值。

## 12.3 图文安全区（0.19.2）

- **小尺寸不用空心图标**：`grid_view` 空心版在 18–20dp 只剩四个角，肉眼像“被裁切”；改用 `ic_card_style.xml`
  （Material grid_view **实心版**）。样式入口的按钮尺寸保持 40×32，不靠缩小图标解决。
- **固定高度文字要按字体缩放算**：`Ui.textHeight(context, sp)` = sp×scaledDensity×1.32；底部导航标签用它兜底，
  `rowHeightDp` 同步加高，系统字体放大到 1.3× 也不会上下裁字。
- **自检工具**：`ui/LayoutAudit.check(view)` 只报两类可信问题——固定尺寸文本框的文字排版高/宽溢出、
  子视图超出开启裁剪的父容器；排除滚动容器内容、负 margin 装饰外溢、wrap_content 文本，避免误报。
  入口在 数据体检，属于“新增图文后必须跑一遍”的动作。
- **判据**：文本能省略就 `singleLine + ellipsize`；图标 24dp 网格四边留 ≥1.5dp；自绘内容不越 `[0,w]×[0,h]`。

## 13. 已知限制/风险

- 没有单元测试/Instrumentation；主要手工验收。
- 应用宝/Google Play 页面结构变化会使版本检查失效。
- Android 不允许批量静默安装商店更新；只能聚合+单款打开。
- 桌面图标 alias 切换依赖启动器刷新；更新时机是返回桌面。
- 主题切换时新旧场景会短暂同时存在（600ms）；旧场景在揭示结束后移除。
- `QUERY_ALL_PACKAGES`、`PACKAGE_USAGE_STATS`、通知/前台服务权限需要用户授权。
- 自绘控件已补无障碍语义（0.18.0，见 §14 第 16/17 条）：图表拆虚拟节点、滑杆报数值、分段/底栏报选中；
  仍没有完整覆盖——例如图表虚拟节点不支持 ACTION_SCROLL 之类的连续导航，只支持逐节点聚焦与点按。
- **通知只在游玩时显示**（0.17.0）：空闲 `stopForeground(REMOVE)` 把服务降级为普通后台服务，
  系统长期空闲可能回收；靠 `START_STICKY`、打开 App、开机自启重新拉起，检测到游戏再挂通知。
  后台重新提升前台在 Android 12+ 可能被拒（已 try/catch，失败等下次轮询）。
- 详情页转场是代码动画（不是 XML），改"动画速率"才会影响跳转速度。
- 历史数据里仍有 <30 秒的旧记录（记录规则只拦截新会话），详情与统计仍可见。

## 14. 测试基线

1. `bash build.sh` 成功，APK hash 更新。
2. `/app/install` 后 `dumpsys package` 版本正确。
3. 冷启动无 crash；游戏库、统计、设置可切换。
4. 设置 → 外观：浅/深/跟随系统、8 色、Monet；滚动位置保留。
5. 主题切换无白线、无主页面闪帧；圆形揭示从色块中心。
6. 统计范围切换内容不变暗；总时长数字递增。
7. 分段控件选中框对齐、无裁切、弹性滑动。
8. 底栏选中胶囊与图标对齐，切页弹性滑动。
9. 标签筛选、批量、忽略版本、备份/CSV、详情页正常。
10. 桌面图标在返回桌面后只保留一个 alias。
11. 底栏「上侧高度」只改内部上间距（内容随之缩放），「下侧高度」只改底栏到屏幕底部的距离。
12. 空闲时通知栏没有 GameDock 通知（`dumpsys notification` 计数 0），服务仍在跑；开始游戏后通知出现。
13. 全部游戏排序 7 种都能重排且置顶游戏始终在前。
14. 统计页右上角「记录」→ 设置→记录，返回键回统计页。
15. 详情页「储存容量」与 `du` 实测量级一致（应用本体+数据+缓存）。
16. 无障碍语义（无障碍关闭时也可用代码直接取节点校验，见 §12.1）：
    - `BarChart` 宿主 1 个节点（“时长分布，共 7 项，合计 …，最多的是 …”）+ 每根柱子 1 个
      `android.widget.Button` 节点（“周六，21 分钟”），`ACTION_CLICK` 可用并回报选中；
    - `HourBars` 24 个只读节点（“13 时，42 秒 / 无记录”），宿主汇总“合计 …，最集中在 N 时”；
    - `ProgressLine` 描述“占比 N%”，类名 `android.widget.ProgressBar`；
    - `ValueBar` 描述“标题，当前值”，类名 `android.widget.SeekBar`，`ACTION_SCROLL_FORWARD` 后值 +1 步并即时生效；
    - `SegmentedControl`/`NavBar` 当前项 `isSelected()==true`，指示条 `IMPORTANT_FOR_ACCESSIBILITY_NO`。
17. 详情页返回：退出时直接淡回游戏库，中途不出现空白底色；`dumpsys window` 里 DetailActivity 窗口为 `fmt=TRANSPARENT`。
18. 卡片三种样式都显示 `v版本 · 累计 时长`（未游玩只显示版本，无版本则整行隐藏）；样式胶囊显示当前样式名。
19. 数据体检 →「检查图文裁切」在当前页返回“没有发现”（或只列真实问题）；样式图标为实心方块、40×32 尺寸不变。
20. 卡片样式三种切换即时生效、重启后保持；大图标样式名称/渠道/状态居中、紧凑列表一列一行；数量显示为「全部游戏 N 款」。
21. 无障碍**关闭**时点图表柱子不崩（`requestSendAccessibilityEvent` 在关闭状态会抛 `IllegalStateException`，
    统一由 `A11y.enabled()` 拦截），`logcat -b crash` 为空。

## 15. 给新会话的开场提示

```text
项目根：/sdcard/Download/DSH/gamedock
先读 docs/开始这里.md，再按需读 docs/CONTEXT.md、docs/对接文档.md、docs/MAINTENANCE.md、docs/DEVELOPMENT.md。
当前版本 0.19.2 (61)，APK dist/GameDock.apk，SHA-256 92ccab38…798f。
硬性规则：无 Gradle/AndroidX；动画时长只用 Motion.duration；组件优先复用；
不要 Activity.recreate 做主题切换（sceneHost + 新场景 + CircularReveal）；
不要写死动画时长、不要跳过版本号、不要给 SwipePager 子页 bringChildToFront。
先复现/验证，再改；完成后 build、install、虚拟屏验证、更新 Changelog/README/CONTEXT/对接文档 + APK 副本。
```

## 16. 版本与文档维护

- 版本号唯一来源：`build.sh` 的 `VERSION_CODE/VERSION_NAME`。
- 设置页版本文字由 PackageManager 动态读取。
- 发版时：
  1. `build.sh` 版本 +1；
  2. `core/Changelog.java` 追加 Entry；
  3. `docs/DEVELOPMENT.md` 版本、hash；
  4. `docs/CONTEXT.md` 同步当前状态；
  5. 构建、安装、验证。
- 本文件是交接文档，不应作为 APK 功能版本记录。

