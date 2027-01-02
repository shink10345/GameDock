package com.dsh.gamedock.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.dsh.gamedock.core.Changelog
import com.dsh.gamedock.core.GithubUpdates
import com.dsh.gamedock.ui.components.AppIconImage
import com.dsh.gamedock.ui.components.MiuixPillBadge
import com.dsh.gamedock.ui.theme.GameDockMiuixTheme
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
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * 独立的 Miuix「系统」页：集中展示当前版本、运行环境、Miuix 专属更新检查、
 * GitHub 仓库与双版本下载链接以及完整更新历史。
 */
class SystemActivity : ComponentActivity() {
    companion object {
        @JvmStatic
        fun open(context: Context) {
            context.startActivity(Intent(context, SystemActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GameDockMiuixTheme {
                SystemInfoScreen(onBack = { finish() })
            }
        }
    }
}

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: GithubUpdates.Release) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

@Composable
private fun SystemInfoScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    val versionName = remember { GithubUpdates.currentVersion(context) }
    val versionCode = remember { GithubUpdates.currentVersionCode(context) }
    val entries = remember { Changelog.all() }
    var updateState by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }

    fun checkUpdate() {
        if (updateState is UpdateState.Checking) return
        updateState = UpdateState.Checking
        GithubUpdates.check(context) { rel, err ->
            updateState = when {
                err != null -> UpdateState.Failed(err)
                rel != null -> UpdateState.Available(rel)
                else -> UpdateState.UpToDate
            }
            if (err != null) {
                Toast.makeText(context, "检查更新失败：$err", Toast.LENGTH_SHORT).show()
            } else if (rel == null) {
                Toast.makeText(context, "当前已是最新 Miuix 版本", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "系统",
                largeTitle = "系统",
                subtitle = "游迹 Miuix · v$versionName",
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
                        onClick = { checkUpdate() },
                        modifier = Modifier.padding(end = 12.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                            contentDescription = "检查更新",
                            tint = if (updateState is UpdateState.Checking) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.size(21.dp),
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
                bottom = innerPadding.calculateBottomPadding() + 32.dp,
                start = 12.dp,
                end = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. HyperOS 风格当前版本与系统参数卡
            item(key = "hero_system") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    insideMargin = PaddingValues(18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIconImage(
                            pkg = context.packageName,
                            title = "游迹",
                            size = 64.dp,
                            cornerRadius = 16.dp,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "游迹 Miuix",
                                style = MiuixTheme.textStyles.title2,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiuixPillBadge(text = "v$versionName")
                                MiuixPillBadge(
                                    text = "Build $versionCode",
                                    containerColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                MiuixPillBadge(
                                    text = "Miuix 0.9.5-rc08",
                                    containerColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .squircleBackground(
                                color = MiuixTheme.colorScheme.surfaceContainerHigh,
                                cornerRadius = 14.dp,
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SystemSpecRow("版本通道", "Miuix 正式版（独立包名）")
                        SystemSpecRow("应用包名", context.packageName)
                        SystemSpecRow("运行环境", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        SystemSpecRow("当前设备", "${Build.MANUFACTURER} ${Build.MODEL}")
                    }
                }
            }

            // 2. 更新检查卡片
            item(key = "update_section") {
                SmallTitle(text = "软件更新")
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    insideMargin = PaddingValues(16.dp),
                ) {
                    val state = updateState
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (state) {
                                    UpdateState.Idle -> "当前版本 v$versionName"
                                    UpdateState.Checking -> "正在检查 Miuix 版更新..."
                                    UpdateState.UpToDate -> "已是最新 Miuix 版本"
                                    is UpdateState.Available -> "发现新版本 v${state.release.version}"
                                    is UpdateState.Failed -> "检查更新失败"
                                },
                                style = MiuixTheme.textStyles.title4,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when (state) {
                                    UpdateState.Idle -> "仅检测仓库内 Miuix 版（miuix-v*）发布通道，不与原生主题版混用。"
                                    UpdateState.Checking -> "正在连接 GitHub Releases API..."
                                    UpdateState.UpToDate -> "当前安装的 v$versionName 已是仓库最新 Miuix 正式版。"
                                    is UpdateState.Available -> "标签 ${state.release.tagName} 已发布，点击下方按钮前往下载安装。"
                                    is UpdateState.Failed -> "错误：${state.reason}，请检查网络或直接打开 Releases 页面。"
                                },
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        if (state is UpdateState.UpToDate) {
                            Spacer(Modifier.width(8.dp))
                            MiuixPillBadge(
                                text = "最新",
                                containerColor = Color(0xFF1F9D45).copy(alpha = 0.14f),
                                contentColor = Color(0xFF1F9D45),
                            )
                        } else if (state is UpdateState.Available) {
                            Spacer(Modifier.width(8.dp))
                            MiuixPillBadge(text = "可更新")
                        }
                    }

                    if (state is UpdateState.Available && state.release.body.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = state.release.body.trim().take(360),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .squircleBackground(
                                    color = MiuixTheme.colorScheme.surfaceContainerHigh,
                                    cornerRadius = 12.dp,
                                )
                                .padding(12.dp),
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            text = if (state is UpdateState.Checking) "检查中..." else "检查更新",
                            enabled = state !is UpdateState.Checking,
                            colors = if (state is UpdateState.Available) {
                                ButtonDefaults.textButtonColors()
                            } else {
                                ButtonDefaults.textButtonColorsPrimary()
                            },
                            onClick = { checkUpdate() },
                            modifier = Modifier.weight(1f),
                        )
                        if (state is UpdateState.Available) {
                            TextButton(
                                text = "下载 v${state.release.version}",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = {
                                    val target = state.release.apkUrl.ifEmpty { state.release.url }
                                    GithubUpdates.openUrl(context, target)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            TextButton(
                                text = "全部版本",
                                onClick = { GithubUpdates.openUrl(context, GithubUpdates.RELEASES_URL) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 3. GitHub 与双版本仓库链接
            item(key = "github_section") {
                SmallTitle(text = "GitHub 与仓库下载")
                Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                    ArrowPreference(
                        title = "GitHub 仓库主页",
                        summary = "shink10345/GameDock · 查看源码与双版本说明",
                        onClick = { GithubUpdates.openUrl(context, GithubUpdates.REPO_URL) },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ArrowPreference(
                        title = "Releases 双版本下载中心",
                        summary = "同一仓库提供「原生主题版」与「Miuix 版」安装包",
                        onClick = { GithubUpdates.openUrl(context, GithubUpdates.RELEASES_URL) },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ArrowPreference(
                        title = "反馈问题与建议",
                        summary = "前往 GitHub Issues 提交 Bug 或功能想法",
                        onClick = { GithubUpdates.openUrl(context, GithubUpdates.ISSUES_URL) },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    ArrowPreference(
                        title = "Miuix 开源界面库",
                        summary = "compose-miuix-ui/miuix · Apache-2.0",
                        onClick = { GithubUpdates.openUrl(context, GithubUpdates.MIUIX_UPSTREAM_URL) },
                    )
                }
            }

            // 4. 更新历史（从 1.0.0 起算）
            item(key = "changelog_title") {
                SmallTitle(text = "更新历史")
            }
            items(entries, key = { "${it.version}_${it.code}" }) { entry ->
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
                            text = "v${entry.version}",
                            style = MiuixTheme.textStyles.title4,
                            color = MiuixTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Build ${entry.code} · ${entry.date}",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        entry.changes.forEach { line ->
                            Text(
                                text = "• $line",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
