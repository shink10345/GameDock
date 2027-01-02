package com.dsh.gamedock.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.core.Changelog
import com.dsh.gamedock.core.ErrorLog
import com.dsh.gamedock.core.RootBridge
import com.dsh.gamedock.core.TimeText
import com.dsh.gamedock.data.LibraryRepository
import com.dsh.gamedock.data.Prefs
import com.dsh.gamedock.track.DiaryReminder
import com.dsh.gamedock.track.GameWatchService
import com.dsh.gamedock.track.HistorySyncer
import com.dsh.gamedock.track.UsageAccess
import com.dsh.gamedock.ui.BiliLoginActivity
import com.dsh.gamedock.ui.NewsSettingsActivity
import com.dsh.gamedock.ui.SysProcActivity
import com.dsh.gamedock.ui.theme.MiuixSeedColors
import com.dsh.gamedock.ui.theme.MiuixThemeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.math.roundToInt

private val THEME_MODES = listOf("跟随系统", "浅色模式", "深色模式")
private val IGNORE_OPTIONS = listOf("10 秒", "20 秒", "30 秒", "自定义")

@Composable
fun SettingsScreen(
    hostBackdrop: Backdrop,
    bottomBarClearance: PaddingValues,
    refreshToken: Int,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val prefs = remember { Prefs.get() }

    // 外观状态
    var themeMode by remember { mutableIntStateOf(prefs.themeMode().coerceIn(0, 2)) }
    var dynamicColor by remember { mutableStateOf(prefs.dynamicColor()) }
    var colorSeed by remember { mutableIntStateOf(prefs.colorSeed().coerceIn(0, MiuixSeedColors.lastIndex)) }
    var heroEnabled by remember { mutableStateOf(prefs.heroEnabled()) }

    // 记录与权限状态
    var hasUsage by remember { mutableStateOf(UsageAccess.has(context)) }
    var batteryOk by remember { mutableStateOf(UsageAccess.ignoringBatteryOptimization(context)) }
    var notifOk by remember { mutableStateOf(UsageAccess.notificationsEnabled(context)) }
    var autoTrack by remember { mutableStateOf(prefs.autoTrack()) }
    var liveNotif by remember { mutableStateOf(prefs.liveNotification()) }
    var diaryReminder by remember { mutableStateOf(prefs.diaryReminder()) }
    var ignorePreset by remember { mutableIntStateOf(prefs.ignorePreset().coerceIn(0, 3)) }
    var ignoreCustom by remember { mutableFloatStateOf(prefs.ignoreCustomSeconds().toFloat().coerceIn(1f, 120f)) }

    // Root 与增强
    var rootEnhance by remember { mutableStateOf(prefs.rootEnhance()) }
    var realUsage by remember { mutableStateOf(prefs.realUsage()) }
    var rootStatus by remember { mutableStateOf("未检测") }

    // 数据与诊断
    var gameCount by remember { mutableIntStateOf(0) }
    var sessionCount by remember { mutableIntStateOf(0) }
    var anomalyCount by remember { mutableIntStateOf(0) }
    var errorCount by remember { mutableIntStateOf(0) }
    var biliLoggedIn by remember { mutableStateOf(prefs.biliCookie().isNotEmpty()) }

    var showClearDialog by remember { mutableStateOf(false) }
    var showChangelogSheet by remember { mutableStateOf(false) }
    var showErrorSheet by remember { mutableStateOf(false) }

    LaunchedEffect(refreshToken) {
        hasUsage = UsageAccess.has(context)
        batteryOk = UsageAccess.ignoringBatteryOptimization(context)
        notifOk = UsageAccess.notificationsEnabled(context)
        biliLoggedIn = prefs.biliCookie().isNotEmpty()
        withContext(Dispatchers.IO) {
            val repo = LibraryRepository.get(context)
            gameCount = repo.gameCount()
            sessionCount = repo.totalSessionCount()
            anomalyCount = repo.anomalyCount()
            errorCount = ErrorLog.size()
            if (prefs.rootEnhance()) {
                rootStatus = RootBridge.describe()
            }
        }
    }

    // SAF 导出 JSON
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = LibraryRepository.get(context).exportJson()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                    true
                }.getOrDefault(false)
            }
            Toast.makeText(context, if (ok) "已导出 JSON 备份" else "导出失败", Toast.LENGTH_SHORT).show()
        }
    }

    // SAF 导入 JSON
    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: return@runCatching "读取文件失败"
                    val n = LibraryRepository.get(context).importJson(json)
                    "已导入 $n 条游戏记录"
                }.getOrElse { "导入失败：${it.message}" }
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            onDataChanged()
        }
    }

    // SAF 导出 CSV
    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val csv = LibraryRepository.get(context).exportCsv()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray()) }
                    true
                }.getOrDefault(false)
            }
            Toast.makeText(context, if (ok) "已导出 CSV 表格" else "导出失败", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "设置",
                largeTitle = "设置",
                subtitle = "Miuix 澎湃玻璃版",
                backdrop = pageBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = bottomBarClearance.calculateBottomPadding() + 24.dp,
                start = 12.dp,
                end = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1. 外观与主题（纯官方 Miuix，无 Material 3 切换）
            item(key = "sec_appearance") {
                SmallTitle(text = "外观与 Miuix 主题")
                Card(modifier = Modifier.fillMaxWidth()) {
                    OverlayDropdownPreference(
                        title = "深浅模式",
                        items = THEME_MODES,
                        selectedIndex = themeMode,
                        onSelectedIndexChange = { idx ->
                            themeMode = idx
                            prefs.setThemeMode(idx)
                            MiuixThemeState.notifyChanged()
                        },
                    )
                    SwitchPreference(
                        title = "跟随系统莫奈取色",
                        summary = "启用后自动读取壁纸主题色，关闭则使用下方 Miuix 强调色",
                        checked = dynamicColor,
                        onCheckedChange = { on ->
                            dynamicColor = on
                            prefs.setDynamicColor(on)
                            MiuixThemeState.notifyChanged()
                        },
                    )
                    if (!dynamicColor) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = "Miuix 主题色 · ${MiuixSeedColors.getOrNull(colorSeed)?.first ?: "澎湃蓝"}",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MiuixSeedColors.forEachIndexed { idx, (_, seedCol) ->
                                    val dotColor = seedCol ?: Color(0xFF3482FF)
                                    val active = colorSeed == idx
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                            .then(
                                                if (active) Modifier.border(2.5.dp, MiuixTheme.colorScheme.onSurface, CircleShape)
                                                else Modifier,
                                            )
                                            .clickable {
                                                colorSeed = idx
                                                prefs.setColorSeed(idx)
                                                MiuixThemeState.notifyChanged()
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (active) {
                                            Icon(
                                                imageVector = MiuixIcons.Symbol.Ok.toImageVector(),
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    SwitchPreference(
                        title = "首页「最近常玩」头版卡片",
                        checked = heroEnabled,
                        onCheckedChange = { on ->
                            heroEnabled = on
                            prefs.setHeroEnabled(on)
                            onDataChanged()
                        },
                    )
                }
            }

            // 2. 权限与时长记录
            item(key = "sec_tracking") {
                SmallTitle(text = "权限与时长记录")
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "使用情况访问",
                        summary = if (hasUsage) "已授权，可精准记录前台游戏时长" else "未授权，点击前往系统设置开启",
                        onClick = { runCatching { context.startActivity(UsageAccess.openSettings(context)) } },
                    )
                    ArrowPreference(
                        title = "电池优化豁免",
                        summary = if (batteryOk) "已加入白名单，后台计时不易被杀" else "建议设为无限制，避免漏记",
                        onClick = { runCatching { context.startActivity(UsageAccess.batterySettings(context)) } },
                    )
                    ArrowPreference(
                        title = "通知权限",
                        summary = if (notifOk) "已开启" else "未开启，点击前往设置",
                        onClick = { runCatching { context.startActivity(UsageAccess.appNotificationSettings(context)) } },
                    )
                    SwitchPreference(
                        title = "后台记录服务",
                        summary = "持续跟踪已添加游戏的前台时长与启动次数",
                        checked = autoTrack,
                        onCheckedChange = { on ->
                            autoTrack = on
                            prefs.setAutoTrack(on)
                            if (on && UsageAccess.has(context)) GameWatchService.start(context)
                            else GameWatchService.stop(context)
                        },
                    )
                    SwitchPreference(
                        title = "实时游玩通知",
                        summary = "游玩时在通知栏显示当前累计时长",
                        checked = liveNotif,
                        onCheckedChange = { on ->
                            liveNotif = on
                            prefs.setLiveNotification(on)
                        },
                    )
                    SwitchPreference(
                        title = "游戏日记提醒",
                        summary = "游玩满 45 分钟退出游戏时轻轻提醒写一句日记",
                        checked = diaryReminder,
                        onCheckedChange = { on ->
                            diaryReminder = on
                            prefs.setDiaryReminder(on)
                            scope.launch(Dispatchers.IO) {
                                if (on) DiaryReminder.reschedulePending(context.applicationContext)
                                else DiaryReminder.cancelAll(context.applicationContext)
                            }
                        },
                    )
                    OverlayDropdownPreference(
                        title = "忽略过短记录",
                        summary = "短于该时长的误触打开不计入时长统计",
                        items = IGNORE_OPTIONS,
                        selectedIndex = ignorePreset,
                        onSelectedIndexChange = { idx ->
                            ignorePreset = idx
                            prefs.setIgnorePreset(idx)
                            onDataChanged()
                        },
                    )
                    if (ignorePreset == 3) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "自定义忽略阈值",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Text(
                                    text = "${ignoreCustom.roundToInt()} 秒",
                                    style = MiuixTheme.textStyles.subtitle,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Slider(
                                value = ignoreCustom,
                                onValueChange = { ignoreCustom = it },
                                onValueChangeFinished = {
                                    prefs.setIgnoreCustomSeconds(ignoreCustom.roundToInt())
                                    onDataChanged()
                                },
                                valueRange = 1f..120f,
                            )
                        }
                    }
                }
            }

            // 3. 资讯与 AI
            item(key = "sec_news") {
                SmallTitle(text = "资讯与 AI 整理")
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "外接 AI 与资讯源设置",
                        summary = if (prefs.aiEnabled()) "已配置模型：${prefs.aiModel()}" else "配置 OpenAI 兼容 API 自动整理资讯",
                        onClick = { NewsSettingsActivity.open(context) },
                    )
                    ArrowPreference(
                        title = "B 站账号登录",
                        summary = if (biliLoggedIn) "已登录，可完整拉取动态封面与视频简介" else "未登录（匿名抓取可能受限）",
                        onClick = { BiliLoginActivity.open(context) },
                    )
                }
            }

            // 4. Root 增强与系统诊断
            item(key = "sec_root") {
                SmallTitle(text = "Root 与进程增强")
                Card(modifier = Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "Root 增强模式",
                        summary = if (rootEnhance) "已启用（$rootStatus）· 支持一键授权与前台进程校验" else "使用 su 一键授予统计/电池/通知权限并辅助校准进程状态",
                        checked = rootEnhance,
                        onCheckedChange = { on ->
                            rootEnhance = on
                            prefs.setRootEnhance(on)
                            if (on) {
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) {
                                        RootBridge.resetCache()
                                        val res = RootBridge.grantTrackingPermissions(context)
                                        rootStatus = RootBridge.describe()
                                        res
                                    }
                                    hasUsage = UsageAccess.has(context)
                                    batteryOk = UsageAccess.ignoringBatteryOptimization(context)
                                    notifOk = UsageAccess.notificationsEnabled(context)
                                    Toast.makeText(
                                        context,
                                        if (r.suOk) "Root 权限就绪并已校验追踪权限" else "未检测到可用 su 权限",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        },
                    )
                    SwitchPreference(
                        title = "真实前台校准",
                        summary = "结合系统事件剔除息屏与锁屏挂机时间",
                        checked = realUsage,
                        onCheckedChange = { on ->
                            realUsage = on
                            prefs.setRealUsage(on)
                        },
                    )
                    ArrowPreference(
                        title = "系统进程探测",
                        summary = "查看当前系统前台/活跃进程快照（支持模块与 Root）",
                        onClick = { SysProcActivity.open(context) },
                    )
                }
            }

            // 5. 数据与备份
            item(key = "sec_data") {
                SmallTitle(text = "数据管理与备份")
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "同步近 7 天系统记录",
                        summary = "当前库内共 $gameCount 款游戏 · $sessionCount 段游玩记录",
                        onClick = {
                            scope.launch {
                                val n = withContext(Dispatchers.IO) {
                                    if (UsageAccess.has(context)) HistorySyncer.sync(context, 7) else -1
                                }
                                Toast.makeText(
                                    context,
                                    when {
                                        n < 0 -> "请先授予「使用情况访问」权限"
                                        n > 0 -> "成功补录 $n 条历史记录"
                                        else -> "历史记录已全部同步"
                                    },
                                    Toast.LENGTH_SHORT,
                                ).show()
                                onDataChanged()
                            }
                        },
                    )
                    ArrowPreference(
                        title = "导出 JSON 完整备份",
                        summary = "可用于在旧版与 Miuix 版之间无损迁移数据",
                        onClick = { exportJsonLauncher.launch("gamedock-backup.json") },
                    )
                    ArrowPreference(
                        title = "从 JSON 备份导入",
                        summary = "把原版导出的游玩记录一键导入到本测试版",
                        onClick = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                    )
                    ArrowPreference(
                        title = "导出 CSV 统计表",
                        onClick = { exportCsvLauncher.launch("gamedock-stats.csv") },
                    )
                    if (anomalyCount > 0) {
                        ArrowPreference(
                            title = "清理异常时长记录（$anomalyCount 条）",
                            summary = "清除时钟回拨或跨天异常产生的脏记录",
                            onClick = {
                                scope.launch {
                                    val del = withContext(Dispatchers.IO) {
                                        LibraryRepository.get(context).deleteAnomalies()
                                    }
                                    anomalyCount = 0
                                    Toast.makeText(context, "已清理 $del 条异常记录", Toast.LENGTH_SHORT).show()
                                    onDataChanged()
                                }
                            },
                        )
                    }
                    ArrowPreference(
                        title = "清空统计数据",
                        summary = "保留游戏列表，仅重置所有游玩时长与启动记录",
                        onClick = { showClearDialog = true },
                    )
                }
            }

            // 6. 关于与诊断
            item(key = "sec_about") {
                SmallTitle(text = "关于与诊断")
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "版本与更新日志",
                        summary = "v0.48.0-miuix (432) · 官方 compose-miuix-ui 0.9.5-rc08",
                        onClick = { showChangelogSheet = true },
                    )
                    ArrowPreference(
                        title = "异常留痕诊断（$errorCount 条）",
                        summary = "查看并复制最近运行异常，便于排查问题",
                        onClick = { showErrorSheet = true },
                    )
                }
            }
        }
    }

    // 清空统计二次确认弹窗
    GlassDialog(
        show = showClearDialog,
        backdrop = hostBackdrop,
        title = "清空全部统计数据？",
        summary = "此操作不可恢复，但会保留你的游戏列表。建议先导出 JSON 备份。",
        onDismissRequest = { showClearDialog = false },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassDialogButton(
                onClick = { showClearDialog = false },
                modifier = Modifier.weight(1f),
            ) {
                Text("取消", style = MiuixTheme.textStyles.button)
            }
            GlassDialogButton(
                onClick = {
                    showClearDialog = false
                    scope.launch {
                        withContext(Dispatchers.IO) { LibraryRepository.get(context).clearStats() }
                        Toast.makeText(context, "统计数据已清空", Toast.LENGTH_SHORT).show()
                        onDataChanged()
                    }
                },
                role = GlassDialogButtonRole.Primary,
                modifier = Modifier.weight(1f),
            ) {
                Text("确认清空", style = MiuixTheme.textStyles.button)
            }
        }
    }

    // 更新日志抽屉
    if (showChangelogSheet) {
        val entries = remember { Changelog.all().take(10) }
        GlassBottomSheet(
            show = true,
            backdrop = hostBackdrop,
            title = "更新日志",
            onDismissRequest = { showChangelogSheet = false },
            startAction = {
                GlassIconButton(onClick = { showChangelogSheet = false }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close.toImageVector(),
                        contentDescription = "关闭",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        ) { sheetPadding ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(sheetPadding)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
                    Text(
                        text = "0.48.0-miuix (Compose 迁移版)",
                        style = MiuixTheme.textStyles.title4,
                        color = MiuixTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "• 全新独立分支迁移至 Kotlin + Jetpack Compose + 官方 compose-miuix-ui 0.9.5-rc08\n" +
                            "• 采用独立包名 com.dsh.gamedock.miuix，可与原版并存对比\n" +
                            "• 完整复用原版统计、后台记录、资讯抓取、日记、截图与 Root 引擎",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                entries.forEach { entry ->
                    GlassCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(14.dp)) {
                        Text(
                            text = "v${entry.version} (${entry.code}) · ${entry.date}",
                            style = MiuixTheme.textStyles.subtitle,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        entry.changes.forEach { c ->
                            Text(
                                text = "• $c",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
        }
    }

    // 异常日志诊断抽屉
    if (showErrorSheet) {
        var logs by remember { mutableStateOf(ErrorLog.recent()) }
        GlassBottomSheet(
            show = true,
            backdrop = hostBackdrop,
            title = "异常留痕（${logs.size}）",
            onDismissRequest = { showErrorSheet = false },
            startAction = {
                GlassIconButton(onClick = { showErrorSheet = false }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close.toImageVector(),
                        contentDescription = "关闭",
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        ) { sheetPadding ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(sheetPadding)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassDialogButton(
                        onClick = {
                            val text = ErrorLog.encode(logs)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("GameDock ErrorLog", text))
                            Toast.makeText(context, "已复制异常日志", Toast.LENGTH_SHORT).show()
                        },
                        role = GlassDialogButtonRole.Primary,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("一键复制", style = MiuixTheme.textStyles.button)
                    }
                    GlassDialogButton(
                        onClick = {
                            ErrorLog.clear()
                            logs = emptyList()
                            errorCount = 0
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("清空日志", style = MiuixTheme.textStyles.button)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (logs.isEmpty()) {
                        Text(
                            text = "运行稳定，暂无异常记录",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(vertical = 20.dp),
                        )
                    } else {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            logs.forEachIndexed { idx, e ->
                                BasicComponent(
                                    title = "${e.where} (${e.type}${if (e.count > 1) " ×${e.count}" else ""})",
                                    summary = "${TimeText.dateTime(e.at)} · ${e.message}",
                                )
                                if (idx < logs.lastIndex) {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
