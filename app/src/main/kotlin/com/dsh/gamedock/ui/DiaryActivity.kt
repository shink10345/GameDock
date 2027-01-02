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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.core.DiaryEntry
import com.dsh.gamedock.core.Game
import com.dsh.gamedock.core.TimeText
import com.dsh.gamedock.data.Db
import com.dsh.gamedock.data.LibraryRepository
import com.dsh.gamedock.ui.components.AppIconImage
import com.dsh.gamedock.ui.components.MiuixEmptyState
import com.dsh.gamedock.ui.theme.GameDockMiuixTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

class DiaryActivity : ComponentActivity() {

    companion object {
        @JvmField val EXTRA_PKG: String = "pkg"
        @JvmField val EXTRA_SESSION_START: String = "session_start"
        @JvmField val EXTRA_OPEN_EDITOR: String = "open_editor"

        @JvmStatic
        fun open(context: Context, pkg: String?) {
            val intent = Intent(context, DiaryActivity::class.java)
            if (!pkg.isNullOrEmpty()) intent.putExtra(EXTRA_PKG, pkg)
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        val sessionStart = intent.getLongExtra(EXTRA_SESSION_START, 0L)
        val openEditor = intent.getBooleanExtra(EXTRA_OPEN_EDITOR, false)
        setContent {
            GameDockMiuixTheme {
                DiaryScreen(
                    filterPkg = pkg,
                    initialSessionStart = sessionStart,
                    initialOpenEditor = openEditor,
                    onBack = { finish() },
                )
            }
        }
    }
}

private data class DiaryEditorTarget(
    val pkg: String,
    val title: String,
    val sessionStart: Long,
    val existingBody: String,
    val isExisting: Boolean,
)

@Composable
private fun DiaryScreen(
    filterPkg: String,
    initialSessionStart: Long,
    initialOpenEditor: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val pageBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)

    var entries by remember { mutableStateOf<List<DiaryEntry>>(emptyList()) }
    var gameMap by remember { mutableStateOf<Map<String, Game>>(emptyMap()) }
    var selectableGames by remember { mutableStateOf<List<Game>>(emptyList()) }
    var loadedOnce by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<DiaryEditorTarget?>(null) }
    var lastEditor by remember { mutableStateOf<DiaryEditorTarget?>(null) }

    suspend fun reload() {
        val loaded = withContext(Dispatchers.IO) {
            val repo = LibraryRepository.get(context)
            val map = repo.gameMap()
            val visible = repo.visibleGames(0, repo.playTotals())
            val list = if (filterPkg.isNotEmpty()) {
                Db.get(context).diaryEntries(filterPkg)
            } else {
                map.keys.flatMap { p -> Db.get(context).diaryEntries(p) }
                    .sortedByDescending { it.sessionStart }
            }
            Triple(map, visible, list)
        }
        gameMap = loaded.first
        selectableGames = loaded.second
        entries = loaded.third
        loadedOnce = true
    }

    LaunchedEffect(Unit) {
        reload()
        if (initialOpenEditor && filterPkg.isNotEmpty()) {
            val ts = if (initialSessionStart > 0L) initialSessionStart else System.currentTimeMillis()
            val existing = withContext(Dispatchers.IO) { Db.get(context).diaryEntry(filterPkg, ts) }
            val t = DiaryEditorTarget(
                pkg = filterPkg,
                title = gameMap[filterPkg]?.title ?: filterPkg,
                sessionStart = ts,
                existingBody = existing?.body.orEmpty(),
                isExisting = existing != null,
            )
            lastEditor = t
            editor = t
        }
    }

    val headerTitle = if (filterPkg.isNotEmpty()) "${gameMap[filterPkg]?.title ?: "游戏"} · 日记" else "游戏日记"

    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = headerTitle,
                largeTitle = headerTitle,
                subtitle = if (entries.isNotEmpty()) "共 ${entries.size} 篇记录" else "",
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
                    val targetPkg = filterPkg.ifEmpty { selectableGames.firstOrNull()?.pkg ?: gameMap.keys.firstOrNull().orEmpty() }
                    if (targetPkg.isNotEmpty()) {
                        GlassIconButton(
                            onClick = {
                                val t = DiaryEditorTarget(
                                    pkg = targetPkg,
                                    title = gameMap[targetPkg]?.title ?: targetPkg,
                                    sessionStart = System.currentTimeMillis(),
                                    existingBody = "",
                                    isExisting = false,
                                )
                                lastEditor = t
                                editor = t
                            },
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Add.toImageVector(),
                                contentDescription = "写日记",
                                tint = MiuixTheme.colorScheme.onSurface,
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loadedOnce && entries.isEmpty()) {
                item(key = "empty") {
                    MiuixEmptyState(
                        icon = MiuixIcons.Symbol.Notes.toImageVector(),
                        title = "还没有游戏日记",
                        summary = "记录每次通关瞬间、抽卡欧气或开黑趣事，点击右上角即可写下第一篇。",
                    )
                }
            } else {
                items(entries, key = { "${it.pkg}_${it.sessionStart}" }) { entry ->
                    val g = gameMap[entry.pkg]
                    val title = g?.title ?: entry.pkg
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val t = DiaryEditorTarget(
                                    pkg = entry.pkg,
                                    title = title,
                                    sessionStart = entry.sessionStart,
                                    existingBody = entry.body,
                                    isExisting = true,
                                )
                                lastEditor = t
                                editor = t
                            },
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIconImage(pkg = entry.pkg, title = title, size = 32.dp, cornerRadius = 8.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MiuixTheme.textStyles.subtitle,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = TimeText.dateTime(entry.sessionStart),
                                    fontSize = 11.5.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = entry.body,
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        val currentEditor = editor ?: lastEditor
        if (currentEditor != null) {
            DiaryEditorGlassDialog(
                show = editor != null,
                target = currentEditor,
                allowPickGame = filterPkg.isEmpty() && !currentEditor.isExisting && selectableGames.size > 1,
                games = selectableGames,
                backdrop = pageBackdrop,
                onDismiss = { editor = null },
                onSave = { savePkg, body ->
                    editor = null
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            Db.get(context).upsertDiaryEntry(savePkg, currentEditor.sessionStart, body, now)
                        }
                        reload()
                        Toast.makeText(context, "日记已保存", Toast.LENGTH_SHORT).show()
                    }
                },
                onDelete = {
                    editor = null
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            Db.get(context).deleteDiaryEntry(currentEditor.pkg, currentEditor.sessionStart)
                        }
                        reload()
                        Toast.makeText(context, "日记已删除", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }
}

@Composable
private fun DiaryEditorGlassDialog(
    show: Boolean,
    target: DiaryEditorTarget,
    allowPickGame: Boolean,
    games: List<Game>,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onDelete: () -> Unit,
) {
    val bodyState = rememberTextFieldState(target.existingBody)
    var pickedPkg by remember(target.pkg, target.sessionStart) { mutableStateOf(target.pkg) }
    val pickedTitle = remember(pickedPkg, games, target.title) {
        games.firstOrNull { it.pkg == pickedPkg }?.title ?: target.title
    }

    LaunchedEffect(target.pkg, target.sessionStart, target.existingBody) {
        bodyState.edit { replace(0, length, target.existingBody) }
        pickedPkg = target.pkg
    }

    GlassDialog(
        show = show,
        backdrop = backdrop,
        title = pickedTitle,
        summary = TimeText.dateTime(target.sessionStart),
        onDismissRequest = onDismiss,
    ) {
        if (allowPickGame) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                games.take(12).forEach { g ->
                    val selected = g.pkg == pickedPkg
                    Box(
                        modifier = Modifier
                            .squircleBackground(
                                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainerHigh,
                                cornerRadius = 14.dp,
                            )
                            .clickable { pickedPkg = g.pkg }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = g.title,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        GlassTextField(
            state = bodyState,
            label = "写下这次游玩的想法或瞬间...",
            useLabelAsPlaceholder = true,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4, maxHeightInLines = 8),
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (target.isExisting) {
                GlassDialogButton(
                    onClick = onDelete,
                    role = GlassDialogButtonRole.Destructive,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("删除", style = MiuixTheme.textStyles.button)
                }
            } else {
                GlassDialogButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("取消", style = MiuixTheme.textStyles.button)
                }
            }
            GlassDialogButton(
                onClick = {
                    val txt = bodyState.text.toString().trim()
                    if (txt.isNotEmpty()) onSave(pickedPkg, txt) else onDismiss()
                },
                role = GlassDialogButtonRole.Primary,
                modifier = Modifier.weight(1f),
            ) {
                Text("保存", style = MiuixTheme.textStyles.button)
            }
        }
    }
}
