package com.wangzan101.vexia_zovex.miniapp.ui

import androidx.compose.foundation.background
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSheet
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.miniapp.Suggestion
import com.wangzan101.vexia_zovex.ui.components.BarIconButton
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.TopBar
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/**
 * Mini apps页Menu里的一项。Versions", "Data source", "Change log", "Export", "Add to home screen", "Pin to capsule", "Delete（设计稿 §8.1）
 * 由后面的任务各自加进 [com.wangzan101.vexia_zovex.miniapp.MiniAppActivity] 的Menu列表；一项都None时不Show ⋯。
 * [destructive] 为真时（Delete）Text和图标用Error红。
 */
data class MiniAppMenuItem(
    val label: String,
    val icon: ImageVector,
    val tag: String,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Mini apps页的外框（设计稿 §8.1", "§11.5）：顶栏是Name", "「问 Vexia Zovex」「Edit」和Menu；
 * 有待看的Change进建议时一条「Vexia Zovex 建议：…」带「OK」「None」；Down面是页面。
 */
@Composable
fun MiniAppScaffold(
    title: String,
    suggestion: Suggestion?,
    menu: List<MiniAppMenuItem>,
    onBack: () -> Unit,
    onAsk: () -> Unit,
    onEdit: () -> Unit,
    onAccept: (Suggestion) -> Unit,
    onDismiss: (Suggestion) -> Unit,
    content: @Composable () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    Column(Modifier.fillMaxSize().background(c.bg)) {
        TopBar(
            title = title,
            left = VexiaZovexIcons.Back,
            onLeft = onBack,
            leftLabel = stringResource(R.string.back),
            right = {
                BarIconButton(VexiaZovexIcons.Message, stringResource(R.string.miniapp_ask_vexia_zovex), onAsk)
                BarIconButton(VexiaZovexIcons.Edit, stringResource(R.string.miniapp_edit), onEdit)
                if (menu.isNotEmpty()) MoreMenu(menu)
            },
        )
        if (suggestion != null) SuggestionStrip(suggestion, onAccept, onDismiss)
        Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().imePadding()) { content() }
    }
}

@Composable
private fun SuggestionStrip(s: Suggestion, onAccept: (Suggestion) -> Unit, onDismiss: (Suggestion) -> Unit) {
    val c = VexiaZovexTheme.colors
    Row(
        Modifier.fillMaxWidth().background(c.accentSoft).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).testTag("miniapp-suggestion"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.miniapp_suggestion, s.text), Modifier.weight(1f), style = VexiaZovexType.Caption, color = c.ink, maxLines = 3)
        VexiaZovexButton(stringResource(R.string.miniapp_suggestion_no), { onDismiss(s) }, kind = ButtonKind.Text, size = ButtonSize.Small)
        VexiaZovexButton(stringResource(R.string.miniapp_suggestion_yes), { onAccept(s) }, size = ButtonSize.Small)
    }
}

@Composable
private fun MoreMenu(items: List<MiniAppMenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box {
        BarIconButton(VexiaZovexIcons.More, stringResource(R.string.more), { open = true })
        DropdownMenu(open, { open = false }) {
            items.forEach { item ->
                val tint = if (item.destructive) VexiaZovexTheme.colors.bad else VexiaZovexTheme.colors.ink
                DropdownMenuItem(
                    text = { Text(item.label, style = VexiaZovexType.Body, color = tint) },
                    onClick = { open = false; item.onClick() },
                    leadingIcon = { Icon(item.icon, null, Modifier.size(VexiaZovexSize.Icon), tint = tint) },
                    modifier = Modifier.testTag(item.tag),
                )
            }
        }
    }
}

/**
 * 管理页（Data source", "Versions", "Change log）共用的底部面板：顶Up一行Title，Down面的Content在面板里UpDown滑，Title不动。
 * [tag] 是面板Content的Test标签。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MiniAppSheet(title: String, tag: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = VexiaZovexTheme.colors
    VexiaZovexSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp).testTag(tag)) {
            Text(title, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = VexiaZovexType.Title, color = c.ink)
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
        }
    }
}
