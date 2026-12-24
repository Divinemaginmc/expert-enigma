package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.proactive.ContactDrop
import com.wangzan101.vexia_zovex.core.proactive.ContactPoolData
import com.wangzan101.vexia_zovex.core.proactive.DigestData
import com.wangzan101.vexia_zovex.core.proactive.LearnDrop
import com.wangzan101.vexia_zovex.core.proactive.LearnTuning
import com.wangzan101.vexia_zovex.core.proactive.NoticeEntry
import com.wangzan101.vexia_zovex.core.proactive.NoticeJournal
import com.wangzan101.vexia_zovex.core.proactive.NoticeJournalData
import com.wangzan101.vexia_zovex.core.proactive.ObservedContact
import com.wangzan101.vexia_zovex.core.proactive.TopicPoolData

enum class LearnStatus {
    Off,
    /** 归纳开着,但主动Capabilities没在看守。 */
    Paused,
    NoModel,
    NeedsConsent,
    Locked,
    /** 有任务在跑,等它Until。 */
    Busy,
    BudgetUsedUp,
    /** 话题池读不出来(密钥库一时Unavailable之类):不发,等Down次有事时再试。 */
    StoreUnavailable,
    /** 有待归纳的,但None yet哪个 App 到期;or者Up一批没归纳成,正停着(见 [LearnTuning.FAILURE_HOLD_MS])。 */
    Waiting,
    Sending,
    Idle,
}

/**
 * 一个 App 的计数(只在内存里,不含任何Content):收Down几条", "归纳了几条", "发了几批", "Error几批", "认了几条", "按原因丢了几条;
 * 联系人归类认了几条", "按原因丢了几条(和话题分开算)。
 */
data class LearnFeed(
    val captured: Int = 0,
    val distilled: Int = 0,
    val batches: Int = 0,
    val failed: Int = 0,
    val accepted: Int = 0,
    val dropped: Map<LearnDrop, Int> = emptyMap(),
    val contactsAccepted: Int = 0,
    val contactDropped: Map<ContactDrop, Int> = emptyMap(),
) {
    val droppedTotal: Int get() = dropped.values.sum()
    val contactDroppedTotal: Int get() = contactDropped.values.sum()
}

/** 联系人给页面的Look:都有谁,和「不再Records」里有几个(只有个数)。 */
data class ContactsView(val contacts: List<ObservedContact> = emptyList(), val blocked: Int = 0)

data class LearnState(
    val status: LearnStatus = LearnStatus.Off,
    val buffered: Int = 0,
    val pending: Int = 0,
    val lastDistilledAtMs: Long? = null,
    val feed: Map<String, LearnFeed> = emptyMap(),
    /** Notifications日志里Now留着几段Notifications原文(「当日Messages归纳」关着时是 0)。 */
    val journal: Int = 0,
    /** 留着的Notifications原文出自哪些 App(只有Package名):还没归纳出任何东西的 App 也要能单独清掉,见「ClearFrom它的」。 */
    val journalApps: Set<String> = emptySet(),
)

/** 页面Up点开一句分段归纳", "看它是照着哪些Notifications写的([LearnRunner.rawFor])。 */
sealed interface RawNotices {
    /** 还存着的那几段(可能一段都None:过了保留期,or被清掉了)。 */
    data class Found(val entries: List<NoticeEntry>) : RawNotices
    /** 总开关or「当日Messages归纳」关着:Notifications原文那时就删掉了。 */
    data object Off : RawNotices
    /** 这会儿读不出来(存储", "「App access」读不出来)。 */
    data object Unavailable : RawNotices
}

/**
 * 话题池放在哪", "怎么读写:正式用 [TopicPoolFile],Test给内存里的。读", "写", "删Error都抛出,由 [LearnRunner] 接住。
 */
interface TopicPoolStore {
    fun load(): TopicPoolData
    fun save(data: TopicPoolData)
    /** 删掉读不出来时另存Down来的旧Files:User删了东西,那些看不到的副本里可能还有。 */
    fun dropBroken()
    /** 整份删掉(Files", "临时Files", "另存的旧Files):「Clear all」时读不出来也能清。 */
    fun wipe()
}

/**
 * 联系人放在哪", "怎么读写:正式用 [ContactPoolFile]。和话题池分开放:联系人读不出来不耽误归纳话题,
 * 页面Up对联系人的Actions也None等话题池。反过来不成立:话题池读不出来时这一批不发(联系人是搭在同一个请求Up的)。
 */
interface ContactPoolStore {
    fun load(): ContactPoolData
    fun save(data: ContactPoolData)
    /** 同 [TopicPoolStore.dropBroken]。 */
    fun dropBroken()
    /** 同 [TopicPoolStore.wipe]。 */
    fun wipe()
}

/**
 * Notifications日志(Notifications原文,见 [NoticeJournal])放在哪:正式用 [NoticeJournalFile]。读出来None为 null;读", "写", "删Error都抛出,由 [LearnRunner] 接住。
 */
interface NoticeJournalStore {
    fun load(): NoticeJournalData?
    fun save(data: NoticeJournalData)
    /** 整份删掉;读不出来时也能删。 */
    fun wipe()
}

/** 当日Messages归纳攒Down的句子放在哪:正式用 [DigestFile]。读出来None为空的;读", "写", "删Error都抛出,由 [LearnRunner] 接住。 */
interface DigestStore {
    fun load(): DigestData
    fun save(data: DigestData)
    /** 整份删掉;读不出来时也能删。 */
    fun wipe()
}

/**
 * 还没落盘的Delete:User要删(关掉「敏感类推断」并Delete", "清掉某个 App 的", "单删一个话题or联系人", "一句", "某天某周某月的归纳),
 * 当时那一份却读不出来,or者删了却没存Up。Remember来:读得出来时", "Down次启动时先补做,存Up了才划掉。
 * 不记的话,删了没存Up", "进程又没了,Files里还是旧的,删掉的东西Down次启动又回来了。
 *
 * 正式用 [ProactivePrefs](进程没了也还记着)。里面是Package名(清掉这个 App 的),和以冒号开头的记号(Package名里不会有冒号):
 * [LearnRunner.PURGE_SENSITIVE],以及单删的那些(只有编号", "日子,NoneContent;话题和句子的编号是随机的,
 * 联系人的是从 App 和会话名算出来的哈希——PreferencesFiles不加密,这一项存Up之前会在里面待一会儿)。记这一笔是尽力而为:
 * 存盘写不Down去多半是存储满了,那时Preferences多半也写不Down去。
 *
 * 话题", "联系人这两份是按Remember的先后排着的(集合的遍历顺序就是先后),补做时照这个先后做:同一个话题名Up,
 * 「删掉」和「并进别的」是后做的算数,合并的目标也得先于并进它的那一步存在。实现要把先后一起存Down来。
 */
interface LearnPurges {
    /** 话题池Up还没落盘的,按Remember的先后。 */
    var topicPurges: Set<String>
    /** 联系人Up还没落盘的,按Remember的先后。 */
    var contactPurges: Set<String>

    /**
     * 同一个记号记到话题", "联系人两份的末尾(一次合并两份都要Change)。正式的实现([ProactivePrefs])一次落盘:
     * 分两次写的话,Medium间进程没了只记Up一半,补做时话题并了", "联系人Up的Connection没跟Up。
     * 这里的Default写法分两次(先联系人),只给Test里的替身用。
     */
    fun addToTopicsAndContacts(mark: String) {
        contactPurges = contactPurges - mark + mark
        topicPurges = topicPurges - mark + mark
    }
    /** 分段归纳的句子和各级归纳Up还没落盘的。 */
    var digestPurges: Set<String>
    /** Notifications原文Up还没落盘的:要去掉其All原文的 App Package名,和「某个Notifications键某一阵的那几段」的记号(只有键的哈希和Time)。 */
    var journalPurges: Set<String>
}
