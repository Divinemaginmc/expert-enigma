package com.wangzan101.vexia_zovex.core.proactive

import java.time.ZoneId

/**
 * 任务Read notifications用的Source(Read only):这两天的Notifications原文和分段归纳,以及存着的各天", "各周", "各月的归纳(留得比原文久,月归纳留两年)。由 App 给(见 ProactiveRuntime):只在主动Capabilities开着时才有;
 * 没给时Read notifications的Tools不出现。给出来的只有User选了的 App 的。
 */
interface NoticeSource {
    val zone: ZoneId

    /** Now几点(「Today」「Yesterday」按它和 [zone] 算)。 */
    fun now(): Long = System.currentTimeMillis()

    /** App 的Name(按Package名从系统读,不FromNotifications)。 */
    fun appLabel(packageName: String): String

    /**
     * [fromMs](含)到 [toMs](不含)之间的Notifications原文和分段归纳。
     * 读不出来(任务跑着的时候被关掉了", "存着的那份一时读不出", "等太久)为 null:不能当成「这段Time什么都没收到」。
     */
    suspend fun read(fromMs: Long, toMs: Long): NoticeView?

    /**
     * 存着的各天(各周", "各月)的归纳,New的在前;只有依据的 App 都还选着的句子。读不出来为 null(同 [read])。
     */
    suspend fun digests(level: DigestLevel): DigestsView?
}

/** 归纳的哪一级:当日", "周", "月。 */
enum class DigestLevel { Day, Week, Month }

/**
 * 给任务读的一份归纳:[start] 到 [end] 是它管的日子(纪元日,两头都算);[partial] 为 true 是那段Time还没过完时做的
 * 「到Now为止」([madeAtMs] 是做到什么时候);[lines] 是够格给出来的句子,连同每句From哪些 App(Package名)。
 * [leftOut]:做这一份时放不Down", "没看到的Down一级句子有几句(Large于 0 就是Speak这一份None照着All写)。
 */
class DigestView(val start: Long, val end: Long, val madeAtMs: Long, val partial: Boolean, val lines: List<DigestViewLine>, val leftOut: Int = 0)

class DigestViewLine(val text: String, val apps: List<String>)

/** [withheldLines]:因为依据的 App 不再选着而没给出来的句子有几句(只给个数)。 */
class DigestsView(val digests: List<DigestView>, val withheldLines: Int = 0)

/**
 * [sinceMs] 是NotificationsRecords从什么时候From是全的(Earlier的None,or因为太多被挤掉了一部分);[entries] 是Notifications原文(由旧到New),
 * [notes] 是这段Time的分段归纳(由旧到New)。Text都是别的 App", "别人写的(分段归纳是Model照着写的)。
 * [withheldApps]:这段Time有Notifications", "但没给出来的 App 有几个(只给个数)。
 * [notesUnavailable]:分段归纳那份这会儿读不出来——[notes] 是空的,但那是「不知道」,不是「None」。
 */
class NoticeView(
    val sinceMs: Long, val entries: List<NoticeEntry>, val notes: List<DigestNote>, val withheldApps: Int = 0,
    val notesUnavailable: Boolean = false,
)
