package com.dsh.gamedock.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dsh.gamedock.core.ProcBridge
import com.dsh.gamedock.data.Db
import com.dsh.gamedock.data.Prefs
import com.dsh.gamedock.track.NewsAiSummarizer
import com.dsh.gamedock.ui.screens.NewsScreen
import com.dsh.gamedock.ui.theme.GameDockMiuixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

class NewsActivity : ComponentActivity() {
    companion object {
        @JvmStatic
        fun open(context: Context) {
            context.startActivity(Intent(context, NewsActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GameDockMiuixTheme {
                val backdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
                NewsScreen(
                    hostBackdrop = backdrop,
                    bottomBarClearance = PaddingValues(bottom = 16.dp),
                    refreshToken = 0,
                    onUnreadChanged = {},
                    showBackButton = true,
                    onBack = { finish() },
                )
            }
        }
    }
}

class NewsWebActivity : ComponentActivity() {
    companion object {
        @JvmField val EXTRA_GAME = "game"
        @JvmField val EXTRA_TITLE = "title"
        @JvmField val EXTRA_URL = "url"

        @JvmStatic
        fun open(context: Context, game: String?, title: String?, url: String) {
            context.startActivity(
                Intent(context, NewsWebActivity::class.java)
                    .putExtra(EXTRA_GAME, game ?: "")
                    .putExtra(EXTRA_TITLE, title ?: "")
                    .putExtra(EXTRA_URL, url),
            )
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val game = intent.getStringExtra(EXTRA_GAME).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifEmpty { game.ifEmpty { "资讯详情" } }
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        setContent {
            GameDockMiuixTheme {
                val backdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
                var webRef by remember { mutableStateOf<WebView?>(null) }
                var canGoBack by remember { mutableStateOf(false) }

                BackHandler(enabled = canGoBack) {
                    webRef?.goBack()
                }

                Scaffold(
                    topBar = {
                        GlassTopAppBar(
                            title = title,
                            largeTitle = title,
                            expandable = false,
                            backdrop = backdrop,
                            navigationIcon = {
                                GlassIconButton(onClick = { finish() }, modifier = Modifier.padding(start = 12.dp)) {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                        contentDescription = "返回",
                                        tint = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                            actions = {
                                if (url.isNotEmpty()) {
                                    GlassIconButton(
                                        onClick = {
                                            runCatching {
                                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            }.getOrNull()
                                        },
                                        modifier = Modifier.padding(end = 12.dp),
                                    ) {
                                        Icon(
                                            imageVector = MiuixIcons.Symbol.Link.toImageVector(),
                                            contentDescription = "外部浏览器打开",
                                            tint = MiuixTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(21.dp),
                                        )
                                    }
                                }
                            },
                        )
                    },
                ) { innerPadding ->
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .layerBackdrop(backdrop),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                        canGoBack = view?.canGoBack() == true
                                    }
                                }
                                webChromeClient = WebChromeClient()
                                if (url.isNotEmpty()) loadUrl(url)
                                webRef = this
                            }
                        },
                        onRelease = { view ->
                            view.stopLoading()
                            view.destroy()
                            webRef = null
                        },
                    )
                }
            }
        }
    }
}

class NewsSettingsActivity : ComponentActivity() {
    companion object {
        @JvmStatic
        fun open(context: Context) {
            context.startActivity(Intent(context, NewsSettingsActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GameDockMiuixTheme {
                NewsSettingsScreen(onBack = { finish() })
            }
        }
    }
}

@Composable
private fun NewsSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    val prefs = remember { Prefs.get() }

    var openBili by remember { mutableStateOf(prefs.newsOpenBili()) }
    var aiEnabled by remember { mutableStateOf(prefs.aiEnabled()) }
    var aiAuto by remember { mutableStateOf(prefs.aiAutoSummarize()) }
    var presetIdx by remember { mutableIntStateOf(0) }
    val baseUrlState = rememberTextFieldState(prefs.aiBaseUrl())
    val apiKeyState = rememberTextFieldState(prefs.aiApiKey())
    val modelState = rememberTextFieldState(prefs.aiModel())
    val promptState = rememberTextFieldState(prefs.aiPrompt().ifEmpty { NewsAiSummarizer.DEFAULT_PROMPT })
    var busy by remember { mutableStateOf(false) }

    val presetNames = remember { NewsAiSummarizer.PRESETS.map { it.name } }

    fun saveAiFields() {
        prefs.setAiBaseUrl(baseUrlState.text.toString().trim())
        prefs.setAiApiKey(apiKeyState.text.toString().trim())
        prefs.setAiModel(modelState.text.toString().trim())
        prefs.setAiPrompt(promptState.text.toString().trim())
    }

    // 离开页面或使用系统返回手势时自动保存当前输入
    DisposableEffect(Unit) {
        onDispose { saveAiFields() }
    }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "资讯与 AI 设置",
                largeTitle = "资讯与 AI 设置",
                backdrop = pageBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassIconButton(onClick = { saveAiFields(); onBack() }, modifier = Modifier.padding(start = 12.dp)) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                            contentDescription = "返回",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "general") {
                SmallTitle(text = "常规与来源")
                Card(modifier = Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "B 站视频优先拉起客户端",
                        summary = "优先使用 PiliPlus 或官方 B 站打开视频链接",
                        checked = openBili,
                        onCheckedChange = { openBili = it; prefs.setNewsOpenBili(it) },
                    )
                    ArrowPreference(
                        title = "B 站登录状态",
                        summary = if (prefs.biliCookie().isNotEmpty()) "已保存登录 Cookie，点击重新登录" else "未登录，点击前往 B 站网页登录",
                        onClick = { BiliLoginActivity.open(context) },
                    )
                }
            }

            item(key = "ai_cfg") {
                SmallTitle(text = "外接 OpenAI 兼容 AI 整理")
                Card(modifier = Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = "启用 AI 资讯整理",
                        summary = "使用自定义大模型提炼资讯标题与核心要点",
                        checked = aiEnabled,
                        onCheckedChange = { aiEnabled = it; prefs.setAiEnabled(it) },
                    )
                    SwitchPreference(
                        title = "抓取后自动整理",
                        checked = aiAuto,
                        onCheckedChange = { aiAuto = it; prefs.setAiAutoSummarize(it) },
                    )
                    OverlayDropdownPreference(
                        title = "快速填充预设服务商",
                        items = presetNames,
                        selectedIndex = presetIdx,
                        onSelectedIndexChange = { idx ->
                            presetIdx = idx
                            val p = NewsAiSummarizer.PRESETS[idx]
                            baseUrlState.edit { replace(0, length, p.baseUrl) }
                            modelState.edit { replace(0, length, p.model) }
                            saveAiFields()
                        },
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TextField(
                            state = baseUrlState,
                            label = "API Base URL (如 https://api.deepseek.com/v1)",
                            useLabelAsPlaceholder = true,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            state = apiKeyState,
                            label = "API Key (sk-...)",
                            useLabelAsPlaceholder = true,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            state = modelState,
                            label = "模型名称 (如 deepseek-chat)",
                            useLabelAsPlaceholder = true,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            state = promptState,
                            label = "系统提示词",
                            useLabelAsPlaceholder = true,
                            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(108.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                text = if (busy) "测试中..." else "保存并测试",
                                enabled = !busy,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = {
                                    saveAiFields()
                                    busy = true
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            NewsAiSummarizer.testConnection(
                                                prefs.aiBaseUrl(),
                                                prefs.aiApiKey(),
                                                prefs.aiModel(),
                                            )
                                        }
                                        busy = false
                                        Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = "清空 AI 缓存",
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { Db.get(context).clearNewsAi() }
                                        Toast.makeText(context, "已清空 AI 整理结果", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

class BiliLoginActivity : ComponentActivity() {
    companion object {
        @JvmStatic
        fun open(context: Context) {
            context.startActivity(Intent(context, BiliLoginActivity::class.java))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GameDockMiuixTheme {
                val backdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
                Scaffold(
                    topBar = {
                        GlassTopAppBar(
                            title = "登录 B 站",
                            largeTitle = "登录 B 站",
                            expandable = false,
                            backdrop = backdrop,
                            navigationIcon = {
                                GlassIconButton(onClick = { finish() }, modifier = Modifier.padding(start = 12.dp)) {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                        contentDescription = "返回",
                                        tint = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                        )
                    },
                ) { innerPadding ->
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .layerBackdrop(backdrop),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        val cm = CookieManager.getInstance()
                                        cm.flush()
                                        val cookie = cm.getCookie("https://www.bilibili.com").orEmpty()
                                        if (cookie.contains("SESSDATA=")) {
                                            Prefs.get().setBiliCookie(cookie)
                                            Toast.makeText(ctx, "B 站登录成功，已保存凭证", Toast.LENGTH_SHORT).show()
                                            finish()
                                        }
                                    }
                                }
                                loadUrl("https://passport.bilibili.com/h5-app/passport/login")
                            }
                        },
                        onRelease = { view ->
                            view.stopLoading()
                            view.destroy()
                        },
                    )
                }
            }
        }
    }
}

class SysProcActivity : ComponentActivity() {
    companion object {
        @JvmStatic
        fun open(context: Context) {
            context.startActivity(Intent(context, SysProcActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GameDockMiuixTheme {
                SysProcScreen(onBack = { finish() })
            }
        }
    }
}

@Composable
private fun SysProcScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    var snapshot by remember { mutableStateOf<ProcBridge.Snapshot?>(null) }

    suspend fun loadSnap() {
        snapshot = withContext(Dispatchers.IO) { ProcBridge.load(context) }
    }

    LaunchedEffect(Unit) { loadSnap() }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "系统进程探测",
                largeTitle = "系统进程探测",
                subtitle = snapshot?.let { "${it.sourceLabel()} · ${it.costMs}ms" }.orEmpty(),
                backdrop = pageBackdrop,
                progressiveBlur = true,
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassIconButton(onClick = onBack, modifier = Modifier.padding(start = 12.dp)) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                            contentDescription = "返回",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
                actions = {
                    GlassIconButton(
                        onClick = { scope.launch { loadSnap() } },
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                            contentDescription = "刷新",
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val s = snapshot
            item(key = "status") {
                Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                    Text(
                        text = when {
                            s == null -> "正在探测系统进程..."
                            s.available() -> "数据源：${s.sourceLabel()}（应用 ${s.appCount} · 系统 ${s.systemCount}）"
                            else -> "未获取到进程列表：${s.error.ifEmpty { "请先在设置开启 Root 增强或安装伴生模块" }}"
                        },
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
            if (s != null && s.list.isNotEmpty()) {
                item(key = "procs") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        s.list.take(80).forEachIndexed { idx, proc ->
                            val memText = if (proc.memKb > 0) " · ${proc.memKb / 1024} MB" else ""
                            val stateText = proc.stateLabel().takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
                            BasicComponent(
                                title = proc.name.ifEmpty { proc.pkg },
                                summary = "PID ${proc.pid} · UID ${proc.uid}$stateText$memText",
                            )
                            if (idx < minOf(80, s.list.size) - 1) {
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
