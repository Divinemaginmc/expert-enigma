package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.cap.phone.setup.PhoneSetupCopy
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.phone.setup.RootControl
import com.wangzan101.vexia_zovex.core.device.shell.RootGrant
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.components.ValueTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.settings.ui.models.refresh

/** Settings › Advanced与Other › Root。只有Advanced页检测到 su 才能进入;Open时再Refresh一次Capabilities。 */
@Composable
fun RootScreen(helperRow: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val root = remember { PhoneServices.of(context).shellManager.root }
    LaunchedEffect(Unit) { root.refresh() }
    val state by root.state.collectAsState()
    PageScaffold(PhoneSetupCopy.ROOT_GROUP, onBack) {
        if (state.suPresent) RootSection(state, helperRow, root::requestStart, root::setCommands)
    }
}

/** Automatic启动None开关;首次orError后点那一行明确请求。Root commands开关Turn on前先展示High风险确认。 */
@Composable
fun RootSection(
    state: RootControl.State,
    helperRow: Boolean,
    onRequestStart: () -> Unit,
    onCommands: (Boolean) -> Unit,
) {
    var warn by remember { mutableStateOf(false) }
    val commandsTo = { on: Boolean -> if (on) warn = true else onCommands(false) }
    GroupCard {
        ListRow(
            VexiaZovexIcons.Key, PhoneSetupCopy.ROOT_STATUS_TITLE, PhoneSetupCopy.rootStatusLine(state.startGrant), first = true,
        ) { RowValue(PhoneSetupCopy.ROOT_AVAILABLE, if (state.startGrant == RootGrant.Granted) ValueTone.Ok else ValueTone.Plain) }
    }
    if (helperRow) {
        GroupLabel(stringResource(R.string.settings_phone_ops))
        GroupCard(note = PhoneSetupCopy.ROOT_NOTE) {
            val request = state.startGrant != RootGrant.Granted && state.startGrant != RootGrant.Pending
            ListRow(
                VexiaZovexIcons.Refresh, PhoneSetupCopy.ROOT_START, PhoneSetupCopy.rootStartLine(state.startGrant), first = true,
                tone = if (state.startGrant == RootGrant.Denied || state.startGrant == RootGrant.NoAnswer) TileTone.Warn else TileTone.Neutral,
                onClick = if (request) onRequestStart else null,
            ) { RowValue(PhoneSetupCopy.ROOT_AUTO, if (state.startGrant == RootGrant.Granted) ValueTone.Ok else ValueTone.Plain) }
        }
    }
    GroupLabel(PhoneSetupCopy.ROOT_COMMANDS_GROUP)
    GroupCard(note = PhoneSetupCopy.ROOT_COMMANDS_NOTE) {
        ListRow(
            VexiaZovexIcons.Terminal, PhoneSetupCopy.ROOT_COMMANDS, PhoneSetupCopy.rootCommandsLine(state.commands, state.commandsGrant), first = true,
            tone = if (state.commands) TileTone.Warn else TileTone.Neutral,
            onClick = if (state.commandsGrant == RootGrant.Pending) null else ({ commandsTo(!state.commands) }),
        ) {
            VexiaZovexSwitch(
                state.commands,
                if (state.commandsGrant == RootGrant.Pending) ({ _ -> }) else commandsTo,
                Modifier.testTag("root-commands"),
            )
        }
    }
    if (warn) {
        VexiaZovexDialog(
            onDismissRequest = { warn = false },
            title = { Text(PhoneSetupCopy.ROOT_COMMANDS_TITLE) },
            text = { Text(PhoneSetupCopy.ROOT_COMMANDS_WARNING) },
            confirmButton = {
                TextButton({ warn = false; onCommands(true) }) { Text(PhoneSetupCopy.ROOT_COMMANDS_CONFIRM, color = VexiaZovexTheme.colors.bad) }
            },
            dismissButton = { TextButton({ warn = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
