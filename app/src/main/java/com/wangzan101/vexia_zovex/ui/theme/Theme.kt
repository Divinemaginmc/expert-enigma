package com.wangzan101.vexia_zovex.ui.theme

import android.content.Context
import android.provider.Settings
import android.view.View
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.ThemeAccent
import com.wangzan101.vexia_zovex.settings.ThemeMode
import com.wangzan101.vexia_zovex.ui.components.LocalGlassHaze
import dev.chrisbanes.haze.HazeState

/** 动效:时长和曲线。系统关了动画时([VexiaZovexTheme.reduceMotion])直接到位。 */
object VexiaZovexMotion {
    const val PAGE_MS = 220
    const val SWITCH_MS = 200
    const val NAV_PARALLAX = 4
    /** 减速曲线:起步Fast", "落地慢。 */
    val Decelerate: Easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

    fun <T> page(reduceMotion: Boolean): AnimationSpec<T> = if (reduceMotion) snap() else tween(PAGE_MS, easing = Decelerate)
    fun <T> switch(reduceMotion: Boolean): AnimationSpec<T> = if (reduceMotion) snap() else tween(SWITCH_MS, easing = Decelerate)
}

/** 系统「Remove动画」(动画时长缩放为 0)时为真;Vexia Zovex 为干活临时关掉的不算,按User原来的Settings。 */
fun animationsOff(context: Context): Boolean =
    (com.wangzan101.vexia_zovex.task.TaskRecovery.userAnimatorScale(context)
        ?: Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)) == 0f

val LocalReduceMotion = staticCompositionLocalOf { false }

object VexiaZovexTheme {
    val colors: VexiaZovexColors
        @Composable @ReadOnlyComposable get() = LocalVexiaZovexColors.current

    val reduceMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalReduceMotion.current
}

/**
 * Settings里的Appearance:Follow the system时看系统,Always light/深色时照Settings。Settings一Change(Settings页or任务里Change的)当场Use,不重建界面,
 * 所以页面", "Input", "ScrollLocation都不丢。
 */
@Composable
fun appearanceDark(): Boolean {
    val context = LocalContext.current
    val flags = remember(context) { FeatureFlags.get(context) }
    val mode by remember(flags) { flags.themeModeChanges() }.collectAsState(flags.themeMode())
    return when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
}

/** Settings里的Accent color(见 [ThemeAccent]);和Appearance一样,Change了当场Use", "不重建界面。 */
@Composable
fun appearanceAccent(): ThemeAccent {
    val context = LocalContext.current
    val flags = remember(context) { FeatureFlags.get(context) }
    val accent by remember(flags) { flags.themeAccentChanges() }.collectAsState(flags.themeAccent())
    return accent
}

/** Status栏", "导航栏的图标深浅跟界面一致:界面强制浅色而系统是深色时,图标也得是深色的才看得见。 */
fun ComponentActivity.systemBarsFor(dark: Boolean) {
    val transparent = android.graphics.Color.TRANSPARENT
    // 旧系统Up导航栏不能全透明,垫一层半透明的底;取Value与 enableEdgeToEdge Default的一致
    val lightScrim = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
    val darkScrim = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    enableEdgeToEdge(
        statusBarStyle = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent),
        navigationBarStyle = if (dark) SystemBarStyle.dark(darkScrim) else SystemBarStyle.light(lightScrim, darkScrim),
    )
}

/**
 * 深浅色按Settings里的Appearance([appearanceDark]),Accent color按Settings里的Accent color([appearanceAccent],Background image要求跟随Images时用图Up的主色);
 * 同时把 Material 组件(弹窗", "Input框", "底部面板)的颜色对Up。
 */
@Composable
fun VexiaZovexTheme(
    dark: Boolean = appearanceDark(),
    accent: ThemeAccent = appearanceAccent(),
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    // Background image设了「Accent color from the image」时,用图Up的主色代替Settings里选的Accent color
    val imageHue = appearanceSkin().accentHue
    val colors = remember(dark, accent, imageHue) {
        val base = palette(dark, accent)
        if (imageHue == null) base else SkinAccent.tone(imageHue, dark).let { (color, on) -> base.withAccent(color, on) }
    }
    val materialColors = remember(colors) { scheme(colors) }
    val layoutDirection = if (LocalContext.current.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
        LayoutDirection.Rtl
    } else {
        LayoutDirection.Ltr
    }
    // 全 app 共用的玻璃Status:PageBackground 把自己记成Blur源,各玻璃面就近取它,None逐卡片传 haze
    val haze = remember { HazeState() }
    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalVexiaZovexColors provides colors,
        LocalReduceMotion provides reduceMotion,
        LocalGlassHaze provides haze,
    ) {
        MaterialTheme(colorScheme = materialColors, typography = VexiaZovexTypography) {
            CompositionLocalProvider(LocalContentColor provides colors.ink, content = content)
        }
    }
}

/**
 * Material 的字号表Use成 [VexiaZovexType]:没写 style 的 Text(Default取 bodyLarge)", "Material 组件自带的字(按钮", "Menu", "Input框", "DateChoose)
 * 和直接取 `MaterialTheme.typography` 的页面都落到同一套字号Up,不再出现 Material Default的 16sp / 14sp。
 */
internal val VexiaZovexTypography = Typography(
    displayLarge = VexiaZovexType.Display,
    displayMedium = VexiaZovexType.Display,
    displaySmall = VexiaZovexType.Display,
    headlineLarge = VexiaZovexType.LargeTitle,
    headlineMedium = VexiaZovexType.LargeTitle,
    headlineSmall = VexiaZovexType.Title,
    titleLarge = VexiaZovexType.Title,
    titleMedium = VexiaZovexType.BodyStrong,
    titleSmall = VexiaZovexType.BodyStrong,
    bodyLarge = VexiaZovexType.Body,
    bodyMedium = VexiaZovexType.Body,
    bodySmall = VexiaZovexType.Caption,
    labelLarge = VexiaZovexType.Body.copy(fontWeight = FontWeight.Medium),
    labelMedium = VexiaZovexType.Label,
    labelSmall = VexiaZovexType.Micro,
)

private fun scheme(c: VexiaZovexColors): ColorScheme {
    val base = if (c.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        // Material 自带的按钮", "滑块", "Input框描边一律黑白;Accent color只在Conversations里明写 c.accent 的地方用
        primary = c.ink, onPrimary = c.surface, primaryContainer = c.fill, onPrimaryContainer = c.ink,
        secondary = c.ink, onSecondary = c.surface,
        background = c.bg, onBackground = c.ink,
        surface = c.surface, onSurface = c.ink, surfaceVariant = c.fill, onSurfaceVariant = c.ink2,
        surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface, surfaceTint = c.surface,
        outline = c.ink3, outlineVariant = c.hair,
        // Error色Up的字不跟着Accent color变(深色Graphite的Accent colorUp是深色字)
        error = c.bad, onError = Color.White,
    )
}
