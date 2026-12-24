package com.wangzan101.vexia_zovex.calls.persona

import com.wangzan101.vexia_zovex.voice.cascade.PlannedTurn
import com.wangzan101.vexia_zovex.voice.cascade.TurnPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 一句准备OK话:[whenText] 是给决策Server看的「Other partySpeak了什么时用」。 */
data class PlanLine(val id: String, val whenText: String, val say: String)

/**
 * 外拨带任务的人设Phone的预备台词和选句。
 *
 * - 拨号时 [prep] 让思考Model并行写两份 JSON:来意和Other partyListen完来意后可能的回应", "整通Phone都可能被问到的细节(常驻问答);
 *   写OK就交给会话先合成(见 [bind])。没写OK之前", "or写不出来时,每轮都交给Model现Think。
 * - Other partySpeak完一句([turn]):决策Server在准备OK回应", "常驻问答", "卡Up的Common lines", "「只是应一声」「跟这件事None关」(专注开着时)
 *   和「另外回应」里Choose;概率够([threshold])就直接播准备OK那句,否则先垫一句(Other party在问就垫「Think一Down」那句)再交给Model现Think。
 *   决策Server限时 [decideTimeoutMs],到点当没选Medium。
 * - 每Speak完一段,Background按通话Records再预测一轮Other party可能的回应([next])。
 *
 * 只管Speak什么,不碰Sound;Model写的话原样用,TalkUp的要求都在Notes词里(见 [PersonaPrompt])。
 */
class CallPlanner(
    private val cfg: CallPersonaConfig,
    /** 交给Model的任务Text(目标", "必问", "背景", "边界)。 */
    private val task: String,
    /** 这类PhoneOther party常会问的事(场景模板带的),None为 null。 */
    private val commonAsks: String?,
    private val chat: suspend (system: String, user: String) -> String?,
    private val decide: suspend (state: Map<String, String>, instructions: String, options: Map<String, String>) -> Pair<String, Double>?,
    private val threshold: Double,
    private val log: (String) -> Unit = {},
    private val decideTimeoutMs: Long = DECIDE_TIMEOUT_MS,
    private val prepTimeoutMs: Long = PREP_TIMEOUT_MS,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) : TurnPlanner {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val card = cfg.card
    private val thinking = PersonaPrompt.spoken(card.thinking, cfg).orEmpty()
    private val okay = PersonaPrompt.spoken(card.okay, cfg).orEmpty()
    /** 卡Up的Common lines:id → (什么时候用, Speak什么);没填orSpeak不出口的不放。 */
    private val kit: Map<String, PlanLine> = listOfNotNull(
        PersonaPrompt.spoken(card.hear, cfg)?.let { PlanLine(KIT_HEAR, PersonaPrompt.HEAR, it) },
        PersonaPrompt.spoken(card.wait, cfg)?.let { PlanLine(KIT_WAIT, PersonaPrompt.WAIT, it) },
        PersonaPrompt.spoken(card.whoami, cfg)?.let { PlanLine(KIT_WHO, PersonaPrompt.WHOAMI, it) },
    ).associateBy { it.id }

    @Volatile private var purpose: String? = null
    @Volatile private var replies: List<PlanLine> = emptyList()
    @Volatile private var faq: List<PlanLine> = emptyList()
    @Volatile private var opening = true
    @Volatile private var prepare: ((String) -> Unit)? = null
    private val transcript = java.util.Collections.synchronizedList(mutableListOf<Pair<Boolean, String>>())
    private var nextJob: Job? = null // guarded by this

    /** 拨号时在BackgroundFrom预备台词;通话Until时 [close] 一并停掉。 */
    fun start() {
        scope.launch {
            try {
                prep()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("prep failed: ${e::class.simpleName}")
            }
        }
    }

    /** 写来意", "回应和常驻问答。整份都没写出来时Back false,Phone照常现Think。 */
    suspend fun prep(): Boolean = coroutineScope {
        val user = buildString {
            append("任务：\n").append(task)
            if (commonAsks != null) append("\n\n").append(commonAsks)
            append("\n\nYour details：\n").append(PersonaPrompt.profile(cfg))
        }
        val t0 = System.currentTimeMillis()
        val faqJob = async { ask(PersonaPrompt.FAQ, user) }
        val plan = ask(PersonaPrompt.PLAN, user)
        val faqJson = faqJob.await()
        purpose = (plan?.get("purpose") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        replies = lines(plan?.get("replies"), REPLY_PREFIX)
        faq = lines(faqJson?.get("faq"), FAQ_PREFIX)
        log("prep purpose=${purpose != null} replies=${replies.size} faq=${faq.size} +${System.currentTimeMillis() - t0}ms")
        offer(listOfNotNull(purpose) + replies.map { it.say } + faq.map { it.say })
        purpose != null || replies.isNotEmpty() || faq.isNotEmpty()
    }

    override fun bind(prepare: (String) -> Unit) {
        this.prepare = prepare
        offer(listOf(thinking, okay) + kit.values.map { it.say } + listOfNotNull(purpose) + replies.map { it.say } + faq.map { it.say })
    }

    private fun offer(texts: List<String>) {
        val p = prepare ?: return
        texts.filter { it.isNotBlank() }.distinct().forEach(p)
    }

    override fun said(text: String) {
        if (text.isBlank()) return
        transcript += true to text
        // Greeting和来意之后的回应拨号时已经预备过了
        if (opening || text == purpose) return
        synchronized(this) {
            nextJob?.cancel()
            nextJob = scope.launch { next() }
        }
    }

    override suspend fun turn(heard: String): PlannedTurn {
        transcript += false to heard
        val recent = recent()
        if (opening) {
            opening = false
            val p = purpose ?: return PlannedTurn.Live(okay)
            val r = timed { decide(mapOf("RecentConversations" to recent, "Other party刚Speak" to heard), PersonaPrompt.OPENING_INTRO, PersonaPrompt.OPENING_OPTIONS) }
            log("opening choice=${r?.first} p=${r?.second}")
            return if (r != null && r.first == "go" && r.second >= threshold) PlannedTurn.Say(p) else PlannedTurn.Live(okay)
        }
        val lines = LinkedHashMap<String, PlanLine>()
        (replies + faq + kit.values).forEach { if (it.whenText.isNotBlank() && it.say.isNotBlank()) lines.putIfAbsent(it.id, it) }
        val options = LinkedHashMap<String, String>()
        options[NOISE] = PersonaPrompt.NOISE
        options[BACKCHANNEL] = PersonaPrompt.BACKCHANNEL
        lines.values.forEach { options[it.id] = it.whenText }
        if (lastLine() != null) options[REPEAT] = PersonaPrompt.REPEAT
        options[ASK] = PersonaPrompt.ASK
        options[OTHER] = PersonaPrompt.OTHER
        val r = timed { decide(mapOf("任务" to task, "RecentConversations" to recent, "Other party刚Speak" to heard), PersonaPrompt.TURN_INTRO, options) }
        log("turn choice=${r?.first} p=${r?.second}")
        if (r == null || r.second < threshold) return PlannedTurn.Live(okay)
        return when (val id = r.first) {
            NOISE, BACKCHANNEL -> PlannedTurn.Quiet
            REPEAT -> lastLine()?.let { PlannedTurn.Say(it) } ?: PlannedTurn.Live(okay)
            ASK -> PlannedTurn.Live(thinking)
            else -> lines[id]?.let { PlannedTurn.Say(it.say) } ?: PlannedTurn.Live(okay)
        }
    }

    /** Background预测Down一轮Other party会Speak什么,Use掉Up一轮的回应;New句子交给会话先合成。 */
    private suspend fun next() {
        val known = faq.joinToString("\n") { "- " + it.whenText }
        val user = buildString {
            append("任务：\n").append(task)
            if (known.isNotEmpty()) append("\n\n已备OK问答：\n").append(known)
            append("\n\n通话Records：\n").append(recent(limit = 20))
        }
        val got = lines(ask(PersonaPrompt.NEXT, user)?.get("replies"), REPLY_PREFIX)
        if (got.isEmpty()) return
        replies = got
        offer(got.map { it.say })
    }

    /** 我们RecentSpeak过的一句实在话(不算垫话)。 */
    private fun lastLine(): String? = synchronized(transcript) {
        transcript.lastOrNull { (us, text) -> us && text != thinking && text != okay }?.second
    }

    private fun recent(limit: Int = 6): String = synchronized(transcript) {
        transcript.takeLast(limit).joinToString("\n") { (us, text) -> (if (us) "我方：" else "Other party：") + text }
    }

    private suspend fun ask(head: String, user: String): JsonObject? {
        val text = try {
            withTimeoutOrNull(prepTimeoutMs) { chat(PersonaPrompt.planSystem(head, cfg), user) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("plan request failed: ${e::class.simpleName}")
            null
        }
        return parseJson(text)
    }

    /** 决策Server限时调一次;超时orError为 null。它的网络请求不一定响应Cancel,单独起一个协程等,到点就不管它。 */
    private suspend fun timed(call: suspend () -> Pair<String, Double>?): Pair<String, Double>? {
        val job = scope.async { runCatching { call() }.getOrNull() }
        val r = try {
            withTimeoutOrNull(decideTimeoutMs) { job.await() }
        } catch (e: CancellationException) {
            // 计划器已经关了(PhoneUntil):当没选Medium;Calls方自己被Cancel照常往外抛
            if (job.isCancelled && currentCoroutineContext().isActive) null else throw e
        }
        if (!job.isCompleted) job.cancel()
        return r
    }

    override fun close() {
        scope.cancel()
    }

    companion object {
        /** 预备台词每一份最多等这么久;开场后Other party回话时没写OK就现Think。 */
        const val PREP_TIMEOUT_MS = 30_000L
        /** 选句最多等这么久,到点就垫一句交给Model现Think。 */
        const val DECIDE_TIMEOUT_MS = 2_000L

        private const val REPLY_PREFIX = "r_"
        private const val FAQ_PREFIX = "f_"
        private const val KIT_HEAR = "k_hear"
        private const val KIT_WAIT = "k_wait"
        private const val KIT_WHO = "k_who"
        private const val NOISE = "noise"
        private const val BACKCHANNEL = "ack"
        private const val REPEAT = "repeat"
        private const val ASK = "ask"
        private const val OTHER = "other"

        internal fun parseJson(text: String?): JsonObject? {
            if (text.isNullOrBlank()) return null
            val m = Regex("\\{.*\\}", RegexOption.DOT_MATCHES_ALL).find(text) ?: return null
            return runCatching { Json.parseToJsonElement(m.value) as? JsonObject }.getOrNull()
        }

        /** Model写的一组句子;id 加前缀", "只留字母数字Down划线", "去重,不会和固定选项撞Up。 */
        internal fun lines(e: kotlinx.serialization.json.JsonElement?, prefix: String): List<PlanLine> {
            val seen = HashSet<String>()
            return (e as? JsonArray).orEmpty().mapNotNull { x ->
                val o = x as? JsonObject ?: return@mapNotNull null
                fun str(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val say = str("say")
                val whenText = str("when")
                if (say.isEmpty() || whenText.isEmpty()) return@mapNotNull null
                var id = prefix + str("id").replace(Regex("[^A-Za-z0-9_]"), "_").take(40).ifEmpty { "x" }
                while (!seen.add(id)) id += "_"
                PlanLine(id, whenText, say)
            }
        }
    }
}
