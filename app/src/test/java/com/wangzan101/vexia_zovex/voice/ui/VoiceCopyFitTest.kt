package com.wangzan101.vexia_zovex.voice.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 按着Talk时字太多:去掉前面Speak完的整句,最New的字一直看得见。这里按字数量「放不放得Down」,界面Up按真实排版量行数。 */
class VoiceCopyFitTest {
    private fun fits(max: Int): (String, String) -> Boolean = { s, t -> (s + t).length <= max }

    @Test fun shortTextIsUntouched() {
        assertEquals("YouOK。" to "Open", VoiceCopy.fitHeard("YouOK。", "Open", fits(20)))
        assertEquals(" " to " ", VoiceCopy.fitHeard(" ", " ", fits(0)))
    }

    @Test fun finishedSentencesAreDroppedFromTheFrontOneByOne() {
        val stable = "第一句话。第二句话！第三句话？"
        // 放得Down后两句和还在Speak的
        assertEquals("…第二句话！第三句话？" to "第四", VoiceCopy.fitHeard(stable, "第四", fits(13)))
        // 只放得DownLast一句
        assertEquals("…第三句话？" to "第四", VoiceCopy.fitHeard(stable, "第四", fits(9)))
        // Speak完的都放不Down:只留还在Speak的
        assertEquals("…" to "第四句话", VoiceCopy.fitHeard(stable, "第四句话", fits(6)))
    }

    // 还在Speak的那句自己就很长:留它的末尾
    @Test fun aLongCurrentSentenceKeepsItsEnd() {
        assertEquals("…" to "五六七八", VoiceCopy.fitHeard("Speak完了。", "一二三四五六七八", fits(5)))
        assertEquals("…" to " ", VoiceCopy.fitHeard("Speak完了。", "一二三", fits(1)))
    }

    // None句号可断时(一整段还没切句)直接留末尾
    @Test fun noSentenceBreakFallsBackToTheEnd() {
        assertEquals("…" to "丁戊", VoiceCopy.fitHeard("甲乙丙，", "丁戊", fits(3)))
    }

    @Test fun latinSentencesBreakAfterPeriods() {
        assertEquals("…Second one." to " third", VoiceCopy.fitHeard("First one. Second one.", " third", fits(20)))
    }
}
