package com.dsh.gamedock.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.App
import com.dsh.gamedock.data.Db
import com.dsh.gamedock.data.LibraryRepository
import com.dsh.gamedock.scan.GameScanner
import com.dsh.gamedock.track.HistorySyncer
import com.dsh.gamedock.track.NewsFetcher
import com.dsh.gamedock.track.Recorder
import com.dsh.gamedock.track.StoreUpdateChecker
import com.dsh.gamedock.track.UpdateCenter
import com.dsh.gamedock.track.UsageAccess
import com.dsh.gamedock.ui.screens.LibraryScreen
import com.dsh.gamedock.ui.screens.NewsScreen
import com.dsh.gamedock.ui.screens.SettingsScreen
import com.dsh.gamedock.ui.screens.StatsScreen
import com.dsh.gamedock.ui.theme.GameDockMiuixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Book
import top.yukonga.miuix.kmp.icon.symbol.Clock
import top.yukonga.miuix.kmp.icon.symbol.GameConsole
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MainActivity : ComponentActivity() {

    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GameDockMiuixTheme {
                GameDockMainHost(
                    resumeTick = resumeTick,
                    onRequestStartupWork = { runStartupWork() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        App.ensureTrackingService(this)
        resumeTick++
    }

    private suspend fun runStartupWork() {
        withContext(Dispatchers.IO) {
            val ctx = applicationContext
            val repo = LibraryRepository.get(ctx)
            if (repo.gameCount() == 0) {
                runCatching { repo.applyScan(GameScanner(ctx).scan()) }.getOrNull()
            }
            if (UsageAccess.has(ctx)) {
                runCatching { HistorySyncer.sync(ctx, 7) }.getOrNull()
            }
            runCatching { UpdateCenter.checkInstalled(ctx, false) }.getOrNull()
            runCatching { StoreUpdateChecker.check(ctx, false) }.getOrNull()
            runCatching { NewsFetcher.maybeRefresh(ctx) }.getOrNull()
        }
    }
}

@Composable
private fun GameDockMainHost(
    resumeTick: Int,
    onRequestStartupWork: suspend () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var scrollTopTick by remember { mutableIntStateOf(0) }
    var unreadNews by remember { mutableIntStateOf(0) }
    var startupDone by remember { mutableStateOf(false) }

    val hostBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    // 监听实时游玩状态与后台资讯抓取广播，立即更新页面与未读角标
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                scope.launch {
                    unreadNews = withContext(Dispatchers.IO) {
                        runCatching { Db.get(context).unreadNews() }.getOrDefault(0)
                    }
                    refreshToken++
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Recorder.ACTION_ACTIVE)
            addAction("com.dsh.gamedock.action.NEWS_UPDATED")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(Unit) {
        if (!startupDone) {
            startupDone = true
            onRequestStartupWork()
            unreadNews = withContext(Dispatchers.IO) { runCatching { Db.get(context).unreadNews() }.getOrDefault(0) }
            refreshToken++
        }
    }

    LaunchedEffect(resumeTick) {
        if (resumeTick > 0) {
            unreadNews = withContext(Dispatchers.IO) { runCatching { Db.get(context).unreadNews() }.getOrDefault(0) }
            refreshToken++
        }
    }

    val navItems = remember(unreadNews) {
        listOf(
            GlassNavigationItem(
                icon = MiuixIcons.Symbol.GameConsole.toImageVector(),
                label = "游戏库",
            ),
            GlassNavigationItem(
                icon = MiuixIcons.Symbol.Clock.toImageVector(),
                label = "统计",
            ),
            GlassNavigationItem(
                icon = MiuixIcons.Symbol.Book.toImageVector(),
                label = "资讯",
                badge = if (unreadNews > 0) {
                    {
                        val badgeText = if (unreadNews > 99) "99+" else "$unreadNews"
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                                .squircleBackground(
                                    color = MiuixTheme.colorScheme.primary,
                                    cornerRadius = 8.dp,
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = badgeText,
                                color = Color.White,
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                } else null,
            ),
            GlassNavigationItem(
                icon = MiuixIcons.Symbol.Settings.toImageVector(),
                label = "设置",
            ),
        )
    }

    Scaffold(
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val maxBarWidth = GlassNavigationBarDefaults.maxWidth(navItems.size)
                GlassNavigationBar(
                    modifier = Modifier.widthIn(max = maxBarWidth),
                    items = navItems,
                    selectedIndex = selectedTab,
                    onSelect = { idx ->
                        if (idx == selectedTab) scrollTopTick++
                        else selectedTab = idx
                    },
                    backdrop = hostBackdrop,
                    capsuleMaxWidth = maxBarWidth,
                    selectedColor = MiuixTheme.colorScheme.primary,
                    unselectedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        },
    ) { scaffoldPadding ->
        val bottomClearance = PaddingValues(bottom = scaffoldPadding.calculateBottomPadding() + 8.dp)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(hostBackdrop),
        ) {
            Crossfade(
                targetState = selectedTab,
                animationSpec = tween(160),
                label = "main_tab",
            ) { tab ->
                when (tab) {
                    0 -> LibraryScreen(
                        hostBackdrop = hostBackdrop,
                        bottomBarClearance = bottomClearance,
                        refreshToken = refreshToken,
                        scrollTopTick = scrollTopTick,
                        onDataChanged = { refreshToken++ },
                    )
                    1 -> StatsScreen(
                        bottomBarClearance = bottomClearance,
                        refreshToken = refreshToken,
                        scrollTopTick = scrollTopTick,
                        onDataChanged = { refreshToken++ },
                    )
                    2 -> NewsScreen(
                        hostBackdrop = hostBackdrop,
                        bottomBarClearance = bottomClearance,
                        refreshToken = refreshToken,
                        scrollTopTick = scrollTopTick,
                        onUnreadChanged = {
                            scope.launch {
                                unreadNews = withContext(Dispatchers.IO) {
                                    runCatching { Db.get(context).unreadNews() }.getOrDefault(0)
                                }
                            }
                        },
                    )
                    else -> SettingsScreen(
                        hostBackdrop = hostBackdrop,
                        bottomBarClearance = bottomClearance,
                        refreshToken = refreshToken,
                        scrollTopTick = scrollTopTick,
                        onDataChanged = { refreshToken++ },
                    )
                }
            }
        }
    }
}
