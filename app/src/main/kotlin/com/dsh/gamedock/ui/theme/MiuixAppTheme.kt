package com.dsh.gamedock.ui.theme

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import com.dsh.gamedock.data.Prefs
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * 全局主题状态版本号：在设置页修改明暗模式或莫奈取色时递增，驱动所有活跃界面即时重组。
 */
object MiuixThemeState {
    var revision by mutableIntStateOf(0)

    fun notifyChanged() {
        Theme.invalidate()
        revision++
    }
}

val MiuixSeedColors: List<Pair<String, Color?>> = listOf(
    "澎湃蓝" to null,
    "森林绿" to Color(0xFF36D167),
    "星云紫" to Color(0xFF7C4DFF),
    "琥珀金" to Color(0xFFFFB21D),
    "珊瑚橙" to Color(0xFFFF5722),
    "蔷薇粉" to Color(0xFFE91E63),
    "海蓝青" to Color(0xFF00BCD4),
)

@Composable
fun GameDockMiuixTheme(content: @Composable () -> Unit) {
    // 订阅 revision，配置变化立即响应
    val rev = MiuixThemeState.revision
    val prefs = Prefs.get()
    val themeMode = remember(rev) { prefs.themeMode() } // 0=跟随系统, 1=浅色, 2=深色
    val dynamicColor = remember(rev) { prefs.dynamicColor() }
    val colorSeed = remember(rev) { prefs.colorSeed() }
    val sysDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        1 -> false
        2 -> true
        else -> sysDark
    }

    val keyColor: Color? = remember(rev, dynamicColor, colorSeed) {
        if (dynamicColor) null
        else MiuixSeedColors.getOrNull(colorSeed)?.second
    }

    val controller = remember(themeMode, dynamicColor, keyColor, isDark) {
        when {
            dynamicColor || keyColor != null -> {
                val mode = when (themeMode) {
                    1 -> ColorSchemeMode.MonetLight
                    2 -> ColorSchemeMode.MonetDark
                    else -> ColorSchemeMode.MonetSystem
                }
                ThemeController(colorSchemeMode = mode, keyColor = keyColor, isDark = isDark)
            }
            themeMode == 1 -> ThemeController(ColorSchemeMode.Light)
            themeMode == 2 -> ThemeController(ColorSchemeMode.Dark)
            else -> ThemeController(ColorSchemeMode.System, isDark = isDark)
        }
    }

    val view = LocalView.current
    SideEffect {
        val act = view.context as? ComponentActivity
        act?.enableEdgeToEdge(
            statusBarStyle = if (isDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            },
            navigationBarStyle = if (isDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            },
        )
    }

    MiuixTheme(controller = controller, content = content)
}
