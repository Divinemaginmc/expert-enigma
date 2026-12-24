package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.proactive.DigestNote
import com.wangzan101.vexia_zovex.core.proactive.NoticeJournal
import com.wangzan101.vexia_zovex.core.proactive.NoticeView
import kotlinx.coroutines.CancellationException
import com.wangzan101.vexia_zovex.proactive.LearnRunner.Companion.MARK_ALL
import com.wangzan101.vexia_zovex.proactive.LearnRunner.Companion.LIVE_WINDOW_MS

// 学习:Notifications日志的读写与观察到的原始Data
/** 没读出来时读一次(NoneFiles就从Start now记);读不出来(密钥库一时Unavailable", "IO)为 null,Down次再试,这期间不记也不存。 */
internal fun LearnRunner.loadedJournal(): NoticeJournal? {
    journal?.let { return it }
    return try {
        NoticeJournal(journalStore.load(), clock = clock).also {
            journal = it
            // 记着的还没落盘的按 App Delete(当时读不出来的", "删了没存Up的):Now补做,存Up了才划掉(见 saveJournal)
            val pending = purges.journalPurges
            if (pending.isNotEmpty()) {
                it.removePackages { p -> MARK_ALL !in pending && p !in pending }
                // 记着的StatusShow(见 dropLive):只去掉那一阵的——同一个键Up之后的WorksNotifications不动
                for (w in pending) keyIn(w)?.let { (keyId, since) -> it.removeKey(keyId, since, since + LIVE_WINDOW_MS) }
                journalPurgesApplied = journalPurgesApplied + pending
            }
            // 读进来时就有过期的:内存里已经去掉了,Files里还在——马Up存一次(存里面会Refresh页面Up的数)
            if (it.expiredOnLoad || pending.isNotEmpty()) saveJournal() else publish(status)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("learn journal unavailable: ${e.javaClass.simpleName}")
        null
    }
}

/** 到期的删掉,有Change动or有没存的就存Up。「当日Messages归纳」关着", "or日志还没用过时什么都不做。 */
internal fun LearnRunner.tendJournal() {
    if (!on() || !digest()) return
    val j = loadedJournal() ?: return
    if (j.expire() || journalUnsaved > 0) saveJournal()
}

internal fun LearnRunner.saveJournal() {
    val j = journal ?: return
    j.expire()
    try {
        journalStore.save(j.data())
        journalUnsaved = 0
        // 做过的按 App Delete存Up了:不再记着,免得这个 App 以后又被Allow时,把那之后New记的也删掉
        if (journalPurgesApplied.isNotEmpty()) {
            purges.journalPurges = purges.journalPurges - journalPurgesApplied
            journalPurgesApplied = emptySet()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("learn journal save failed: ${e.javaClass.simpleName}")
        // 记着还有没存的:Down次Edit时再存(不然到期删掉的那些,之后再None别的Change动来带它们落盘)
        if (journalUnsaved == 0) journalUnsaved = 1
    }
    publish(status)
}

/** 整份删掉:内存里的和Files(读不出来时也删)。正在发的那一批分段归纳Cancel。 */
internal fun LearnRunner.dropJournal() {
    if (notesApp != null) stopRequest()
    val had = journal?.size ?: 0
    journal = null
    journalUnsaved = 0
    // 整份删掉了,None还要补做的。删不掉的(Files里还是旧的,内存里那份已经丢了,Down次一读又回来了):
    // 记一个「全清」,读得出来时照它Clear
    journalPurgesApplied = emptySet()
    if (wipe("journal") { journalStore.wipe() }) {
        if (purges.journalPurges.isNotEmpty()) purges.journalPurges = emptySet()
    } else if (purges.journalPurges != setOf(MARK_ALL)) {
        purges.journalPurges = setOf(MARK_ALL)
    }
    if (had > 0) publish(status)
}

/**
 * 从Notifications原文里去掉这几个 App 的。和 [digestRemove] 一个How-tos:删掉了就先记进 [purges] 再存,存Up了才划掉([saveJournal]);
 * 这时读不出来的Remember来,读得出来时补做([loadedJournal])。不记的话,读不出来那次等于没删,删了没存Up", "进程又没了的
 * Files里还是旧的——之后这个 App 又被Allow,两天内的旧原文就又能被读到", "被拿去归纳。
 * 不因为读不出来就整份删:[forgetApps] 每次名单变动都带着整个不够格的名单来,密钥库一时Unavailable就会把攒Down的原文全删光。
 */
internal fun LearnRunner.journalRemove(packages: Set<String>) {
    if (packages.isEmpty()) return
    val j = loadedJournal()
    if (j == null) {
        if (!purges.journalPurges.containsAll(packages)) purges.journalPurges = purges.journalPurges + packages
        return
    }
    if (j.removePackages { it !in packages }) {
        if (!purges.journalPurges.containsAll(packages)) purges.journalPurges = purges.journalPurges + packages
        journalPurgesApplied = journalPurgesApplied + packages
        saveJournal()
    } else if (packages.any { it in purges.journalPurges }) {
        saveJournal()
    }
}

/**
 * 任务Read notifications用([NoticeSource]):[fromMs] 到 [toMs] 之间", "选了的 App 的Notifications原文和分段归纳。User在任务里要的。
 * 归纳or「任务里可以问Notifications」(存原文的那个开关)关着", "日志读不出来时为 null。在串行协程Up调。
 */
internal fun LearnRunner.notices(fromMs: Long, toMs: Long): NoticeView? {
    if (!on() || !digest()) return null
    val ok: (String) -> Boolean = { eligible(it) }
    val j = loadedJournal() ?: return null
    // 到期的先删:读的人不该看到过了保留期的
    if (j.expire()) saveJournal()
    // 归纳那份读不出来时不能当成「None句子」给出去:原文照给,另Speak明句子这会儿读不出来
    val pool = freshDigest()
    val notes = pool?.all().orEmpty()
        .filter { ok(it.packageName) && it.toMs in fromMs until toMs }.sortedBy { it.fromMs }
    val (given, rest) = j.between(fromMs, toMs).partition { ok(it.packageName) }
    // 没给的 App 有几个(只给个数):读的人据此Speak「还有几个 App 的没看」,而不是「Today没别的了」
    val withheld = rest.filter { eligible(it.packageName) }.mapTo(HashSet()) { it.packageName }.size
    return NoticeView(j.completeSinceMs, given, notes, withheld, notesUnavailable = pool == null)
}

/**
 * 页面用:[note] 这一句分段归纳是照着哪些Notifications写的(见 [NoticeJournal.around];给User自己看)。
 * 到期的先删再给。在串行协程Up调。
 */
internal fun LearnRunner.rawFor(note: DigestNote): RawNotices {
    if (!on() || !digest()) return RawNotices.Off
    val j = loadedJournal() ?: return RawNotices.Unavailable
    if (j.expire()) saveJournal()
    return RawNotices.Found(j.around(note.packageName, note.title, note.fromMs, note.toMs))
}
