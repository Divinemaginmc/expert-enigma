package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.screen.user.UserScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenPrompt
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenSource
import kotlinx.coroutines.CancellationException
import java.time.ZoneId

/**
 * 一个任务里User发来的屏幕:读出Speak明和Screenshot,把带屏幕的那句话Use成给Model的Look(见 [UserScreenPrompt])。
 * 这一句(开局原话", "插话)里的屏幕给全:那句话", "Screenshot([seesImages] 时)", "Details;之前几轮里的只剩一行。
 * None [source](这个入口NoneUser屏幕)时那一行原样留着。
 */
internal class UserScreenTurns(
    private val source: UserScreenSource?,
    private val zone: ZoneId,
    private val seesImages: Boolean,
    /** 能问Vision model(有 view_user_screen 又有Vision model", "Main model看不到图)时Details里Speak一声。 */
    private val canAskVision: Boolean,
    private val image: (ByteArray) -> Part,
    /** 这一句里给全的一屏(记进证据账本)。 */
    private val seen: (UserScreen) -> Unit = {},
) {
    /**
     * UseOK一句:[said] 是User这句话(给Model的原话),[images] 接在它里面,[details] 是紧跟着的Details(Source → 正文);
     * [words] 是User自己打的字(Memory引文", "意图判断", "LanguageNotes和Answer的Language检查只看它)。
     */
    class Rendered(val said: String, val images: List<Part>, val details: List<Pair<String, String>>, val words: String)

    private val cache = HashMap<String, UserScreen?>()

    /** 这句话带着屏幕时Use成给Model的Look;Don’t send时为 null。 */
    suspend fun render(raw: String): Rendered? {
        val p = UserScreenMessage.parse(raw)
        if (!p.hasScreen) return null
        val screens = p.screens.map { it to load(it) }
        screens.forEach { (_, s) -> s?.let(seen) }
        val said = screens.mapIndexed { i, (id, s) -> UserScreenPrompt.said(id, s, if (i == screens.lastIndex) p.words else " ", zone) }
            .joinToString("\n")
        val images = if (!seesImages) emptyList() else screens.mapNotNull { (id, s) ->
            if (s == null || s.blocked) null else read { source?.image(id) }?.let(image)
        }
        val details = screens.mapNotNull { (_, s) ->
            s?.let { "user's screen · ${it.app}" to UserScreenPrompt.detail(it, p.words.isEmpty(), canAskVision && !it.blocked, zone) }
        }
        return Rendered(said, images, details, p.words)
    }

    /** 之前几轮里UserSpeak的话(原话和插话):屏幕那一行收成一行Speak明。 */
    suspend fun collapse(turns: List<Turn>): List<Turn> {
        if (turns.none { t -> UserScreenMessage.has(t.userText) || t.steers.any(UserScreenMessage::has) }) return turns
        turns.flatMap { listOf(it.userText) + it.steers }.flatMap { UserScreenMessage.parse(it).screens }.distinct().forEach { load(it) }
        fun one(text: String) = UserScreenPrompt.collapse(text, { cache[it] }, zone)
        return turns.map { t -> t.copy(userText = one(t.userText), steers = t.steers.map(::one)) }
    }

    /** Answer里带着屏幕时(Vexia Zovex 问You时双击了胶囊):Use成一段Text,Screenshot要看用回看Tools。 */
    suspend fun asText(raw: String): String {
        val r = render(raw) ?: return raw
        return (listOf(r.said) + r.details.map { it.second }).joinToString("\n\n")
    }

    private suspend fun load(id: String): UserScreen? = cache.getOrPut(id) { read { source?.screen(id) } }

    private inline fun <T> read(block: () -> T?): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
}
