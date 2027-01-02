package com.dsh.gamedock.ui.screens

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import com.dsh.gamedock.core.StatRange
import com.dsh.gamedock.core.Stats
import com.dsh.gamedock.core.TimeText
import com.dsh.gamedock.data.LibraryRepository
import com.dsh.gamedock.track.HistorySyncer
import com.dsh.gamedock.track.UsageAccess
import com.dsh.gamedock.ui.DetailActivity
import com.dsh.gamedock.ui.components.AppIconImage
import com.dsh.gamedock.ui.components.MiuixEmptyState
import com.dsh.gamedock.ui.components.MiuixPillBadge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Clock
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.math.abs

private val RANGES = StatRange.entries

data class StatsUiState(
    val stats: Stats? = null,
    val heatmapDays: LongArray = LongArray(0),
    val monthlyTotals: LongArray = LongArray(0),
)

@Composable
fun StatsScreen(
    bottomBarClearance: PaddingValues,
    refreshToken: Int,
    onDataChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    var rangeIdx by remember { mutableIntStateOf(1) } // 默认「本周」
    var state by remember { mutableStateOf(StatsUiState()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var selectedBarIdx by remember { mutableIntStateOf(-1) }
    var showMonthly by remember { mutableStateOf(false) }

    suspend fun loadStats(idx: Int) {
        val range = RANGES.getOrElse(idx) { StatRange.WEEK }
        val loaded = withContext(Dispatchers.IO) {
            val repo = LibraryRepository.get(context)
            val now = System.currentTimeMillis()
            StatsUiState(
                stats = repo.stats(range),
                heatmapDays = repo.dailyTotals(16, now),
                monthlyTotals = repo.monthlyTotals(6, now),
            )
        }
        state = loaded
        selectedBarIdx = -1
    }

    LaunchedEffect(rangeIdx, refreshToken) {
        loadStats(rangeIdx)
    }

    fun syncAndReload() {
        if (isRefreshing) return
        isRefreshing = true
        scope.launch {
            val synced = withContext(Dispatchers.IO) {
                if (UsageAccess.has(context)) HistorySyncer.sync(context, 7) else 0
            }
            loadStats(rangeIdx)
            onDataChanged()
            isRefreshing = false
            Toast.makeText(
                context,
                if (synced > 0) "已同步 $synced 条游玩记录" else "统计数据已是最新",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val rangeTabs = remember { RANGES.map { it.label } }
    val stats = state.stats

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "统计",
                largeTitle = "统计",
                subtitle = stats?.frame?.span.orEmpty(),
                backdrop = pageBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
                actions = {
                    GlassIconButton(
                        onClick = { syncAndReload() },
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                            contentDescription = "同步记录",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
                bottomContent = {
                    GlassSegmentedTabRow(
                        tabs = rangeTabs,
                        selectedIndex = rangeIdx,
                        onSelect = { rangeIdx = it },
                        backdrop = pageBackdrop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 10.dp),
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = { syncAndReload() },
            contentPadding = innerPadding,
            topAppBarScrollBehavior = scrollBehavior,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop),
        ) {
            LazyColumn(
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
                if (stats == null || (stats.totalMs <= 0L && stats.games.isEmpty())) {
                    item(key = "empty_stats") {
                        MiuixEmptyState(
                            icon = MiuixIcons.Symbol.Clock.toImageVector(),
                            title = "${RANGES[rangeIdx].label}暂无游玩记录",
                            summary = "游玩游戏后将自动统计时长、活跃热力图与时段分布，也可以下拉同步系统历史。",
                            actionLabel = "立即同步",
                            onAction = { syncAndReload() },
                        )
                    }
                } else {
                    // 1. 总览数据卡
                    item(key = "overview_card") {
                        StatsOverviewCard(stats = stats)
                    }

                    // 2. 分段柱状趋势图
                    if (stats.buckets.isNotEmpty() && stats.frame != null) {
                        item(key = "trend_chart") {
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
                                        text = "${stats.frame.range.label}时长分布",
                                        style = MiuixTheme.textStyles.title4,
                                        color = MiuixTheme.colorScheme.onSurface,
                                    )
                                    val tipText = if (selectedBarIdx in stats.buckets.indices) {
                                        val lbl = stats.frame.labels.getOrNull(selectedBarIdx).orEmpty()
                                        "$lbl · ${TimeText.duration(stats.buckets[selectedBarIdx])}"
                                    } else {
                                        "日均 ${TimeText.duration(stats.averagePerActiveDay())}"
                                    }
                                    MiuixPillBadge(text = tipText)
                                }
                                Spacer(Modifier.height(16.dp))
                                MiuixBarChart(
                                    values = stats.buckets,
                                    labels = stats.frame.labels,
                                    selectedIndex = selectedBarIdx,
                                    onSelect = { selectedBarIdx = if (selectedBarIdx == it) -1 else it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(148.dp),
                                )
                            }
                        }
                    }

                    // 3. 活跃热力图 / 近 6 月趋势切换卡
                    item(key = "heatmap_card") {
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
                                    text = if (showMonthly) "近 6 月游玩趋势" else "近 16 周活跃热力",
                                    style = MiuixTheme.textStyles.title4,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                MiuixPillBadge(
                                    text = if (showMonthly) "切回热力图" else "月度趋势",
                                    modifier = Modifier.clickable { showMonthly = !showMonthly },
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            if (showMonthly) {
                                val mLabels = Array(state.monthlyTotals.size) { i ->
                                    if (i == state.monthlyTotals.lastIndex) "本月" else "${state.monthlyTotals.size - 1 - i}月前"
                                }
                                MiuixBarChart(
                                    values = state.monthlyTotals,
                                    labels = mLabels,
                                    selectedIndex = -1,
                                    onSelect = {},
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(132.dp),
                                )
                            } else {
                                MiuixHeatmap(
                                    dailyMs = state.heatmapDays,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(104.dp),
                                )
                            }
                        }
                    }

                    // 4. 24 小时活跃时段
                    if (stats.hourBuckets.any { it > 0L }) {
                        item(key = "hour_card") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 20.dp,
                                insideMargin = PaddingValues(16.dp),
                            ) {
                                Text(
                                    text = "24 小时活跃时段",
                                    style = MiuixTheme.textStyles.title4,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(14.dp))
                                val hourLabels = Array(24) { h ->
                                    if (h % 6 == 0) "${h}时" else ""
                                }
                                MiuixBarChart(
                                    values = stats.hourBuckets,
                                    labels = hourLabels,
                                    selectedIndex = -1,
                                    onSelect = {},
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(104.dp),
                                )
                            }
                        }
                    }

                    // 5. 游戏时长排行
                    if (stats.games.isNotEmpty()) {
                        item(key = "rank_title") {
                            SmallTitle(
                                text = "游戏排行（${stats.games.size}）",
                                insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        item(key = "rank_card") {
                            val maxMs = stats.games.maxOf { it.totalMs }.coerceAtLeast(1L)
                            Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                                stats.games.forEachIndexed { idx, gs ->
                                    val share = (gs.totalMs.toFloat() / maxMs.toFloat()).coerceIn(0.04f, 1f)
                                    val pct = if (stats.totalMs > 0) (gs.totalMs * 100f / stats.totalMs) else 0f
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { DetailActivity.open(context, gs.game.pkg) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MiuixTheme.textStyles.subtitle,
                                            color = if (idx < 3) MiuixTheme.colorScheme.primary
                                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            modifier = Modifier.width(22.dp),
                                        )
                                        AppIconImage(
                                            pkg = gs.game.pkg,
                                            title = gs.game.title,
                                            size = 40.dp,
                                            cornerRadius = 10.dp,
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = gs.game.title,
                                                    style = MiuixTheme.textStyles.headline2,
                                                    fontSize = 14.5.sp,
                                                    color = MiuixTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = TimeText.duration(gs.totalMs),
                                                    style = MiuixTheme.textStyles.subtitle,
                                                    color = MiuixTheme.colorScheme.onSurface,
                                                )
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            val primaryColor = MiuixTheme.colorScheme.primary
                                            val trackColor = MiuixTheme.colorScheme.surfaceContainerHigh
                                            Canvas(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp),
                                            ) {
                                                val r = CornerRadius(size.height / 2f)
                                                drawRoundRect(trackColor, cornerRadius = r)
                                                drawRoundRect(
                                                    color = primaryColor,
                                                    size = Size(size.width * share, size.height),
                                                    cornerRadius = r,
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = "${gs.launches} 次启动 · 占比 ${String.format("%.1f", pct)}%",
                                                fontSize = 11.sp,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        }
                                    }
                                    if (idx < stats.games.lastIndex) {
                                        HorizontalDivider(modifier = Modifier.padding(start = 74.dp, end = 16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsOverviewCard(stats: Stats) {
    val deltaMs = stats.totalMs - stats.previousTotalMs
    val hasPrev = stats.previousTotalMs > 0L
    val deltaText = when {
        !hasPrev -> null
        deltaMs > 0 -> "较上期 +${TimeText.compact(deltaMs)}"
        deltaMs < 0 -> "较上期 -${TimeText.compact(abs(deltaMs))}"
        else -> "与上期持平"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        insideMargin = PaddingValues(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${stats.frame?.range?.label.orEmpty()}总游玩时长",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (deltaText != null) {
                val up = deltaMs >= 0
                MiuixPillBadge(
                    text = deltaText,
                    containerColor = (if (up) MiuixTheme.colorScheme.primary else Color(0xFF1F9D45)).copy(alpha = 0.14f),
                    contentColor = if (up) MiuixTheme.colorScheme.primary else Color(0xFF1F9D45),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = TimeText.duration(stats.totalMs),
            style = MiuixTheme.textStyles.title1,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .squircleBackground(
                    color = MiuixTheme.colorScheme.surfaceContainerHigh,
                    cornerRadius = 14.dp,
                )
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            OverviewCell("${stats.launches}", "启动次数", Modifier.weight(1f))
            OverviewCell("${stats.activeDays} 天", "活跃天数", Modifier.weight(1f))
            OverviewCell("${stats.currentStreak} 天", "连续游玩", Modifier.weight(1f))
            OverviewCell(TimeText.compact(stats.longestSessionMs), "单次最长", Modifier.weight(1f))
        }

        val top = stats.top()
        if (top != null) {
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MiuixPillBadge(text = "最常玩")
                Text(
                    text = "${top.game.title} · ${TimeText.duration(top.totalMs)}",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun OverviewCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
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
private fun MiuixBarChart(
    values: LongArray,
    labels: Array<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    val subtle = MiuixTheme.colorScheme.primary.copy(alpha = 0.28f)
    val track = MiuixTheme.colorScheme.surfaceContainerHigh
    val labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val maxVal = remember(values) { values.maxOrNull()?.coerceAtLeast(1L) ?: 1L }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(values) {
                    detectTapGestures { offset ->
                        if (values.isNotEmpty() && size.width > 0) {
                            val idx = ((offset.x / size.width) * values.size).toInt()
                                .coerceIn(0, values.lastIndex)
                            onSelect(idx)
                        }
                    }
                },
        ) {
            val n = values.size.coerceAtLeast(1)
            val slotW = size.width / n
            val barW = (slotW * 0.56f).coerceIn(4.dp.toPx(), 24.dp.toPx())
            val r = CornerRadius(barW / 2f)
            for (i in 0 until n) {
                val x = slotW * i + (slotW - barW) / 2f
                val frac = (values[i].toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                drawRoundRect(
                    color = track,
                    topLeft = Offset(x, 0f),
                    size = Size(barW, size.height),
                    cornerRadius = r,
                )
                if (values[i] > 0L) {
                    val h = (size.height * frac).coerceAtLeast(barW)
                    val color = if (selectedIndex < 0 || selectedIndex == i) primary else subtle
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, size.height - h),
                        size = Size(barW, h),
                        cornerRadius = r,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            val step = if (labels.size > 10) (labels.size / 5).coerceAtLeast(1) else 1
            labels.forEachIndexed { idx, txt ->
                val show = txt.isNotEmpty() && (idx % step == 0 || idx == labels.lastIndex)
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (show) {
                        Text(
                            text = txt,
                            fontSize = 10.sp,
                            color = labelColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixHeatmap(dailyMs: LongArray, modifier: Modifier = Modifier) {
    val primary = MiuixTheme.colorScheme.primary
    val empty = MiuixTheme.colorScheme.surfaceContainerHigh
    val maxVal = remember(dailyMs) { dailyMs.maxOrNull()?.coerceAtLeast(1L) ?: 1L }

    Canvas(modifier = modifier) {
        val total = dailyMs.size
        if (total == 0) return@Canvas
        val cols = ((total + 6) / 7).coerceAtLeast(1)
        val rows = 7
        val gap = 3.dp.toPx()
        val cellW = (size.width - gap * (cols - 1)) / cols
        val cellH = (size.height - gap * (rows - 1)) / rows
        val cell = minOf(cellW, cellH).coerceAtLeast(4f)
        val xOff = (size.width - (cell * cols + gap * (cols - 1))) / 2f
        val yOff = (size.height - (cell * rows + gap * (rows - 1))) / 2f
        val cr = CornerRadius(cell * 0.28f)

        for (idx in 0 until total) {
            val col = idx / 7
            val row = idx % 7
            val v = dailyMs[idx]
            val c = when {
                v <= 0L -> empty
                else -> {
                    val ratio = (v.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    primary.copy(alpha = 0.24f + ratio * 0.76f)
                }
            }
            drawRoundRect(
                color = c,
                topLeft = Offset(xOff + col * (cell + gap), yOff + row * (cell + gap)),
                size = Size(cell, cell),
                cornerRadius = cr,
            )
        }
    }
}
