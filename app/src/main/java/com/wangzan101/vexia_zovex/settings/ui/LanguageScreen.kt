package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.wangzan101.vexia_zovex.i18n.uiLocale
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.ThemeAccent
import com.wangzan101.vexia_zovex.settings.ThemeMode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.wangzan101.vexia_zovex.ui.theme.accentTone
import com.wangzan101.vexia_zovex.ui.theme.SkinImage
import com.wangzan101.vexia_zovex.ui.theme.LogoImage
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexLogo
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.RadioRow
import com.wangzan101.vexia_zovex.ui.components.focusHighlightTarget
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/**
 * Settings › Language and appearance:Appearance", "Accent color(一排色块)", "Images(Background image", "Logo)各一组;Language是一行,点进去在 [LanguagePickScreen] 里选。
 */
@Composable
fun LanguageScreen(language: AppLanguage, onLanguage: (AppLanguage) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val flags = remember { FeatureFlags.get(context) }
    // 跟着Settings走:任务里Change了Appearance,这页也对得Up
    val themeMode by remember(flags) { flags.themeModeChanges() }.collectAsState(flags.themeMode())
    val themeAccent by remember(flags) { flags.themeAccentChanges() }.collectAsState(flags.themeAccent())
    val skin by remember(flags) { flags.skinChanges() }.collectAsState(flags.skin())
    val scope = rememberCoroutineScope()
    val pickSkin = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            if (!SkinImage.import(context, uri)) Toast.makeText(context, R.string.skin_failed, Toast.LENGTH_SHORT).show()
        }
    }
    val logoVersion by remember(flags) { flags.logoVersionChanges() }.collectAsState(flags.logoVersion())
    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            if (!LogoImage.import(context, uri)) Toast.makeText(context, R.string.skin_failed, Toast.LENGTH_SHORT).show()
        }
    }
    var languageOpen by rememberSaveable { mutableStateOf(false) }
    if (languageOpen) {
        BackHandler { languageOpen = false }
        return LanguagePickScreen(language, onLanguage, onBack = { languageOpen = false })
    }
    PageScaffold(stringResource(R.string.appearance_title), onBack) {
        GroupLabel(stringResource(R.string.appearance_group))
        GroupCard {
            Column(Modifier.fillMaxWidth().focusHighlightTarget(SettingsFocusKey.APPEARANCE)) {
                ThemeMode.entries.forEachIndexed { idx, m ->
                    RadioRow(
                        appearanceLabel(m), selected = m == themeMode, first = idx == 0,
                        note = if (m == ThemeMode.System) stringResource(R.string.appearance_system_detail) else null,
                        onClick = {
                            // 界面跟着Settings当场Use颜色,不重建,页面和ScrollLocation都不丢
                            if (m != themeMode) flags.setThemeMode(m)
                        },
                    )
                }
            }
        }
        GroupLabel(stringResource(R.string.accent_group))
        GroupCard {
            // Background image的颜色在当Accent color时,这里选的暂时None,色块变淡
            AccentSwatches(themeAccent, enabled = skin.accentHue == null, onPick = { if (it != themeAccent) flags.setThemeAccent(it) })
        }
        GroupLabel(stringResource(R.string.appearance_images_group))
        GroupCard {
            Column(Modifier.fillMaxWidth().focusHighlightTarget(SettingsFocusKey.BACKGROUND_SKIN)) {
                ListRow(
                    null, stringResource(R.string.skin_group), first = true,
                    onClick = { pickSkin.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                ) {
                    RowValue(stringResource(if (skin.active) R.string.skin_change else R.string.settings_not_set))
                    RowChevron()
                }
                // Use回纯色紧跟在「Background image」Down面,不夹在调节项后面
                if (skin.active) {
                    ListRow(null, stringResource(R.string.skin_clear), onClick = { SkinImage.clear(context) }, modifier = Modifier.testTag("skin-clear"))
                    SkinControls(skin, flags::setSkin)
                }
            }
        }
        // Logo 单独一组;组名和Down面那一行重复,不加
        Spacer(Modifier.height(12.dp))
        GroupCard {
            Column(Modifier.fillMaxWidth().focusHighlightTarget(SettingsFocusKey.CUSTOM_LOGO)) {
                // Floating capsule和 App 内的 logo Use成User的图;关于页和桌面图标不变
                ListRow(
                    null, stringResource(R.string.logo_group), first = true,
                    note = stringResource(R.string.logo_about),
                    onClick = { pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                ) {
                    VexiaZovexLogo(28.dp)
                    RowChevron()
                }
                if (logoVersion != 0L) ListRow(null, stringResource(R.string.logo_reset), onClick = { LogoImage.clear(context) })
            }
        }
        GroupLabel(stringResource(R.string.language_title))
        GroupCard {
            ListRow(
                null, stringResource(R.string.language_title), first = true, onClick = { languageOpen = true },
                modifier = Modifier.focusHighlightTarget(SettingsFocusKey.APP_LANGUAGE).testTag("language-row"),
            ) {
                RowValue(languageLabel(language))
                RowChevron()
            }
        }
    }
}

/** Accent color:一排色块,Tapping就Use;选Medium的套一圈环", "里面打勾,Down面写它的Name。 */
@Composable
private fun AccentSwatches(selected: ThemeAccent, enabled: Boolean, onPick: (ThemeAccent) -> Unit) {
    val c = VexiaZovexTheme.colors
    val dark = c.isDark
    Column(Modifier.fillMaxWidth().focusHighlightTarget(SettingsFocusKey.ACCENT_COLOR).alpha(if (enabled) 1f else 0.4f)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ThemeAccent.entries.forEach { a ->
                val on = a == selected
                val label = accentLabel(a)
                // 色块按此刻的深浅色画,和选Up以后看到的一样
                Box(
                    Modifier.size(36.dp)
                        .then(if (on) Modifier.border(2.dp, c.ink, CircleShape).padding(4.dp) else Modifier)
                        .clip(CircleShape).background(accentTone(a, dark).first)
                        .selectable(on, enabled = enabled, role = Role.RadioButton, onClick = { onPick(a) })
                        .semantics { contentDescription = label }
                        .testTag("accent-${a.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) Icon(VexiaZovexIcons.Check, null, Modifier.size(16.dp), tint = Color.White)
                }
            }
        }
        val name = accentLabel(selected)
        Text(
            if (selected == ThemeAccent.Blue) "$name · ${stringResource(R.string.accent_default)}" else name,
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            style = VexiaZovexType.Caption, color = c.ink3,
        )
    }
}

/** Language and appearance › Language:每种Language用它自己的写法,Down面用Current界面Language写它叫什么;选了马UpUse。 */
@Composable
private fun LanguagePickScreen(language: AppLanguage, onLanguage: (AppLanguage) -> Unit, onBack: () -> Unit) {
    val ui = uiLocale()
    PageScaffold(stringResource(R.string.language_title), onBack) {
        GroupCard {
            Column(Modifier.fillMaxWidth().focusHighlightTarget(SettingsFocusKey.APP_LANGUAGE)) {
                filterLanguages(" ").forEachIndexed { i, l ->
                    RadioRow(
                        languageLabel(l), selected = l == language, first = i == 0,
                        subtitle = languageHint(l, ui),
                        onClick = { if (l != language) onLanguage(l) },
                    )
                }
            }
        }
    }
}

/** 一种Language在Current界面Language里叫什么(阿拉伯语", "Japanese…);和界面同一种Language时不写。 */
internal fun languageHint(l: AppLanguage, ui: Locale): String? {
    val tag = l.tag ?: return null
    val loc = Locale.forLanguageTag(tag)
    if (loc.language == ui.language) return null
    return loc.getDisplayName(ui).replaceFirstChar { it.titlecase(ui) }
}

/** Language的Name:每种Language总用它自己的写法(日本語", "Español…),「Follow the system」按CurrentLanguage写。 */
@Composable
fun languageLabel(l: AppLanguage): String = stringResource(
    when (l) {
        AppLanguage.System -> R.string.language_system
        AppLanguage.SimplifiedChinese -> R.string.language_simplified_chinese
        AppLanguage.TraditionalChinese -> R.string.language_traditional_chinese
        AppLanguage.Uyghur -> R.string.language_uyghur
        AppLanguage.UyghurLatin -> R.string.language_uyghur_latin
        AppLanguage.Arabic -> R.string.language_arabic
        AppLanguage.Persian -> R.string.language_persian
        AppLanguage.English -> R.string.language_english
        AppLanguage.Japanese -> R.string.language_japanese
        AppLanguage.Korean -> R.string.language_korean
        AppLanguage.Spanish -> R.string.language_spanish
        AppLanguage.Portuguese -> R.string.language_portuguese
        AppLanguage.Russian -> R.string.language_russian
        AppLanguage.Indonesian -> R.string.language_indonesian
        AppLanguage.Turkish -> R.string.language_turkish
        AppLanguage.Vietnamese -> R.string.language_vietnamese
    },
)

// ---------- 隐私与Data ----------
