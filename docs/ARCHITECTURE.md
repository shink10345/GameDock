# 架构说明

本文描述 GameDock 手机板块的运行时结构、数据不变量与扩展点。
目标是：识别、计时、统计、界面四层可以分别修改，不互相牵连。

---

## 1. 分层

| 层 | 目录 | 职责 | 允许依赖 |
| --- | --- | --- | --- |
| 领域 | `core/` | 游戏、游玩记录、统计窗口、格式化、`ErrorLog`、`SessionIndex`、日记模型 | 仅 `java.*`/`java.time` |
| 数据 | `data/` | SQLite、`DiaryDao`（日记/提醒存储）、仓库、偏好 | `core/`、Android SDK |
| 识别 | `scan/` | 安装应用扫描、游戏判定、渠道映射 | `core/`、PackageManager |
| 计时 | `track/` | 使用事件解析、前台服务、历史回填 | `core/`、`data/`、UsageStats |
| 界面 | `ui/` | Material 3 页面与组件（含 `DiaryActivity` 时间线） | 全部 |

`core` 不引用 Android，便于将来把 PC / 主机板块的统计窗口直接复用。

---

## 2. 启动流程

```text
Application.onCreate
 ├─ Prefs.init
 ├─ Db.init（SQLiteOpenHelper，首次建表）
 └─ 创建通知渠道 game_tracking

MainActivity.onCreate
 ├─ Theme.get（动态取色/种子色）
 ├─ 构建三页 + 底部导航 + 边缘到边
 ├─ installBackHandler（API 33+ 预测性返回）
 └─ bootstrap()
      ├─ 读缓存游戏列表
      ├─ 若无数据 / 超过 12 小时 → GameScanner.scan()
      ├─ LibraryRepository.applyScan（合并、标记已卸载）
      └─ 首次授权 → HistorySyncer.sync(30 天)

MainActivity.onStart / onResume
 ├─ 已授权且开启后台记录 → GameWatchService.start()
 ├─ 刷新“正在游玩”状态
 └─ 首次未导入 → HistorySyncer.sync
```

`GameWatchService` 是独立前台服务，不依赖 Activity：

```text
onCreate
 ├─ startForeground(specialUse)
 ├─ 注册 SCREEN_ON/OFF、USER_PRESENT
 ├─ TrackingEngine(games, Recorder)
 └─ 每 2 秒（熄屏 15 秒）轮询 UsageEvents

poll
 ├─ queryEvents(lastPoll - 1.5s, now)
 ├─ engine.feed(events)
 ├─ engine.sync(now)          // 处理 Activity 切换的待关闭
 ├─ recorder.heartbeat(now)   // 每 10 秒一次
 └─ 更新通知
```

---

## 3. 计时状态机

`TrackingEngine` 保存这些状态：

| 状态 | 含义 |
| --- | --- |
| `foreground` | 最近一个 RESUMED 的包名（可能是非游戏） |
| `active` / `activeStart` | 当前正在计时的游戏与开始时间 |
| `pendingPauseAt` | 游戏 PAUSED 的时间，等待同包 RESUME 取消 |
| `screenOn` / `locked` | 屏幕与锁屏状态 |
| `lastEndedPkg` / `lastEndedAt` | 用于 5 秒内合并与启动去重 |

事件处理：

| UsageEvents 类型 | 行为 |
| --- | --- |
| `ACTIVITY_RESUMED` | 切换到新包；关闭旧段；若是游戏且屏幕/锁屏条件满足则开始新段，并按“来自其他包”决定是否 +1 启动 |
| `ACTIVITY_PAUSED` / `ACTIVITY_STOPPED` | 记录 `pendingPauseAt`，等待同包 RESUME；否则收尾 |
| `SCREEN_INTERACTIVE` | `screenOn=true`；游戏仍在前台则重开一段（不增加启动） |
| `SCREEN_NON_INTERACTIVE` | `screenOn=false`；立即收尾 |
| `KEYGUARD_SHOWN` | `locked=true`；立即收尾 |
| `KEYGUARD_HIDDEN` | `locked=false`；游戏仍在前台则重开（不增加启动） |
| `DEVICE_SHUTDOWN` | 收尾 |

收尾时若本段 `< MIN_SESSION(2000ms，可注入用于测试)`，调用 `onSessionDiscard` 删除刚插入的行。
记录服务的轮询是自适应的：游玩中 1 秒、亮屏空闲 3 秒、熄屏 15 秒；事件带原始时间戳，计时精度不受影响。

`Recorder` 的实现：

- 开始：`db.openSession(pkg, start, now)` 写入 `end_ms=0`，同时更新 `games.last_played`。
- 结束：`db.closeSession` 写入 `end_ms`。
- 心跳：每 10 秒更新 `heartbeat_ms`。
- 启动：`db.insertLaunch`，8 秒内已有记录则跳过。

---

## 4. 数据库与不变量

```sql
games(pkg PK, title, version_name, channel_id, channel_name, channel_source,
      evidence, confidence, source, hidden, launchable, installed,
      system_app, added_at, last_played, size_bytes, install_time)

sessions(pkg, start_ms, end_ms, heartbeat_ms, source, PRIMARY KEY(pkg,start_ms))
launches(pkg, ts, source, PRIMARY KEY(pkg,ts))
updates(id pk, pkg, old_version, new_version, old_code, new_code, ts, seen)
news(id PK, pkg, game, source, title, url, published_at, fetched_at, read, image_url)
diary_entries(pkg, session_start_ms, body, created_at, updated_at, PRIMARY KEY(pkg,session_start_ms))
diary_reminders(pkg, session_start_ms, session_end_ms, due_at, day_key, state, created_at, updated_at)
kv(k PK, v)
```

不变量：

1. 同一 `(pkg, start_ms)` 只会有一段游玩记录；实时记录与历史回填共用主键。
2. `end_ms=0` 只允许出现在“服务仍认为正在游玩”的行；统计时用
   `min(heartbeat_ms, now)` 作为临时结束时间。
3. 历史回填只在不与现有区间重叠时插入；实时记录优先级更高。
4. 已卸载游戏的 `installed=0`，但历史游玩记录不删除，统计仍可显示其名称。
5. 隐藏游戏 `hidden=1`，不参与列表与统计。

---

## 3.2 图标配色（0.8.0）

- 9 个 launcher `activity-alias`（8 个内置色 + Monet）共用 MainActivity；MainActivity 不再声明
  LAUNCHER intent-filter，只保留应用内入口。
- `ui/AppIcons` 按 Prefs（dynamicColor/colorSeed）启用一个 alias 并禁用其余；组件切换使用
  `DONT_KILL_APP`，避免杀掉当前任务。
- 内置色图标是 `mipmap-anydpi-v26/ic_launcher_<color>`；Monet 使用
  `@android:color/system_accent1_500` 背景，并在 v33 提供 monochrome 层。

## 3.1 统计洞察（0.6.0）

- `LibraryRepository.stats()` 额外计算：`sessions`、`longestSessionMs`、24h `hourBuckets`、
  单次游玩时长 `lengthBuckets`、上一周期 `previousTotalMs`、当前连续活跃 `currentStreak`；
- 当前连续活跃遍历最近 366 天可见游戏的活跃日；`StatsPage` 用 `HourBars` 展示 24 小时柱。
- 更新中心可清除 `ignored_version`，在详情页「取消忽略商店版本」。

## 4.0.0 更新历史（0.5.0）

- `core/Changelog.java` 保存版本、日期与变更条目；`ChangelogSheet` 从包管理器读取当前
  versionName 并标记「当前」；设置 → 关于入口为 `Host.openChangelog()`。
- 发版时先追加 Changelog 条目，再更新 build.sh 的 versionName/versionCode。

## 4.0.1 标签、批量与更新忽略（0.4.1）

- `games.tags` 作为轻量合集；`TagFilterSheet` 汇总所有标签，`LibraryPage.tagFilter` 过滤。
- `BatchSheet` 选择多款游戏，调用 `Db.setFavoriteBatch/addTagsBatch/hideBatch` 批量写入。
- `games.ignored_version` 记录被忽略的商店版本；`Game.hasStoreUpdate()` 在版本相等时返回 false，
  商店出现新版本后自动重新提示。
- 备份 schema 5。

## 4.1 管理器元数据与备份

- `favorite/pinned/tags/note` 为用户元数据，扫描更新时不会被覆盖。
- `title_override/channel_override` 为 1 时，`upsertAutoGame` 保留用户标题/渠道；
  详情页“恢复自动标题/渠道”会清标记并重新扫描。
- `not_game=1` 时扫描直接跳过；隐藏列表恢复会清除该标记。
- 备份 JSON（schema 4）由 `Db.exportJson()` 生成，包含 games/sessions/launches/updates；
  `Db.importJson()` 在事务中覆盖写入。CSV 由 sessions 左连接 games 导出，带 BOM。
- 数据体检只删除 `end_ms<=start_ms`、超过 6 小时、或超过 10 分钟未收尾的 sessions。

## 5. 更新检测

Android 没有公开 API 查询“其他应用在商店是否有新版本”，因此本项目采用本地可验证的更新链路：

```text
系统 PACKAGE_REPLACED 广播 ──> UpdateReceiver ──> UpdateCenter.onPackageChanged
前台服务每 10 分钟 / 应用回到前台 ──> UpdateCenter.checkInstalled
        └─ 比对 games.version_code 与 PackageInfo.versionCode
             └─ 变化：games.update_seen=0 + updates 记录 + 通知
```

- `games` 保存当前 `version_code`、`previous_version`、`updated_at`、`update_seen`。
- `updates` 保存历史事件；`seen` 控制未读徽标与横幅。
- 打开详情会标记该游戏已读；更新记录面板支持全部已读。
- 联网检查：应用宝公开页 `版本号` → Google Play `[[["x.y.z"]]` 兜底；结果写入
  `available_version/available_source/available_checked_at`，15 分钟节流，打开应用自动检查。
- 详情页“在商店检查更新”通过 `market://details?id=` 打开默认商店，找不到市场时回退
  Google Play 网页；应用申请 INTERNET 仅用于商店版本检查，不携带账号/设备数据。
- 更新通知渠道 `game_updates`，可在设置中关闭。
- 迁移：数据库版本 1 → 2 通过 `ALTER TABLE` 增加更新字段，不删除历史。

## 6. 统计查询

`LibraryRepository.stats(StatRange)`：

1. `db.closeStale(now, 2min)`：修复进程被杀留下的进行中记录。
2. `StatRange.frame(now)`：计算窗口与分桶边界。
3. `db.sessionsBetween(start, now)`：取出与窗口相交的游玩记录（含进行中）。
4. 对每段裁剪到 `[frame.start, frame.end]`，累加到：
   - 每个游戏的总时长与最近游玩时间；
   - 全局分桶数组；
   - 活跃日期集合（用于“活跃日均”）。
5. `db.launchCounts(start, now)` 合并启动次数。
6. 过滤隐藏/未知包，按总时长降序排序。

详情页额外读取：全量总时长、启动次数、游玩次数、最近 8 段、最近 7 天分桶。

所有时间窗口使用 `java.time` 与系统时区，跨月/跨年/夏令时不会错位。

---

## 7. 识别流程

```text
queryIntentActivities(MAIN/LAUNCHER)  → 可启动应用集合
getInstalledApplications(GET_META_DATA) → 全部应用
for 每个第三方应用（预装游戏分类为 GAME 也保留）:
   ├─ 非游戏词/已知非游戏包 → 直接排除
   ├─ category == GAME → +70
   ├─ 清单元数据 Unity → +35
   ├─ nativeLibraryDir 中的引擎库 → +35
   ├─ 启动 Activity 引擎特征 → +30
   ├─ 发行商包名前缀 → +50
   ├─ 名称游戏词 → +25
   ├─ 游戏分发安装来源 → +5
   └─ 总分 >= 60 → 游戏
```

渠道在最后单独解析，顺序：已知清单元数据 → 包名后缀 → 安装来源 → 发行商。
未知的渠道码（例如构建号 C000）不会直接展示，会继续回退。
本次扫描未命中的自动游戏会置为 hidden，保留历史，可在设置中恢复。

---

## 8. 线程模型

| 位置 | 线程 |
| --- | --- |
| UI 构建/动画 | 主线程 |
| 扫描、历史回填、统计查询 | `MainActivity` 单线程 `ExecutorService` |
| 使用事件轮询 | `HandlerThread("gamedock-watch")` |
| SQLite | 各调用线程；`SQLiteOpenHelper` 线程安全，写操作 `synchronized`（日记事务在 `DiaryDao`） |
| 异常留痕 | `ErrorLog` 环形缓冲（最近 50 条，重复合并计数，线程安全） |
| 日记提醒 | `DiaryReminder`（Recorder 钩子触发；待发状态落库，JobScheduler 兜底恢复） |

UI 只通过 `Host` 接口触发数据操作，不直接访问 `Db`，方便替换为其它存储。

---

## 10. 自动化测试

- `tests/java/com/dsh/gamedock/TestMain.java`：桌面 JVM 可跑的纯逻辑测试（TrackingEngine 事件序列、
  SessionIndex 与全量扫描的等价性、ErrorLog 等），5017 项检查；`tests/stubs/` 提供最小的 Android 桩；
- `tools/test.sh` 编译并运行；`tools/check.sh --strict` 第 8 节自动调用（没有 JDK 的环境跳过）。

## 9. 扩展到 PC / 主机板块

手机板块之外，建议保持以下边界：

1. 新增 `platform/` 适配器接口，例如：

   ```java
   public interface PlatformAdapter {
       String id();                       // "android" / "steam" / "psn"
       List<Game> discover();             // 发现游戏
       Intent launch(Game game);          // 启动作业由平台实现
       List<SessionRow> importHistory(long from, long to);
   }
   ```

2. `Game` 增加 `platform` 字段（数据库迁移到 v2），手机板块默认 `android`。
3. `StatRange`、`Stats`、`GameStat`、`TimeText` 无需修改，直接复用。
4. 界面层新增 PC/主机页面，底部导航增加平台入口；“游戏坞”首页保留跨平台汇总。
5. 手机板块的 `LibraryRepository` 改名为 `AndroidLibraryRepository`，与
   `SteamLibraryRepository` 等并列。

当前版本没有为了“全平台”而提前抽象多余接口，但领域层已经做到不依赖 Android，
这是后续扩展的最低成本路径。

---

## 10. 失败与恢复

| 场景 | 行为 |
| --- | --- |
| 未授权使用情况访问 | 识别/启动正常；统计为空并提示授权 |
| 权限被撤销 | 服务下一次轮询检测到后自行停止 |
| 进程被杀 | 进行中游玩保留心跳；超过 2 分钟按最后心跳收尾 |
| 服务重启 | `START_STICKY`；启动时关闭过期进行中记录 |
| 设备重启 | `BOOT_COMPLETED` 后按用户设置恢复服务（需已授权） |
| 游戏卸载 | 标记 `installed=0`，保留历史统计 |
| 扫描异常 | `ScanReport.error` 记录，UI 提示，不阻塞已有数据 |
| 动态取色不可用 | 回退到种子色 `#5B5BD6` |

---

## 11. 可测试点

- 识别：安装/卸载游戏后重新扫描，对比「识别诊断」的证据与渠道。
- 计时：启动游戏 30 秒 → 回桌面 10 秒 → 熄屏 1 分钟 → 再进入游戏。
  统计应只包含两次前台且点亮屏幕的区间，启动次数为 2。
- 时间跨度：改系统日期/时区后查看一周/一月窗口是否正确滚动。
- 进程恢复：`adb shell am force-stop` 后重新打开，进行中游玩应被合理收尾。
- 主题：切换深色/浅色/壁纸取色，状态栏图标与所有容器色应同步变化。
