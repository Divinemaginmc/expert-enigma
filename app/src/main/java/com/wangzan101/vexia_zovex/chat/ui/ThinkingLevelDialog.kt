package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.settings.ui.models.reasoningLabel
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.RadioRow
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/** 「＋」面板里「Thinking effort」这一行Right边写的Current档位：跟随Settings时写「Default · Settings里的档位」。 */
@Composable
internal fun thinkingLevelText(ui: MainModelUi): String = when (val effort = ui.effort) {
    null -> stringResource(R.string.chat_model_chip_follow) + (ui.globalEffort?.let { " · " + reasoningLabel(it) } ?: " ")
    else -> reasoningLabel(effort)
}

/** 这个Conversations的思考档位：「Default」跟随Settings里Main model的档位，其余是CurrentMain model能选的档位。 */
@Composable
internal fun ThinkingLevelDialog(ui: MainModelUi, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_thinking_title)) },
        text = {
            val c = VexiaZovexTheme.colors
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.fillMaxWidth().clip(VexiaZovexShapes.Button).background(c.fill)) {
                    val follow = stringResource(R.string.chat_model_chip_follow) +
                        (ui.globalEffort?.let { " · " + reasoningLabel(it) } ?: " ")
                    (listOf<String?>(null) + ui.efforts).forEachIndexed { i, effort ->
                        RadioRow(effort?.let { reasoningLabel(it) } ?: follow, ui.effort == effort, {
                            onPick(effort)
                            onDismiss()
                        }, first = i == 0, modifier = Modifier.testTag("thinking-option-${effort ?: "default"}"))
                    }
                }
                if (ui.effort != null && ui.effort !in ui.efforts) {
                    Text(stringResource(R.string.model_reasoning_unavailable), style = VexiaZovexType.Hint, color = c.warn)
                }
                Text(stringResource(R.string.chat_thinking_note), style = VexiaZovexType.Hint, color = c.ink3)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
