package com.dsh.gamedock.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.core.TimeText
import com.dsh.gamedock.data.Screenshots
import com.dsh.gamedock.ui.components.MiuixEmptyState
import com.dsh.gamedock.ui.components.ShotThumbImage
import com.dsh.gamedock.ui.theme.GameDockMiuixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.squircle.rememberSquircleShape
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

class GameScreenshotsActivity : ComponentActivity() {

    companion object {
        @JvmField val EXTRA_PKG: String = "pkg"
        private const val REQ_PERM = 601

        @JvmStatic
        fun open(context: Context, pkg: String?) {
            val intent = Intent(context, GameScreenshotsActivity::class.java)
            if (!pkg.isNullOrEmpty()) intent.putExtra(EXTRA_PKG, pkg)
            context.startActivity(intent)
        }
    }

    private var permTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialPkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        setContent {
            GameDockMiuixTheme {
                ScreenshotsScreen(
                    initialPkg = initialPkg,
                    permTick = permTick,
                    onRequestPermission = { Screenshots.request(this, REQ_PERM) },
                    onBack = { finish() },
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permTick++
    }
}

@Composable
private fun ScreenshotsScreen(
    initialPkg: String,
    permTick: Int,
    onRequestPermission: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    var hasPerm by remember { mutableStateOf(Screenshots.hasPermission(context)) }
    var groups by remember { mutableStateOf<List<Screenshots.Group>>(emptyList()) }
    var loadedOnce by remember { mutableStateOf(false) }
    var selectedPkg by remember { mutableStateOf(initialPkg) }
    var previewShot by remember { mutableStateOf<Screenshots.Shot?>(null) }
    var lastShot by remember { mutableStateOf<Screenshots.Shot?>(null) }

    suspend fun load(refresh: Boolean) {
        hasPerm = Screenshots.hasPermission(context)
        if (!hasPerm) {
            loadedOnce = true
            return
        }
        groups = withContext(Dispatchers.IO) { Screenshots.load(context, refresh) }
        loadedOnce = true
    }

    LaunchedEffect(permTick) { load(false) }

    val shownShots = remember(groups, selectedPkg) {
        if (selectedPkg.isEmpty()) groups.flatMap { it.shots }.sortedByDescending { it.date }
        else groups.firstOrNull { it.pkg == selectedPkg }?.shots.orEmpty()
    }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "游戏截图",
                largeTitle = "游戏截图",
                subtitle = if (shownShots.isNotEmpty()) "${shownShots.size} 张截图" else "",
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
                        onClick = { scope.launch { load(true) } },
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
                bottomContent = {
                    if (groups.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ShotFilterPill("全部", selectedPkg.isEmpty()) { selectedPkg = "" }
                            groups.forEach { grp ->
                                ShotFilterPill(
                                    label = "${grp.title} (${grp.shots.size})",
                                    selected = selectedPkg == grp.pkg,
                                ) { selectedPkg = if (selectedPkg == grp.pkg) "" else grp.pkg }
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop),
        ) {
            if (!hasPerm) {
                MiuixEmptyState(
                    icon = MiuixIcons.Symbol.Photos.toImageVector(),
                    title = "需要相册读取权限",
                    summary = "用于按游戏自动归类系统截屏与游戏保存的图片。",
                    actionLabel = "授予权限",
                    onAction = onRequestPermission,
                    modifier = Modifier.padding(top = innerPadding.calculateTopPadding() + 24.dp),
                )
            } else if (loadedOnce && shownShots.isEmpty()) {
                MiuixEmptyState(
                    icon = MiuixIcons.Symbol.Photos.toImageVector(),
                    title = "未发现游戏截图",
                    summary = "在游戏中截图后，点击右上角刷新即可按游戏自动归档。",
                    actionLabel = "重新扫描",
                    onAction = { scope.launch { load(true) } },
                    modifier = Modifier.padding(top = innerPadding.calculateTopPadding() + 24.dp),
                )
            } else {
                val cellShape = rememberSquircleShape(GlassShape(12.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp,
                        start = 12.dp,
                        end = 12.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(shownShots, key = { it.id }) { shot ->
                        ShotThumbImage(
                            shot = shot,
                            targetPx = 320,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(cellShape)
                                .clickable {
                                    lastShot = shot
                                    previewShot = shot
                                },
                        )
                    }
                }
            }
        }

        val displayShot = previewShot ?: lastShot
        GlassDialog(
            show = previewShot != null,
            backdrop = pageBackdrop,
            title = displayShot?.name ?: "截图预览",
            summary = displayShot?.let { "${it.width}×${it.height} · ${TimeText.bytes(it.size)} · ${TimeText.dateTime(it.date)}" },
            onDismissRequest = { previewShot = null },
        ) {
            if (displayShot != null) {
                val shape = rememberSquircleShape(GlassShape(14.dp))
                ShotThumbImage(
                    shot = displayShot,
                    targetPx = 1440,
                    full = true,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 360.dp)
                        .clip(shape),
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassDialogButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "image/*"
                                putExtra(Intent.EXTRA_STREAM, displayShot.uri())
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "分享截图")) }
                                .onFailure { Toast.makeText(context, "无法分享截图", Toast.LENGTH_SHORT).show() }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("分享", style = MiuixTheme.textStyles.button)
                    }
                    GlassDialogButton(
                        onClick = { previewShot = null },
                        role = GlassDialogButtonRole.Primary,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("关闭", style = MiuixTheme.textStyles.button)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShotFilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .squircleBackground(
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainer,
                cornerRadius = 18.dp,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
        )
    }
}
