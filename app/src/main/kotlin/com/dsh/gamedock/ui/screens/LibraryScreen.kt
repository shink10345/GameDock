package com.dsh.gamedock.ui.screens

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.core.Game
import com.dsh.gamedock.core.GameStat
import com.dsh.gamedock.core.RootBridge
import com.dsh.gamedock.core.TimeText
import com.dsh.gamedock.data.LibraryRepository
import com.dsh.gamedock.data.Prefs
import com.dsh.gamedock.scan.GameScanner
import com.dsh.gamedock.track.HistorySyncer
import com.dsh.gamedock.track.StoreUpdateChecker
import com.dsh.gamedock.track.UpdateCenter
import com.dsh.gamedock.track.UsageAccess
import com.dsh.gamedock.ui.DetailActivity
import com.dsh.gamedock.ui.DiaryActivity
import com.dsh.gamedock.ui.GameScreenshotsActivity
import com.dsh.gamedock.ui.components.AppIconImage
import com.dsh.gamedock.ui.components.MiuixEmptyState
import com.dsh.gamedock.ui.components.MiuixIconTile
import com.dsh.gamedock.ui.components.MiuixPillBadge
import com.dsh.gamedock.ui.components.launchGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.GameConsole
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.icon.symbol.PlayFill
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Sort
import top.yukonga.miuix.kmp.icon.symbol.Star
import top.yukonga.miuix.kmp.icon.symbol.StarFill
import top.yukonga.miuix.kmp.icon.symbol.Update
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private val SORT_LABELS = listOf("最近游玩", "累计时长", "名称排序")
private val FILTER_LABELS = listOf("全部", "收藏", "官服", "渠道服")

data class LibraryUiData(
    val games: List<Game> = emptyList(),
    val totals: Map<String, Long> = emptyMap(),
    val topPlayed: List<GameStat> = emptyList(),
    val activePkg: String = "",
    val hasUsage: Boolean = true,
    val pendingUpdates: Int = 0,
    val storeUpdates: Int = 0,
    val hiddenCount: Int = 0,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    hostBackdrop: Backdrop,
    bottomBarClearance: PaddingValues,
    refreshToken: Int,
    scrollTopTick: Int = 0,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    var data by remember { mutableStateOf(LibraryUiData()) }
    var loadedOnce by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var sortMode by remember { mutableIntStateOf(Prefs.get().sortMode().coerceIn(0, 2)) }
    var filterMode by remember { mutableIntStateOf(0) }
    var selectedTag by remember { mutableStateOf("") }
    var searchVisible by remember { mutableStateOf(false) }
    val searchState = rememberTextFieldState()

    var showSortSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var showAddAppsSheet by remember { mutableStateOf(false) }
    var showHiddenSheet by remember { mutableStateOf(false) }
    var contextGame by remember { mutableStateOf<Game?>(null) }
    var lastContextGame by remember { mutableStateOf<Game?>(null) }
    var editGame by remember { mutableStateOf<Game?>(null) }
    var lastEditGame by remember { mutableStateOf<Game?>(null) }

    LaunchedEffect(scrollTopTick) {
        if (scrollTopTick > 0) listState.animateScrollToItem(0)
    }

    suspend fun reloadFromDb() {
        val loaded = withContext(Dispatchers.IO) {
            val repo = LibraryRepository.get(context)
            val totals = repo.playTotals()
            val games = repo.visibleGames(sortMode, totals)
            val top = repo.topPlayed(5, totals)
            LibraryUiData(
                games = games,
                totals = totals,
                topPlayed = top,
                activePkg = repo.activePackage() ?: "",
                hasUsage = UsageAccess.has(context),
                pendingUpdates = repo.pendingUpdates(),
                storeUpdates = repo.storeUpdateCount(),
                hiddenCount = repo.hiddenGames().size,
            )
        }
        data = loaded
        loadedOnce = true
    }

    LaunchedEffect(refreshToken, sortMode) {
        reloadFromDb()
    }

    fun triggerFullRefresh() {
        if (isRefreshing) return
        isRefreshing = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                val repo = LibraryRepository.get(context)
                val report = GameScanner(context).scan()
                repo.applyScan(report)
                val synced = if (UsageAccess.has(context)) HistorySyncer.sync(context, 7) else 0
                runCatching { UpdateCenter.checkInstalled(context, true) }.getOrNull()
                runCatching { StoreUpdateChecker.check(context, false) }.getOrNull()
                "扫描完成：${report.games.size} 款游戏" + if (synced > 0) "，同步 $synced 条记录" else ""
            }
            reloadFromDb()
            onDataChanged()
            isRefreshing = false
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val allTags = remember(data.games) {
        data.games
            .flatMap { it.tags.orEmpty().split(",", "，", " ") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
    }

    val query = searchState.text.toString().trim().lowercase()
    val filteredGames = remember(data.games, filterMode, selectedTag, query) {
        data.games.filter { g ->
            val matchQuery = query.isEmpty() ||
                g.title.lowercase().contains(query) ||
                g.pkg.lowercase().contains(query) ||
                g.tags.orEmpty().lowercase().contains(query) ||
                g.channelName.orEmpty().lowercase().contains(query)
            val matchTag = selectedTag.isEmpty() ||
                g.tags.orEmpty().split(",", "，", " ").any { it.trim() == selectedTag }
            val matchFilter = when (filterMode) {
                1 -> g.favorite
                2 -> g.channelName.orEmpty().contains("官") || g.channelId == "official"
                3 -> g.channelName.orEmpty().isNotEmpty() &&
                    !g.channelName.orEmpty().contains("官") && g.channelId != "official"
                else -> true
            }
            matchQuery && matchTag && matchFilter
        }
    }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "游戏库",
                largeTitle = "游戏库",
                subtitle = if (data.games.isNotEmpty()) "${data.games.size} 款游戏" else "",
                backdrop = pageBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
                actions = {
                    GlassIconButton(onClick = {
                        searchVisible = !searchVisible
                        if (!searchVisible) searchState.edit { replace(0, length, "") }
                    }) {
                        Icon(
                            imageVector = (if (searchVisible) MiuixIcons.Symbol.Close else MiuixIcons.Symbol.Search).toImageVector(),
                            contentDescription = "搜索",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    GlassIconButton(onClick = { showSortSheet = true }) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Sort.toImageVector(),
                            contentDescription = "排序",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    GlassIconButton(
                        onClick = { showToolsSheet = true },
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Add.toImageVector(),
                            contentDescription = "更多与添加",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = { triggerFullRefresh() },
            contentPadding = innerPadding,
            topAppBarScrollBehavior = scrollBehavior,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = bottomBarClearance.calculateBottomPadding() + 24.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. 内联搜索框（单行模式，防止回车换行）
                if (searchVisible) {
                    item(key = "search_bar") {
                        TextField(
                            state = searchState,
                            label = "搜索游戏名、渠道或标签...",
                            useLabelAsPlaceholder = true,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // 2. 使用情况访问权限引导
                if (loadedOnce && !data.hasUsage) {
                    item(key = "usage_banner") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            insideMargin = PaddingValues(16.dp),
                        ) {
                            Text(
                                text = "开启「使用情况访问」以记录真实游玩时长",
                                style = MiuixTheme.textStyles.title4,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "用于统计每款游戏的精确时长、启动次数与每日时段分布，数据仅保存在本机。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TextButton(
                                    text = "前往授权",
                                    onClick = {
                                        runCatching { context.startActivity(UsageAccess.openSettings(context)) }.getOrNull()
                                    },
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    modifier = Modifier.weight(1f),
                                )
                                if (Prefs.get().rootEnhance()) {
                                    TextButton(
                                        text = "Root 一键授权",
                                        onClick = {
                                            scope.launch {
                                                val r = withContext(Dispatchers.IO) {
                                                    RootBridge.grantTrackingPermissions(context)
                                                }
                                                Toast.makeText(
                                                    context,
                                                    if (r.usageGranted) "Root 授权成功" else "Root 授权失败",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                                reloadFromDb()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. 继续游玩 Hero 横滑卡片 + 分页指示点
                if (Prefs.get().heroEnabled() && data.topPlayed.isNotEmpty() && query.isEmpty()) {
                    item(key = "hero_section") {
                        SmallTitle(text = "最近常玩", insideMargin = PaddingValues(horizontal = 4.dp, vertical = 4.dp))
                        val pagerState = rememberPagerState(pageCount = { data.topPlayed.size })
                        HorizontalPager(
                            state = pagerState,
                            pageSpacing = 10.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) { idx ->
                            val stat = data.topPlayed[idx]
                            HeroGameCard(
                                stat = stat,
                                isPlaying = stat.game.pkg == data.activePkg,
                                onOpenDetail = { DetailActivity.open(context, stat.game.pkg) },
                                onLaunch = { launchGame(context, stat.game.pkg) },
                            )
                        }
                        if (data.topPlayed.size > 1) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                repeat(data.topPlayed.size) { i ->
                                    val selected = pagerState.currentPage == i
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 3.dp)
                                            .size(width = if (selected) 16.dp else 6.dp, height = 6.dp)
                                            .squircleBackground(
                                                color = if (selected) MiuixTheme.colorScheme.primary
                                                else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.28f),
                                                cornerRadius = 3.dp,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. 快捷工具胶囊条（日记 / 截图 / 更新提示）
                if (query.isEmpty()) {
                    item(key = "quick_actions") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuickActionTile(
                                icon = MiuixIcons.Symbol.Notes.toImageVector(),
                                label = "游戏日记",
                                accent = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                onClick = { DiaryActivity.open(context, null) },
                            )
                            QuickActionTile(
                                icon = MiuixIcons.Symbol.Photos.toImageVector(),
                                label = "相册截图",
                                accent = Color(0xFF36B37E),
                                modifier = Modifier.weight(1f),
                                onClick = { GameScreenshotsActivity.open(context, null) },
                            )
                            if (data.pendingUpdates + data.storeUpdates > 0) {
                                QuickActionTile(
                                    icon = MiuixIcons.Symbol.Update.toImageVector(),
                                    label = "更新 ${data.pendingUpdates + data.storeUpdates}",
                                    accent = Color(0xFFFF8F1F),
                                    modifier = Modifier.weight(1f),
                                    onClick = { triggerFullRefresh() },
                                )
                            }
                        }
                    }
                }

                // 5. 筛选胶囊条
                item(key = "filter_strip") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FILTER_LABELS.forEachIndexed { idx, label ->
                            val active = selectedTag.isEmpty() && filterMode == idx
                            FilterChipPill(
                                text = label,
                                selected = active,
                                onClick = {
                                    selectedTag = ""
                                    filterMode = idx
                                },
                            )
                        }
                        allTags.forEach { tag ->
                            val active = selectedTag == tag
                            FilterChipPill(
                                text = "#$tag",
                                selected = active,
                                onClick = {
                                    selectedTag = if (active) "" else tag
                                },
                            )
                        }
                    }
                }

                // 6. 全部游戏列表
                if (loadedOnce && filteredGames.isEmpty()) {
                    item(key = "empty_games") {
                        MiuixEmptyState(
                            icon = MiuixIcons.Symbol.GameConsole.toImageVector(),
                            title = if (data.games.isEmpty()) "尚未发现游戏" else "没有匹配的游戏",
                            summary = if (data.games.isEmpty()) {
                                "点击下方按钮自动扫描已安装的游戏，或手动从应用列表添加。"
                            } else {
                                "尝试切换筛选条件或清除搜索关键词。"
                            },
                            actionLabel = if (data.games.isEmpty()) "扫描已安装游戏" else "重置筛选",
                            onAction = {
                                if (data.games.isEmpty()) triggerFullRefresh()
                                else {
                                    filterMode = 0
                                    selectedTag = ""
                                    searchState.edit { replace(0, length, "") }
                                }
                            },
                        )
                    }
                } else if (filteredGames.isNotEmpty()) {
                    item(key = "games_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "全部游戏（${filteredGames.size}）",
                                style = MiuixTheme.textStyles.subtitle,
                                color = MiuixTheme.colorScheme.onBackgroundVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = SORT_LABELS.getOrElse(sortMode) { "最近游玩" },
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable { showSortSheet = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    item(key = "games_card_group") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            filteredGames.forEachIndexed { idx, game ->
                                val totalMs = data.totals[game.pkg] ?: game.externalMs
                                GameListRow(
                                    game = game,
                                    totalMs = totalMs,
                                    isPlaying = game.pkg == data.activePkg,
                                    onClick = { DetailActivity.open(context, game.pkg) },
                                    onLongClick = {
                                        lastContextGame = game
                                        contextGame = game
                                    },
                                    onLaunch = { launchGame(context, game.pkg) },
                                )
                                if (idx < filteredGames.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 排序选择玻璃弹窗
    GlassDialog(
        show = showSortSheet,
        backdrop = hostBackdrop,
        title = "游戏排序方式",
        onDismissRequest = { showSortSheet = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SORT_LABELS.forEachIndexed { idx, label ->
                GlassDialogButton(
                    onClick = {
                        sortMode = idx
                        Prefs.get().setSortMode(idx)
                        showSortSheet = false
                    },
                    role = if (sortMode == idx) GlassDialogButtonRole.Primary else GlassDialogButtonRole.Normal,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(label, style = MiuixTheme.textStyles.button)
                }
            }
        }
    }

    // 右上角「更多与添加」玻璃底栏抽屉
    GlassBottomSheet(
        show = showToolsSheet,
        backdrop = hostBackdrop,
        title = "游戏库管理",
        onDismissRequest = { showToolsSheet = false },
        startAction = {
            GlassIconButton(onClick = { showToolsSheet = false }) {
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                BasicComponent(
                    title = "扫描已安装游戏",
                    summary = "自动识别新安装的游戏与渠道信息",
                    startAction = {
                        MiuixIconTile(icon = MiuixIcons.Symbol.Refresh.toImageVector())
                    },
                    onClick = {
                        showToolsSheet = false
                        triggerFullRefresh()
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                BasicComponent(
                    title = "手动添加游戏",
                    summary = "从手机已安装应用列表中勾选加入游戏库",
                    startAction = {
                        MiuixIconTile(icon = MiuixIcons.Symbol.Add.toImageVector())
                    },
                    onClick = {
                        showToolsSheet = false
                        showAddAppsSheet = true
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                BasicComponent(
                    title = "已隐藏的游戏（${data.hiddenCount}）",
                    summary = "查看并恢复曾隐藏的游戏条目",
                    startAction = {
                        MiuixIconTile(icon = MiuixIcons.Symbol.GameConsole.toImageVector())
                    },
                    onClick = {
                        showToolsSheet = false
                        showHiddenSheet = true
                    },
                )
            }
        }
    }

    // 长按游戏快捷操作玻璃抽屉（退场期间保持内容渲染，避免动画骤空）
    val activeCtxGame = contextGame ?: lastContextGame
    GlassBottomSheet(
        show = contextGame != null,
        backdrop = hostBackdrop,
        title = activeCtxGame?.title ?: "",
        onDismissRequest = { contextGame = null },
        startAction = {
            GlassIconButton(onClick = { contextGame = null }) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Close.toImageVector(),
                    contentDescription = "关闭",
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { sheetPadding ->
        if (activeCtxGame != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(sheetPadding)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    BasicComponent(
                        title = if (activeCtxGame.favorite) "取消收藏" else "收藏游戏",
                        startAction = {
                            MiuixIconTile(
                                icon = (if (activeCtxGame.favorite) MiuixIcons.Symbol.StarFill else MiuixIcons.Symbol.Star).toImageVector(),
                                tint = Color(0xFFFFA000),
                            )
                        },
                        onClick = {
                            val g = activeCtxGame
                            contextGame = null
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    LibraryRepository.get(context).setFavorite(g.pkg, !g.favorite)
                                }
                                reloadFromDb()
                                onDataChanged()
                            }
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    BasicComponent(
                        title = if (activeCtxGame.pinned) "取消置顶" else "置顶到前排",
                        startAction = {
                            MiuixIconTile(icon = MiuixIcons.Symbol.Ok.toImageVector())
                        },
                        onClick = {
                            val g = activeCtxGame
                            contextGame = null
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    LibraryRepository.get(context).setPinned(g.pkg, !g.pinned)
                                }
                                reloadFromDb()
                                onDataChanged()
                            }
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    BasicComponent(
                        title = "编辑名称、标签与备注",
                        startAction = {
                            MiuixIconTile(icon = MiuixIcons.Symbol.Edit.toImageVector())
                        },
                        onClick = {
                            val g = activeCtxGame
                            contextGame = null
                            lastEditGame = g
                            editGame = g
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    BasicComponent(
                        title = "隐藏此游戏",
                        summary = "隐藏后可随时在「已隐藏的游戏」里恢复",
                        startAction = {
                            MiuixIconTile(
                                icon = MiuixIcons.Symbol.Delete.toImageVector(),
                                tint = MiuixTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            val g = activeCtxGame
                            contextGame = null
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    LibraryRepository.get(context).setHidden(g.pkg, true)
                                }
                                reloadFromDb()
                                onDataChanged()
                            }
                        },
                    )
                }
            }
        }
    }

    // 编辑游戏信息玻璃弹窗（常驻挂载以保留平滑退场动画）
    val editing = editGame ?: lastEditGame
    if (editing != null) {
        GameMetaEditDialog(
            show = editGame != null,
            game = editing,
            backdrop = hostBackdrop,
            onDismiss = { editGame = null },
            onSave = { newTitle, newTags, newNote ->
                editGame = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        LibraryRepository.get(context).updateMeta(
                            editing.pkg,
                            newTitle,
                            newTags,
                            newNote,
                            editing.channelName,
                            editing.favorite,
                            editing.pinned,
                            newTitle != editing.title || editing.titleOverride,
                            editing.channelOverride,
                        )
                    }
                    reloadFromDb()
                    onDataChanged()
                }
            },
        )
    }

    // 手动添加游戏玻璃抽屉（常驻挂载以保留退场动效）
    AddGamesGlassSheet(
        show = showAddAppsSheet,
        backdrop = hostBackdrop,
        onDismiss = { showAddAppsSheet = false },
        onAdded = {
            scope.launch {
                reloadFromDb()
                onDataChanged()
            }
        },
    )

    // 已隐藏游戏恢复抽屉（常驻挂载以保留退场动效）
    HiddenGamesGlassSheet(
        show = showHiddenSheet,
        backdrop = hostBackdrop,
        onDismiss = { showHiddenSheet = false },
        onRestored = {
            scope.launch {
                reloadFromDb()
                onDataChanged()
            }
        },
    )
}

@Composable
private fun HeroGameCard(
    stat: GameStat,
    isPlaying: Boolean,
    onOpenDetail: () -> Unit,
    onLaunch: () -> Unit,
) {
    val game = stat.game
    val now = System.currentTimeMillis()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail),
        cornerRadius = 20.dp,
        insideMargin = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconImage(
                pkg = game.pkg,
                title = game.title,
                size = 54.dp,
                cornerRadius = 14.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = game.title,
                        style = MiuixTheme.textStyles.title4,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isPlaying) {
                        MiuixPillBadge(
                            text = "游玩中",
                            containerColor = Color(0xFF1F9D45).copy(alpha = 0.15f),
                            contentColor = Color(0xFF1F9D45),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!game.channelName.isNullOrEmpty()) {
                        MiuixPillBadge(text = game.channelName)
                    }
                    if (!game.versionName.isNullOrEmpty()) {
                        MiuixPillBadge(
                            text = "v${game.versionName}",
                            containerColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 指标托盘（累计时长 / 启动次数 / 上次游玩）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .squircleBackground(
                    color = MiuixTheme.colorScheme.surfaceContainerHigh,
                    cornerRadius = 14.dp,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroMetricCol(
                value = TimeText.duration(maxOf(stat.lifetimeMs, stat.totalMs)),
                label = "累计时长",
                modifier = Modifier.weight(1f),
            )
            HeroMetricCol(
                value = "${stat.launches} 次",
                label = "启动次数",
                modifier = Modifier.weight(1f),
            )
            HeroMetricCol(
                value = if (stat.lastPlayed > 0) TimeText.relative(stat.lastPlayed, now) else "未记录",
                label = "上次游玩",
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "点击卡片查看统计详情",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Button(
                onClick = onLaunch,
                colors = ButtonDefaults.buttonColorsPrimary(),
                cornerRadius = 14.dp,
                minHeight = 36.dp,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.PlayFill.toImageVector(),
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "启动",
                    color = MiuixTheme.colorScheme.onPrimary,
                    style = MiuixTheme.textStyles.button,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun HeroMetricCol(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MiuixTheme.textStyles.subtitle,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiuixIconTile(
                icon = icon,
                tint = accent,
                size = 30.dp,
                iconSize = 17.dp,
                cornerRadius = 9.dp,
            )
            Text(
                text = label,
                style = MiuixTheme.textStyles.subtitle,
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FilterChipPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .squircleBackground(
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainer,
                cornerRadius = 20.dp,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameListRow(
    game: Game,
    totalMs: Long,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onLaunch: () -> Unit,
) {
    val now = System.currentTimeMillis()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconImage(
            pkg = game.pkg,
            title = game.title,
            size = 46.dp,
            cornerRadius = 12.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = game.title,
                    style = MiuixTheme.textStyles.headline2,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (game.pinned) {
                    MiuixPillBadge(
                        text = "置顶",
                        containerColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.14f),
                        contentColor = MiuixTheme.colorScheme.primary,
                    )
                }
                if (game.favorite) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.StarFill.toImageVector(),
                        contentDescription = "收藏",
                        tint = Color(0xFFFFA000),
                        modifier = Modifier.size(14.dp),
                    )
                }
                if (isPlaying) {
                    MiuixPillBadge(
                        text = "游玩中",
                        containerColor = Color(0xFF1F9D45).copy(alpha = 0.14f),
                        contentColor = Color(0xFF1F9D45),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            val parts = buildList {
                if (totalMs > 0) add(TimeText.duration(totalMs))
                if (game.lastPlayed > 0) add(TimeText.relative(game.lastPlayed, now))
                if (!game.channelName.isNullOrEmpty()) add(game.channelName)
            }
            Text(
                text = if (parts.isEmpty()) "尚未游玩" else parts.joinToString(" · "),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (game.installed && game.launchable) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .squircleBackground(
                        color = MiuixTheme.colorScheme.tertiaryContainer,
                        cornerRadius = 18.dp,
                    )
                    .clickable(onClick = onLaunch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.PlayFill.toImageVector(),
                    contentDescription = "启动 ${game.title}",
                    tint = MiuixTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
private fun GameMetaEditDialog(
    show: Boolean,
    game: Game,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    val titleState = rememberTextFieldState(game.title)
    val tagsState = rememberTextFieldState(game.tags.orEmpty())
    val noteState = rememberTextFieldState(game.note.orEmpty())

    LaunchedEffect(game.pkg, game.title, game.tags, game.note) {
        titleState.edit { replace(0, length, game.title) }
        tagsState.edit { replace(0, length, game.tags.orEmpty()) }
        noteState.edit { replace(0, length, game.note.orEmpty()) }
    }

    GlassDialog(
        show = show,
        backdrop = backdrop,
        title = "编辑游戏信息",
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextField(
                state = titleState,
                label = "游戏名称",
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            GlassTextField(
                state = tagsState,
                label = "标签（逗号分隔，如 二次元, 动作）",
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            GlassTextField(
                state = noteState,
                label = "备注",
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 4),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassDialogButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("取消", style = MiuixTheme.textStyles.button)
                }
                GlassDialogButton(
                    onClick = {
                        onSave(
                            titleState.text.toString().trim().ifEmpty { game.title },
                            tagsState.text.toString().trim(),
                            noteState.text.toString().trim(),
                        )
                    },
                    role = GlassDialogButtonRole.Primary,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存", style = MiuixTheme.textStyles.button)
                }
            }
        }
    }
}

@Composable
private fun AddGamesGlassSheet(
    show: Boolean,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val queryState = rememberTextFieldState()
    var apps by remember { mutableStateOf<List<GameScanner.AppEntry>>(emptyList()) }
    var existingPkgs by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            val existing = LibraryRepository.get(context).allGames().map { it.pkg }.toSet()
            val list = GameScanner(context).listLaunchableApps()
            existing to list
        }
        existingPkgs = loaded.first
        apps = loaded.second
    }

    val q = queryState.text.toString().trim().lowercase()
    val shown = remember(apps, existingPkgs, q) {
        apps.filter { a ->
            !existingPkgs.contains(a.pkg) &&
                (q.isEmpty() || a.label.lowercase().contains(q) || a.pkg.lowercase().contains(q))
        }.take(80)
    }

    GlassBottomSheet(
        show = show,
        backdrop = backdrop,
        title = "手动添加游戏",
        onDismissRequest = onDismiss,
        startAction = {
            GlassIconButton(onClick = onDismiss) {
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
            GlassTextField(
                state = queryState,
                label = "搜索应用名或包名...",
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (shown.isEmpty()) {
                    Text(
                        text = if (apps.isEmpty()) "正在读取已安装应用..." else "没有可添加的匹配应用",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                } else {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        shown.forEachIndexed { idx, app ->
                            BasicComponent(
                                title = app.label,
                                summary = app.pkg,
                                startAction = {
                                    AppIconImage(pkg = app.pkg, title = app.label, size = 36.dp, cornerRadius = 9.dp)
                                },
                                onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            LibraryRepository.get(context).addManual(app.pkg, app.label, true)
                                        }
                                        existingPkgs = existingPkgs + app.pkg
                                        Toast.makeText(context, "已添加 ${app.label}", Toast.LENGTH_SHORT).show()
                                        onAdded()
                                    }
                                },
                            )
                            if (idx < shown.lastIndex) {
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HiddenGamesGlassSheet(
    show: Boolean,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onRestored: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hidden by remember { mutableStateOf<List<Game>>(emptyList()) }

    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        hidden = withContext(Dispatchers.IO) { LibraryRepository.get(context).hiddenGames() }
    }

    GlassBottomSheet(
        show = show,
        backdrop = backdrop,
        title = "已隐藏的游戏",
        onDismissRequest = onDismiss,
        startAction = {
            GlassIconButton(onClick = onDismiss) {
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
        ) {
            if (hidden.isEmpty()) {
                Text(
                    text = "没有已隐藏的游戏",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    hidden.forEachIndexed { idx, g ->
                        BasicComponent(
                            title = g.title,
                            summary = "点击恢复到游戏库",
                            startAction = {
                                AppIconImage(pkg = g.pkg, title = g.title, size = 36.dp, cornerRadius = 9.dp)
                            },
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        LibraryRepository.get(context).setHidden(g.pkg, false)
                                    }
                                    hidden = hidden.filterNot { it.pkg == g.pkg }
                                    onRestored()
                                }
                            },
                        )
                        if (idx < hidden.lastIndex) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }
}
