package com.wangzan101.vexia_zovex.proactive.ui

import com.wangzan101.vexia_zovex.proactive.LearnFeed
import com.wangzan101.vexia_zovex.proactive.LearnState
import com.wangzan101.vexia_zovex.proactive.LearnStatus
import com.wangzan101.vexia_zovex.proactive.ProactiveRuntime
import com.wangzan101.vexia_zovex.proactive.TriageState
import com.wangzan101.vexia_zovex.proactive.TriageStatus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.phone.a11y.launchableApps
import com.wangzan101.vexia_zovex.core.proactive.NoticeFilter
import com.wangzan101.vexia_zovex.core.proactive.NoticeRecord
import com.wangzan101.vexia_zovex.core.proactive.TriageDecision
import com.wangzan101.vexia_zovex.core.proactive.TriageConsent
import com.wangzan101.vexia_zovex.core.proactive.TriageGate
import com.wangzan101.vexia_zovex.core.proactive.TriageMark
import com.wangzan101.vexia_zovex.core.proactive.TriageNote
import com.wangzan101.vexia_zovex.core.proactive.TriageTarget
import com.wangzan101.vexia_zovex.core.proactive.TriageVerdict
import com.wangzan101.vexia_zovex.core.model.usage.ProactiveBudget
import com.wangzan101.vexia_zovex.ui.components.EmptyNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.core.proactive.ObservedContact
import com.wangzan101.vexia_zovex.core.proactive.NoticeInbox
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 收件箱Preview里每条NotificationsDown最多Show几段之前的Text。 */
private const val HISTORY_SHOWN = 5

/**
 * Developer options › Notification diagnostics:监ListenStatus", "Today的计数和用量", "Worth a look的反馈数", "判定和归纳的Status", "每个 App 的归纳计数", "
 * Recent收到的Notifications和判定结果。排查问题时用,不放在Read notifications页Up。
 */
@Composable
fun ProactiveDiagScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val runtime = (context.applicationContext as VexiaZovexApp).proactive
    val enabled by runtime.enabled.collectAsState()
    val connected by runtime.isConnected.collectAsState()
    val allowed by runtime.allowed.state.collectAsState()
    val inbox by runtime.inbox.state.collectAsState()
    val triage by runtime.triageState.collectAsState()
    val learnState by runtime.learnState.collectAsState()
    val contactsView by runtime.learnContactsView.collectAsState()
    val limit by runtime.triageLimit.collectAsState()
    val hints by runtime.hints.collectAsState()
    var target by remember { mutableStateOf<TriageTarget?>(null) }
    LaunchedEffect(enabled) { target = if (enabled) runtime.triageTarget() else null }
    var authorized by remember { mutableStateOf(runtime.authorized()) }
    LaunchedEffect(connected) { authorized = runtime.authorized() }
    var labels by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(Unit) {
        labels = withContext(Dispatchers.IO) {
            runCatching { launchableApps(context.packageManager, context.packageName) }.getOrDefault(emptyList()).toMap()
        }
    }
    var usageTick by remember { mutableStateOf(0) }
    if (enabled) {
        val version by remember { runtime.usageVersion() }.collectAsState()
        LaunchedEffect(version) { usageTick++ }
    }
    val (tokens, calls) = remember(enabled, usageTick, triage, learnState) { if (enabled) runtime.triageUsage() else 0L to 0L }
    val budgetOut = enabled && ProactiveBudget.exhausted(tokens, calls, limit) != null
    val timeFormat = remember { android.text.format.DateFormat.getTimeFormat(context) }
    val dateFormat = remember { android.text.format.DateFormat.getMediumDateFormat(context) }
    PageScaffold(stringResource(R.string.proactive_diag_title), onBack) {
        Diagnostics(
            runtime, enabled, connected, authorized, TriageGate.of(true, target?.let(TriageConsent::of), target), inbox, triage, learnState, budgetOut, allowed,
            contactsView.contacts,
            stringResource(R.string.proactive_triage_budget, tokenBudgetNumber(tokens), tokenBudgetNumber(limit), calls.toInt(), ProactiveBudget.callLimit(limit).toInt()),
            stringResource(R.string.notice_hint_feedback, hints.seenTotal, hints.dismissedUnseenTotal),
            { labels[it] ?: it }, timeFormat, dateFormat,
        )
    }
}

/**
 * 诊断:监ListenStatus", "Today的计数", "判定和归纳的Status", "Error的Try again", "每个 App 的归纳计数", "Recent收到的Notifications和判定结果。
 * 排查问题时用,平时None看。计数里不Show任何NotificationsText;「Recent notifications」Show的是还在内存里的那些。
 */
@Composable
private fun Diagnostics(
    runtime: ProactiveRuntime,
    enabled: Boolean,
    connected: Boolean,
    authorized: Boolean,
    gate: TriageGate,
    inbox: NoticeInbox.Snapshot,
    triage: TriageState,
    learn: LearnState,
    budgetOut: Boolean,
    allowed: Set<String>,
    contacts: List<ObservedContact>,
    /** Today用了多少 Token", "多少次请求(和Up限)。 */
    usage: String,
    /** Worth a look:看过的和没看就处理了的条数。 */
    hintFeedback: String,
    label: (String) -> String,
    timeFormat: java.text.DateFormat,
    dateFormat: java.text.DateFormat,
) {
    GroupCard {
        val state = when {
            connected -> R.string.proactive_state_connected
            !authorized -> R.string.proactive_state_unauthorized
            else -> R.string.proactive_state_unbound
        }
        ListRow(null, stringResource(R.string.proactive_listener, stringResource(state)), first = true)
        ListRow(null, stringResource(R.string.proactive_counts, inbox.received, inbox.kept))
        ListRow(null, usage)
        ListRow(null, hintFeedback)
        if (enabled && gate == TriageGate.Ready) {
            val c = triage.counts
            val counts = stringResource(R.string.proactive_triage_counts, c.pending + c.sending, c.judged, c.failed, c.cooling)
            val line = when {
                triage.status == TriageStatus.TokensUsedUp -> stringResource(R.string.proactive_triage_state_tokens)
                triage.status == TriageStatus.CallsUsedUp -> stringResource(R.string.proactive_triage_state_calls)
                triage.status == TriageStatus.Busy -> stringResource(R.string.proactive_triage_state_busy)
                triage.status == TriageStatus.Unreachable -> stringResource(R.string.proactive_triage_state_unreachable)
                triage.status == TriageStatus.Sending -> counts + " · " + stringResource(R.string.proactive_triage_sending)
                else -> counts
            }
            ListRow(null, line, counts.takeIf { it != line && triage.status != TriageStatus.Sending })
            // 连不Up而停着时也给这个入口:那一批None记成Error(Error数是 0),不给的话User只能干等
            if (c.failed > 0 || triage.status == TriageStatus.Unreachable) {
                ListRow(null, stringResource(R.string.proactive_triage_retry), onClick = { runtime.retryTriage() })
            }
            val learnCounts = stringResource(R.string.proactive_learn_state, learn.pending, learn.buffered)
            val learnLine = when {
                budgetOut || learn.status == LearnStatus.BudgetUsedUp -> stringResource(R.string.proactive_learn_state_budget)
                learn.status == LearnStatus.Busy -> stringResource(R.string.proactive_triage_state_busy)
                learn.status == LearnStatus.StoreUnavailable -> stringResource(R.string.proactive_learn_state_store)
                learn.status == LearnStatus.Sending -> learnCounts + " · " + stringResource(R.string.proactive_learn_state_sending)
                else -> learnCounts
            }
            val last = learn.lastDistilledAtMs?.let {
                stringResource(R.string.proactive_learn_last, dateFormat.format(java.util.Date(it)) + " " + timeFormat.format(java.util.Date(it)))
            } ?: stringResource(R.string.proactive_learn_never)
            ListRow(null, learnLine, if (learnLine == learnCounts) last else "$learnCounts · $last")
        }
    }

    // 每个 App 归纳了多少(不ShowName):联系人比Name多很多,Speak明Notifications键不是一个会话一个
    val counted = allowed.filterNot(NoticeFilter::isSelf).sortedBy { label(it).lowercase() }
    if (counted.isNotEmpty()) {
        GroupLabel(stringResource(R.string.proactive_learn_apps))
        GroupCard {
            counted.forEachIndexed { i, pkg ->
                val f = learn.feed[pkg] ?: LearnFeed()
                val mine = contacts.filter { it.packageName == pkg }
                val reasons = f.contactDropped.entries.sortedBy { it.key.ordinal }.joinToString(", ") { "${it.key.name} ${it.value}" }
                ListRow(
                    null, label(pkg),
                    stringResource(R.string.proactive_learn_feed, f.captured, f.distilled, f.batches, f.failed, f.accepted, f.droppedTotal),
                    first = i == 0,
                    detail = stringResource(
                        R.string.proactive_learn_contacts_feed, mine.size, mine.map { it.name }.distinct().size, f.contactsAccepted, f.contactDroppedTotal,
                    ) + if (reasons.isEmpty()) " " else " ($reasons)",
                )
            }
        }
    }

    GroupLabel(stringResource(R.string.proactive_inbox))
    GroupCard {
        val latest = inbox.records.asReversed().take(20)
        if (latest.isEmpty()) EmptyNote(stringResource(R.string.proactive_inbox_empty))
        latest.forEach { r ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    "${label(r.packageName)} · ${timeFormat.format(java.util.Date(r.postedAtMs))}",
                    style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3,
                )
                if (r.title.isNotBlank()) Text(r.title, style = VexiaZovexType.Body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // 同一条NotificationsResend前Show过的话(Last一段就是Down面的正文,不重复);只ShowRecent HISTORY_SHOWN 段,Earlier的给个数
                val earlier = inbox.history[r.key].orEmpty().dropLast(1)
                if (earlier.size > HISTORY_SHOWN) {
                    Text(stringResource(R.string.proactive_history_more, earlier.size - HISTORY_SHOWN), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3)
                }
                earlier.takeLast(HISTORY_SHOWN).forEach { line ->
                    Text(line.text, style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (r.said.isNotBlank()) Text(r.said, style = VexiaZovexType.Body, color = VexiaZovexTheme.colors.ink2, maxLines = 6, overflow = TextOverflow.Ellipsis)
                if (enabled) triageLabel(triage.marks, r)?.let { tag ->
                    Text(tag, style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("proactive-triage-label"))
                }
            }
        }
    }
}

/**
 * 一条Notifications的判定标签:判定 · 理由(orBuilt inSpeak明);Error的SpeakError;还没判的None标签。理由按纯TextShow。
 * 判过(or判Error)之后又有NewContent的(在冷却", "or冷却过了在等再判),照旧ShowUp次的结果,紧跟一句「有NewContent,稍后再判」
 * (放在理由前面,理由长了被截掉的也不是它)。
 */
@Composable
private fun triageLabel(marks: Map<String, TriageMark>, r: NoticeRecord): String? {
    val any = marks[r.key] ?: return null
    if (any.postedAtMs != r.postedAtMs) {
        val newer = stringResource(R.string.proactive_triage_newer)
        return when (any) {
            is TriageMark.Done -> verdictLabel(any.verdict, newer)
            is TriageMark.Failed -> stringResource(R.string.proactive_triage_failed) + " · " + newer
        }
    }
    if (any is TriageMark.Failed) return stringResource(R.string.proactive_triage_failed)
    return verdictLabel((any as TriageMark.Done).verdict, null)
}

/** 判定 · [hint](有的话)· 理由(orBuilt inSpeak明)。 */
@Composable
private fun verdictLabel(v: TriageVerdict, hint: String?): String {
    val decision = stringResource(when (v.decision) {
        TriageDecision.Ignore -> R.string.proactive_triage_ignore
        TriageDecision.Remember -> R.string.proactive_triage_remember
        TriageDecision.Surface -> R.string.proactive_triage_surface
    })
    val why = when (v.note) {
        TriageNote.NoVerdict -> stringResource(R.string.proactive_triage_no_verdict)
        TriageNote.SurfaceCapped -> stringResource(R.string.proactive_triage_capped)
        null -> v.reason
    }
    return listOfNotNull(decision, hint, why.takeIf { it.isNotBlank() }).joinToString(" · ")
}

/** Show完整数字，避免紧凑Format把预算四舍五入成另一个Value。 */
private fun tokenBudgetNumber(value: Long): String = java.text.NumberFormat.getIntegerInstance().format(value)
