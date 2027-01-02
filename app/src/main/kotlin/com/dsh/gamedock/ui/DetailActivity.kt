package com.dsh.gamedock.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.core.GameDetail
import com.dsh.gamedock.core.NewsItem
import com.dsh.gamedock.core.TimeText
import com.dsh.gamedock.data.Db
import com.dsh.gamedock.data.LibraryRepository
import com.dsh.gamedock.data.Prefs
import com.dsh.gamedock.track.NewsFetcher
import com.dsh.gamedock.track.UpdateCenter
import com.dsh.gamedock.ui.components.AppIconImage
import com.dsh.gamedock.ui.components.MiuixEmptyState
import com.dsh.gamedock.ui.components.MiuixPillBadge
import com.dsh.gamedock.ui.components.launchGame
import com.dsh.gamedock.ui.theme.GameDockMiuixTheme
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
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.GameConsole
import top.yukonga.miuix.kmp.icon.symbol.PlayFill
import top.yukonga.miuix.kmp.icon.symbol.Star
import top.yukonga.miuix.kmp.icon.symbol.StarFill
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

class DetailActivity : ComponentActivity() {

    companion object {
        @JvmField
        val EXTRA_PKG: String = "pkg"

        @JvmStatic
        fun open(context: Context, pkg: String) {
            context.startActivity(
                Intent(context, DetailActivity::class.java).putExtra(EXTRA_PKG, pkg),
            )
        }
    }

    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        if (pkg.isEmpty()) {
            finish()
            return
        }
        setContent {
            GameDockMiuixTheme {
                DetailScreen(
                    pkg = pkg,
                    resumeTick = resumeTick,
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }
}

@Composable
private fun DetailScreen(
    pkg: String,
    resumeTick: Int,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    var detail by remember { mutableStateOf<GameDetail?>(null) }
    var loadedOnce by remember { mutableStateOf(false) }
    var weekLabels by remember { mutableStateOf(emptyArray<String>()) }
    var selectedDayIdx by remember { mutableIntStateOf(-1) }
    var relatedNews by remember { mutableStateOf<List<NewsItem>>(emptyList()) }
    var diaryCount by remember { mutableIntStateOf(0) }
    var noTrack by remember { mutableStateOf(Prefs.get().isNoTrack(pkg)) }

    suspend fun reload() {
        val loaded = withContext(Dispatchers.IO) {
            val repo = LibraryRepository.get(context)
            repo.markUpdateSeen(pkg)
            val d = repo.detail(pkg)
            val wl = repo.weekLabels()
            val news = runCatching { Db.get(context).latestNewsForPkg(pkg, 5) }.getOrDefault(emptyList())
            val dc = runCatching { Db.get(context).diaryCount(pkg) }.getOrDefault(0)
            Triple(d, wl, news to dc)
        }
        detail = loaded.first
        weekLabels = loaded.second
        relatedNews = loaded.third.first
        diaryCount = loaded.third.second
        noTrack = Prefs.get().isNoTrack(pkg)
        loadedOnce = true
    }

    LaunchedEffect(pkg, resumeTick) { reload() }

    val game = detail?.game

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = game?.title ?: "游戏详情",
                largeTitle = game?.title ?: "游戏详情",
                subtitle = game?.channelName.orEmpty(),
                backdrop = pageBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
                navigationIcon = {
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
                },
                actions = {
                    if (game != null) {
                        GlassIconButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        LibraryRepository.get(context).setFavorite(pkg, !game.favorite)
                                    }
                                    reload()
                                }
                            },
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Icon(
                                imageVector = (if (game.favorite) MiuixIcons.Symbol.StarFill else MiuixIcons.Symbol.Star).toImageVector(),
                                contentDescription = "收藏",
                                tint = if (game.favorite) Color(0xFFFFA000) else MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                },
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
                bottom = innerPadding.calculateBottomPadding() + 28.dp,
                start = 12.dp,
                end = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!loadedOnce) {
                item(key = "loading") {
                    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
                        Text(
                            text = "正在加载游戏信息...",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else if (detail == null || game == null) {
                item(key = "missing") {
                    MiuixEmptyState(
                        icon = MiuixIcons.Symbol.GameConsole.toImageVector(),
                        title = "未找到该游戏记录",
                        summary = "该游戏可能已被卸载或移除，返回游戏库即可刷新列表。",
                        actionLabel = "返回",
                        onAction = onBack,
                    )
                }
            } else {
                val d = detail!!
                val tagList = game.tags.orEmpty()
                    .split(",", "，", " ")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                // 1. 身份与启动主卡
                item(key = "hero") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIconImage(pkg = pkg, title = game.title, size = 64.dp, cornerRadius = 16.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = game.title,
                                    style = MiuixTheme.textStyles.title3,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = buildList {
                                        if (!game.versionName.isNullOrEmpty()) add("v${game.versionName}")
                                        if (d.storageBytes > 0) add(TimeText.bytes(d.storageBytes))
                                        if (!game.channelName.isNullOrEmpty()) add(game.channelName)
                                    }.joinToString(" · "),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                if (tagList.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        tagList.forEach { tag -> MiuixPillBadge(text = "#$tag") }
                                    }
                                }
                            }
                        }
                        if (!game.note.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = game.note,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        // 主按钮独占整行，二级入口并排，避免窄屏下文字换行或拥挤
                        if (game.installed && game.launchable) {
                            Button(
                                onClick = { launchGame(context, pkg) },
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.PlayFill.toImageVector(),
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("启动游戏", color = MiuixTheme.colorScheme.onPrimary, style = MiuixTheme.textStyles.button)
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                text = if (diaryCount > 0) "游戏日记 ($diaryCount)" else "写游戏日记",
                                onClick = { DiaryActivity.open(context, pkg) },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = "相册截图",
                                onClick = { GameScreenshotsActivity.open(context, pkg) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (game.hasStoreUpdate()) {
                            Spacer(Modifier.height(10.dp))
                            TextButton(
                                text = "发现新版本 v${game.availableVersion} · 前往更新",
                                onClick = {
                                    val store = UpdateCenter.storeIntent(context, pkg)
                                    if (store != null) runCatching { context.startActivity(store) }.getOrNull()
                                    else Toast.makeText(context, "未找到对应商店入口", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // 2. 四项统计摘要
                item(key = "metrics") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(14.dp),
                    ) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            DetailMetric(TimeText.duration(d.totalMs), "累计时长", Modifier.weight(1f))
                            DetailMetric("${d.launches}", "启动次数", Modifier.weight(1f))
                            DetailMetric("${d.sessions}", "记录段数", Modifier.weight(1f))
                            DetailMetric(TimeText.compact(d.averageMs()), "场均时长", Modifier.weight(1f))
                        }
                    }
                }

                // 3. 近 7 天柱状图（支持点按高亮与精确时长显示）
                item(key = "week_chart") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "近 7 天游玩分布",
                                style = MiuixTheme.textStyles.title4,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            val weekTotal = d.week.sum()
                            val badgeText = if (selectedDayIdx in d.week.indices) {
                                val lbl = weekLabels.getOrNull(selectedDayIdx).orEmpty()
                                "$lbl · ${TimeText.duration(d.week[selectedDayIdx])}"
                            } else {
                                "7 日共 ${TimeText.duration(weekTotal)}"
                            }
                            MiuixPillBadge(text = badgeText)
                        }
                        Spacer(Modifier.height(14.dp))
                        val primary = MiuixTheme.colorScheme.primary
                        val subtle = primary.copy(alpha = 0.28f)
                        val track = MiuixTheme.colorScheme.surfaceContainerHigh
                        val maxMs = d.week.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp)
                                .pointerInput(d.week) {
                                    detectTapGestures { offset ->
                                        if (d.week.isNotEmpty() && size.width > 0) {
                                            val idx = ((offset.x / size.width) * d.week.size).toInt()
                                                .coerceIn(0, d.week.lastIndex)
                                            selectedDayIdx = if (selectedDayIdx == idx) -1 else idx
                                        }
                                    }
                                },
                        ) {
                            val n = d.week.size.coerceAtLeast(1)
                            val slotW = size.width / n
                            val barW = (slotW * 0.45f).coerceIn(8.dp.toPx(), 24.dp.toPx())
                            val cr = CornerRadius(barW / 2f)
                            for (i in 0 until n) {
                                val x = slotW * i + (slotW - barW) / 2f
                                drawRoundRect(track, Offset(x, 0f), Size(barW, size.height), cr)
                                if (d.week[i] > 0L) {
                                    val h = (size.height * (d.week[i].toFloat() / maxMs)).coerceAtLeast(barW)
                                    val col = if (selectedDayIdx < 0 || selectedDayIdx == i) primary else subtle
                                    drawRoundRect(col, Offset(x, size.height - h), Size(barW, h), cr)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            weekLabels.forEachIndexed { idx, lbl ->
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = lbl,
                                        fontSize = 11.sp,
                                        color = if (selectedDayIdx == idx) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontWeight = if (selectedDayIdx == idx) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. 该游戏最新资讯
                if (relatedNews.isNotEmpty()) {
                    item(key = "rel_news_title") { SmallTitle(text = "相关资讯") }
                    item(key = "rel_news") {
                        Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                            relatedNews.forEachIndexed { idx, item ->
                                BasicComponent(
                                    title = item.aiTitle.takeIf { !it.isNullOrBlank() } ?: item.title,
                                    summary = "${item.source} · ${NewsFetcher.timeText(item.publishedAt)}",
                                    onClick = { NewsLinker.open(context, item.game, item.title, item.url) },
                                )
                                if (idx < relatedNews.lastIndex) {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }

                // 5. 最近游玩记录
                if (d.recent.isNotEmpty()) {
                    item(key = "recent_title") { SmallTitle(text = "最近游玩（${d.recent.size}）") }
                    item(key = "recent_card") {
                        Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                            val now = System.currentTimeMillis()
                            d.recent.take(15).forEachIndexed { idx, row ->
                                val dur = (row.effectiveEnd(now) - row.start).coerceAtLeast(0L)
                                BasicComponent(
                                    title = "${TimeText.todayOrDate(row.start, now)}  ${TimeText.span(row.start, row.effectiveEnd(now), row.open())}",
                                    summary = "时长 ${TimeText.duration(dur)} · 点击为本次游玩写日记",
                                    onClick = {
                                        context.startActivity(
                                            Intent(context, DiaryActivity::class.java)
                                                .putExtra(DiaryActivity.EXTRA_PKG, pkg)
                                                .putExtra(DiaryActivity.EXTRA_SESSION_START, row.start)
                                                .putExtra(DiaryActivity.EXTRA_OPEN_EDITOR, true),
                                        )
                                    },
                                )
                                if (idx < minOf(15, d.recent.size) - 1) {
                                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                }
                            }
                        }
                    }
                }

                // 6. 追踪选项
                item(key = "track_opts") {
                    SmallTitle(text = "单游戏设置")
                    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                        SwitchPreference(
                            title = "暂停记录此游戏",
                            summary = "开启后后台服务将忽略该游戏的前台计时",
                            checked = noTrack,
                            onCheckedChange = { on ->
                                noTrack = on
                                Prefs.get().setNoTrack(pkg, on)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailMetric(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MiuixTheme.textStyles.subtitle,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
