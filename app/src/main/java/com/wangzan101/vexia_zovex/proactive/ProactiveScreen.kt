package com.wangzan101.vexia_zovex.proactive

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.proactive.ui.ProactiveAppsScreen
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices
import com.wangzan101.vexia_zovex.cap.phone.a11y.launchableApps
import com.wangzan101.vexia_zovex.core.proactive.GrantResult
import com.wangzan101.vexia_zovex.core.proactive.NoticeFilter
import com.wangzan101.vexia_zovex.core.proactive.TriageConsent
import com.wangzan101.vexia_zovex.core.proactive.TriageGate
import com.wangzan101.vexia_zovex.core.proactive.TriageTarget
import com.wangzan101.vexia_zovex.core.model.usage.ProactiveBudget
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings › Read notifications。只放要User拿主意的:
 * Status卡(总开关", "一句Now的Status;没Grant时一个「Grant」按钮)→ Worth a look(有没看的才出现)→ Which apps to read(一行写几个;点进去在
 * [ProactiveAppsScreen] 里选)→ 页尾一句(发给谁", "存多久)。Open就用Model页里选OKModel,不另外确认。
 * 归纳出的话题", "联系人和各级归纳不在界面Up,由 Vexia Zovex 自己用(判定", "任务里查Notifications);关掉开关时一起删。
 * 任务里一直可以问Notifications;敏感类推断不做;每日Up限由 Vexia Zovex 定;诊断在Developer options([ProactiveDiagScreen])。
 */
@Composable
fun ProactiveScreen(
    onBack: () -> Unit,
    /** NoneNotification access时跳到Settings › Permissions那一行;为空时就地Grant(Built-in helperor系统页)。 */
    onOpenPermission: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as VexiaZovexApp
    val runtime = app.proactive
    val enabled by runtime.enabled.collectAsState()
    val connected by runtime.isConnected.collectAsState()
    val allowed by runtime.allowed.state.collectAsState()
    val appsAuto by runtime.appsAuto.collectAsState()
    val inbox by runtime.inbox.state.collectAsState()
    val triage by runtime.triageState.collectAsState()
    val learnState by runtime.learnState.collectAsState()
    val limit by runtime.triageLimit.collectAsState()
    // 判定和归纳实际会用的Providers和Model:功能开着时才去取(关着不碰ModelConfiguring;Open开关那一Down另取);回到本页时重读
    var target by remember { mutableStateOf<TriageTarget?>(null) }
    var targetRead by remember { mutableStateOf(0) }
    LaunchedEffect(enabled, targetRead) { target = if (enabled) runtime.triageTarget() else null }
    // Open就用选OKModel(没配Model先开着收,不发任何东西);关掉直接关,读过的一起删
    val toggle: (Boolean) -> Unit = { on -> runtime.setEnabled(on) }
    var authorized by remember { mutableStateOf(runtime.authorized()) }
    // 可选的 App(Package名 → Name);读出来之前是 null
    var apps by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    // Change「读不读」没存Down来(存储满了之类):Notes再选一次。只要名单还有没写成的「不读」就一直Notes
    // (Up次运行留Down的也算),不只看Recent那一次——Medium间Change别的 App 是成的,不能把Notes带走
    var unsaved by remember { mutableStateOf(runtime.allowed.dirty) }
    val setReading: (String, Boolean) -> Unit = { pkg, read ->
        unsaved = !runtime.setAppReading(pkg, read) || runtime.allowed.dirty
    }
    // 「Grant」:Built-in helper能用就由它替YouOpenNotification access;用不了or没成,Open系统的Notification access页。跑的时候转圈", "不能再点
    val phone = remember { PhoneServices.of(context) }
    val shellStatus by phone.shellControl.status.collectAsState()
    val helperShell by phone.hub.shell.collectAsState()
    val helperUsable = helperShell != null || shellStatus != BuiltinShellStatus.NotPaired
    var granting by remember { mutableStateOf(false) }
    val uiScope = rememberCoroutineScope()
    val openSystemAccess = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Unit
    }
    val grant: () -> Unit = {
        if (onOpenPermission != null) onOpenPermission(com.wangzan101.vexia_zovex.settings.ui.SettingsFocusKey.PERM_NOTIFICATION_ACCESS)
        else if (!helperUsable) openSystemAccess()
        else {
            granting = true
            uiScope.launch {
                val r = runtime.grantViaHelper()
                authorized = runtime.authorized()
                granting = false
                if (r != GrantResult.Granted && !authorized) openSystemAccess()
            }
        }
    }
    // 超时后命令仍可能Worked:监Listen连Up时也重读Grant
    LaunchedEffect(connected) { authorized = runtime.authorized() }
    // 从系统Settings", "Model页回来时重读Grant和Model
    LifecycleResumeEffect(Unit) {
        authorized = runtime.authorized()
        targetRead++
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) {
        // Vexia Zovex 自己的各个安装Package(正式版", ".dev 等)不给选
        apps = withContext(Dispatchers.IO) {
            runCatching { launchableApps(app.packageManager, app.packageName) }.getOrDefault(emptyList())
                .filterNot { NoticeFilter.isSelf(it.first) }
        }
    }
    // ModelConfiguring和用量账本只在主动Capabilities开着时才碰
    var usageTick by remember { mutableStateOf(0) }
    if (enabled) {
        val version by remember { runtime.usageVersion() }.collectAsState()
        LaunchedEffect(version) { usageTick++ }
    }
    val (tokens, calls) = remember(enabled, usageTick, triage, learnState) { if (enabled) runtime.triageUsage() else 0L to 0L }
    val budgetOut = enabled && ProactiveBudget.exhausted(tokens, calls, limit) != null
    // 「Which apps to read」是Down面一页;放在所有 remember 之后,回来时本页的Status还在
    var appsOpen by rememberSaveable { mutableStateOf(false) }
    if (appsOpen) return ProactiveAppsScreen(
        apps, allowed, auto = appsAuto, unreadable = !runtime.allowed.readable, unsaved = unsaved,
        onReading = setReading, onBack = { appsOpen = false },
    )
    val gate = TriageGate.of(true, target?.let(TriageConsent::of), target)

    PageScaffold(stringResource(R.string.proactive_title), onBack) {
        // ---- Status卡:开关,和一句Now的Status;没Grant时一个按钮 ----
        GroupCard {
            ListRow(null, stringResource(R.string.proactive_switch), first = true, onClick = { toggle(!enabled) }) {
                VexiaZovexSwitch(enabled, toggle, Modifier.testTag("proactive-switch"))
            }
            if (enabled) when {
                !authorized -> ListRow(null, stringResource(R.string.proactive_unauthorized), onClick = if (granting) null else grant) {
                    if (granting) CircularProgressIndicator(Modifier.size(20.dp).testTag("proactive-helper-grant-busy"), strokeWidth = 2.dp)
                    else VexiaZovexButton(
                        stringResource(if (onOpenPermission != null) R.string.perm_go else R.string.proactive_grant), onClick = grant,
                        kind = ButtonKind.Tonal, size = ButtonSize.Small, modifier = Modifier.testTag("proactive-grant"),
                    )
                }
                gate == TriageGate.NoModel -> ListRow(null, stringResource(R.string.proactive_triage_no_model))
                budgetOut -> ListRow(null, stringResource(R.string.proactive_learn_state_budget))
                // 连不Up判定用的Model", "正停着:不写「正在工作」
                triage.status == TriageStatus.Unreachable -> ListRow(null, stringResource(R.string.proactive_triage_state_unreachable))
                !connected -> ListRow(null, stringResource(R.string.proactive_listener, stringResource(R.string.proactive_state_unbound)))
                else -> ListRow(null, stringResource(R.string.proactive_status_working, inbox.received))
            }
        }
        // Worth a look的入口(胶囊Show不了时从这里进):有没看的才出现
        val hints by runtime.hints.collectAsState()
        if (enabled && hints.unseen > 0) NoticeHintEntry(hints)

        // ---- Which apps to read:一行,写读几个;点进Pick one ----
        val reading = allowed.filterNot(NoticeFilter::isSelf)
        Spacer(Modifier.height(12.dp))
        GroupCard {
            ListRow(
                null, stringResource(R.string.proactive_apps_title),
                first = true, onClick = { appsOpen = true }, modifier = Modifier.testTag("proactive-apps"),
            ) {
                RowValue(pluralStringResource(R.plurals.proactive_apps_count, reading.size, reading.size))
                RowChevron()
            }
        }
        if (!runtime.allowed.readable || unsaved) FooterNote(stringResource(if (unsaved) R.string.proactive_apps_unsaved else R.string.proactive_apps_unreadable))

        // ---- 页尾:一句发给谁", "存多久 ----
        FooterNote(stringResource(R.string.proactive_footer))
    }
}
