package com.wangzan101.vexia_zovex.about.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.pressScale
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/** 「求 Star」弹窗:升级后第一次Open时弹出,介绍 Vexia Zovex What it can do", "请UserStar on GitHub。 */
@Composable
internal fun StarPromptDialog(
    onGoGitHub: () -> Unit,
    onStarred: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = VexiaZovexShapes.Sheet,
            color = c.surface,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        ) {
            Column(
                Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 原 logo:这是品牌时刻,不跟UserUse过的图(和关于页一致)
                Image(
                    painterResource(R.drawable.vexia_zovex_launcher_art), contentDescription = null,
                    Modifier.size(60.dp).clip(RoundedCornerShape(17.dp)),
                )
                Text(stringResource(R.string.star_title), Modifier.padding(top = 16.dp), style = VexiaZovexType.Title, color = c.ink)
                Text(
                    stringResource(R.string.star_subtitle), Modifier.padding(top = 6.dp),
                    style = VexiaZovexType.Caption, color = c.ink2, textAlign = TextAlign.Center,
                )
                FeatureCard()
                Text(
                    stringResource(R.string.star_ask), Modifier.padding(top = 16.dp),
                    style = VexiaZovexType.Caption, color = c.ink2, textAlign = TextAlign.Center,
                )
                GithubStarButton(stringResource(R.string.star_go_github), onGoGitHub, Modifier.padding(top = 18.dp))
                VexiaZovexButton(
                    stringResource(R.string.star_done), onStarred,
                    Modifier.fillMaxWidth().padding(top = 10.dp), kind = ButtonKind.Tonal,
                )
                Text(
                    stringResource(R.string.star_later),
                    Modifier.fillMaxWidth().padding(top = 12.dp).clip(VexiaZovexShapes.Tile).clickable(onClick = onDismiss).padding(vertical = 10.dp),
                    style = VexiaZovexType.Caption, color = c.ink3, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 主按钮:去 GitHub。点开Web后弹窗不关,等User回来点「已经点 Star」or「Not now」。 */
@Composable
private fun GithubStarButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier.fillMaxWidth().height(VexiaZovexSize.Button)
            .pressScale(interactionSource = interactionSource)
            .background(c.ink, VexiaZovexShapes.Button)
            .clip(VexiaZovexShapes.Button)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(VexiaZovexIcons.GitHub, contentDescription = null, Modifier.size(18.dp), tint = c.surface)
            Text(text, style = VexiaZovexType.BodyStrong, color = c.surface)
        }
    }
}

/** Capabilities卡:一句话引出,Down面 6 个Capabilities图标。 */
@Composable
private fun FeatureCard() {
    val c = VexiaZovexTheme.colors
    val features = listOf(
        VexiaZovexIcons.TouchControl to R.string.star_feat_app,
        VexiaZovexIcons.Globe to R.string.star_feat_web,
        VexiaZovexIcons.Terminal to R.string.star_feat_code,
        VexiaZovexIcons.Photo to R.string.star_feat_media,
        VexiaZovexIcons.Handset to R.string.star_feat_call,
        VexiaZovexIcons.Data to R.string.star_feat_data,
    )
    Column(
        Modifier.padding(top = 18.dp).fillMaxWidth().background(c.fill, VexiaZovexShapes.Card)
            .padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.star_head), style = VexiaZovexType.Caption.copy(fontWeight = FontWeight.SemiBold), color = c.ink)
        features.chunked(3).forEachIndexed { i, rowItems ->
            Row(Modifier.fillMaxWidth().padding(top = if (i == 0) 14.dp else 16.dp)) {
                rowItems.forEach { (icon, labelRes) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, contentDescription = null, Modifier.size(VexiaZovexSize.Icon), tint = c.ink)
                        Text(stringResource(labelRes), Modifier.padding(top = 8.dp), style = VexiaZovexType.Hint, color = c.ink2)
                    }
                }
            }
        }
    }
}
