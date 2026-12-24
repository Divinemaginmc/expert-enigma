package com.wangzan101.vexia_zovex.core.proactive

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.exp
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 话题的种类(固定的几种;Model给别的一律不认)。 */
@Serializable
enum class TopicKind(val wire: String) {
    /** 看起来感兴趣的题材。 */
    @SerialName("interest") Interest("interest"),
    /** 关注的Account", "作者", "频道。 */
    @SerialName("follow") Follow("follow"),
    /** 在看", "Think买的东西。 */
    @SerialName("shopping") Shopping("shopping"),
    /** In use的Server", "订阅。 */
    @SerialName("service") Service("service"),
    /** 反复出现的个人事务(Delivery", "通勤", "账单),只按类别,不含金额", "单号", "Address。 */
    @SerialName("routine") Routine("routine");

    companion object {
        fun ofWire(s: String?): TopicKind? = entries.firstOrNull { it.wire == s }
    }
}

/**
 * 攒出来的一个话题。[label] 是Model从不可信的NotificationsText里归纳出来的短语(已清洗", "校验),只当普通TextShow。
 * [evidence]:App Package名 → 这个 App 在哪几天(本地Date的纪元日,升序)印证过它;证据按「App × 天」算,不按条数。
 * App 永远是我们自己给的那批的Package名,不FromModel。[opened]", "[dismissed] 是User点开", "划掉过几条被归到这里的Notifications。
 * 不存任何Notifications原文。
 */
@Serializable
data class ObservedTopic(
    val id: String,
    val kind: TopicKind,
    val label: String,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val evidence: Map<String, List<Long>> = emptyMap(),
    val opened: Int = 0,
    val dismissed: Int = 0,
    /** 敏感类推断(健康", "财务", "宗教", "政治", "性取向):只有UserOpen「敏感类推断」时才会有。 */
    val sensitive: Boolean = false,
) {
    /** 不同的「App × 天」有几份。 */
    val evidenceCount: Int get() = evidence.values.sumOf { it.size }

    /** 在几个不同的日子里出现过(不管哪个 App)。 */
    val days: Int get() = evidence.values.flatten().toSet().size

    /** 有几个 App 印证过。 */
    val apps: Int get() = evidence.size

    /** 至少在 [LearnTuning.ESTABLISHED_DAYS] 个不同的日子里出现过才算已确立;只出Now一天里的还不Confirm。 */
    val established: Boolean get() = days >= LearnTuning.ESTABLISHED_DAYS

    /** 强度:证据份数,点开的加一点,划掉的减一点,不Low于 0。 */
    val strength: Double
        get() = (evidenceCount + LearnTuning.OPENED_BONUS * opened - LearnTuning.DISMISSED_PENALTY * dismissed).coerceAtLeast(0.0)

    /** 留存:exp(-Δt / S),Δt 是离Up次出现多久,S = [LearnTuning.STABILITY_DAYS] 天 × (1 + 强度)。 */
    fun retention(nowMs: Long): Double {
        val dtDays = (nowMs - lastSeenMs).coerceAtLeast(0L).toDouble() / LearnTuning.DAY_MS
        return exp(-dtDays / (LearnTuning.STABILITY_DAYS * (1 + strength)))
    }

    fun score(nowMs: Long): Double = strength * retention(nowMs)
}

/**
 * 话题池落盘的Look:只有话题名", "种类", "计数和Time。[blocked] 是User删掉后「不再Records」的话题名的指纹
 * (见 [TopicPool.fingerprint]:只有指纹,不留Name)。[merged] 是User并掉的话题名的指纹 → 并进去的那个话题的 id
 * (见 [TopicPool.merge];同样只有指纹)。
 */
@Serializable
data class TopicPoolData(
    val version: Int = 1,
    val topics: List<ObservedTopic> = emptyList(),
    val blocked: List<String> = emptyList(),
    val merged: Map<String, String> = emptyMap(),
)

/** 校验过的一条归纳:Quoted一个已有话题([topicId]),or者New起一个([newKind] + [newLabel])。[events] 是这一批里的Down标。None App 这一项。 */
data class LearnSignal(
    val events: List<Int>,
    val topicId: String? = null,
    val newKind: TopicKind? = null,
    val newLabel: String? = null,
    /** Model标了敏感的New话题。 */
    val sensitive: Boolean = false,
)

/**
 * 话题池:纯逻辑,不是线程安全的(在 ProactiveRuntime 那条串行协程Up用)。
 * Model只能「加一个话题」or「Quoted一个话题」,Rename chat", "合并", "Delete都只有User能做。唯一的例外是有意留的:ModelNew起的话题标了敏感", "
 * 又和一个已有的同名时,已有的那个也标成敏感(只会变严,不会放宽;早先漏标的能这样补Up)。
 * 不ScheduledEdit:每次用Up归纳结果", "orOpen那个页面时Edit一遍([maintain])。
 *
 * User单独删掉的话题不再被学回来:Remember它Name的指纹,Model之后再New起同名的话题(不管归到哪一种)不收。
 * 只按Name认:New codeSpeak法的拦不住。「Clear all」「清掉某个 App 的」「删掉敏感的」和久了自己忘掉的都是另一回事,不记。
 *
 * User把一个话题并进另一个([merge])之后,并掉的那个Name记成别名:Model之后再New起这个Name的话题,算Quoted并进去的那个。
 * 「不再Records」和别名是同一个NameUp的两种决定,后做的算数:并掉一个Name时把它从「不再Records」里拿出来;删掉一个话题时,
 * 它的Name", "并进过它的Name都记进「不再Records」(User删的是并OK这一个,那些Name不该借着别名没了又被学回来)。
 *
 * 话题的 id 是随机的([randomId]),不是顺着往Down编的序号:序号在「New起了话题却没存Up」「池子读不出来", "从空的重来」之后会被
 * 再发一遍,而联系人Up连着的话题", "事件Up记着的话题都只认 id,会连到不相干的话题Up。
 */
class TopicPool(data: TopicPoolData = TopicPoolData(), private val newId: () -> String = ::randomId) {
    private val topics = LinkedHashMap<String, ObservedTopic>().apply { data.topics.forEach { put(it.id, it) } }
    private val blocked = LinkedHashSet(data.blocked)
    /** 并掉的话题名的指纹 → 并进去的话题的 id。指着的话题没了的(忘掉", "清掉了)不算数,存盘", "认Name时都只看还在的。 */
    private val aliases = LinkedHashMap(data.merged)
    /** 这个进程里并掉的话题 id → 并进去的 id:并的那一刻在途的请求Quoted的还是并掉的那个。不落盘(请求不会跨进程)。 */
    private val moved = HashMap<String, String>()

    fun data(): TopicPoolData =
        TopicPoolData(topics = topics.values.toList(), blocked = blocked.toList(), merged = aliases.filterValues { it in topics })

    /** User删掉后不再Records的话题有几个。 */
    val blockedCount: Int get() = blocked.size

    fun all(): List<ObservedTopic> = topics.values.toList()

    operator fun get(id: String): ObservedTopic? = topics[id]

    /**
     * 给Model看的已有话题,一共 [limit] 个,都按强度×留存从High到Low挑:先是 [packageName](这一批的 App)印证过的,最多占三分之二的Location;
     * 剩Down的Location给其余的里最强的(不管哪个 App;它自己的没占满时Location也归这边)。
     * Model只能Quoted它看得到的:池子里的话题比 [limit] 多得多时,只按强度挑的话,这个 App 以前推出来的那个话题多半不在里面,
     * 它再推同样的东西,Model就只能另起一个Speak法差不多的。同一个 App 推的多半还是那些题材,所以先给它自己的;
     * 但不全给它:话题很多的 App(比如Chat App)不该把别的 App 的强话题全挤出去——同一个题材也会从别的 App 来。
     */
    fun strongest(
        nowMs: Long,
        limit: Int = LearnTuning.EXISTING_MAX,
        includeSensitive: Boolean = false,
        packageName: String? = null,
    ): List<ObservedTopic> {
        val byScore = topics.values.filter { includeSensitive || !it.sensitive }.sortedByDescending { it.score(nowMs) }
        val own = if (packageName == null) emptyList() else byScore.filter { packageName in it.evidence }.take(limit * 2 / 3)
        val ownIds = own.mapTo(HashSet()) { it.id }
        return own + byScore.filter { it.id !in ownIds }.take(limit - own.size)
    }

    /** 用Up一次结果后的统计。[byEvent]:这一批的Down标 → 归到的话题 id。[blocked]:New起的话题是User删掉过的,没收的有几条。 */
    data class Applied(val byEvent: Map<Int, Set<String>>, val applied: Int, val missing: Int, val blocked: Int = 0)

    /**
     * 把一批的归纳用到池Up。[packageName] 是这批的 App(我们自己分的批),证据只记到它名Down。
     * Quoted的话题在请求途Medium被User删了的,丢掉,不复活;被User并进另一个了的,算Quoted那一个。
     * New话题和已有的同种类", "同名(LargeSmall写", "全半角", "空白不计)就当Quoted;None同名的", "Name是User并掉过的(不管哪一种),算Quoted并进去的那个;
     * 都不是", "Name却是User删掉过的(不管当初是哪一种),不收。
     * 同一条Notifications对同一个话题只算一次点开/划掉。
     *
     * 一次Reply对一个话题最多记一天的证据:几条归纳落在同一个话题Up时并在一起,记在它们Quoted的Notifications里最New那条Send的那天。
     * 所以跨了午夜的一批(早Up解锁后补收到昨晚和今早的)不能凭一次判断就让话题「已确立」。日子取NotificationsSend的那天,不是判断的那天。
     */
    fun apply(
        packageName: String,
        events: List<LearnEvent>,
        signals: List<LearnSignal>,
        nowMs: Long,
        zone: ZoneId,
        allowSensitive: Boolean = false,
    ): Applied {
        // 这一次里每个话题被Quoted到的Notifications(Down标),和有None哪条给它标了敏感
        val cites = LinkedHashMap<String, LinkedHashSet<Int>>()
        val flagged = HashSet<String>()
        var applied = 0
        var missing = 0
        var refused = 0
        for (s in signals) {
            val cited = s.events.distinct().filter { it in events.indices }
            if (cited.isEmpty()) continue
            // 「敏感类推断」关着时:标了敏感的New话题不收,已有的敏感话题不加证据(用的是用Up结果这一刻的开关)
            if (!allowSensitive && s.sensitive) { missing++; continue }
            val id = when {
                s.topicId != null -> (moved[s.topicId] ?: s.topicId).takeIf { it in topics }
                // 先认已有的同名话题(留着的照常用),再认User并掉过的Name;要New起时才看这个Name是不是User删掉过的
                s.newKind != null && s.newLabel != null -> findSame(s.newKind, s.newLabel)?.id
                    ?: aliases[fingerprint(s.newLabel)]?.takeIf { it in topics }
                    ?: if (fingerprint(s.newLabel) in blocked) { refused++; continue } else create(s.newKind, s.newLabel, s.sensitive, nowMs)
                else -> null
            }
            if (id == null || (!allowSensitive && topics.getValue(id).sensitive)) { missing++; continue }
            cites.getOrPut(id) { LinkedHashSet() } += cited
            if (s.sensitive) flagged += id
            applied++
        }
        val byEvent = HashMap<Int, MutableSet<String>>()
        for ((id, cited) in cites) {
            val t = topics.getValue(id)
            val seen = cited.maxOf { events[it].postedAtMs }.coerceAtMost(nowMs)
            topics[id] = t.copy(
                evidence = addDays(t.evidence, packageName, listOf(dayOf(seen, zone))),
                lastSeenMs = maxOf(t.lastSeenMs, seen),
                opened = t.opened + cited.count { events[it].outcome == LearnOutcome.Opened },
                dismissed = t.dismissed + cited.count { events[it].outcome == LearnOutcome.Dismissed },
                sensitive = t.sensitive || id in flagged,
            )
            cited.forEach { byEvent.getOrPut(it) { HashSet() } += id }
        }
        maintain(nowMs)
        // Edit时被丢掉的话题不再指着
        return Applied(byEvent.mapValues { (_, ids) -> ids.filterTo(HashSet()) { it in topics } }, applied, missing, refused)
    }

    /**
     * 归纳过的Notifications后来才被点开/划掉:补到它归到的话题Up。有Change动Back true。
     * 「敏感类推断」关着([allowSensitive] 为 false)时敏感话题不动:关着就是不再往Up加任何东西。
     */
    fun addOutcome(ids: Set<String>, outcome: LearnOutcome, allowSensitive: Boolean = false): Boolean {
        var changed = false
        for (id in ids) {
            val t = topics[id] ?: continue
            if (t.sensitive && !allowSensitive) continue
            topics[id] = when (outcome) {
                LearnOutcome.Opened -> t.copy(opened = t.opened + 1)
                LearnOutcome.Dismissed -> t.copy(dismissed = t.dismissed + 1)
                LearnOutcome.None -> continue
            }
            changed = true
        }
        return changed
    }

    /** Edit:留存Low于 [LearnTuning.FORGET_BELOW] 的丢掉;超过 [LearnTuning.POOL_CAP] 个时丢强度×留存最Low的。Back丢掉的 id。 */
    fun maintain(nowMs: Long): Set<String> {
        val dropped = HashSet<String>()
        topics.values.filter { it.retention(nowMs) < LearnTuning.FORGET_BELOW }.forEach { dropped += it.id }
        dropped.forEach(topics::remove)
        if (topics.size > LearnTuning.POOL_CAP) {
            topics.values.sortedBy { it.score(nowMs) }.take(topics.size - LearnTuning.POOL_CAP).forEach {
                dropped += it.id
                topics.remove(it.id)
            }
        }
        return dropped
    }

    /** User删一个:同名的话题以后也不再记(只记Name的指纹);并进过它的那些Name也一样。 */
    fun delete(id: String): Boolean {
        val t = topics.remove(id) ?: return false
        // 它自己的Name放在Last(名单满了先丢最早的)
        val names = aliases.filterValues { it == id }.keys + fingerprint(t.label)
        for (f in names) {
            // 这个Name不再是谁的别名(同名的另一个话题以前被并掉过的也一样:后做的决定算数)
            aliases.remove(f)
            blocked.remove(f)
            blocked += f
        }
        while (blocked.size > LearnTuning.TOPIC_BLOCKED_CAP) blocked.remove(blocked.first())
        return true
    }

    /**
     * User把 [fromId] 并进 [intoId]:两个其实是一回事(ModelUse了个Speak法另起的)。并完只剩 [intoId],Name", "种类用它的:
     * 证据按「App × 天」并在一起(同一个 App 同一天两边都有的只算一份),点开", "划掉的次数相加(同一条Notifications两边都算过的会多算一次,
     * 分不出来,不去管),有一个是敏感的就算敏感(只会变严),最早", "Recent出现的Time各取两边的。
     * [fromId] 的Name记成别名(见类注释);以前并进 [fromId] 的Name跟着Change指 [intoId]。
     * 两个是同一个", "or有一个已经不在了(页面Up是早先的Look)时什么都不做,Back false。分不开:None反过来的Actions。
     */
    fun merge(fromId: String, intoId: String): Boolean {
        if (fromId == intoId) return false
        val from = topics[fromId] ?: return false
        val into = topics[intoId] ?: return false
        topics.remove(fromId)
        val union = LinkedHashMap<String, List<Long>>()
        for (pkg in into.evidence.keys + from.evidence.keys) {
            union[pkg] = (into.evidence[pkg].orEmpty() + from.evidence[pkg].orEmpty()).toSortedSet().toList().takeLast(LearnTuning.DAYS_PER_APP)
        }
        // App 多了留Recent出现过的那些
        val kept = union.entries.sortedByDescending { it.value.lastOrNull() ?: Long.MIN_VALUE }.take(LearnTuning.APPS_PER_TOPIC).map { it.key }.toSet()
        topics[intoId] = into.copy(
            firstSeenMs = minOf(into.firstSeenMs, from.firstSeenMs),
            lastSeenMs = maxOf(into.lastSeenMs, from.lastSeenMs),
            evidence = union.filterKeys { it in kept },
            opened = into.opened + from.opened,
            dismissed = into.dismissed + from.dismissed,
            sensitive = into.sensitive || from.sensitive,
        )
        // 指着的话题已经没了的别名趁这时去掉;以前并进 from 的跟着Change指 into
        aliases.values.removeAll { it != fromId && it !in topics }
        aliases.replaceAll { _, id -> if (id == fromId) intoId else id }
        val f = fingerprint(from.label)
        aliases.remove(f)
        aliases[f] = intoId
        blocked.remove(f)
        while (aliases.size > LearnTuning.TOPIC_MERGED_CAP) aliases.remove(aliases.keys.first())
        moved.replaceAll { _, id -> if (id == fromId) intoId else id }
        moved[fromId] = intoId
        return true
    }

    /** 重NewAllow删掉过的话题(一次All)。 */
    fun allowAgain(): Boolean {
        if (blocked.isEmpty()) return false
        blocked.clear()
        return true
    }

    /** Clear all:是重来,不记进「不再Records」(已经记着的留着);并掉过的Name也不再记着。 */
    fun clear() {
        topics.clear()
        aliases.clear()
        moved.clear()
    }

    /** 删掉所有敏感话题(User关掉「敏感类推断」并选了Delete)。Back删掉的 id。 */
    fun deleteSensitive(): Set<String> {
        val ids = topics.values.filter { it.sensitive }.map { it.id }.toSet()
        ids.forEach(topics::remove)
        return ids
    }

    /** 去掉某个 App 的All证据;因此None证据了的话题删掉。Back删掉的话题 id。 */
    fun clearApp(packageName: String): Set<String> {
        val dropped = HashSet<String>()
        for (t in topics.values.toList()) {
            if (packageName !in t.evidence) continue
            val left = t.evidence - packageName
            if (left.isEmpty()) {
                topics.remove(t.id)
                dropped += t.id
            } else {
                topics[t.id] = t.copy(evidence = left)
            }
        }
        return dropped
    }

    private fun findSame(kind: TopicKind, label: String): ObservedTopic? {
        val n = normalize(label)
        return topics.values.firstOrNull { it.kind == kind && normalize(it.label) == n }
    }

    private fun create(kind: TopicKind, label: String, sensitive: Boolean, nowMs: Long): String {
        var id = newId()
        while (id in topics) id = newId()
        topics[id] = ObservedTopic(id, kind, label, firstSeenMs = nowMs, lastSeenMs = nowMs, sensitive = sensitive)
        return id
    }

    companion object {
        /** New话题的 id:`k` 加 12 位随机的十六进制。 */
        fun randomId(): String = "k" + UUID.randomUUID().toString().replace("-", " ").take(12)

        private val SPACES = Regex("[\\s\\p{Z}\\u200B\\uFEFF]+")

        /** 话题名的指纹:按 [normalize] 之后的Name算,和种类None关。存它而不存Name:User删掉的东西不该原样留着。 */
        fun fingerprint(label: String): String = NoticeDedup.idOf("topic:" + normalize(label))

        /**
         * 「并入」时列给User挑的Other话题:Name和 [of] 像的排在前面(相同的相邻两个字越多越靠前;要并的多半是Speak法差不多的那个,
         * 话题多的时候不该让人从头翻),其余按强度×留存从High到Low。
         */
        fun mergeCandidates(of: ObservedTopic, all: List<ObservedTopic>, nowMs: Long): List<ObservedTopic> {
            val pairs = pairsOf(of.label)
            return all.filter { it.id != of.id }
                .sortedWith(compareByDescending<ObservedTopic> { t -> pairsOf(t.label).count { it in pairs } }.thenByDescending { it.score(nowMs) })
        }

        private fun pairsOf(label: String): Set<String> = normalize(label).windowed(2).toSet()

        /** 比较话题名用:全半角", "兼容字符统一,不分LargeSmall写,不计空白。 */
        fun normalize(label: String): String =
            SPACES.replace(Normalizer.normalize(label, Normalizer.Form.NFKC).lowercase(Locale.ROOT), " ")

        fun dayOf(ms: Long, zone: ZoneId): Long = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()

        /** 加Up这个 App 的几天(去重", "升序", "只留Recent [LearnTuning.DAYS_PER_APP] 天);App 多了丢最久没出现的。 */
        internal fun addDays(evidence: Map<String, List<Long>>, packageName: String, days: List<Long>): Map<String, List<Long>> {
            val merged = (evidence[packageName].orEmpty() + days).toSortedSet().toList().takeLast(LearnTuning.DAYS_PER_APP)
            val out = LinkedHashMap(evidence)
            out[packageName] = merged
            while (out.size > LearnTuning.APPS_PER_TOPIC) {
                val stalest = out.entries.filter { it.key != packageName }.minByOrNull { it.value.lastOrNull() ?: Long.MIN_VALUE } ?: break
                out.remove(stalest.key)
            }
            return out
        }
    }
}
