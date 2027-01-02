package com.dsh.gamedock.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.gamedock.data.LibraryRepository
import com.dsh.gamedock.data.Prefs
import com.dsh.gamedock.data.Screenshots
import com.dsh.gamedock.track.GameWatchService
import com.dsh.gamedock.util.AppIcons
import com.dsh.gamedock.util.NewsImages
import com.dsh.gamedock.util.ShotThumbs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.squircle.rememberSquircleShape
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 异步加载应用图标并以 Miuix G2 超椭圆裁剪显示。
 */
@Composable
fun AppIconImage(
    pkg: String,
    title: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    cornerRadius: Dp = 12.dp,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizePx = remember(size, density) { with(density) { size.roundToPx().coerceAtLeast(48) } }
    var bitmap by remember(pkg, sizePx) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(pkg, sizePx) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching { AppIcons.load(context, pkg, sizePx) }.getOrNull()
        }
    }

    val shape = rememberSquircleShape(remember(cornerRadius) { GlassShape(cornerRadius) })
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Text(
                text = title.firstOrNull()?.uppercase() ?: "G",
                style = MiuixTheme.textStyles.title4,
                color = MiuixTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * 包装 GameDock 现有的磁盘+内存双缓存 {@link NewsImages}，供 Compose 异步渲染资讯封面与图集。
 */
@Composable
fun NewsNetImage(
    url: String,
    modifier: Modifier = Modifier,
    targetWidthPx: Int = 720,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    tile: Boolean = false,
) {
    val context = LocalContext.current
    var bitmap by remember(url, targetWidthPx) {
        mutableStateOf(NewsImages.peekMemory(url, targetWidthPx))
    }

    DisposableEffect(url, targetWidthPx, tile) {
        var req: NewsImages.Request? = null
        if (bitmap == null && url.isNotBlank()) {
            val cb = object : NewsImages.Callback {
                override fun onLoaded(bmp: Bitmap?, fromMemory: Boolean) {
                    bitmap = bmp
                }

                override fun onFailed() = Unit
            }
            req = if (tile) {
                NewsImages.loadTile(context, url, targetWidthPx, cb)
            } else {
                NewsImages.load(context, url, targetWidthPx, cb)
            }
        }
        onDispose { req?.cancel() }
    }

    Box(
        modifier = modifier.background(MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/**
 * 异步加载游戏相册截图缩略图。
 */
@Composable
fun ShotThumbImage(
    shot: Screenshots.Shot,
    modifier: Modifier = Modifier,
    targetPx: Int = 360,
    full: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    var bitmap by remember(shot.id, targetPx, full) {
        mutableStateOf(ShotThumbs.peek(shot.id, targetPx))
    }

    LaunchedEffect(shot.id, targetPx, full) {
        if (bitmap == null) {
            bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    if (full) ShotThumbs.getFull(context, shot, targetPx)
                    else ShotThumbs.get(context, shot, targetPx)
                }.getOrNull()
            }
        }
    }

    Box(
        modifier = modifier.background(MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = shot.name,
                contentScale = contentScale,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/**
 * Miuix 澎湃风格超椭圆图标底块（用于设置项、功能入口等）。
 */
@Composable
fun MiuixIconTile(
    icon: ImageVector,
    tint: Color = MiuixTheme.colorScheme.primary,
    containerColor: Color = tint.copy(alpha = 0.14f),
    size: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 10.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .squircleBackground(color = containerColor, cornerRadius = cornerRadius),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Miuix 紧凑胶囊标签。
 */
@Composable
fun MiuixPillBadge(
    text: String,
    containerColor: Color = MiuixTheme.colorScheme.tertiaryContainer,
    contentColor: Color = MiuixTheme.colorScheme.onTertiaryContainer,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .squircleBackground(color = containerColor, cornerRadius = 8.dp)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Miuix 风格空状态占位卡。
 */
@Composable
fun MiuixEmptyState(
    icon: ImageVector,
    title: String,
    summary: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MiuixIconTile(
            icon = icon,
            size = 56.dp,
            iconSize = 28.dp,
            cornerRadius = 16.dp,
            tint = MiuixTheme.colorScheme.primary,
            containerColor = MiuixTheme.colorScheme.tertiaryContainer,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = MiuixTheme.textStyles.title4,
            color = MiuixTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = summary,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            TextButton(
                text = actionLabel,
                onClick = onAction,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

/**
 * 统一启动游戏并在需要时拉起后台计时服务。
 */
fun launchGame(context: Context, pkg: String) {
    val repo = LibraryRepository.get(context)
    val intent = repo.launchIntent(pkg)
    if (intent == null) {
        Toast.makeText(context, "无法启动该游戏（可能未安装或无启动入口）", Toast.LENGTH_SHORT).show()
        return
    }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (Prefs.get().autoTrack()) {
        runCatching { GameWatchService.start(context) }
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "启动失败：${it.message}", Toast.LENGTH_SHORT).show() }
}
