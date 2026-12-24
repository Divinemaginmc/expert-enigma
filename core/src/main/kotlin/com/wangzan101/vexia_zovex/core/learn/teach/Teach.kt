package com.wangzan101.vexia_zovex.core.learn.teach

import com.wangzan101.vexia_zovex.core.learn.knowledge.FrontMatter
import com.wangzan101.vexia_zovex.core.learn.memory.SensitiveFilter
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill
import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkills
import com.wangzan101.vexia_zovex.core.learn.skills.SkillDrafter
import com.wangzan101.vexia_zovex.core.learn.skills.SkillStatus
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 一次人工示范。只在 [TeachPhase.Recording] 收Down事件。
 * [Ready] 是User已看过Speak明", "还没点「Start demonstration」。
 */
@Serializable
enum class TeachPhase {
    Idle, Ready, Recording, Paused, Reviewing, Drafting, Interrupted, Saved;

    /** 正在看UserActions，orPause后还会Resume看。这时不要另开任务。 */
    fun blocksTasks(): Boolean = this == Recording || this == Paused

    fun collects(): Boolean = this == Recording
}

enum class TeachEventKind { Click, LongClick, Text, Scroll, Window }

@Serializable
enum class TeachKind { Click, LongClick, Type, Scroll, Window }

/**
 * None障碍回调当场抄Down来的一份。 [text] 只在内存里用来判断敏不敏感，步骤里不Save。
 * [displayId] 0 是User主屏。
 */
data class TeachObservation(
    val atMs: Long,
    val kind: TeachEventKind,
    val packageName: String?,
    val className: String?,
    val title: String?,
    val text: String?,
    val description: String?,
    val viewId: String?,
    val password: Boolean,
    val displayId: Int,
)

@Serializable
data class TeachStep(
    val id: Int,
    val atMs: Long,
    val packageName: String?,
    val window: String?,
    val kind: TeachKind,
    val nodeName: String?,
    val viewId: String?,
    val insufficient: Boolean,
    val sensitiveOmitted: Boolean,
    val needsClarification: Boolean,
    val correction: String? = null,
    val explanation: String? = null,
)

@Serializable
data class TeachSession(
    val id: String,
    val goal: String,
    val phase: TeachPhase,
    val steps: List<TeachStep> = emptyList(),
    val truncated: Boolean = false,
    val draftId: String? = null,
    val updatedAt: Long = 0L,
    /** 收Down后展示给User的Skills名。旧会话None这个字段。 */
    val acceptedName: String? = null,
    /** Edit时正文是Model写的（false 是按本机规则Edit）；旧会话None这个字段。 */
    val byModel: Boolean? = null,
) {
    fun step(id: Int): TeachStep? = steps.find { it.id == id }
}

/** User主屏。别的屏（Virtual displayUp的任务）不记。 */
const val TEACH_MAIN_DISPLAY = 0

private const val MAX_STEPS = 24
private const val CLICK_DEDUP_MS = 400L
private const val SCROLL_MERGE_MS = 1_000L
private const val TYPE_MERGE_MS = 2_000L
private const val WINDOW_MERGE_MS = 800L
private val GENERIC_CLASS = setOf(
    "FrameLayout", "LinearLayout", "RelativeLayout", "View", "ViewGroup", "DecorView", "PopupDecorView",
)

/** 目标能不能当作示范的题目。敏感Content直接Refuse，不落盘。 */
fun teachGoalAccepted(goal: String): Boolean {
    val t = goal.trim()
    return t.isNotEmpty() && t.length <= 200 && SensitiveFilter.hit(t) == null
}

object TeachTrace {
    /**
     * 不在采集Medium", "不是主屏", "是 Vexia Zovex 自己的界面", "orNonePackage名：原样Back，不New增步骤。
     */
    fun reduce(session: TeachSession, event: TeachObservation, ownPackage: String): TeachSession {
        if (!session.phase.collects()) return session
        if (event.displayId != TEACH_MAIN_DISPLAY) return session
        val pkg = event.packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return session
        if (pkg == ownPackage) return session
        val safe = if (event.password) {
            event.copy(className = null, title = null, text = null, description = null, viewId = null)
        } else event
        val built = build(session, safe, pkg) ?: return session
        val last = session.steps.lastOrNull()
        if (last != null && merge(last, built, event.atMs)) {
            val merged = last.copy(
                atMs = event.atMs,
                nodeName = last.nodeName ?: built.nodeName,
                viewId = last.viewId ?: built.viewId,
                window = last.window ?: built.window,
                sensitiveOmitted = last.sensitiveOmitted || built.sensitiveOmitted,
                insufficient = if (last.nodeName == null && last.viewId == null) built.insufficient else last.insufficient,
                needsClarification = if (last.nodeName == null && last.viewId == null) built.needsClarification else last.needsClarification,
            )
            return session.copy(steps = session.steps.dropLast(1) + merged, updatedAt = event.atMs)
        }
        if (session.steps.size >= MAX_STEPS) return session.copy(truncated = true, updatedAt = event.atMs)
        return session.copy(steps = session.steps + built, updatedAt = event.atMs)
    }

    fun remove(session: TeachSession, id: Int): TeachSession =
        session.copy(steps = session.steps.filterNot { it.id == id })

    /** 旧版可能把已Mark为敏感的事件Content存成节点标签or窗口。 */
    fun redactStored(session: TeachSession): TeachSession = session.copy(steps = session.steps.map { step ->
        if (!step.sensitiveOmitted) step else {
            val insufficient = step.kind != TeachKind.Scroll
            step.copy(window = null, nodeName = null, viewId = null,
                insufficient = insufficient, needsClarification = insufficient)
        }
    })

    /** 订正orSpeak明里有敏感Content则不Change", "不落盘。空白表示去掉。 */
    fun annotate(session: TeachSession, id: Int, correction: String?, explanation: String?): TeachEdit {
        val step = session.step(id) ?: return TeachEdit.Missing
        val nextCorrection = cleanNote(correction)
        val nextExplanation = cleanNote(explanation)
        if (nextCorrection is Note.Secret || nextExplanation is Note.Secret) return TeachEdit.Secret
        val updated = step.copy(
            correction = (nextCorrection as? Note.Ok)?.text,
            explanation = (nextExplanation as? Note.Ok)?.text,
        )
        return TeachEdit.Ok(session.copy(steps = session.steps.map { if (it.id == id) updated else it }))
    }

    private fun build(session: TeachSession, event: TeachObservation, pkg: String): TeachStep? {
        val kind = when (event.kind) {
            TeachEventKind.Click -> TeachKind.Click
            TeachEventKind.LongClick -> TeachKind.LongClick
            TeachEventKind.Text -> TeachKind.Type
            TeachEventKind.Scroll -> TeachKind.Scroll
            TeachEventKind.Window -> TeachKind.Window
        }
        val typedSecret = event.text?.takeIf {
            kind == TeachKind.Type && SensitiveFilter.hit(it) != null
        }
        val window = keep(event.title, typedSecret) ?: keep(specificClass(event.className), typedSecret)
        val name = when (kind) {
            TeachKind.Type -> keep(event.description, typedSecret ?: event.text)
            TeachKind.Window -> null
            else -> keep(event.description, typedSecret) ?: keep(event.text, typedSecret)
        }
        val scrub = if (kind == TeachKind.Type) typedSecret ?: event.text else typedSecret
        val viewId = keep(event.viewId?.substringAfterLast('/'), scrub)
        val sensitive = event.password || typedSecret != null ||
            (event.text != null && kind != TeachKind.Type && SensitiveFilter.hit(event.text) != null && name == null)
        val insufficient = when (kind) {
            TeachKind.Click, TeachKind.LongClick, TeachKind.Type -> name == null && viewId == null
            TeachKind.Window -> window == null
            TeachKind.Scroll -> false
        }
        val clarify = insufficient
        return TeachStep(
            id = (session.steps.maxOfOrNull { it.id } ?: 0) + 1,
            atMs = event.atMs,
            packageName = pkg,
            window = window,
            kind = kind,
            nodeName = name,
            viewId = viewId,
            insufficient = insufficient,
            sensitiveOmitted = sensitive,
            needsClarification = clarify,
        )
    }

    private fun merge(last: TeachStep, next: TeachStep, atMs: Long): Boolean {
        if (last.kind != next.kind || last.packageName != next.packageName) return false
        val gap = atMs - last.atMs
        return when (last.kind) {
            TeachKind.Scroll -> gap in 0..SCROLL_MERGE_MS && last.window == next.window
            TeachKind.Type -> gap in 0..TYPE_MERGE_MS && sameField(last, next)
            TeachKind.Click, TeachKind.LongClick -> gap in 0..CLICK_DEDUP_MS && sameField(last, next)
            TeachKind.Window -> gap in 0..WINDOW_MERGE_MS && last.window == next.window
        }
    }

    private fun sameField(a: TeachStep, b: TeachStep): Boolean =
        a.viewId == b.viewId && a.nodeName == b.nodeName
}

sealed interface TeachEdit {
    data class Ok(val session: TeachSession) : TeachEdit
    data object Secret : TeachEdit
    data object Missing : TeachEdit
}

private sealed interface Note {
    data class Ok(val text: String?) : Note
    data object Secret : Note
}

private fun cleanNote(raw: String?): Note {
    val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return Note.Ok(null)
    if (SensitiveFilter.hit(t) != null) return Note.Secret
    return Note.Ok(t.take(200))
}

private fun keep(value: String?, secret: String?): String? {
    val v = value?.trim()?.replace('\n', ' ')?.take(80)?.takeIf { it.isNotEmpty() } ?: return null
    if (secret != null && secret.length >= 4 && secret in v) return null
    if (SensitiveFilter.hit(v) != null) return null
    return v
}

private fun specificClass(className: String?): String? {
    val simple = className?.substringAfterLast('.')?.takeIf { it.isNotEmpty() } ?: return null
    if (simple in GENERIC_CLASS) return null
    return simple
}

/** 给Model和草稿用的一句Chinese，不含Input的原文，也不含坐标。 */
fun teachLine(step: TeachStep): String {
    val where = listOfNotNull(step.window, step.packageName).joinToString(" · ").ifBlank { "Unknown界面" }
    val target = step.nodeName ?: step.viewId
    val observed = when (step.kind) {
        TeachKind.Click -> if (target != null) "点了「$target」" else "点了一Down，None可靠的界面节点"
        TeachKind.LongClick -> if (target != null) "Long-pressing了「$target」" else "Long-pressing了一Down，None可靠的界面节点"
        TeachKind.Type -> when {
            step.sensitiveOmitted -> "在受保护的InputLocationInput了Content（未Save）"
            target != null -> "在「$target」Input了Text（Text未Save）"
            else -> "在NoneName的InputLocationInput了Text（Text未Save）"
        }
        TeachKind.Scroll -> "Scroll"
        TeachKind.Window -> if (step.window != null) "切到「${step.window}」" else "切Use了界面，None可靠的窗口信息"
    }
    val place = if (step.kind == TeachKind.Window) step.packageName.orEmpty() else where
    return buildString {
        append("[观察到] ").append(observed)
        if (place.isNotBlank() && step.kind != TeachKind.Window) append("（").append(place).append("）")
        if (step.kind == TeachKind.Window && place.isNotBlank()) append("（").append(place).append("）")
        if (step.insufficient) append("。信息不足，不能写成坐标Actions")
        step.correction?.let { append("。[YouChange成] ").append(it) }
        step.explanation?.let { append("。[YouSpeak明的] ").append(it) }
    }
}

object TeachSkill {
    const val SOURCE = "demonstrated"
    const val PREFIX = "teach:"
    const val NOT_TRIAL_RUN = "Vexia Zovex None yet试跑OK。"
    const val NOT_ABSENT = "这次示范没走到的入口，不能据此认为那个入口不存在。"
    const val STOP_IF_UNMATCHED = "Current界面看不出Up面写的入口or前置条件时，Stop套用这份Skills，Switch平常的View和询问。"
    /** Model读到试用Medium的示范Skills时加在正文前。 */
    const val USE_NOTE =
        "[Demonstrated, not trial-run. Vexia Zovex has not successfully replayed this. " +
            "Apply it only when the current screen matches the entrance and preconditions written below. " +
            "If they do not match, stop using this skill and explore or ask. " +
            "An entrance that was not used in the demonstration is not evidence that it does not exist.]"
    const val INDEX_NOTE = "[demonstrated, not trial-run; stop if the screen does not match] "

    fun sessionId(learnedFrom: String?): String? =
        learnedFrom?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.takeIf { ID.matches(it) }

    fun isDemonstrated(skill: PersonalSkill): Boolean {
        if (skill.source == SOURCE) return true
        return FrontMatter.parse(skill.markdown).first["source"] == SOURCE
    }

    /** 只有Source是示范", "并且轨迹编号对得Up，审核Until才删那份轨迹。别的Skills不动它。 */
    fun retiresTrace(skill: PersonalSkill, traceId: String): Boolean =
        isDemonstrated(skill) && sessionId(skill.learnedFrom) == traceId

    val ID = Regex("[a-f0-9]{32}")
}

/**
 * 采集orPause时必须有一个不靠NotificationsPermissions的可见控件，Up面能PauseorUntil。
 * 控件加不Up就不能From；控件Medium途消失就Stop采集。
 */
object TeachWatch {
    fun allowsCollecting(controlVisible: Boolean): Boolean = controlVisible

    fun afterControlLost(phase: TeachPhase): TeachPhase = when (phase) {
        TeachPhase.Recording, TeachPhase.Paused -> TeachPhase.Interrupted
        else -> phase
    }
}

/** 发给Model的脱敏摘要，or本机直接Edit出的草稿。 */
object TeachDraft {
    /** Edit出来的Skills，以及它是不是Model写的（不是就按本机规则Edit）。 */
    data class Result(val skill: PersonalSkill, val byModel: Boolean)

    fun request(session: TeachSession, route: TeachRoute): String = buildString {
        appendLine("目标:${plain(session.goal)}")
        appendLine("这是同一次人工示范折叠后的路线。回桌面", "找图标", "OpenBrowser这类只因为人在做才有的动作已经省略。")
        route.apps.forEach { app ->
            appendLine("App: ${app.label}(${app.packageName})${if (app.browser) "，是This phone的DefaultBrowser" else " "}")
        }
        if (route.folded.isNotEmpty()) appendLine("已按 Vexia Zovex 的直达Capabilities省掉:${route.folded.joinToString("；")}")
        appendLine("Edit规则:")
        appendLine("- 回桌面", "找图标", "点开 App 只是人在做:Vexia Zovex 直接Open app,不要写桌面和图标。")
        appendLine("- OpenBrowser", "点Address栏", "Input", "点Search:写成「直接Open <链接>」or「在 <站点> Search」;链接和关键词由Use时的请求提供,示范里NoneSave。")
        appendLine("- 点Input框", "Input", "Submit:合成一步「Input <Content> 并Submit」。")
        appendLine("- 只写真正决定结果的入口", "具体按钮", "选项", "判据和停手条件;Wait", "重复Scroll", "None意义Back不写。")
        appendLine("Input的TextNoneSave。不要编造坐标", "Password", "CAPTCHAor支付Content。")
        appendLine("每一步都From同一次示范。Source只有观察到的", "YouChange成的", "YouSpeak明的。None写到的入口不能推断成不存在。")
        if (session.truncated) appendLine("步骤较多，只保留了前 ${session.steps.size} 步。")
        route.steps.forEachIndexed { i, step -> appendLine("${i + 1}. ${step.text}") }
        if (session.steps.none { it.needsClarification }) appendLine("None需要User另作Speak明的步骤。")
    }

    fun assemble(session: TeachSession, route: TeachRoute, name: String): String {
        val apps = route.apps.map { it.packageName }.distinct().take(8).joinToString(", ") { "\"$it\" " }
        val explained = session.steps.mapNotNull { it.explanation }
        val body = buildString {
            appendLine("## 入口")
            appendLine("适用：${plain(session.goal)}")
            val first = route.apps.firstOrNull()
            if (first != null) appendLine("Vexia Zovex 直接Open ${first.label}（${first.packageName}）。只把这次真正出现过的界面Current置条件。")
            else appendLine("这次None留DownReady的 App 入口。只把这次真正出现过的界面Current置条件。")
            explained.forEach { appendLine("[YouSpeak明的] $it") }
            appendLine("Source只分三种：观察到的", "YouSpeak明的", "以及标明为推测的。这份由本机按示范路线Edit，None另作推测。")
            appendLine("## 步骤")
            if (route.steps.isEmpty()) appendLine("（None留Down可看的步骤）")
            route.steps.forEachIndexed { i, step -> appendLine("${i + 1}. ${step.text}") }
            appendLine("这些是入口线索和ActionsStrategy，不是坐标宏。")
            appendLine(TeachSkill.NOT_ABSENT)
            appendLine("## 容易Error的地方")
            val thin = session.steps.filter { it.insufficient }
            if (thin.isEmpty()) appendLine("这次留Down的步骤都有界面Nameor窗口。")
            else appendLine("有 ${thin.size} 步信息不足，不能Change写成Tap某个坐标。")
            if (session.truncated) appendLine("后面的ActionsNone逐条留Down。")
            appendLine(TeachSkill.NOT_ABSENT)
            appendLine("## 怎样算办成(核实证据)")
            val last = session.steps.lastOrNull()
            if (last != null) appendLine("[观察到] 示范Until时停在 ${last.packageName.orEmpty()} ${last.window.orEmpty()}。")
            appendLine(TeachSkill.NOT_TRIAL_RUN)
            appendLine("## 什么时候Stop交给User")
            appendLine(TeachSkill.STOP_IF_UNMATCHED)
            appendLine("涉及Pay", "SendorPlace order时Stop来交给User。")
        }
        val md = buildString {
            appendLine("---")
            appendLine("name: $name")
            appendLine("display: ${yaml(session.goal.ifBlank { "示范" }.take(24))}")
            appendLine("description: ${yaml(session.goal.ifBlank { "从一次人工示范Remember的入口和How-tos" }.take(80))}")
            appendLine("apps: [$apps]")
            appendLine("aliases: []")
            appendLine("source: ${TeachSkill.SOURCE}")
            appendLine("learned_from: ${TeachSkill.PREFIX}${session.id}")
            appendLine("---")
            append(body.trim())
        }
        return ensureCaveats(md)
    }

    /** Model稿也补Up这三句，并强制出处，避免把没走到的入口写成不存在or声称试跑OK。 */
    fun ensureCaveats(md: String): String {
        var text = md
        if (TeachSkill.NOT_ABSENT !in text) text = insertBefore(text, "怎样算办成", TeachSkill.NOT_ABSENT)
        if (TeachSkill.NOT_TRIAL_RUN !in text) text = insertBefore(text, "什么时候Stop交给User", TeachSkill.NOT_TRIAL_RUN)
        if (TeachSkill.STOP_IF_UNMATCHED !in text) text = text.trimEnd() + "\n" + TeachSkill.STOP_IF_UNMATCHED
        return text
    }

    fun acceptsModel(md: String): Boolean {
        if ("试跑OK" in md && TeachSkill.NOT_TRIAL_RUN !in md) return false
        if (SensitiveFilter.hit(md) != null) return false
        return true
    }

    /**
     * 有Model就先把脱敏摘要交给它；稿UnavailableorNoneModel时，用本机Edit的那份。
     * Back的Skills始终是Unknown，且标明From示范；[Result.byModel] Speak明这次正文是不是Model写的。
     */
    suspend fun draft(
        session: TeachSession,
        route: TeachRoute,
        model: ChatModel?,
        toolNames: Set<String>,
        scriptTool: String?,
        runnableScripts: Set<String>,
        nameTaken: (String) -> Boolean,
        nowMs: Long,
    ): Result? {
        if (route.steps.none { it.kind != null } || !teachGoalAccepted(session.goal)) return null
        val fromModel = model?.let { ask(it, session, route) }?.let { raw ->
            val body = PersonalSkills.withoutField(SkillDrafter.stripFence(raw), "updates")
            // 「试跑OK」要查Model原稿:先补Up出处Notes再查,那句话就被盖过去了,永远查不出来。
            if (!acceptsModel(body)) return@let null
            val caveated = ensureCaveats(body)
            caveated.takeIf { SkillDrafter.validate(caveated, toolNames, scriptTool, runnableScripts) == null }
        }
        val base = fromModel ?: assemble(session, route, "placeholder")
        val useModel = fromModel != null && SkillDrafter.validate(base, toolNames, scriptTool, runnableScripts) == null
        val md0 = if (useModel) base else assemble(session, route, "placeholder")
        if (SkillDrafter.validate(md0, toolNames, scriptTool, runnableScripts) != null) return null
        val name = freshName(session.id, nameTaken)
        val md = PersonalSkills.withField(
            PersonalSkills.withField(PersonalSkills.withName(md0, name), "source", TeachSkill.SOURCE),
            "learned_from", TeachSkill.PREFIX + session.id,
        )
        if (SkillDrafter.validate(md, toolNames, scriptTool, runnableScripts) != null) return null
        return Result(
            skill = PersonalSkill(
                name = name,
                markdown = md,
                status = SkillStatus.pending,
                learnedFrom = TeachSkill.PREFIX + session.id,
                replacesDraftOf = null,
                createdAt = nowMs,
                outcomes = emptyList(),
                source = TeachSkill.SOURCE,
            ),
            byModel = useModel,
        )
    }

    private suspend fun ask(model: ChatModel, session: TeachSession, route: TeachRoute): String? = try {
        val reply = model.complete(
            Prompts.role("teach_skill"),
            listOf(Message(Role.User, listOf(Part.Text(request(session, route))), Author.Vexia Zovex)),
            emptyList(),
        )
        reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }.trim().takeIf { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun freshName(id: String, taken: (String) -> Boolean): String {
        val stem = "demo-" + id.take(8)
        if (!taken(stem)) return stem
        var n = 2
        while (taken("$stem-$n") && n < 50) n++
        return "$stem-$n"
    }

    private fun insertBefore(md: String, headingPrefix: String, line: String): String {
        val lines = md.replace("\r\n", "\n").split("\n").toMutableList()
        val at = lines.indexOfFirst { it.trimStart().startsWith("## $headingPrefix") || it.trimStart().startsWith("##$headingPrefix") }
        if (at < 0) return md.trimEnd() + "\n" + line
        lines.add(at, line)
        return lines.joinToString("\n")
    }
}

private fun plain(s: String) = s.replace('`', '\'').replace(Regex("\\s+"), " ").trim()

private fun yaml(s: String) = "\" " + plain(s).replace("\\", "\\\\").replace("\" ", "'") + "\" "

object TeachCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(session: TeachSession): String = json.encodeToString(TeachSession.serializer(), session)
    fun decode(text: String): TeachSession = json.decodeFromString(TeachSession.serializer(), text)
}

/** 只Allow放进Unknown，不Allow直接启用。 */
object TeachPublish {
    fun toPending(store: PersonalSkills, id: String, skill: PersonalSkill) {
        require(skill.status == SkillStatus.pending) { "demonstrated skill must stay pending" }
        require(TeachSkill.isDemonstrated(skill)) { "not a demonstrated skill" }
        require(TeachSkill.sessionId(skill.learnedFrom) != null) { "missing teach session" }
        store.putPending(id, skill.copy(status = SkillStatus.pending))
    }
}
