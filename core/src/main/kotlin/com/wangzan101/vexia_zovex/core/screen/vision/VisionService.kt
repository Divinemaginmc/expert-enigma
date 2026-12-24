package com.wangzan101.vexia_zovex.core.screen.vision

import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role

/**
 * 让视觉ModelView imageAnswer一个问题。只在Settings里有Can see images的Model时才建;
 * Calls方负责不把受保护页面", "Pay页的画面传进来。
 *
 * 现Supported通用多级瀑布流备援 (Waterfall Chain):
 * 主视觉Model遇 429", "503", "超时or配额耗尽时，Automatic平滑切Use到备援视觉Model，保障任务不Interrupt", "不致盲。
 */
class VisionService(
    private val model: ChatModel,
    val ops: ImageOps,
    private val fallbacks: List<ChatModel> = emptyList(),
    private val onModelSwitch: ((from: ChatModel, to: ChatModel, error: ModelError) -> Unit)? = null,
) {
    /** 构造完整视觉瀑布流链表 */
    constructor(
        models: List<ChatModel>,
        ops: ImageOps,
        onModelSwitch: ((from: ChatModel, to: ChatModel, error: ModelError) -> Unit)? = null,
    ) : this(models.first(), ops, models.drop(1), onModelSwitch)

    /** 视觉Model链：Main model + 所有Backup models */
    val chain: List<ChatModel> = listOf(model) + fallbacks

    /** 不区分实际应答Model时,只有整条链均Verified才可承诺定位可信。 */
    val groundingVerified: Boolean get() = chain.all { it.capabilities.groundingVerified }

    data class Answer(val text: String, val groundingVerified: Boolean)

    /**
     * Don’t sendTools的一次Calls。
     * 当主视觉Model抛出 [ModelError] 时，若链路Up有Backup models，Automatic切Use并Resume执行。
     */
    suspend fun ask(system: String, text: String, images: List<ByteArray>): String =
        askWithGrounding(system, text, images).text

    /** 可信度随本次AnswerBack,并发orLater复看不能Change变坐标所属Model的属性。 */
    suspend fun askWithGrounding(system: String, text: String, images: List<ByteArray>): Answer {
        val parts = listOf(Part.Text(text)) + images.map { ModelImage.part(it, ops) }
        val messages = listOf(Message(Role.User, parts, Author.Vexia Zovex))
        var lastError: ModelError? = null

        for (i in chain.indices) {
            val candidate = chain[i]
            try {
                val reply = candidate.complete(system, messages, emptyList())
                val answer = reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }
                if (answer.isBlank()) throw ModelError.BadResponse("视觉ModelNone给出Answer")
                return Answer(answer, candidate.capabilities.groundingVerified)
            } catch (e: ModelError) {
                lastError = e
                val next = chain.getOrNull(i + 1)
                if (next != null) {
                    onModelSwitch?.invoke(candidate, next, e)
                    continue
                }
            }
        }
        throw lastError ?: ModelError.BadResponse("视觉ModelNone给出Answer")
    }
}
