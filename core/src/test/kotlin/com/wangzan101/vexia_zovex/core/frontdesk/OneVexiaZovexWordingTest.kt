package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.agent.Conversation
import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.model.Part
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * User眼里只有 Vexia Zovex:Model读得到的字(回话", "通话", "Phone的Notes词,每轮的背景Mark,ToolsSpeak明,给任务的之前几轮)
 * 不能带内部分层的Speak法,否则Model会照着Speak出「交给Background了」。唯一的例外是Notes词里明Speak「别这么Speak」的那一条。
 */
class OneVexiaZovexWordingTest {
    private val inside = listOf("front desk", "frontdesk", "backend", "back end", "background task", "前台", "Background")

    private fun assertNoInsideWords(where: String, text: String) {
        val lower = text.lowercase()
        for (word in inside) assertFalse("$where 里出现了「$word」", word in lower)
    }

    /** 去掉「别提内部怎么做」那一条(它得点名这些词),其余部分照查。 */
    private fun withoutTheDontSayRule(prompt: String): String {
        val start = prompt.indexOf("- Never mention how it works inside")
        assertTrue("Notes词里缺「别提内部怎么做」那一条", start >= 0)
        val end = prompt.indexOf("\n- ", start + 1).takeIf { it > 0 } ?: prompt.length
        return prompt.removeRange(start, end)
    }

    @Test fun replyPromptsSpeakAsOneVexiaZovex() {
        for (spoken in listOf(false, true)) {
            val prompt = DeskPrompt.user(spoken)
            assertTrue(prompt.startsWith(if (spoken) LlmBrain.SPOKEN_STYLE else "You are Vexia Zovex"))
            assertNoInsideWords("回话Notes词(spoken=$spoken)", withoutTheDontSayRule(prompt))
        }
    }

    @Test fun phonePromptSpeaksAsVexiaZovex() {
        assertNoInsideWords("PhoneNotes词", DeskPrompt.phone("goal: x", "policy"))
    }

    @Test fun markersAndToolDescriptionsCarryNoInsideWords() {
        assertNoInsideWords("背景Mark", LlmBrain.BACKGROUND_PREFIX)
        for (set in DeskToolSet.entries) assertNoInsideWords("ToolsSpeak明 $set", DeskTools.specs(set).joinToString("\n"))
    }

    @Test fun earlierTurnsShowOnlyVexiaZovex() {
        val turns = listOf(
            Turn("帮我订Tomorrow的日料", "OK,我去订。", DeskTurn.STATUS, deskTasks = listOf("c1")),
            Turn("顺便查汇率", " ", DeskTurn.STATUS, deskTasks = listOf("c2")),
            Turn(" ", "日料订OK了", DeskTurn.REPORT_STATUS, deskTasks = listOf("c1")),
        )
        val text = (Conversation.context(turns)!!.parts.single() as Part.Text).text
        assertNoInsideWords("之前几轮", text)
    }

    /** Chat页历史开头被截掉时折成的摘要(见 `LlmBrain`):同样只Speak Vexia Zovex。 */
    @Test fun foldedEarlierTurnsShowOnlyVexiaZovex() {
        assertNoInsideWords("历史开头被截掉的几轮", LlmBrain.FOLDED_HEADER)
    }
}
