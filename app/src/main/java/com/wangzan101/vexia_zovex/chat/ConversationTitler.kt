package com.wangzan101.vexia_zovex.chat

import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.agent.SystemPrompt
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.ChatModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelName
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Conversations的Title:第一句话Send时请Model起一次,之后不再Change。Model只拿到第一句话的Text(Don’t send屏幕", "历史和别的Content);
 * 起不出来(没Model", "Error", "超时", "回得不像Title,见 [clean])就UseNext matchModel,都不行就什么都不记,界面照旧用第一句话。
 */
object ConversationTitler {
    const val TIMEOUT_MS = 8_000L
    private const val MAX_INPUT = 400

    /**
     * Conversations [id] None yetTitle", "也还没存过任何一轮时,按 [first] 起一个Remember。[models] 依次试(Light model在前,Main model兜底)。
     * 只发了屏幕", "NoneText时不起。从不抛(Cancel照常往外抛)。
     */
    suspend fun ensure(
        store: ConversationStore,
        id: String,
        first: String,
        models: () -> List<ChatModel>,
        language: String? = null,
    ) {
        if (store.title(id) != null || store.turns(id).isNotEmpty()) return
        val title = generate(models(), first, language = language) ?: return
        store.setTitle(id, title)
    }

    suspend fun generate(
        models: List<ChatModel>,
        first: String,
        timeoutMs: Long = TIMEOUT_MS,
        language: String? = null,
    ): String? {
        // WebSpeak明不算第一句话;只带着选Medium的字", "没写话时按选Medium的字起
        val page = AttachedPage.parse(first)
        val said = page.words.ifBlank { page.page?.selection.orEmpty() }
        val words = UserScreenMessage.parse(said).words.take(MAX_INPUT)
        if (words.isBlank()) return null
        val input = "<message>\n" + words.replace(TAG, " ") + "\n</message>"
        val messages = listOf(Message(Role.User, listOf(Part.Text(input)), Author.User))
        val systemPrompt = SystemPrompt.withLanguage(Prompts.role("conversation_title"), language)
        for (m in models.distinct()) {
            val title = try {
                withTimeoutOrNull(timeoutMs) {
                    val reply = m.complete(systemPrompt, messages, emptyList())
                    clean(reply.parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (title != null) return title
        }
        return null
    }

    private val TAG = Regex("</?\\s*message\\s*>", RegexOption.IGNORE_CASE)

    /** Reply当Title收不收,规则见 [ModelName]:超长(在Answer", "解释", "Refuse而不是起Title)", "空的为 null,不截一段凑数。 */
    fun clean(raw: String): String? = ModelName.accept(raw, ModelName.Title)
}
