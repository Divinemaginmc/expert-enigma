package com.wangzan101.vexia_zovex.core.miniapp

import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted
import com.wangzan101.vexia_zovex.core.trigger.ConditionNotify
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.core.trigger.TriggerSource
import com.wangzan101.vexia_zovex.core.trigger.nextCalendarAt
import com.wangzan101.vexia_zovex.core.trigger.normalizedCalendarTimes
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.ZoneId

/**
 * 一条Notifications命Medium的一条Data source：[params] 是 fill 加Up正则取到的Value；[complete] 为真时 then 动作的必填参数都有了。
 * [missing] 是 insert 收的列里None yetValue", "也None缺省Value的（必填", "选填都算）：写了 ai 时由Light model补，不然写进去永远是空的。
 */
data class NoticeHit(val feed: FeedDecl, val params: JsonObject, val complete: Boolean, val missing: List<String> = emptyList())

/**
 * Data source的核心规则（设计稿 §9）：Scheduled", "Web check变成一条普通计划（[trigger]），由None人在场的 Run 去办 [goal]；
 * Notifications按Package名和正则挑出Data source", "取参数（[matchNotice]），正则没取全时用Light model抽（[extractPrompt]", "[parseExtract]）。
 * 排计划", "监ListenNotifications", "真正写入在 App 那边。
 */
object Feeds {
    // 算固定收尾时占位用的记号，不会出Now模板里
    private const val MARK = "\u0000"

    /**
     * Turn on一条ScheduledorWeb checkData source时排的计划：goal 用 [goal] 拼OK，Source记成User（开关是User拨的），
     * 带Up所属Mini apps [appId] 和Data source id。计划页「属于 <Name>」由 App 按 miniappId 现查Name，Rename chat后也对，所以这里不存Name。
     *
     * Scheduled：写了 dailyAt 就按 [zone] 的当地钟点重复（weekdays 限定星期几，空为Daily），否则按 everyMinutes 的Interval，
     * 第一次在 [nowMs] 一个Interval之后；两样都写时以 dailyAt 为准（计划只能是一种重复）。
     * Web check：按 everyMinutes 的Interval检查 condition，每次满足都去办（[ConditionNotify.EachTimeMet]），每次都是一个NewValue。
     * Notifications类不排计划，传进来抛 IllegalArgumentException。
     */
    fun trigger(appId: String, feed: FeedDecl, threadId: String, id: String, nowMs: Long, zone: ZoneId): TriggerDefinition {
        val base = TriggerDefinition(id = id, threadId = threadId, goal = goal(appId, feed), nextAtMs = nowMs,
            source = TriggerSource.User, miniappId = appId, miniappFeed = feed.id)
        feed.on.schedule?.let { s ->
            if (s.dailyAt.isNotEmpty()) {
                val clocks = normalizedCalendarTimes(s.dailyAt)
                val days = s.weekdays.distinct().sorted()
                return base.copy(
                    nextAtMs = nextCalendarAt(clocks, zone.id, days, nowMs),
                    calendarTime = clocks.first(),
                    calendarTimes = clocks.takeIf { it.size > 1 }.orEmpty(),
                    calendarZone = zone.id,
                    calendarDays = days,
                )
            }
            val interval = requireNotNull(s.everyMinutes) { "feed ${feed.id}: schedule needs everyMinutes or dailyAt" } * 60_000L
            return base.copy(nextAtMs = nowMs + interval, intervalMs = interval)
        }
        feed.on.webCheck?.let { w ->
            val interval = w.everyMinutes * 60_000L
            return base.copy(nextAtMs = nowMs + interval, intervalMs = interval, conditionGoal = w.condition,
                notifyWhen = ConditionNotify.EachTimeMet)
        }
        throw IllegalArgumentException("feed ${feed.id}: only schedule and webCheck feeds become plans")
    }

    /**
     * None人在场的 Run 要办的目标：Data source写的 goal 加一句固定的收尾（`miniapp.feed_goal`），
     * Speak取到后经 miniapp_run 调 [appId] 的 then 动作写入，取不到就Speak明原因", "不写。
     */
    fun goal(appId: String, feed: FeedDecl): String {
        val own = requireNotNull(feed.goal?.takeIf { it.isNotBlank() }) { "feed ${feed.id} has no goal" }
        return Feedback.format("miniapp.feed_goal", "goal" to own, "id" to appId, "then" to feed.then)
    }

    /**
     * Data source自己写的 goal：去掉 [goal] 加Up的固定收尾（`miniapp.feed_goal`，英文", "带Mini apps id，不是User的话）；
     * None这段收尾的原样Back。收尾的开头按模板现算（三个占位Use成记号，取第一", "二个记号之间那段），模板Change了也跟着变。
     */
    fun ownGoal(text: String): String {
        val ending = Feedback.format("miniapp.feed_goal", "goal" to MARK, "id" to MARK, "then" to MARK)
            .split(MARK).getOrNull(1)?.takeIf { it.isNotBlank() } ?: return text
        return if (ending in text) text.substringBeforeLast(ending) else text
    }

    /**
     * Data source的 Run 在Conversations", "Notifications里给人看的那句：[manifest] 里哪条Data source的 [goal] 正是 [text]，就用它的Name；
     * 找不到（清单读不到", "已经None这条", "Name空白）就用它自己写的 goal（[ownGoal]）。[text] 不是Data source的目标时为 null，照旧Show原文。
     */
    fun runTitle(appId: String, manifest: MiniAppManifest?, text: String): String? {
        manifest?.feeds?.firstOrNull { f -> runCatching { goal(appId, f) }.getOrNull() == text }
            ?.title?.takeIf { it.isNotBlank() }?.let { return it }
        return ownGoal(text).takeIf { it != text && it.isNotBlank() }
    }

    /**
     * 计划页给人看的Title：排这条计划的Data source自己的Name（[FeedDecl.title]）。计划存的 goal 是给None人在场的 Run 的，
     * 带着 `miniapp.feed_goal` 的固定收尾和Mini apps id，不给人看；「属于 <Name>」计划页另外标。
     * 不是Data source的计划", "[manifest] 读不到", "清单里已经None这条Data source（orName空白）时为 null，由Calls方照旧Show goal。
     */
    fun planTitle(plan: TriggerDefinition, manifest: MiniAppManifest?): String? {
        val feedId = plan.miniappFeed ?: return null
        if (plan.miniappId == null) return null
        return manifest?.feeds?.firstOrNull { it.id == feedId }?.title?.takeIf { it.isNotBlank() }
    }

    /**
     * 一条Notifications（Package名 [pkg]", "正文 [text]）命Medium了 [manifest] 里哪些Notifications类Data source；只看带 notification 的那几条，
     * 开没开（[FeedState.enabled]）由Calls方先筛，这里不管。
     *
     * Package名：User绑定的 [FeedState.apps] 优先（清单里的 apps 是绑定项，Export时Clear），没绑Scheduled用清单写的 apps，两边都空就所有Package都算。
     * 正文：match 按 Kotlin 正则找第一处匹配（不要求整段匹配），没匹配Up就不算命Medium。
     * 参数：先放 fill（缺省Value和固定Value），再用正则命名组取到的Value（都是字符串）盖Up去；没参与匹配的组不盖。
     * 只有 then 动作收的列才取，别的命名组只用来定位（如卡号尾号），不进参数。
     * [NoticeHit.complete]：then 动作的必填参数都在", "且不是 null or空白；[NoticeHit.missing]：还缺的列（见 [gaps]）。
     */
    fun matchNotice(feeds: List<Pair<FeedDecl, FeedState>>, pkg: String, text: String, manifest: MiniAppManifest): List<NoticeHit> =
        feeds.mapNotNull { (feed, state) ->
            val on = feed.on.notification ?: return@mapNotNull null
            val apps = state.apps.ifEmpty { on.apps }
            if (apps.isNotEmpty() && pkg !in apps) return@mapNotNull null
            // 清单检查已拒掉写坏的正则；万一漏进来也只当没命Medium
            val match = runCatching { Regex(on.match) }.getOrNull()?.find(text) ?: return@mapNotNull null
            val action = manifest.actions[feed.then]
            val accepted = action?.let { acceptedColumns(it, manifest) }.orEmpty().toSet()
            val params = LinkedHashMap<String, JsonElement>(feed.fill)
            // 只收 then 动作收的列：`尾号(?<card>\d{4})` 这类帮着定位的组不是参数，交给动作会被当成Unknown参数整次拒掉。
            // 组名是从正则原文里扫出来的，字符类里的 `(?<x>` 这类扫错的Name取不到，Skipped
            groupNames(on.match).filter { it in accepted }.forEach { name ->
                runCatching { match.groups[name] }.getOrNull()?.let { params[name] = JsonPrimitive(it.value) }
            }
            val required = action?.let { requiredParams(it, manifest) }
            NoticeHit(feed, JsonObject(params), required != null && required.all { present(params[it]) }, action?.let { gaps(it, manifest, params) }.orEmpty())
        }

    /**
     * 正则没取全时给Light model的Notes（`roles/miniapp_extract.md`）：列出 then 动作 [action] 收的参数", "各自的列类型", "哪些必填，
     * Notifications正文 [text] Package在 `<untrusted source="notification">` 里，要求只Output一个 JSON 对象。
     */
    fun extractPrompt(action: ActionDecl, manifest: MiniAppManifest, text: String): String {
        val table = action.table?.let { manifest.tables[it] }
        val required = requiredParams(action, manifest).toSet()
        val fields = acceptedColumns(action, manifest).joinToString("\n") { col ->
            val d = table?.columns?.get(col)
            val type = when {
                d == null -> "text"
                d.type == ColType.enum -> "enum: " + d.values.joinToString(" | ")
                else -> d.type.name
            }
            "- $col${if (col in required) "*" else " "} ($type)"
        }
        return Prompts.fill(Prompts.role("miniapp_extract"), mapOf("fields" to fields, "notice" to Untrusted.wrap(text, "notification")))
    }

    /** Light modelReply里第一个 JSON 对象（可能Package在Speak明or代码块里）；None为 null。 */
    fun parseExtract(reply: String): JsonObject? = firstJsonObject(reply)

    /**
     * 用Light model抽到的 [extracted] 补 [hit] 缺的参数，重算 [NoticeHit.complete] 和 [NoticeHit.missing]：只补None yet（or是 null", "空白）的，
     * 正则取到的和 fill 不被盖；只收 then 动作收的列，Model多给的键丢掉（交给动作会被当成Unknown参数整次拒掉）。
     */
    fun fillExtracted(hit: NoticeHit, extracted: JsonObject, manifest: MiniAppManifest): NoticeHit {
        val action = manifest.actions[hit.feed.then] ?: return hit
        val accepted = acceptedColumns(action, manifest).toSet()
        val params = LinkedHashMap<String, JsonElement>(hit.params)
        extracted.forEach { (k, v) -> if (k in accepted && !present(params[k]) && present(v)) params[k] = v }
        return hit.copy(
            params = JsonObject(params),
            complete = requiredParams(action, manifest).all { present(params[it]) },
            missing = gaps(action, manifest, params),
        )
    }

    /**
     * 还缺的列：insert 收的列里NoneValue", "也None缺省Value的。update 不算（不给的列就是不Change），delete 只要 `_id`，
     * 这两种只看 [NoticeHit.complete]。
     */
    private fun gaps(action: ActionDecl, manifest: MiniAppManifest, params: Map<String, JsonElement>): List<String> {
        if (action.kind != ActionKind.insert) return emptyList()
        val columns = action.table?.let { manifest.tables[it] }?.columns.orEmpty()
        return acceptedColumns(action, manifest).filter { col -> !present(params[col]) && columns[col]?.default == null }
    }

    /** 正则里的命名组 `(?<Name>`；Java 的组名只能是字母开头的字母数字。前面是反斜杠的 `\(` 是字面括号，不算。 */
    internal fun groupNames(pattern: String): List<String> = GROUP_NAME.findAll(pattern).map { it.groupValues[1] }.distinct().toList()

    private val GROUP_NAME = Regex("(?<!\\\\)\\(\\?<([a-zA-Z][a-zA-Z0-9]*)>")

    /** 写动作收哪些列：insert", "update 是 params（没写时整张表的列），delete 不收列。 */
    internal fun acceptedColumns(action: ActionDecl, manifest: MiniAppManifest): List<String> = when (action.kind) {
        ActionKind.insert, ActionKind.update ->
            action.params ?: action.table?.let { manifest.tables[it] }?.columns?.keys?.toList().orEmpty()
        else -> emptyList()
    }

    /**
     * 不给就被拒的参数，和动作引擎一致：insert 是表里必填且None缺省Value的列，update", "delete 要 `_id`；
     * Other种类不是Data source能接的写动作，None。
     */
    internal fun requiredParams(action: ActionDecl, manifest: MiniAppManifest): List<String> = when (action.kind) {
        ActionKind.insert -> action.table?.let { manifest.tables[it] }?.columns.orEmpty()
            .filter { (_, d) -> d.required && d.default == null }.keys.toList()
        ActionKind.update, ActionKind.delete -> listOf("_id")
        else -> emptyList()
    }

    internal fun present(v: JsonElement?): Boolean = when (v) {
        null, JsonNull -> false
        is JsonPrimitive -> !v.isString || v.content.isNotBlank()
        else -> true
    }
}
