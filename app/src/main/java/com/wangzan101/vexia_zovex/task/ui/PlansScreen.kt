package com.wangzan101.vexia_zovex.task.ui

import com.wangzan101.vexia_zovex.i18n.ClockFormat
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.task.reminderNotificationsOn
import com.wangzan101.vexia_zovex.settings.SystemPermissions
import com.wangzan101.vexia_zovex.ui.components.NoticeBanner
import com.wangzan101.vexia_zovex.ui.components.TileTone
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wangzan101.vexia_zovex.core.trigger.CONDITION_COOLDOWN
import com.wangzan101.vexia_zovex.core.trigger.CONDITION_NOT_MET
import com.wangzan101.vexia_zovex.core.trigger.CONDITION_PLAN_DISABLED
import com.wangzan101.vexia_zovex.core.trigger.CONDITION_PLAN_EDITED
import com.wangzan101.vexia_zovex.core.trigger.ConditionNotify
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.core.trigger.TriggerSnapshot
import com.wangzan101.vexia_zovex.core.trigger.TriggerWindow
import com.wangzan101.vexia_zovex.core.trigger.TriggerWindowState
import com.wangzan101.vexia_zovex.core.trigger.canToggle
import com.wangzan101.vexia_zovex.core.trigger.toCopyPlanDraft
import com.wangzan101.vexia_zovex.core.trigger.upcoming
import com.wangzan101.vexia_zovex.task.TriggerRuntime
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.BarIconButton
import com.wangzan101.vexia_zovex.ui.components.EmptyNote
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.components.SubPage
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import java.time.Instant
import com.wangzan101.vexia_zovex.i18n.uiLocale
import java.time.ZoneId
import com.wangzan101.vexia_zovex.chat.ui.draft
import com.wangzan101.vexia_zovex.settings.ui.models.refresh

/** Edit时就Notes,从系统Settings回来时Refresh。已绑定的Messaging channels仍可独立送达。 */
@Composable
internal fun ReminderNotificationWarning() {
    val context = LocalContext.current
    var blocked by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        blocked = !reminderNotificationsOn(context)
        onPauseOrDispose {}
    }
    if (blocked) {
        NoticeBanner(
            tr(R.string.reminder_notifications_off),
            Modifier.padding(vertical = 8.dp).testTag("reminder-notifications-off").clickable {
                val appSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                val target = if (!SystemPermissions.notificationsOn(context)) appSettings else
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, TaskService.CHANNEL_RESULT)
                runCatching { context.startActivity(target) }.recoverCatching { context.startActivity(appSettings) }
            },
            tone = TileTone.Warn,
        )
    }
}

/**
 * Saved的Scheduled task:分「Running」「Paused」两段,每条三行(做什么", "什么时候与Down次", "Up次结果),Right边开关。
 * 点一行升起Actions面板，可ViewRun history。RightUp角可手动New；Save后让调度器重New布置系统闹钟。
 */
@Composable
fun PlansScreen(
    context: Context, onBack: () -> Unit, onOpenConversation: (String) -> Unit,
    /** 页底「May not run on time with the screen off」:跳到Settings › Phone control的「Screen off and locked」一组。 */
    onOpenScreenOff: () -> Unit = {},
) {
    BackHandler(onBack = onBack)
    var snapshot by remember { mutableStateOf(TriggerRuntime.snapshot(context)) }
    var creating by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<TriggerDefinition?>(null) }
    var copying by remember { mutableStateOf<TriggerDefinition?>(null) }
    var deleting by remember { mutableStateOf<TriggerDefinition?>(null) }
    var acting by remember { mutableStateOf<TriggerDefinition?>(null) }
    var viewingHistory by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val deviceAccess = remember(context) {
        (context.applicationContext as? com.wangzan101.vexia_zovex.VexiaZovexApp)?.deviceAccess?.settings
    }
    // 从系统Settings回来时重读
    LifecycleResumeEffect(Unit) {
        snapshot = TriggerRuntime.snapshot(context)
        onPauseOrDispose {}
    }
    fun refresh() { snapshot = TriggerRuntime.snapshot(context) }
    // 任务Server在Background写回执行Status。计划到点时重读，之后跟进「Running」和「Result needs checking」的窗口。
    LaunchedEffect(Unit) {
        val runs = PlanRunsInFlight()
        while (true) {
            delay(PLAN_POLL_MS)
            if (runs.check(snapshot, System.currentTimeMillis())) refresh()
        }
    }
    fun act(block: () -> Unit = {}): Boolean =
        runCatching { block(); refresh(); error = null }
            .onFailure { error = it.message ?: tr(R.string.op_failed) }
            .isSuccess

    // 开着的(含正在跑的)在Up一张卡,关着的和跑完Failed的一次性任务在Down一张;拨开关只在原地变,不跳走。分法见 [planSection]
    val nowMs = System.currentTimeMillis()
    val sorted = snapshot.triggers.sortedBy { it.nextAtMs }
    val on = sorted.filter { planSection(it, snapshot.windows, nowMs) == PlanSection.Running }
    val off = sorted.filter { planSection(it, snapshot.windows, nowMs) != PlanSection.Running }
    // Mini appsData source的计划标「属于 <Name>」:Name按 miniappId 现查(Rename chat后也对),查不到用 id
    val miniAppNames = remember(snapshot) { miniAppNames(context, snapshot.triggers) }
    val feedTitles = remember(snapshot) { feedPlanTitles(context, snapshot.triggers) }

    SubPage(
        tr(R.string.drawer_plans), onBack,
        right = {
            BarIconButton(VexiaZovexIcons.Plus, tr(R.string.plans_add), {
                creating = ConversationStore.shared(context).newConversation()
            })
        },
    ) {
        error?.let { Text(it, Modifier.padding(bottom = 8.dp), style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.bad) }
        if (snapshot.triggers.any { it.reminderText != null }) ReminderNotificationWarning()
        if (snapshot.triggers.isEmpty()) {
            EmptyNote(tr(R.string.plans_empty))
        }
        listOf(on, off).filter { it.isNotEmpty() }.forEachIndexed { k, plans ->
            if (k > 0) Spacer(Modifier.height(12.dp))
            GroupCard {
                plans.forEachIndexed { i, plan ->
                    val last = latestPlanWindow(snapshot.windows, plan.id)
                    // 过期的一次性计划不能拨开(见 [canTogglePlan]):User应Switch「Make a copy」重排Time。
                    val canToggleHere = canTogglePlan(plan, snapshot.windows, nowMs)
                    PlanRow(plan, feedTitles[plan.id] ?: plan.reminderText ?: plan.goal, last, first = i == 0, canToggle = canToggleHere,
                        miniApp = plan.miniappId?.let { miniAppNames[it] ?: it },
                        onClick = { acting = plan }, onToggle = { on -> act { TriggerRuntime.setEnabled(context, plan.id, on) } })
                }
            }
        }
        // 熄屏", "锁屏时有要处理的(Exact alarms", "电池", "Automatic解锁)才放一行,点了去Phone control处理
        if (deviceAccess != null) ScreenOffSummaryRow(deviceAccess, onOpenScreenOff)
        if (snapshot.triggers.isNotEmpty()) FooterNote(tr(R.string.plans_footer))
    }

    acting?.let { plan ->
        ActionSheet(
            feedTitles[plan.id] ?: plan.reminderText ?: plan.goal,
            listOf(
                SheetAction(tr(R.string.plans_open_chat)) { onOpenConversation(plan.threadId) },
                SheetAction(tr(R.string.plans_run_history)) {
                    if (act()) viewingHistory = plan.id
                },
                SheetAction(tr(R.string.plans_run_now)) {
                    if (act { TriggerRuntime.runNow(context, plan.id) }) {
                        Toast.makeText(context, tr(R.string.plans_started_toast), Toast.LENGTH_SHORT).show()
                    }
                },
                SheetAction(tr(R.string.plans_edit_time)) { editing = plan },
                SheetAction(tr(R.string.plans_copy)) { copying = plan },
                SheetAction(tr(R.string.confirm_delete), destructive = true) { deleting = plan },
            ),
            onDismiss = { acting = null },
        )
    }

    viewingHistory?.let { id ->
        PlanRunHistoryDialog(snapshot, id, onDismiss = { viewingHistory = null })
    }

    creating?.let { threadId ->
        PlanEditorDialog(
            original = null,
            newThreadId = threadId,
            onDismiss = { creating = null },
            onSave = { plan ->
                if (act { TriggerRuntime.schedule(context, plan) }) creating = null
            },
            deviceAccess = deviceAccess,
        )
    }

    copying?.let { plan ->
        val draft = remember(plan.id) { plan.toCopyPlanDraft(System.currentTimeMillis()) }
        PlanEditorDialog(
            original = null,
            newThreadId = plan.threadId,
            onDismiss = { copying = null },
            onSave = { copy ->
                if (act { TriggerRuntime.schedule(context, copy) }) copying = null
            },
            initialDraft = draft,
            deviceAccess = deviceAccess,
        )
    }

    editing?.let { plan ->
        PlanEditorDialog(
            original = plan,
            newThreadId = plan.threadId,
            onDismiss = { editing = null },
            onSave = { updated ->
                if (act { TriggerRuntime.schedule(context, updated, original = plan) }) editing = null
            },
            deviceAccess = deviceAccess,
        )
    }
    deleting?.let { plan ->
        VexiaZovexDialog(onDismissRequest = { deleting = null }, title = { Text(tr(R.string.plans_delete_title)) },
            text = { Text(feedTitles[plan.id] ?: plan.goal) },
            confirmButton = { TextButton(onClick = { act { TriggerRuntime.remove(context, plan.id) }; deleting = null }) {
                Text(tr(R.string.confirm_delete), color = VexiaZovexTheme.colors.bad)
            } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr(R.string.cancel)) } })
    }
}

@Composable
private fun PlanRunHistoryDialog(snapshot: TriggerSnapshot, planId: String, onDismiss: () -> Unit) {
    val windows = remember(snapshot, planId) { snapshot.recentWindows(planId, 10) }
    val is24Hour = systemUses24Hour()
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.plans_run_history)) },
        text = {
            if (windows.isEmpty()) {
                Text(tr(R.string.plans_never_run))
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    windows.forEachIndexed { index, window ->
                        ListRow(
                            icon = null,
                            title = formatPlanTime(window.claimedAtMs, is24Hour),
                            subtitle = windowLabel(window),
                            first = index == 0,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(tr(R.string.ok_got_it)) } },
    )
}

@Composable
private fun PlanRow(plan: TriggerDefinition, title: String, last: TriggerWindow?, first: Boolean, canToggle: Boolean,
    miniApp: String?, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    val status = when (planRowStatus(plan, last)) {
        PlanRowStatus.Running -> tr(R.string.drawer_running)
        PlanRowStatus.RunningNow -> tr(R.string.plans_running_now)
        PlanRowStatus.Done -> tr(R.string.plans_done)
        PlanRowStatus.Checked -> tr(R.string.plans_checked)
        PlanRowStatus.Failed -> tr(R.string.step_failed)
        PlanRowStatus.ResultPending -> tr(R.string.plans_result_pending)
        PlanRowStatus.Paused -> tr(R.string.chat_paused)
    }
    val is24Hour = systemUses24Hour()
    val repeat = planRepeatText(plan, is24Hour)
    val subtitle = plan.conditionGoal?.let {
        tr(if (plan.notifyWhen == ConditionNotify.EachTimeMet) R.string.plans_condition_each else R.string.plans_condition, it, repeat)
    } ?: repeat
    val shownSubtitle = listOfNotNull(miniApp?.let { tr(R.string.miniapp_plan_belongs, it) }, subtitle).joinToString(" · ")
    val c = VexiaZovexTheme.colors
    val detailColor = when {
        last?.state == TriggerWindowState.Delivered -> c.ok
        last?.state == TriggerWindowState.Failed -> c.bad
        !plan.enabled && last?.state == TriggerWindowState.Unknown -> c.warn
        else -> c.ink3
    }
    val detail = when {
        last != null -> lastResult(plan, last, is24Hour)
        !plan.enabled -> status
        else -> tr(R.string.plans_never_run)
    }
    ListRow(
        null, title, shownSubtitle, first = first, titleMaxLines = 2,
        detail = detail,
        detailColor = detailColor,
        onClick = onClick,
    ) { VexiaZovexSwitch(plan.enabled, onToggle, enabled = canToggle) }
}

/** 计划页的三段:运行Medium", "Stopped", "Done。 */
internal enum class PlanSection { Running, Stopped, Completed }

/** 副Title里的Status:运行Medium", "Running", "Done", "Checked", "Error", "Result needs checking", "Paused。 */
internal enum class PlanRowStatus { Running, RunningNow, Done, Checked, Failed, ResultPending, Paused }

/** 这一次已经派出", "还没定Down来:一次性计划被认领时 enabled 会被置 false,但这不算跑完。 */
private val RUN_IN_FLIGHT = setOf(TriggerWindowState.Claimed, TriggerWindowState.Dispatched, TriggerWindowState.ActionDispatched)

/**
 * 计划归哪一段。Recent一次仍在途就算运行Medium，哪怕 enabled 已是 false（一次性计划到点被认领时就是这样）。
 * Done:单次计划(NoneInterval", "None日历Time)关着", "这次没在跑且时刻已过——跑完送达后调度器会把它删掉;
 * Stopped:其余关着的,Package括User手动Pause", "还没到点的单次计划(它还能再Open)。
 */
internal fun planSection(plan: TriggerDefinition, windows: List<TriggerWindow>, nowMs: Long): PlanSection = when {
    plan.enabled || latestPlanWindow(windows, plan.id)?.state in RUN_IN_FLIGHT -> PlanSection.Running
    plan.intervalMs == null && plan.calendarTime == null && plan.nextAtMs <= nowMs -> PlanSection.Completed
    else -> PlanSection.Stopped
}

/** 行Status:开着的写运行Medium;关着但[last]这一次还在跑写Running,不能写成Paused;其余看Up次结果。 */
internal fun planRowStatus(plan: TriggerDefinition, last: TriggerWindow?): PlanRowStatus = when {
    plan.enabled -> PlanRowStatus.Running
    last != null && last.state in RUN_IN_FLIGHT -> PlanRowStatus.RunningNow
    last?.state == TriggerWindowState.Delivered -> PlanRowStatus.Done
    last?.state == TriggerWindowState.Skipped -> PlanRowStatus.Checked
    last?.state == TriggerWindowState.Failed -> PlanRowStatus.Failed
    last?.state == TriggerWindowState.Unknown -> PlanRowStatus.ResultPending
    else -> PlanRowStatus.Paused
}

/** Recent窗口的比较:先按认领Time,再按到期Time,和 [TriggerSnapshot.recentWindows] 的排序一致。 */
private val LATEST_WINDOW_ORDER: Comparator<TriggerWindow> =
    compareBy<TriggerWindow> { it.claimedAtMs }.thenBy { it.dueAtMs }

/**
 * 计划Recent的一次窗口:优先在途窗口,其余按认领Time", "再按到期Time取最New(和 [TriggerSnapshot.recentWindows] 一致)。
 * 在途窗口Works就是Recent认领的一次(一次没收尾不会认领New的一次),手动执行Until得早", "原时段之后才被认领时也会选它;
 * 但一条比RecentRecords还早的未收尾Records不能盖住之后才Until的窗口,否则分段", "行Status和轮询会互相矛盾。
 * 不能按到期Time选:原时段的到期TimeEarlier,会选到已Until的手动执行窗口。
 */
internal fun latestPlanWindow(windows: List<TriggerWindow>, planId: String): TriggerWindow? {
    val mine = windows.filter { it.triggerId == planId }
    val latest = mine.maxWithOrNull(LATEST_WINDOW_ORDER) ?: return null
    return mine.filter { it.state in RUN_IN_FLIGHT && it.claimedAtMs >= latest.claimedAtMs }
        .maxWithOrNull(LATEST_WINDOW_ORDER) ?: latest
}

/**
 * 开关能不能拨。Paused", "一次性(NoneInterval和日历Time)且 nextAt 已过的计划一律不能Open again:
 * 它可能因为手动执行还在「运行Medium」,orUp次Error/Skipped留在「Done」;Open会按过期的 nextAt 重排闹钟而误触发。
 * 其余交给 [canToggle],循环计划和未到点计划保持原行为。
 */
internal fun canTogglePlan(plan: TriggerDefinition, windows: List<TriggerWindow>, nowMs: Long): Boolean =
    if (!plan.enabled && plan.intervalMs == null && plan.calendarTime == null && plan.nextAtMs <= nowMs) false
    else plan.canToggle(windows)

/** 列表里的Time:Today", "Tomorrow直接写,其余Date用界面Language的Medium等Format;钟点跟系统的 12/24 hours制。 */
internal fun formatPlanTime(ms: Long, use24Hour: Boolean): String {
    val zdt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    val date = PlanTimeFormat.formatFriendlyDate(zdt.toLocalDate(), java.time.LocalDate.now(zdt.zone), tr(R.string.plans_today), tr(R.string.plans_tomorrow), uiLocale())
    return "$date ${ClockFormat.formatTime(zdt.toLocalTime(), use24Hour, uiLocale())}"
}

/** 列表里用到的Mini apps id → Name;NoneMini apps的计划时不去读登记,读不出来就都用 id。 */
private fun miniAppNames(context: Context, plans: List<TriggerDefinition>): Map<String, String> {
    if (plans.none { it.miniappId != null }) return emptyMap()
    return runCatching { com.wangzan101.vexia_zovex.miniapp.MiniApps.get(context).store.list().associate { it.id to it.name } }
        .getOrDefault(emptyMap())
}

/**
 * Data source排的计划 id → 给人看的Title（Data source自己的Name，见 [com.wangzan101.vexia_zovex.core.miniapp.Feeds.planTitle]）；
 * 计划的 goal 是给None人在场的 Run 的，带着固定收尾和Mini apps id。None这类计划时不读清单，读不出来的就不在表里", "照旧Show goal。
 */
private fun feedPlanTitles(context: Context, plans: List<TriggerDefinition>): Map<String, String> {
    val feedPlans = plans.filter { it.miniappId != null && it.miniappFeed != null }
    if (feedPlans.isEmpty()) return emptyMap()
    val store = runCatching { com.wangzan101.vexia_zovex.miniapp.MiniApps.get(context).store }.getOrNull() ?: return emptyMap()
    val manifests = feedPlans.mapNotNull { it.miniappId }.distinct().associateWith { id -> runCatching { store.manifest(id) }.getOrNull() }
    return feedPlans.mapNotNull { plan ->
        com.wangzan101.vexia_zovex.core.miniapp.Feeds.planTitle(plan, manifests[plan.miniappId])?.let { plan.id to it }
    }.toMap()
}

/**
 * 什么时候跑,用人话写:「Daily 08:00」「周一", "周三 08:00」「每 30 分钟」「12月15日 09:00」。
 * Time zone和Phone不同时才在后面写Up;一次性的写Date和时刻,不再另写「Down次」。
 */
internal fun planRepeatText(plan: TriggerDefinition, use24Hour: Boolean): String {
    val zone = plan.calendarZone.takeIf { plan.calendarTime != null && it != ZoneId.systemDefault().id }?.let { " ($it)" }.orEmpty()
    return when {
        plan.calendarTime != null -> {
            val days = if (plan.calendarDays.isEmpty()) tr(R.string.plans_every_day) else plan.calendarDays.joinToString(tr(R.string.list_sep)) {
                if (it in 1..7) java.time.DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.SHORT, uiLocale()) else "?"
            }
            "$days ${plan.calendarClocks().joinToString(tr(R.string.list_sep))}$zone"
        }
        plan.intervalMs != null -> trPlural(R.plurals.plans_every_minutes, (plan.intervalMs!! / 60_000).toInt())
        // 实际会跑的时刻:被「Only run during」推后的照推后的写,已到点的写Now
        else -> tr(R.string.plans_once_at, formatPlanTime(upcoming(plan, System.currentTimeMillis(), 1).firstOrNull() ?: plan.nextAtMs, use24Hour))
    }
}

/** Up次结果:Time", "结果;那次检查Remember了Value时一起Show(检查Error", "结果Unknown的那一次NoneValue,不拿Earlier的充数)。 */
private fun lastResult(plan: TriggerDefinition, w: TriggerWindow, use24Hour: Boolean): String {
    val value = plan.lastValue?.takeIf { w.state in setOf(TriggerWindowState.Skipped, TriggerWindowState.ActionDispatched, TriggerWindowState.Delivered) }
    return if (value != null) tr(R.string.plans_last_value, formatPlanTime(w.dueAtMs, use24Hour), windowLabel(w), value)
    else tr(R.string.plans_last, formatPlanTime(w.dueAtMs, use24Hour), windowLabel(w))
}

private fun windowLabel(w: TriggerWindow): String = when (w.state) {
    TriggerWindowState.Delivered -> tr(R.string.plans_delivered)
    TriggerWindowState.Skipped -> when (w.reason) {
        CONDITION_NOT_MET -> tr(R.string.plans_not_met)
        CONDITION_COOLDOWN -> tr(R.string.plans_cooldown)
        CONDITION_PLAN_EDITED -> tr(R.string.trace_cancelled)
        CONDITION_PLAN_DISABLED -> tr(R.string.trace_cancelled)
        else -> tr(R.string.plans_unchanged)
    }
    TriggerWindowState.Failed -> failedReason(w)?.let { tr(R.string.plans_failed_reason, it) } ?: tr(R.string.step_failed)
    TriggerWindowState.Unknown -> tr(R.string.plans_result_pending)
    TriggerWindowState.Claimed, TriggerWindowState.Dispatched, TriggerWindowState.ActionDispatched -> tr(R.string.plans_running_now)
}

/** Failed的那一次Remember的原因（设计稿 §17：计划页ShowError原因），压成一行；没记", "只有空白or不是Error时为 null，照旧只写「Failed」。 */
internal fun failedReason(w: TriggerWindow): String? =
    w.reason?.takeIf { w.state == TriggerWindowState.Failed }?.trim()?.replace(Regex("\\s*\\n\\s*"), " ")?.ifBlank { null }

/**
 * Enabled计划到点且进入可执行窗口时重读。计划的Recent一次（和列表的「Up次」同一次）None yet定Down来时也接着重读。
 * 只有送达", "Skipped", "Error不会再变（和 `TriggerStore.mark` 一样）。
 * 「Result needs checking」有两种：任务Server在结果存Down后先停了，判完结局几秒内就Change成送达orError，要接着重读；
 * 派发Forward程重启", "派发Error记的那种永远定不Down来。分不出是哪种，就从页面头一次看到它Unknown算起，最多再重读 [pendingMaxMs]，过了当它定Down了。
 */
internal class PlanRunsInFlight(private val pendingMaxMs: Long = PENDING_POLL_MAX_MS) {
    private val pendingSince = mutableMapOf<String, Long>()

    fun check(snapshot: TriggerSnapshot, nowMs: Long): Boolean {
        val latest = snapshot.windows.groupBy { it.triggerId }.mapNotNull { (planId, ws) -> latestPlanWindow(ws, planId) }
        val pending = latest.filter { it.state == TriggerWindowState.Unknown }.map { it.key }.toSet()
        pendingSince.keys.retainAll(pending)
        return latest.any { w ->
            when (w.state) {
                in SETTLED -> false
                TriggerWindowState.Unknown -> nowMs - pendingSince.getOrPut(w.key) { nowMs } < pendingMaxMs
                else -> true
            }
        } || snapshot.triggers.any { it.enabled && it.nextAtMs <= nowMs && it.executionAtOrAfter(nowMs) <= nowMs }
    }
}

private val SETTLED = setOf(TriggerWindowState.Delivered, TriggerWindowState.Skipped, TriggerWindowState.Failed)

/** 「Result needs checking」最多跟着重读这么久：判结局（可能要再问一次Model）一般远用不了这么久。 */
private const val PENDING_POLL_MAX_MS = 3 * 60_000L

/** 有计划在跑时重读的Interval。 */
private const val PLAN_POLL_MS = 2_000L
