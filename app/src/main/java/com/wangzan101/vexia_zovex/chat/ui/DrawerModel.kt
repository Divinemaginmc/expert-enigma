package com.wangzan101.vexia_zovex.chat.ui


import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.chat.Project
import com.wangzan101.vexia_zovex.i18n.trPlural

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.wangzan101.vexia_zovex.chat.ConversationHit
import com.wangzan101.vexia_zovex.chat.ConversationSummary
import com.wangzan101.vexia_zovex.settings.Prerequisites
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle as DateTextStyle
import java.time.temporal.TemporalAdjusters
import com.wangzan101.vexia_zovex.i18n.uiLocale

/** Sidebar里的一条Conversations。[id] 为 null 是还没存进Conversations列表的CurrentConversations。 */
data class DrawerConversation(
    val id: String?,
    val title: String,
    val subtitle: String,
    val running: Boolean,
    val current: Boolean,
    val enabled: Boolean,
    /** LastChange动的Time(写在TitleRight边);还没存进Conversations列表的为空。 */
    val time: String = " ",
    /** Pin了:Title前一个Small图钉,Long-pressingMenu里是「Unpin」。 */
    val pinned: Boolean = false,
    /** 在Browser页Up对着一页From的Conversations:那个网站(主机名),Title后面一个「Web」Small标签;不是为 null。 */
    val site: String? = null,
    /** Branched from another chat出来的:Title前一个Small分支图标。 */
    val branch: Boolean = false,
    /** Archive了:Title前一个Small盒子图标,Long-pressingMenu里是「Unarchive」。 */
    val archived: Boolean = false,
    /** 已经存进Conversations列表(有ConversationsFiles);还没Speak过话的草稿为 false,不能Archive。 */
    val saved: Boolean = true,
    /** Archive的Time;Archive视图里按它分组", "算「Archive于几天前」。 */
    val archivedAt: Long? = null,
    /** Search results命Medium了正文:Open chat后跳到这条Messages;只有Title命Medium时为 null。 */
    val target: ChatTarget? = null,
    /** 所属Project分组 id;未归属Project时为 null。 */
    val projectId: String? = null,
    /** 所属Project分组Name(用于在Archived", "Search和Running列表里直接标明归属)。 */
    val projectName: String? = null,
)

/** 一次批量Archive的结果:Archive了几个", "几个因为在跑任务or是CurrentConversations没动。 */
data class ArchiveBatch(val archived: Int, val skipped: Int)

/** 刚Archive的那一条:底部给几秒钟的「Undo」。 */
data class ArchiveUndo(val id: String, val title: String)

/** Archive视图里的Time段:This weekArchive的", "This month早些时候的", "Earlier的。 */
enum class ArchivePeriod { ThisWeek, ThisMonth, Earlier }

/** Archive视图里的一组。[rows] 保持传进来的顺序(按ArchiveTime倒序)。 */
data class ArchiveGroup(val period: ArchivePeriod, val rows: List<DrawerConversation>)

/** Sidebar里的一个Project分组及其MembersConversations。 */
data class DrawerProjectGroup(val project: Project, val rows: List<DrawerConversation>)

/** Sidebar里的Conversations分段:Running", "Project分组", "Pin", "Recent。 */
data class DrawerSections(
    val running: List<DrawerConversation>,
    val recent: List<DrawerConversation>,
    val pinned: List<DrawerConversation> = emptyList(),
    val projects: List<DrawerProjectGroup> = emptyList(),
)

/** Select范围跟随列表：Search命Medium", "独立Archive列表，or普通Sidebar。None编号的行勾不了。 */
fun drawerSelectableIds(
    sections: DrawerSections,
    archived: List<DrawerConversation>,
    archivedView: Boolean,
    search: DrawerSearch? = null,
): Set<String> {
    val rows = when {
        archivedView -> archived
        search != null -> search.hits
        else -> sections.running + sections.pinned + sections.recent + sections.projects.flatMap { it.rows }
    }
    return rows.mapNotNull { it.id }.toSet()
}

/** 混选Archived和Unarchived的命Medium时，只提供适用于All选Medium项的DeleteActions。 */
internal fun DrawerSearch.selectedArchiveState(selected: Set<String>, filter: SearchArchiveFilter): Boolean? {
    val states = hits.filter { it.id in selected }.map { it.archived }.toSet()
    return if (states.isEmpty()) filter == SearchArchiveFilter.Archived else states.singleOrNull()
}

internal const val DRAWER_END_KEY = "end"

/** 普通Sidebar列表最Up面一项的键;NoneContent时只剩末尾占位。 */
internal fun drawerNormalFirstKey(
    sections: DrawerSections,
    showProjectsSection: Boolean,
    hasArchiveEntry: Boolean = false,
): String = when {
    sections.running.isNotEmpty() -> "h-running"
    showProjectsSection -> "h-projects"
    sections.pinned.isNotEmpty() -> "h-pinned"
    sections.recent.isNotEmpty() -> "h-recent"
    hasArchiveEntry -> "archive-entry"
    else -> DRAWER_END_KEY
}

/**
 * 普通列表顶部段键变化时是否该回到顶Up:
 * 首次进入or从StatusRestore时不强行回顶;从空列表首次加载出Content时必须回顶,避免按末尾占位键跳到底部;
 * 原本停在旧首项最顶Up", "而New段插在它前面时也回顶把New段露出来,已经往Down翻则保持CurrentLocation。
 */
internal fun shouldResetDrawerScrollToTop(
    previousFirstKey: String?,
    currentFirstKey: String,
    firstVisibleKey: Any?,
    firstVisibleScrollOffset: Int,
): Boolean {
    if (previousFirstKey == null || previousFirstKey == currentFirstKey) return false
    if (previousFirstKey == DRAWER_END_KEY) return true
    return firstVisibleKey == previousFirstKey && firstVisibleScrollOffset == 0
}

/** Search候选:删掉的当场不搜;再按ArchiveStatus筛,All时Archive的也搜(结果行带ArchiveMark)。 */
internal fun drawerSearchCandidates(
    all: List<ConversationSummary>,
    deleted: Set<String>,
    filter: SearchArchiveFilter,
): List<ConversationSummary> =
    all.asSequence()
        .filter { it.id !in deleted }
        .filter {
            when (filter) {
                SearchArchiveFilter.All -> true
                SearchArchiveFilter.Active -> it.archivedAt == null
                SearchArchiveFilter.Archived -> it.archivedAt != null
            }
        }
        .map { it.copy(title = ChatCopy.plainTitle(it.title)) }
        .toList()

/** Search拿到的原始命Medium;Show前再按此刻的Pin", "运行", "TimeUse成Sidebar里的行。 */
internal data class SearchOutcome(
    val query: String,
    val hits: List<ConversationHit>,
    val searching: Boolean,
    val truncated: Boolean = false,
)

/** CurrentConversations在Sidebar里的Look:有None任务在跑", "Title", "副Title(在做什么)。 */
/**
 * 前台派出去", "在这条Chat [id] 名Down跑的事,Sidebar行Down面那句:一件写它On it什么,几件写「n 件On it」;None为 null。
 * [byShown] 见 [ChatViewModel.runningByShown],[goal] 给出某个任务Conversations正On it的事。
 */
fun deskWorkLine(id: String?, byShown: Map<String, List<String>>, goal: (String) -> String?): String? {
    val kids = id?.let(byShown::get)?.filter { it != id }.orEmpty()
    return when (kids.size) {
        0 -> null
        1 -> goal(kids[0])?.let(ChatCopy::plainTitle)?.ifBlank { null }
        else -> tr(R.string.desk_pill_many, kids.size)
    }
}

data class CurrentConversation(val id: String?, val running: Boolean, val title: String, val subtitle: String)

/**
 * 「Running」是有任务在跑的Conversations和首条Text还没落盘的Conversations;「Pin」是其余Pin了的Conversations,RecentPin的在前;
 * 「Recent」是剩Down的Conversations,RecentChange过的在前。每个Conversations只出Now一段里:Pin的Conversations有任务在跑时列在Running(带图钉),跑完回到Pin。
 * Archive的Conversations不进Pin和Recent,但仍然在跑任务时列在Running;Current正在看的那个即使Archive了也留着,方便知道自己在哪。
 */
fun drawerSections(
    all: List<ConversationSummary>,
    current: CurrentConversation,
    others: List<String>,
    otherTitle: (String) -> String?,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    projects: List<Project> = emptyList(),
    pendingReplyTitles: Map<String, String> = emptyMap(),
    otherSubtitle: (String) -> String? = { null },
): DrawerSections {
    val byId = all.associateBy { it.id }
    val projectNames = projects.associate { it.id to it.name }
    fun timeOf(id: String?) = byId[id]?.takeIf { it.updatedAt != 0L }?.let { conversationTime(it.updatedAt, now, zone) }.orEmpty()
    fun pinned(id: String?) = byId[id]?.pinnedAt != null
    fun archived(id: String?) = byId[id]?.archivedAt != null
    fun saved(id: String?) = byId[id]?.updatedAt?.let { it != 0L } ?: false
    fun projectOf(id: String?) = byId[id]?.projectId?.takeIf { it in projectNames }
    val unsavedReplies = pendingReplyTitles.filterKeys { !saved(it) }
    val currentReply = current.id?.let(unsavedReplies::get)
    val running = buildList {
        if (current.running || currentReply != null) {
            val pid = projectOf(current.id)
            val title = current.title.ifBlank { currentReply?.let(ChatCopy::plainTitle).orEmpty() }.ifBlank { tr(R.string.chat_new) }
            add(DrawerConversation(current.id, title, current.subtitle, true, true, true, time = timeOf(current.id), pinned = pinned(current.id), site = byId[current.id]?.page?.host, branch = byId[current.id]?.branchOf != null, archived = archived(current.id), saved = saved(current.id), projectId = pid, projectName = pid?.let(projectNames::get)))
        }
        (others + unsavedReplies.keys).filter { it != current.id }.distinct().forEach { id ->
            val title = (unsavedReplies[id] ?: byId[id]?.title ?: otherTitle(id))?.let(ChatCopy::plainTitle)?.ifBlank { null } ?: tr(R.string.drawer_running_task)
            val pid = projectOf(id)
            add(DrawerConversation(id, title, otherSubtitle(id) ?: tr(R.string.drawer_running), running = true, current = false, enabled = true, time = timeOf(id), pinned = pinned(id), site = byId[id]?.page?.host, branch = byId[id]?.branchOf != null, archived = archived(id), saved = saved(id), projectId = pid, projectName = pid?.let(projectNames::get)))
        }
    }
    val runningIds = running.mapNotNull { it.id }.toSet()
    fun entry(s: ConversationSummary): DrawerConversation =
        drawerEntry(s, current.id, running = s.id in runningIds, time = timeOf(s.id), subtitle = originLabel(s.origin).orEmpty(),
            projectName = s.projectId?.let(projectNames::get))
    // Archive的Conversations不在主列表里;Current正在看的那个例外,不然OpenArchiveConversations后不知道自己在哪
    val rest = all.filter { it.id !in runningIds && (it.archivedAt == null || it.id == current.id) }
    val grouped = rest.filter { it.projectId != null && it.projectId in projectNames }.groupBy { it.projectId!! }
    val projectGroups = projects.map { project ->
        val rows = grouped[project.id].orEmpty()
            .sortedWith(compareByDescending<ConversationSummary> { it.pinnedAt != null }.thenByDescending { it.pinnedAt ?: 0L }.thenByDescending { it.updatedAt })
            .map(::entry)
        DrawerProjectGroup(project, rows)
    }
    val standalone = rest.filter { it.projectId == null || it.projectId !in projectNames }
    val pinnedRows = standalone.filter { it.pinnedAt != null }.sortedByDescending { it.pinnedAt }.map(::entry)
    val recent = standalone.asSequence().filter { it.pinnedAt == null }.take(MAX_RECENT).map(::entry).toList()
    return DrawerSections(running, recent, pinnedRows, projectGroups)
}

/** 一条Conversations在Sidebar里的Look:Sidebar列表和Search results共用，免得两处规则走岔。 */
/** Conversations从哪来的那几个字(「经 Claude」「From a computer」);在 Vexia Zovex 里开的为 null。 */
internal fun originLabel(origin: ConversationSummary.Origin?): String? = when (origin) {
    is ConversationSummary.Origin.Via -> tr(R.string.chat_source_via, origin.name)
    ConversationSummary.Origin.Computer -> tr(R.string.chat_source_mcp)
    null -> null
}

internal fun drawerEntry(
    s: ConversationSummary,
    currentId: String?,
    running: Boolean,
    time: String,
    subtitle: String = " ",
    target: ChatTarget? = null,
    projectName: String? = null,
): DrawerConversation {
    val isCurrent = s.id == currentId
    return DrawerConversation(
        s.id, ChatCopy.plainTitle(s.title), subtitle, running, isCurrent, true, time,
        pinned = s.pinnedAt != null, site = s.page?.host, branch = s.branchOf != null,
        archived = s.archivedAt != null, saved = s.updatedAt != 0L, archivedAt = s.archivedAt, target = target,
        projectId = s.projectId, projectName = projectName,
    )
}

/** Conversations的Time:Today写时刻,Yesterday写「Yesterday」,一周内写星期几,今年写几月几日,Earlier带年份。 */
fun conversationTime(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day: LocalDate = t.toLocalDate()
    val days = today.toEpochDay() - day.toEpochDay()
    return when {
        days <= 0L -> "%d:%02d".format(t.hour, t.minute)
        days == 1L -> tr(R.string.drawer_yesterday)
        days < 7L -> t.dayOfWeek.getDisplayName(DateTextStyle.SHORT, uiLocale())
        day.year == today.year -> tr(R.string.date_month_day, day.monthValue, day.month.getDisplayName(DateTextStyle.SHORT, uiLocale()), day.dayOfMonth)
        else -> tr(R.string.date_year_month_day, day.year, day.monthValue, day.month.getDisplayName(DateTextStyle.SHORT, uiLocale()), day.dayOfMonth)
    }
}

/** Archive的Time落在哪一段:This week(周一起算)", "This month早些时候", "Earlier。 */
fun archivePeriod(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): ArchivePeriod {
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return when {
        !day.isBefore(weekStart) -> ArchivePeriod.ThisWeek
        day.year == today.year && day.month == today.month -> ArchivePeriod.ThisMonth
        else -> ArchivePeriod.Earlier
    }
}

/** Archive视图按Time段分组;没记ArchiveTime的归到「Earlier」,不会漏掉。空组不出现。 */
fun archiveGroups(
    rows: List<DrawerConversation>,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<ArchiveGroup> =
    ArchivePeriod.values().mapNotNull { period ->
        val group = rows.filter {
            (it.archivedAt?.let { at -> archivePeriod(at, now, zone) } ?: ArchivePeriod.Earlier) == period
        }
        if (group.isEmpty()) null else ArchiveGroup(period, group)
    }

/** 分组Title:This week / This month / Earlier。 */
fun archivePeriodLabel(period: ArchivePeriod): String = tr(
    when (period) {
        ArchivePeriod.ThisWeek -> R.string.drawer_archive_this_week
        ArchivePeriod.ThisMonth -> R.string.drawer_archive_this_month
        ArchivePeriod.Earlier -> R.string.drawer_archive_earlier
    }
)

/** 「Archive于 3 天前」;当天Archive的Speak「Archived today」。 */
fun archivedAgo(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = (today.toEpochDay() - day.toEpochDay()).coerceAtLeast(0L).toInt()
    return if (days == 0) tr(R.string.drawer_archived_today)
    else trPlural(R.plurals.drawer_archived_days_ago, days, days)
}

/** Sidebar顶Up Vexia Zovex NameDown面那行Status,和它是不是OK(绿点)还是要处理(橙点)。 */
fun readiness(check: Prerequisites.Check): Pair<String, Boolean> = when {
    !check.canStartTask -> tr(R.string.chat_cannot_start) to false
    !check.phoneReady -> tr(R.string.drawer_phone_not_ready) to false
    else -> tr(R.string.all_ready) to true
}

private const val MAX_RECENT = 50
