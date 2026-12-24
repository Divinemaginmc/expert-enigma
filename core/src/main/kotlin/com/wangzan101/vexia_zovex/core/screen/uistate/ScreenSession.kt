package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.tool.StepTimer
import com.wangzan101.vexia_zovex.core.tool.ToolDispatcher
import com.wangzan101.vexia_zovex.core.screen.visual.FrameDiff
import com.wangzan101.vexia_zovex.core.screen.visual.FrameGrid
import com.wangzan101.vexia_zovex.core.screen.visual.Recall
import com.wangzan101.vexia_zovex.core.screen.visual.Shots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt
import com.wangzan101.vexia_zovex.core.screen.vision.LocateRegistry
import com.wangzan101.vexia_zovex.core.screen.vision.Locator
import com.wangzan101.vexia_zovex.core.screen.vision.VisionService
import com.wangzan101.vexia_zovex.core.screen.observation.InputHints
import com.wangzan101.vexia_zovex.core.screen.observation.Look
import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.screen.observation.Trust
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.tool.HINT_PROTECTED
import com.wangzan101.vexia_zovex.core.tool.HINT_DISPLAY_CAPTURE
import com.wangzan101.vexia_zovex.core.tool.MAX_READ_CHARS
import com.wangzan101.vexia_zovex.core.tool.NOTE_CHANGED_DURING_READ
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.okObj
import com.wangzan101.vexia_zovex.core.net.UrlHost

internal const val MAX_ELEMENTS = 200
/** 一次全量屏幕之后最多接几次差异。 */
private const val MAX_CHAIN_DIFFS = 5
/** 写Actions后Reading the screen前等界面稳定的Up限。 */
private const val INLINE_SETTLE_MS = 1500L
/** OCR 是Reading the screen补充，不能None限期挡住Down一次Model calls。 */
private const val OCR_WAIT_MS = 2000L
/** 树不够Time taken屏UpText就是主要材料:多等一会儿(Port要先Waiting for the screen停稳再认)。 */
private const val OCR_WAIT_POOR_MS = 5000L
/** 不可逆判定要按 ref 所属的那次Reading the screen找元素,留Recent几次。 */
private const val RECENT_SNAPSHOTS = 8
/** 记住多少个Send过的 snapshotId。 */
private const val ISSUED_MEMORY = 256
/** 结果里「到Up限了」那句话最多留这么长。 */
private const val LIMIT_TEXT_MAX = 120
/** 一次就读到空树时等这么久再重读一次:窗口刚切走", "正在重绘", "None障碍还没吐出节点,都会让this screen暂时是空的。 */
private const val BLANK_RETRY_MS = 300L

/** find_visually 找到的一个点:找的是什么", "给的原文", "视觉Model看到的字;不可逆判定都要看。[unverified]:只靠View image", "None佐证。 */
internal class Located(val target: String, val text: String?, val seen: String?, val unverified: Boolean = false)

/**
 * 一块屏的Reading the screenStatus:稳定编号", "ModelRecent拿到的屏幕与差异链", "Recent几次Reading the screen", "View image找到的点。每块屏一份,
 * 那一套屏幕Tools只用自己的这份;画面编号与回看几块屏共用([shots])。
 */
internal class ScreenSession(
    val surface: Surface,
    stableRefs: Boolean,
    private val visionEnabled: Boolean,
    private val recordFrames: Boolean,
    /** Recent一次读到的界面Text(几块屏共用);动作之后读到的和它一样就不再记一遍。 */
    private val lastRead: () -> String?,
    val shots: Shots,
    vision: VisionService? = null,
    private val adaptiveVision: Boolean = false,
) {
    /** PhoneModel结果不按元素数量截断;Web仍沿用自己的Output预算。 */
    private val modelElementsLimit get() = if (surface.id == "phone") Int.MAX_VALUE else MAX_ELEMENTS
    val screen: ScreenPort get() = surface.screen
    private var textOnlyDepth = 0

    /** 复合Phone命令内部只留Text与Status,Images需要时再由Model请求。 */
    suspend fun <T> textOnly(block: suspend () -> T): T {
        textOnlyDepth++
        try { return block() } finally { textOnlyDepth-- }
    }

    val stabilizer = if (stableRefs) RefStabilizer(surface.family.snapshotPrefix) else null
    /** ModelRecent一次拿到的屏幕(observe or写Operation result里的 screen),差异的 base。 */
    private var shown: ModelSnapshot? = null
    /** Recent一次全量屏幕及其后各次差异的 snapshotId:差异要靠这整条链才看得懂,缺一条就发全量。 */
    private val chain = mutableListOf<String>()
    /** Model此刻还看得到的Reading the screen snapshotId;null 表示循环还没告诉过(都看得到)。 */
    var visible: Set<String>? = null
    var lastSnapshot: ScreenSnapshot? = null
    val recentSnapshots = ArrayDeque<ScreenSnapshot>()
    val readAt = mutableMapOf<String, Long>()
    /** 这块屏Send过的 snapshotId(比 [RECENT_SNAPSHOTS] 长:Model可能拿很早的编号来用)。 */
    private val issued = object : LinkedHashMap<String, Unit>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > ISSUED_MEMORY
    }

    /** find_visually 在这块屏Up找到的点(@vN);这块屏Up任何写Actions后Clear。 */
    val located = LocateRegistry()
    val locatedInfo = mutableMapOf<String, Located>()
    /** Up次写Actions之后看过 describe:这期间的坐标Tap按View image得来的点对待。 */
    var described = false
    val locator = vision?.let { Locator(screen, it, located, surface.family) }

    fun clearLocated() { located.clear(); locatedInfo.clear(); described = false }

    private var accessRevision = screen.appAccess.current().revision

    suspend fun checkAppAccess(current: Boolean = true) {
        val state = screen.appAccess.current()
        if (state.revision != accessRevision) {
            clearLocated()
            clearPrimed()
            lastSnapshot = null
            recentSnapshots.clear()
            readAt.clear()
            shown = null
            chain.clear()
            stale = true
            accessRevision = state.revision
        }
        if (current) screen.checkAppAccess()
    }

    /** 这个 snapshotId(Reading the screen的,orView image找到的点的)是这块屏Send的。 */
    fun owns(snapshotId: String): Boolean = snapshotId in issued || located.has(snapshotId)

    /** 这块屏读过几次屏(登记编号的读);判效果时据此知道动作之后有None读过。 */
    var reads = 0
        private set

    /**
     * Model手里的Recent一屏已经过时:动作之后界面变了,而结果里None带回动作之后的屏幕。Down次Reading the screen前一直为 true。
     */
    var stale = false
        private set

    /** Vexia Zovex 自己动过这块屏(停留里轻轻滚了几Down):Model手里那一屏的Location已不准,标成过时。 */
    fun movedByVexiaZovex() { stale = true }

    /**
     * 读一屏并登记编号。[internal]:不是给Model看的(按描述找目标时),Model手里那屏过没过时照旧;
     * Port原样的this screen留作接着那个动作的「动作前」([probe] 用它,不再读一次)。
     * 一次就读到空树时会等 [BLANK_RETRY_MS] 再读一次,用读到Content的那一次:瞬时读不到不该被当成this screen真的空。
     */
    suspend fun snapshot(internal: Boolean = false): ScreenSnapshot = screen.snapshot().let { first ->
        // 一次就读到空树:稍等再读一次,两次都空才交给判定。瞬时读不到不该让整屏被判 unusable 而赶Model去整页 OCR。
        val second = if (blankTree(first)) {
            delay(BLANK_RETRY_MS)
            screenAttempt { screen.snapshot() }
        } else null
        (if (second != null && !blankTree(second)) second else first).let { p ->
            (stabilizer?.next(p)?.screen ?: p).also { primed = if (internal) it.snapshotId to p else null }
        }
    }.also {
        reads++
        if (!internal) stale = false
        lastSnapshot = it
        recentSnapshots.addLast(it)
        readAt[it.snapshotId] = System.currentTimeMillis()
        issued[it.snapshotId] = Unit
        while (recentSnapshots.size > RECENT_SNAPSHOTS) recentSnapshots.removeFirst().snapshotId.let { id -> readAt.remove(id) }
    }

    /** this screen的树里一个带Name的元素都None:多半是刚切走/正在重绘/节点还没吐出来,Value得再读一次。 */
    private fun blankTree(s: ScreenSnapshot): Boolean {
        if (s.protected) return false
        // 窗口读不到(unreadableApp)不Retry:那是Accessibility serviceorPermissions层面的持续Status,不是节点还没吐出来,重读也读不到;
        // 把它当瞬时问题会在这个 App 的每一次Reading the screenUp白等一次重读。
        if (s.unreadableApp != null) return false
        if (!s.hasWindow) return false
        val named = s.elements.count { it.name.isNotBlank() }
        return s.elements.isEmpty() || (named == 0 && s.elements.size <= 1)
    }

    /** 此刻重New读一屏,不登记编号", "不ChangeModel手里的Reading the screen;读不到为 null。 */
    suspend fun peek(): ScreenSnapshot? = screenAttempt { screen.peek() }

    suspend fun observe(withImage: Boolean, adaptiveImage: Boolean = false, recordFrame: Boolean = true): ToolExecution {
        val s = snapshot()
        val (tree, ocr, ocrStatus) = readTree(s)
        val imageReason = if (adaptiveImage && tree.poor) tree.reason else null
        val sendImage = withImage || imageReason != null
        stabilizer?.latest?.let { shown = it; chain.clear(); chain += it.snapshotId }
        val seen = interfaceRead(s, ocr.orEmpty())
        val (elements, hidden) = ScreenJson.elements(s, modelElementsLimit)
        val shotId = shots.next()
        val content = okObj {
            val w = s.web
            if (w == null) put("currentApp", s.packageName ?: s.unreadableApp)
            else { put("currentSite", UrlHost.of(w.url)); put("url", w.url); put("title", w.title); put("tabId", w.tabId) }
            w?.dialog?.let { put("dialog", dialogJson(it)) }
            put("snapshotId", s.snapshotId)
            put("screenshotId", shotId)
            imageReason?.let { put("imageReason", it) }
            quality(tree)?.let { put("treeQuality", it) }
            ocrStatus?.let { put("ocr", it) }
            put("screenChangedDuringRead", s.changedDuringRead)
            if (s.changedDuringRead) put("note", NOTE_CHANGED_DURING_READ)
            s.opened?.let { put("opened", openedJson(it)) }
            if (s.captureError != null) {
                put("captureError", s.captureError)
                put("hint", HINT_DISPLAY_CAPTURE)
            }
            else if (s.protected) { put("protected", true); put("hint", HINT_PROTECTED) }
            else if (unreadable(s) != null && ocr.isNullOrEmpty()) {
                put("readable", false)
                // 窗口不可读不等于画面Unavailable:有Screenshot和视觉定位时,不能把它盖成只能 Back or交User。
                put("hint", unreadableHint(s, tree, ocrStatus))
            }
            else if (s.packageName == null && s.elements.isEmpty() && !s.hasWindow) put("hint", Feedback[surface.family.emptyHint])
            else treeHint(tree, ocrStatus)?.let { put("hint", it) }
            put("viewport", buildJsonObject { put("width", s.width); put("height", s.height) })
            put("elements", elements)
            if (surface.id == "phone" && s.windows.isNotEmpty()) put("tree", UiTreeJson.windows(s))
            ocr?.let { put("visibleText", VisibleText.json(it)) }
            if (surface.id == "phone") ScreenMap.json(s, ocr.orEmpty())?.let { put("screenMap", it) }
            val omitted = s.web?.omitted ?: 0
            put("truncated", hidden > 0 || omitted > 0)
            if (omitted > 0) put("omitted", hidden + omitted)
        }
        // 受保护or持续全黑的帧都不给视觉Model;后者仍保留可读控件供降级Actions。
        val png = if ((sendImage && textOnlyDepth == 0 || (recordFrames && recordFrame && textOnlyDepth == 0)) &&
            !s.protected && s.captureError == null) screen.screenshotPng() else null
        // 只有Main modelCan see images才留图；Pay页和普通页面按同一规则处理
        val kept = png?.takeIf { visionEnabled }
        shots.remember(Recall(shotId, shots.step, s.packageName, kept, observationText(s, ocr.orEmpty())))
        val image = png.takeIf { sendImage }
        return ToolExecution(content, image = image, frame = png, imageIds = listOfNotNull(image?.let { shotId }), observations = listOf(seen))
    }

    /**
     * Main modelCan see images时此刻屏幕的一帧(原图)和它的 screenshotId,登记进回看。和Reading the screen同样的规则:
     * 受保护页面不截；屏UpNone yet App", "截不到时为 null。
     */
    /** 本地回放帧：不依赖Vision model，不登记ModelScreenshot编号，也不UpdateReading the screenStatus。 */
    suspend fun playbackFrame(): ByteArray? = kotlinx.coroutines.withTimeoutOrNull(1_000L) {
        if (!recordFrames || textOnlyDepth != 0) return@withTimeoutOrNull null
        screenAttempt {
            screen.checkAppAccess()
            val s = screen.peek()
            if (s.protected || !s.hasWindow || screen.isProtected()) null else screen.screenshotPng()
        }
    }

    suspend fun currentFrame(): Pair<ByteArray, Int>? {
        if (!visionEnabled) return null
        val s = screenAttempt { screen.peek() } ?: return null
        if (s.protected || s.captureError != null) return null
        if (s.packageName == null && s.elements.isEmpty() && !s.hasWindow) return null
        val png = screenAttempt { if (screen.isProtected()) null else screen.screenshotPng() } ?: return null
        val shotId = shots.next()
        shots.remember(Recall(shotId, shots.step, s.packageName, png, screenText(s)))
        return png to shotId
    }

    /**
     * Main modelCan see images时动作之后发的一屏:画面和元素表必须是同一时刻的,Model按元素表里的 ref/snapshotId Actions,画面只用来看懂。
     * 和 observe 同一套：受保护页面不发画面；屏UpNone yet App 时为 null。
     */
    suspend fun currentView(): ToolDispatcher.Glance? {
        if (!visionEnabled && !adaptiveVision) return null
        val peeked = screenAttempt { screen.peek() } ?: return null
        if (peeked.packageName == null && peeked.elements.isEmpty() && !peeked.hasWindow) return null
        if (textOnlyDepth > 0) {
            val obs = screenAttempt { observe(withImage = false, recordFrame = false) } ?: return null
            val shotId = (obs.content["screenshotId"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return null
            return ToolDispatcher.Glance(JsonObject(obs.content - "ok"), null, shotId, obs.observations)
        }
        if (adaptiveVision) {
            val obs = screenAttempt { observe(withImage = false, adaptiveImage = visionEnabled) } ?: return null
            val shotId = (obs.content["screenshotId"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return null
            return ToolDispatcher.Glance(JsonObject(obs.content - "ok"), obs.image, shotId, obs.observations)
        }
        // 先读元素表(登记 snapshotId),再按this screen判能不能截:受保护页面不截
        val obs = screenAttempt { observe(withImage = false) } ?: return null
        val s = lastSnapshot ?: return null
        val shotId = (obs.content["screenshotId"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return null
        val png = if (s.protected || s.captureError != null) null else screenAttempt { obs.frame ?: if (screen.isProtected()) null else screen.screenshotPng() }
        // 回看里这一张补Up画面
        val recalls = shots.recalls
        if (png != null) recalls.indexOfLast { it.id == shotId }.takeIf { it >= 0 }?.let { i ->
            val r = recalls[i]; recalls[i] = Recall(r.id, r.step, r.app, png, r.elementsText)
        }
        return ToolDispatcher.Glance(JsonObject(obs.content - "ok"), png, shotId, obs.observations)
    }

    /** 动作OK后附Up此刻的一屏(Port在动作里已等过界面变化):元素表放进 screen 字段,画面另附,结果里写Up它的 screenshotId。 */
    suspend fun withFrame(r: ToolExecution): ToolExecution {
        val v = currentView() ?: return r
        return r.with(content = JsonObject(r.content + ("screen" to v.content) + ("screenshotId" to JsonPrimitive(v.imageId))), images = listOfNotNull(v.image),
            screenElements = v.content["elements"] as? JsonArray ?: r.screenElements, imageIds = if (v.image != null) listOf(v.imageId) else emptyList(),
            observations = r.observations + v.observations)
    }

    /**
     * 写ActionsOK后:等界面稳定(Up限 [INLINE_SETTLE_MS])再读一屏,和ModelUp次拿到的屏幕比,差异放进 screen 字段。
     * base orRecent一次全量屏幕Model已看不到时发全量。读不到屏幕就照原样Back动作结果。
     */
    suspend fun withScreen(r: ToolExecution, tap: Boolean): ToolExecution {
        // Wait期间有New事件也保守地重等。Reading the screenorScreenshotMedium途的事件由NextFrom前再核对。
        val revision = if (tap && surface.id == "phone" && r.changed == true) screenAttempt { screen.uiRevision() } else null
        val stable: Boolean
        val cur = try {
            stable = StepTimer.settle { screen.waitStable(INLINE_SETTLE_MS) }
            snapshot()
            stabilizer!!.latest!!
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.rethrowAppAccess()

            return r
        }
        val v = visible
        // 连续差异最多 MAX_CHAIN_DIFFS 次就发一次全量:链越长越难读,压缩时要保留的往返也越多
        val seen = chain.isNotEmpty() && chain.size - 1 < MAX_CHAIN_DIFFS && (v == null || chain.all { it in v })
        val s = cur.screen
        val (tree, ocr, ocrStatus) = readTree(s)
        val shotId = shots.next()
        val diff = if (s.protected) {
            // 受保护页面看不到画面和元素；Down一次从全量重NewFrom
            shown = null; chain.clear()
            buildJsonObject {
                put("snapshotId", cur.snapshotId); put("currentApp", s.packageName); put("full", false)
                put("protected", true); put("hint", HINT_PROTECTED)
                put("screenshotId", shotId)
            }
        } else {
            val d = InterfaceUpdate.between(shown, cur, seen, modelElementsLimit)
            shown = cur
            if (d["full"] == JsonPrimitive(true)) chain.clear()
            chain += cur.snapshotId
            JsonObject(d + ("screenshotId" to JsonPrimitive(shotId)) +
                (ocr?.let { mapOf("visibleText" to VisibleText.json(it)) } ?: emptyMap()) +
                (if (surface.id == "phone") ScreenMap.json(s, ocr.orEmpty())?.let { mapOf("screenMap" to it) } ?: emptyMap() else emptyMap()) +
                (if (s.changedDuringRead) mapOf("note" to JsonPrimitive(NOTE_CHANGED_DURING_READ)) else emptyMap()) +
                (s.opened?.let { mapOf("opened" to openedJson(it)) } ?: emptyMap()) +
                (s.web?.dialog?.let { mapOf("dialog" to dialogJson(it)) } ?: emptyMap()) +
                (quality(tree)?.let { mapOf("treeQuality" to JsonPrimitive(it)) } ?: emptyMap()) +
                (ocrStatus?.let { mapOf("ocr" to JsonPrimitive(it)) } ?: emptyMap()) +
                (s.captureError?.let { mapOf("captureError" to JsonPrimitive(it), "hint" to JsonPrimitive(HINT_DISPLAY_CAPTURE)) } ?:
                    (unreadable(s)?.takeIf { ocr.isNullOrEmpty() }?.let {
                        mapOf("readable" to JsonPrimitive(false), "hint" to JsonPrimitive(unreadableHint(s, tree, ocrStatus)))
                    } ?: treeHint(tree, ocrStatus)?.let { mapOf("hint" to JsonPrimitive(it)) } ?: emptyMap())))
        }
        val text = observationText(s, ocr.orEmpty())
        // 和Up一次读到的一样就不再记一遍,免得把较早的Reading the screen挤出去
        val read = if (lastRead() != text) interfaceRead(s, ocr.orEmpty()) else null
        // 和 observe 同样的规则:Unavailable画面不截;只有Main modelCan see images才留图回看
        val imageReason = if (adaptiveVision && visionEnabled && tree.poor) tree.reason else null
        val sendImage = visionEnabled && (!adaptiveVision || imageReason != null)
        val png = if ((recordFrames || sendImage) && textOnlyDepth == 0 && !s.protected && s.captureError == null) {
            screenAttempt { screen.screenshotPng() }
        } else null
        val kept = png?.takeIf { visionEnabled }
        shots.remember(Recall(shotId, shots.step, s.packageName, kept, text))
        // 旧模式总附画面；分级模式只在元素明显不足时附画面。
        val attach = kept?.takeIf { sendImage && r.images.isEmpty() }
        val shownDiff = if (imageReason == null) diff else JsonObject(diff + ("imageReason" to JsonPrimitive(imageReason)))
        return r.with(content = JsonObject(r.content + ("screen" to onSurface(shownDiff))),
            stableRevision = revision?.takeIf { stable && !s.changedDuringRead },
            frame = r.frame ?: png?.takeIf { recordFrames }, images = attach?.let { listOf(it) } ?: r.images,
            screenElements = ScreenJson.elements(s, modelElementsLimit).first, imageIds = if (attach != null) listOf(shotId) else r.imageIds).observing(read)
    }

    /** 动作之前的界面Status(不登记编号)和一帧画面,判效果用;读不到的为 null。 */
    class EffectProbe internal constructor(before: ScreenSnapshot?, frame: FrameGrid?) {
        var before: ScreenSnapshot? = before
            internal set
        var frame: FrameGrid? = frame
            internal set
    }

    /** 这次动作前看的那一眼,动作判完效果前留着:动作From之前 Vexia Zovex 自己又动过界面时由 [reprobe] 重看。 */
    private var pendingProbe: EffectProbe? = null

    /** 这次动作的效果判完了(or不判了)。 */
    fun probeDone() { pendingProbe = null }

    /**
     * 动作From之前 Vexia Zovex 自己动过界面(Web停留里轻轻滚了页面):重看一眼当作动作前的Look,免得把这点Scroll算成动作的效果;
     * Model手里那一屏的Location也已不准,标成过时。None在等判效果的动作时什么也不做。
     */
    suspend fun reprobe() {
        val p = pendingProbe ?: return
        stale = true
        withTimeoutOrNull(EffectTuning.PROBE_MS) { p.before = peek(); p.frame = grid() }
    }

    /** 刚为按描述找目标读的一屏:给Model的 snapshotId 和Port原样的一屏;被 [probe] 取走or作废前有效。 */
    private var primed: Pair<String, ScreenSnapshot>? = null

    fun clearPrimed() { primed = null }

    /**
     * 动作前看一眼,最多花 [EffectTuning.PROBE_MS];来不及的部分为 null(之后只按Port的事实判)。
     * 动作用的正是刚按描述读的那一屏([snapshotId] 对得Up)就用它,不再读一次。
     */
    suspend fun probe(snapshotId: String? = null): EffectProbe {
        val ready = primed?.takeIf { it.first == snapshotId }?.second
        primed = null
        if (ready != null) {
            var frame: FrameGrid? = null
            withTimeoutOrNull(EffectTuning.PROBE_MS) { frame = grid() }
            return EffectProbe(ready, frame).also { pendingProbe = it }
        }
        var before: ScreenSnapshot? = null
        var frame: FrameGrid? = null
        withTimeoutOrNull(EffectTuning.PROBE_MS) { before = peek(); frame = grid() }
        return EffectProbe(before, frame).also { pendingProbe = it }
    }

    private suspend fun grid(): FrameGrid? = screenAttempt { screen.frameGrid() }

    /**
     * 动作OK之后判它对界面Status的实际效果(见 [ActionEffect]),写进结果的 effect 字段,并按效果给Notes;结果的 changed 跟着效果走。
     * 动作之后已经读过([readsAtAction] 之后又读过,即结果里带了界面)就用那一份。否则:Port在动作里已等过界面(报了变没变or页面静没静)
     * 就直接看一眼,没等过才等界面稳定(Up限 [EffectTuning.SETTLE_MS])。看起来没变时再等 [EffectTuning.RECHECK_MS] 重看一次(异步Update)。
     * 整个判断最多多花 [EffectTuning.BUDGET_MS],到了就按Port的事实DownConclusion。Read only界面", "取画面,不做任何动作。
     * 界面变了而结果里NoneNew的界面时,MarkModel手里的那份已过时([stale])。
     */
    suspend fun withEffect(
        r: ToolExecution, probe: EffectProbe, verb: Verb, readsAtAction: Int, target: UiElement?, region: List<Int>?, typed: String?,
    ): ToolExecution {
        val c = r.content
        val opened = c["opened"] as? JsonObject
        val port = PortFacts(
            changed = r.changed,
            switchedTo = (c["app_switched"] as? JsonPrimitive)?.content,
            verified = c["verification"] == JsonPrimitive("match"),
            loading = c["settled"] == JsonPrimitive(false),
            onUserScreen = opened?.takeIf { it["onUserScreen"] == JsonPrimitive(true) }?.let { (it["package"] as? JsonPrimitive)?.content },
        )
        val portWaited = r.changed != null || "settled" in c
        val fresh = reads > readsAtAction
        fun judge(after: ScreenSnapshot?, frame: FrameGrid?) = ActionEffect.classify(
            verb, probe.before, after, port, FrameDiff.compare(probe.frame, frame, region), target, typed,
            pressedEnter = c["pressedEnter"] == JsonPrimitive(true), secret = c["secret"] == JsonPrimitive(true),
        )
        var effect: ActionEffect? = judge(null, null)
        // 动作之后看到的界面里New出现的「到Up限了」的Speak法(看过两次时任一次有就算:Notes条一会儿就消失)
        var limit: String? = null
        withTimeoutOrNull(EffectTuning.BUDGET_MS) {
            if (!fresh && !portWaited) settle(EffectTuning.SETTLE_MS)
            val after = if (fresh) lastSnapshot else peek()
            limit = LimitNotice.find(probe.before, after)
            effect = judge(after, grid())
            if (effect?.kind == EffectKind.NoEffect) {
                // 界面可能是异步Update的:再等一会儿重看一次,仍没变才算没效果
                delay(EffectTuning.RECHECK_MS)
                val again = peek()
                limit = limit ?: LimitNotice.find(probe.before, again)
                effect = judge(again, grid())
            }
        }
        // 树读不出点的那一处(只在PhoneUp判:WebNone树够不够用这回事):看不出变化不等于没点Up
        val e = effect?.let { judged ->
            if (surface.id != "phone") return@let judged
            val quality = probe.before?.let { TreeAdequacy.ofTree(it).quality } ?: lastTree?.quality
            if (judged.kind == EffectKind.NoEffect && ActionEffect.treeBlind(verb, quality, probe.before, target, region)) judged.copy(treeBlind = true) else judged
        } ?: return r
        if ("screen" !in c && e.kind != EffectKind.NoEffect) stale = true
        val changed = e.kind != EffectKind.NoEffect
        val hint = listOfNotNull(limit?.let { Feedback.format("effect.limit_reached", "text" to it.take(LIMIT_TEXT_MAX)) },
            EffectFeedback.hint(e, verb, portSwitched = "app_switched" in c || opened != null),
            Feedback["effect.stale"].takeIf { stale && e.kind != EffectKind.SmallChange }, (c["hint"] as? JsonPrimitive)?.content)
        val content = JsonObject(c - "hint" + ("effect" to e.toJson()) +
            (if ("changed" in c) mapOf("changed" to JsonPrimitive(changed)) else emptyMap()) +
            (if (verb == Verb.Scroll && e.kind == EffectKind.NoEffect) mapOf("atEnd" to JsonPrimitive(true)) else emptyMap()) +
            (if (stale) mapOf("interfaceStale" to JsonPrimitive(true)) else emptyMap()) +
            (limit?.let { mapOf("limitReached" to JsonPrimitive(it.take(LIMIT_TEXT_MAX))) } ?: emptyMap()) +
            (if (hint.isNotEmpty()) mapOf("hint" to JsonPrimitive(hint.joinToString(" "))) else emptyMap()))
        return r.with(content = content, changed = changed)
    }

    /** Recent一次Reading the screen判的树够不够用;判效果时据此Speak「看不出变化」还是「没点Up」。 */
    private var lastTree: TreeCheck? = null

    /**
     * this screen的树缺了一块or不能用(只在PhoneUp判,和Reading the screen结果里的 treeQuality 同一口径):光看树判不准时按Recent一次Reading the screen(读过屏UpText)的判断。
     * 按描述找Input框在树里找不到时,据此ChangeView image找。
     */
    fun treeBlind(s: ScreenSnapshot): Boolean = surface.id == "phone" &&
        (TreeAdequacy.ofTree(s).quality ?: lastTree?.quality).let { it == TreeQuality.Partial || it == TreeQuality.Unusable }

    private suspend fun settle(ms: Long) {
        screenAttempt { screen.waitStable(ms) }
    }

    /** Reading the screen前刚从User主屏挪回来的 App:和动作结果里的 opened 同样的字段,另带那句Speak明。 */
    private fun openedJson(o: OpenedElsewhere): JsonObject = JsonObject(o.toJson() + ("note" to JsonPrimitive(openedHint(o))))

    /**
     * 前台 App Open着", "窗口却读不到时给Model的Speak明(不是「没Open」,不要再启动);读得到or不知道前台是谁时为 null。
     */
    private fun unreadable(s: ScreenSnapshot): String? {
        val app = s.unreadableApp ?: return null
        if (s.elements.any { it.meaningful }) return null
        return Feedback.format("unreadable_window", "app" to app)
    }

    /** 窗口不可读但ScreenshotReady时,保留「不要重复启动」,Later路线Switch这棵树的 OCR/视觉回退。 */
    private fun unreadableHint(s: ScreenSnapshot, tree: TreeCheck, ocrStatus: String?): String {
        val fallback = treeHint(tree, ocrStatus) ?: return unreadable(s)!!
        return Feedback.format("unreadable_window.fallback", "app" to s.unreadableApp!!, "fallback" to fallback)
    }

    /** 这一次读到的界面Status:可读元素的Text", "在哪", "WebTitle", "Input框里的字。 */
    private fun interfaceRead(s: ScreenSnapshot, ocr: List<VisibleTextLine> = emptyList()): Observation {
        val f = inputFields(s)
        val place = s.web?.url?.let(Place::page) ?: s.packageName?.let(Place::app)
        return Observation(ObsKind.Read, observationText(s, ocr), source = surface.id, place = place, title = s.web?.title,
            trust = if (s.web != null) Trust.Untrusted else Trust.Trusted, inputs = InputHints(f.names, f.focused))
    }

    /**
     * this screen的树够不够用([TreeAdequacy]),和要补Up的屏UpText(OCR,只留树里None的", "去掉认错的行)。
     * 树明显够用", "受保护时不读字;判不准时读字再定;树不够Time taken一定读字:看不到图的Main model靠它,
     * Can see images的Main model也拿它的Location去点,证据账本(AnswerSource", "Check)和 phone_collect 也只能从这里拿到屏Up写着什么。
     */
    private suspend fun readTree(s: ScreenSnapshot): TreeRead {
        val tree = TreeAdequacy.ofTree(s)
        if (tree.quality == TreeQuality.Adequate || tree.quality == TreeQuality.Protected) return TreeRead(tree, null, null).also { lastTree = it.tree }
        val (ocr, status) = visibleText(s, if (tree.poor) OCR_WAIT_POOR_MS else OCR_WAIT_MS)
        val checked = TreeAdequacy.withText(tree, ocr)
        lastTree = checked
        // 树不够用", "屏UpText也一行None:照实Speak为什么,Model才知道该View image找,而不是再读一次
        return TreeRead(checked, ocr, status.takeIf { quality(checked) != null && ocr.isNullOrEmpty() })
    }

    /**
     * 屏Up树里None的Text,和一行也没读到时的原因:empty(画面Up没认出字)", "illegible(认出的都是认错的)", "
     * timeout(时限内没认完)", "unavailable(Port给不出:None画面", "画面一直在Large变)", "failed(Speech inputError)。
     * 不读(Web", "受保护", "没窗口)时都为 null。树在读的过程Medium变了也照样读:字的LocationFrom画面本身,
     * Port自己会Waiting for the screen停稳,认的过程Medium整页变了会重认。
     */
    private suspend fun visibleText(s: ScreenSnapshot, waitMs: Long): Pair<List<VisibleTextLine>?, String?> {
        if (surface.id != "phone" || s.protected || s.captureError != null || !s.hasWindow) return null to null
        var timedOut = true
        val raw = try {
            withTimeoutOrNull(waitMs) { screen.readVisibleText().also { timedOut = false } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { e.rethrowAppAccess(); return null to "failed" }
        if (raw == null) return null to if (timedOut) "timeout" else "unavailable"
        if (raw.isEmpty()) return raw to "empty"
        val legible = VisibleText.legible(raw)
        if (legible.isEmpty()) return legible to "illegible"
        return VisibleText.missing(s, legible) to null
    }

    /** 写进Reading the screen结果的 treeQuality:只在PhoneUp", "树不够Time taken写(WebNone屏UpText可补)。 */
    private fun quality(tree: TreeCheck): String? = tree.quality?.takeIf { surface.id == "phone" && tree.poor }?.wire

    /** 树不够Time taken给Model的Speak明:屏UpText从哪来", "怎么点;配了Vision model时再SpeakNone字的图标怎么找;连字也读不到时Speak为什么", "该怎么找。 */
    private fun treeHint(tree: TreeCheck, ocrStatus: String? = null): String? = when {
        quality(tree) == null -> null
        ocrStatus != null && locator != null -> Feedback.format("tree_poor.no_text.visual", "ocr" to ocrStatus)
        ocrStatus != null -> Feedback.format("tree_poor.no_text", "ocr" to ocrStatus)
        locator != null -> Feedback.format("tree_poor.visual", "tree_poor" to Feedback["tree_poor"])
        else -> Feedback["tree_poor"]
    }

    /**
     * Check前再看一眼:此刻重New读这块屏(不登记编号,Model手里的 ref 不受影响),[withImage] 时另截一张图(防截屏页面不截);
     * 读到了时再加UpCapabilities另给的 [extra](Web正文的开头:Reading the screen只有视口里的元素)。读不到也照样Back(None观察)。
     */
    suspend fun freshLook(withImage: Boolean, extra: (suspend () -> Observation?)? = null): Look {
        val s = screenAttempt { screen.snapshot() }
        val png = if (withImage && s != null && !s.protected && s.captureError == null) {
            screenAttempt { screen.screenshotPng() }
        } else null
        // 树不够Time taken照样Reading the screenUpText:Check要看的是屏Up写着什么
        val seen = s?.let { interfaceRead(it, readTree(it).ocr.orEmpty()) }?.takeIf { it.text.isNotEmpty() }
        val more = if (s != null) extra?.invoke() else null
        return Look(listOfNotNull(seen, more), png, s?.protected == true)
    }

    /** 「在哪」按这块屏的Speak法报(WebUp是站点):和 observe 一样,Phone与Web的「在哪」不混。 */
    private fun onSurface(o: JsonObject): JsonObject {
        val key = surface.family.placeKey
        if (key == ScreenFamily.APP_PLACE || ScreenFamily.APP_PLACE !in o) return o
        return JsonObject(o.filterKeys { it != ScreenFamily.APP_PLACE } + (key to (o[ScreenFamily.APP_PLACE] ?: JsonNull)))
    }
}

/** this screenInput框(不是Notes语", "不是Password框)里的字,和有Input焦点的那个;证据账本据此分辨Input框回显", "接管时User填的字。 */
internal fun inputFields(s: ScreenSnapshot): InputFields {
    val fields = s.elements.filter { it.editable && !it.hint && !it.secret && it.name.isNotBlank() }
    return InputFields(fields.map { it.name.replace('\n', ' ') }, fields.firstOrNull { it.focused }?.name?.replace('\n', ' '))
}

internal class InputFields(val names: List<String>, val focused: String?)

/** 一次Reading the screen的树判断", "补Up的屏UpText,和树不够用而Text一行也None时的原因(见 ScreenSession.visibleText)。 */
internal data class TreeRead(val tree: TreeCheck, val ocr: List<VisibleTextLine>?, val ocrStatus: String?)

/** Reading the screen的元素Text,一行一个;第一行是前台 App。NoneText时为空串。Password框里的字不记。 */
internal fun screenText(s: ScreenSnapshot): String = (elementLines(s) + linkLines(s)).joinToString("\n").take(MAX_READ_CHARS)

/** this screen的Location", "WebTitle / 弹框和元素Text;什么Text都None时为空。 */
private fun elementLines(s: ScreenSnapshot): List<String> {
    val names = s.elements.filter { it.meaningful && it.name.isNotBlank() && !it.secret }.map { it.name.replace('\n', ' ') }
    // WebTitle不在元素里,也是this screen的事实(页面给的,和元素Text一样是待核对的材料);None可读元素的Web也照样留着
    val title = s.web?.title?.takeIf { it.isNotBlank() }?.let { "WebTitle:${it.replace('\n', ' ')}" }
    val dialog = s.web?.dialog?.let { "Web弹框(${it.kind}):${it.message.replace('\n', ' ')}" }
    if (names.isEmpty() && title == null && dialog == null) return emptyList()
    val where = s.web?.let { "CurrentWeb:${it.url}" } ?: "Current App:${s.packageName ?: "Unknown"}"
    return listOfNotNull(where, title, dialog) + names
}

/** Model读到的Web链接目标(Video号", "商品编号常只在这里)也是this screen的事实;总排在Last,放不Down时先截掉它们。 */
private fun linkLines(s: ScreenSnapshot): List<String> {
    if (elementLines(s).isEmpty()) return emptyList()
    return s.elements.mapNotNull { e -> e.href?.takeIf { !e.secret && it.isNotBlank() } }.distinct().map { "链接目标:$it" }
}

/** None障碍Text仍是主证据；本机 OCR 只追加树里缺失的屏幕Text,排在链接目标前面。 */
private fun observationText(s: ScreenSnapshot, ocr: List<VisibleTextLine>): String {
    if (ocr.isEmpty()) return screenText(s)
    val ocrLines = listOf("屏幕可见Text(OCR):") + ocr.map { it.text }
    return (elementLines(s) + ocrLines + linkLines(s)).joinToString("\n").take(MAX_READ_CHARS)
}

internal fun toPx(n: Int, size: Int) = (n * (size - 1) / 999.0).roundToInt()

/** Reading the screen结果里的页面弹框:Model要先用 web_interact 的 dialog 回话,页面才会接着跑。 */
internal fun dialogJson(d: PageDialog): JsonObject = buildJsonObject {
    put("kind", d.kind)
    put("message", d.message.take(PageDialog.MAX_MESSAGE))
    d.defaultText?.let { put("defaultText", it.take(PageDialog.MAX_MESSAGE)) }
    put("hint", Feedback["page_dialog"])
}
