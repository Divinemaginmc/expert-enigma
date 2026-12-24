package com.wangzan101.vexia_zovex.device.ui

import android.app.KeyguardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.device.CredentialKind
import com.wangzan101.vexia_zovex.core.device.DeviceCredential
import com.wangzan101.vexia_zovex.device.CredentialUnlock
import com.wangzan101.vexia_zovex.settings.DeviceAccessSettings
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import com.wangzan101.vexia_zovex.ui.components.RowActions
import com.wangzan101.vexia_zovex.ui.components.SegmentedControl
import com.wangzan101.vexia_zovex.settings.ui.SettingsFocusKey
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.components.focusHighlightTarget
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Phone control页「Screen off and locked」一组最Up面的「Wake and unlock」:一个开关管所有Source的任务(组和脚注由 ScreenOffGroup 给)。
 * 开着时CredentialsStatus写在这一行Down面,点这一行存orUseCredentials(关着时点了是Open)。
 * NewCredentials不进可RestoreStatus,不Show旧Credentials;Edit时禁止截屏。
 */
@Composable
fun DeviceAccessSection(settings: DeviceAccessSettings) {
    val config by settings.config.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(CredentialKind.Pin) }
    var value by remember { mutableStateOf(" ") }
    var repeat by remember { mutableStateOf(" ") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    fun change(action: () -> Unit, done: () -> Unit = {}) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try { withContext(Dispatchers.IO) { action() }; done() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    fun closeEditor() { value = " "; repeat = " "; editing = false }

    val on = config.enabled
    // Swipe解锁orNone锁屏的PhoneNoneCredentials也能解;只有设了安全锁屏(PIN", "Password", "图案)时才提醒。读不到按设了算。
    val deviceSecure = runCatching { context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure }.getOrNull() ?: true
    // 安卓 13 以Down设了锁屏Password:锁屏时输不了Credentials,如实Speak明,不让存用不Up的Credentials(已存的仍可Clear)
    val unsupported = deviceSecure && !CredentialUnlock.supported()
    // 任一占位落Down都Speak「Paused」:重NewSaveCredentials两个一起解除
    val blocked = config.localBlocked || config.blocked
    val missingRequiredCredential = on && deviceSecure && config.kind == null && !blocked && !unsupported
    fun openEditor() { if (!busy) { kind = config.kind ?: CredentialKind.Pin; editing = true } }
    // 开着时CredentialsStatus就写在开关这一行Down面,不另起一行;没要处理的写平常的Speak明
    val sub = when {
        !on -> null
        unsupported -> R.string.device_access_unlock_unsupported
        blocked -> R.string.device_access_blocked
        config.kind == CredentialKind.Pin -> R.string.device_access_pin_saved
        config.kind == CredentialKind.Password -> R.string.device_access_password_saved
        missingRequiredCredential -> R.string.device_local_credential_missing
        else -> null
    }
    ListRow(
        VexiaZovexIcons.Lock, stringResource(R.string.device_local_title),
        subtitle = stringResource(sub ?: R.string.device_local_sub),
        first = true,
        tone = when {
            sub == null -> TileTone.Neutral
            blocked && !unsupported -> TileTone.Bad
            missingRequiredCredential || unsupported -> TileTone.Warn
            else -> TileTone.Neutral
        },
        onClick = if (on) { if (unsupported) null else ({ openEditor() }) } else ({ if (!busy) change({ settings.setEnabled(true) }) }),
        modifier = Modifier.focusHighlightTarget(SettingsFocusKey.LOCK_SCREEN_TASKS)
            // 从Search找「Credential」也落到这一行
            .focusHighlightTarget(SettingsFocusKey.LOCK_SCREEN_CREDENTIAL),
    ) {
        VexiaZovexSwitch(on, { v -> change({ settings.setEnabled(v) }) }, Modifier.testTag("device-access-enabled"), enabled = !busy)
    }
    ListRow(
        VexiaZovexIcons.Screens, stringResource(R.string.device_virtual_display_title),
        subtitle = stringResource(R.string.device_virtual_display_sub),
        tone = TileTone.Neutral,
        modifier = Modifier.testTag("device-virtual-display-locked"),
    ) {
        VexiaZovexSwitch(config.virtualDisplayWhileLocked, { v -> change({ settings.setVirtualDisplayWhileLocked(v) }) },
            Modifier.testTag("device-access-virtual-display-enabled"), enabled = !busy)
    }
    if (on && config.kind != null) RowActions {
        VexiaZovexButton(stringResource(R.string.device_access_clear), { change({ settings.clearCredential() }) }, kind = ButtonKind.Tonal, size = ButtonSize.Small, enabled = !busy)
    }
    if (failed && !editing) FooterNote(stringResource(R.string.device_access_save_failed))
    if (editing) {
        val keyboard = if (kind == CredentialKind.Pin) KeyboardType.NumberPassword else KeyboardType.Password
        val mismatch = repeat.isNotEmpty() && value != repeat
        VexiaZovexDialog(
            onDismissRequest = { if (!busy) closeEditor() },
            title = { Text(stringResource(R.string.device_access_credential)) },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SegmentedControl(
                        listOf(stringResource(R.string.device_access_pin), stringResource(R.string.device_access_password)),
                        if (kind == CredentialKind.Pin) 0 else 1,
                        onSelect = { idx ->
                            val next = if (idx == 0) CredentialKind.Pin else CredentialKind.Password
                            if (!busy && next != kind) { kind = next; value = " "; repeat = " " }
                        },
                        Modifier.fillMaxWidth(),
                    )
                    VexiaZovexTextField(
                        value = value,
                        onValueChange = { if (!busy) value = it.take(64) },
                        modifier = Modifier.fillMaxWidth().testTag("device-access-credential"),
                        enabled = !busy,
                        label = { Text(stringResource(R.string.device_access_value)) },
                        placeholder = { Text(stringResource(R.string.device_access_value_hint)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
                        singleLine = true,
                    )
                    VexiaZovexTextField(
                        value = repeat,
                        onValueChange = { if (!busy) repeat = it.take(64) },
                        modifier = Modifier.fillMaxWidth().testTag("device-access-repeat"),
                        enabled = !busy,
                        label = { Text(stringResource(R.string.device_access_repeat)) },
                        placeholder = { Text(stringResource(R.string.device_access_repeat_hint)) },
                        isError = mismatch,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
                        singleLine = true,
                    )
                    Text(
                        stringResource(if (kind == CredentialKind.Pin) R.string.device_access_pin_hint else R.string.device_access_password_hint),
                        style = VexiaZovexType.Hint,
                        color = VexiaZovexTheme.colors.ink3,
                    )
                    if (failed) {
                        Text(
                            stringResource(R.string.device_access_save_failed),
                            style = VexiaZovexType.Hint,
                            color = VexiaZovexTheme.colors.bad,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val k = kind; val v = value
                        change({ settings.setCredential(k, v) }, ::closeEditor)
                    },
                    enabled = !busy && value == repeat && DeviceCredential.valid(kind, value.toCharArray()),
                ) { Text(stringResource(R.string.save), maxLines = 1) }
            },
            dismissButton = {
                TextButton(onClick = ::closeEditor, enabled = !busy) { Text(stringResource(R.string.cancel), maxLines = 1) }
            },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        )
    }
}
