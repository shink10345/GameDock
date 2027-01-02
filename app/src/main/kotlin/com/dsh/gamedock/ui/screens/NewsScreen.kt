package com.dsh.gamedock.ui.screens

import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.core.NewsItem
import com.dsh.gamedock.data.Db
import com.dsh.gamedock.data.Prefs
import com.dsh.gamedock.track.NewsAiSummarizer
import com.dsh.gamedock.track.NewsDigest
import com.dsh.gamedock.track.NewsFetcher
import com.dsh.gamedock.ui.NewsLinker
import com.dsh.gamedock.ui.NewsSettingsActivity
import com.dsh.gamedock.ui.components.AppIconImage
import com.dsh.gamedock.ui.components.MiuixEmptyState
import com.dsh.gamedock.ui.components.MiuixPillBadge
import com.dsh.gamedock.ui.components.NewsNetImage
import com.dsh.gamedock.util.NewsImages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AiSummary
import top.yukonga.miuix.kmp.icon.symbol.Book
import top.yukonga.miuix.kmp.icon.symbol.CheckCircle
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.squircle.rememberSquircleShape
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun NewsScreen(
    hostBackdrop: Backdrop,
    bottomBarClearance: PaddingValues,
    refreshToken: Int,
    scrollTopTick: Int = 0,
    onUnreadChanged: () -> Unit,
    showBackButton: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    var items by remember { mutableStateOf<List<NewsItem>>(emptyList()) }
    var loadedOnce by remember { mutableStateOf(false) }
    var selectedGame by remember { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }
    var isSummarizing by remember { mutableStateOf(false) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    var lastPreviewUrl by remember { mutableStateOf("") }

    LaunchedEffect(scrollTopTick) {
        if (scrollTopTick > 0) listState.animateScrollToItem(0)
    }

    suspend fun reloadNews() {
        val loaded = withContext(Dispatchers.IO) {
            Db.get(context).latestNews(160)
        }
        items = loaded
        loadedOnce = true
        onUnreadChanged()
    }

    LaunchedEffect(refreshToken) {
        reloadNews()
        withContext(Dispatchers.IO) {
            runCatching { NewsFetcher.backfillDescriptionsAsync(context) }.getOrNull()
        }
    }

    fun fetchLatest() {
        if (isRefreshing) return
        isRefreshing = true
        scope.launch {
            val count = withContext(Dispatchers.IO) {
                NewsImages.clearFailures()
                runCatching { NewsFetcher.fetchInstalled(context, false) }.getOrDefault(0)
            }
            reloadNews()
            isRefreshing = false
            Toast.makeText(
                context,
                if (count > 0) "已抓取 $count 条新资讯" else "已是最新资讯",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun runAiSummarize() {
        if (!NewsAiSummarizer.isConfigured()) {
            Toast.makeText(context, "请先在资讯设置中配置 AI API", Toast.LENGTH_SHORT).show()
            NewsSettingsActivity.open(context)
            return
        }
        if (isSummarizing) return
        isSummarizing = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                NewsAiSummarizer.summarizePending(context, 10, false)
            }
            isSummarizing = false
            reloadNews()
            Toast.makeText(
                context,
                if (res.ok) "AI 已整理 ${res.updatedCount} 组资讯" else "AI 整理失败：${res.message}",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val groups = remember(items) { NewsDigest.group(items) }
    val gameList = remember(groups) {
        groups.map { it.game }.filter { it.isNotEmpty() }.distinct()
    }
    val unreadCount = remember(items) { items.count { !it.read } }
    val visibleGroups = remember(groups, selectedGame) {
        if (selectedGame.isEmpty()) groups else groups.filter { it.game == selectedGame }
    }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "资讯",
                largeTitle = "资讯",
                subtitle = when {
                    !loadedOnce -> ""
                    unreadCount > 0 -> "$unreadCount 条未读"
                    groups.isEmpty() -> "下拉获取最新公告"
                    else -> "已全部阅读"
                },
                backdrop = pageBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    if (showBackButton && onBack != null) {
                        GlassIconButton(
                            onClick = onBack,
                            modifier = Modifier.padding(start = 12.dp),
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                contentDescription = "返回",
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                },
                actions = {
                    GlassIconButton(onClick = { runAiSummarize() }) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.AiSummary.toImageVector(),
                            contentDescription = "AI 整理",
                            tint = if (isSummarizing) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    if (unreadCount > 0) {
                        GlassIconButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { Db.get(context).markAllNewsRead() }
                                reloadNews()
                                Toast.makeText(context, "已全部标为已读", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.CheckCircle.toImageVector(),
                                contentDescription = "全部已读",
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    GlassIconButton(
                        onClick = { NewsSettingsActivity.open(context) },
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Settings.toImageVector(),
                            contentDescription = "资讯与 AI 设置",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                },
                bottomContent = {
                    if (gameList.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NewsGameChip(
                                label = "全部",
                                selected = selectedGame.isEmpty(),
                                onClick = { selectedGame = "" },
                            )
                            gameList.forEach { g ->
                                NewsGameChip(
                                    label = g,
                                    selected = selectedGame == g,
                                    onClick = { selectedGame = if (selectedGame == g) "" else g },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = { fetchLatest() },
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
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loadedOnce && visibleGroups.isEmpty()) {
                    item(key = "empty_news") {
                        MiuixEmptyState(
                            icon = MiuixIcons.Symbol.Book.toImageVector(),
                            title = "暂无游戏资讯",
                            summary = "下拉刷新抓取游戏库里已安装游戏的官方公告与 B 站动态。",
                            actionLabel = "立即抓取资讯",
                            onAction = { fetchLatest() },
                        )
                    }
                } else {
                    items(
                        items = visibleGroups,
                        key = { g -> g.primary(Prefs.get().newsOpenBili())?.id ?: g.title },
                    ) { group ->
                        val primary = group.primary(Prefs.get().newsOpenBili()) ?: return@items
                        NewsFeedCard(
                            group = group,
                            primary = primary,
                            onOpen = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        group.items.forEach { Db.get(context).markNewsRead(it.id) }
                                    }
                                    reloadNews()
                                }
                                NewsLinker.open(context, primary.game, primary.title, primary.url)
                            },
                            onPreviewImage = { url ->
                                lastPreviewUrl = url
                                previewImageUrl = url
                            },
                        )
                    }
                }
            }
        }

        // 缩略图点击放大玻璃弹窗（置于 Scaffold 内部且保留退场内容，避免弹窗淡出时内容骤闪）
        val showPreview = previewImageUrl != null
        val displayUrl = previewImageUrl ?: lastPreviewUrl
        GlassDialog(
            show = showPreview,
            backdrop = pageBackdrop,
            title = "图片预览",
            onDismissRequest = { previewImageUrl = null },
        ) {
            if (displayUrl.isNotEmpty()) {
                val shape = rememberSquircleShape(GlassShape(16.dp))
                NewsNetImage(
                    url = displayUrl,
                    targetWidthPx = 1440,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 360.dp)
                        .clip(shape),
                )
                Spacer(Modifier.height(12.dp))
                GlassDialogButton(
                    onClick = { previewImageUrl = null },
                    role = GlassDialogButtonRole.Primary,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("关闭", style = MiuixTheme.textStyles.button)
                }
            }
        }
    }
}

@Composable
private fun NewsGameChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .squircleBackground(
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainer,
                cornerRadius = 18.dp,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun NewsFeedCard(
    group: NewsDigest.Group,
    primary: NewsItem,
    onOpen: () -> Unit,
    onPreviewImage: (String) -> Unit,
) {
    val isUnread = group.items.any { !it.read }
    val displayTitle = primary.aiTitle.takeIf { !it.isNullOrBlank() } ?: primary.title
    val displaySummary = primary.aiSummary.takeIf { !it.isNullOrBlank() } ?: primary.summary.orEmpty()
    val hasAi = !primary.aiTitle.isNullOrBlank() || !primary.aiSummary.isNullOrBlank()
    val heroImage = primary.imageUrl.orEmpty().trim()
    val thumbShape = rememberSquircleShape(GlassShape(12.dp))

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        cornerRadius = 20.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        // 顶部元信息行：左侧游戏名+来源共享弹性宽度，右侧 AI 标识+时间+未读点不挤压来源文字
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!primary.pkg.isNullOrEmpty()) {
                    AppIconImage(
                        pkg = primary.pkg,
                        title = primary.game,
                        size = 24.dp,
                        cornerRadius = 6.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = group.game.ifEmpty { "游戏资讯" },
                    style = MiuixTheme.textStyles.subtitle,
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (group.sources.isNotEmpty()) {
                    Text(
                        text = " · ${group.sources}",
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (hasAi) {
                MiuixPillBadge(text = "AI")
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = NewsFetcher.timeText(group.publishedAt),
                fontSize = 11.5.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
            if (isUnread) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .squircleBackground(MiuixTheme.colorScheme.primary, 4.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // 正文区：左侧标题+简介，右侧仅当存在真实头图时展示紧凑缩略图（不硬凑图）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = MiuixTheme.textStyles.headline2,
                    fontSize = 15.5.sp,
                    fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (displaySummary.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = displaySummary,
                        style = MiuixTheme.textStyles.body2,
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (heroImage.isNotEmpty() && !NewsImages.isRecentlyFailed(heroImage)) {
                NewsNetImage(
                    url = heroImage,
                    targetWidthPx = 360,
                    tile = true,
                    contentDescription = displayTitle,
                    modifier = Modifier
                        .size(width = 96.dp, height = 72.dp)
                        .clip(thumbShape)
                        .clickable { onPreviewImage(heroImage) },
                )
            }
        }
    }
}
