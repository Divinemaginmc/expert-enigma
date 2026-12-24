package com.wangzan101.vexia_zovex.assistant.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.assistant.AssistantRole
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import kotlinx.coroutines.launch

/**
 * Settings里「Default digital assistant」那一组:Vexia Zovex 此刻是不是Default数字助理(回到页面时重New看),点了去系统里选;
 * Built-in helper连着", "还没设时多一行「Set it with the built-in helper」。
 */
@Composable
fun AssistantRoleRow() {
    val context = LocalContext.current
    var held by remember { mutableStateOf(AssistantRole.held(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { held = AssistantRole.held(context) }
    val shell by remember { PhoneServices.of(context).shellControl.status }.collectAsState()
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GroupCard {
        ListRow(
            VexiaZovexIcons.Mic, stringResource(R.string.assistant_role_title),
            subtitle = stringResource(if (held) R.string.assistant_role_on else R.string.assistant_role_off),
            first = true,
            onClick = { runCatching { context.startActivity(AssistantRole.settingsIntent(context)) } },
            modifier = Modifier.testTag("assistant-role"),
        ) { RowValue(stringResource(if (held) R.string.assistant_role_held else R.string.assistant_role_not_held)) }
        if (!held && shell == BuiltinShellStatus.Running) {
            ListRow(
                VexiaZovexIcons.Link, stringResource(R.string.assistant_role_set_now),
                onClick = {
                    if (busy) return@ListRow
                    busy = true
                    scope.launch {
                        held = AssistantRole.setByShell(context)
                        busy = false
                        if (!held) Toast.makeText(context, tr(R.string.assistant_role_set_failed), Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.testTag("assistant-role-shell"),
            )
        }
    }
}
