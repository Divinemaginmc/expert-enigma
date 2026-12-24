package com.wangzan101.vexia_zovex.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/** 解码窗口往后挪时怎么把一份份Medium间结果接起来;带「真实」字样的样例是真实Server回应里出现过的形态。 */
class PartialStitchTest {
    private fun stitch(vararg parts: Triple<String, Long, Long>): PartialStitch =
        PartialStitch().also { s -> for ((text, start, duration) in parts) s.feed(text, start, duration) }

    private fun assertShown(carried: String, tail: String, s: PartialStitch) = assertEquals(carried to tail, s.carried to s.tail)

    @Test fun windowThatHasNotMovedReplacesTheWholeText() {
        val s = stitch(Triple("Today我们", 0, 1000), Triple("Today我们来聊一聊", 0, 2000))
        assertShown(" ", "Today我们来聊一聊", s)
    }

    // New的一份开头几个字被Change写了(真实:「它的更它的OK率」变成「他的OK率」):照样对得Up,不重出字
    @Test fun rewrittenHeadStillAlignsWithoutRepeatingText() {
        val s = stitch(
            Triple("Youjust now讲到的Phone，它的更它的OK率更Low。我觉得Today", 0, 15000),
            Triple("他的OK率更Low。我觉得Today能用到的", 5000, 20000),
        )
        assertShown("Youjust now讲到的Phone，它的更它的OK率更Low。我", "觉得Today能用到的", s)
    }

    // New的一份的开头是窗口最前面", "前文被截掉,解错了(真实:「其实是不同的思路，体验也不一样」变成「只是不同的思路体但也不一样」):
    // 这一截沿用已Show的,到两份一样的地方才Use
    @Test fun headOfTheNewWindowKeepsTheTextAlreadyShown() {
        val s = stitch(
            Triple("RecentIn use的几个Tools，它们其实是不同的思路，体验也不一样，比如这个功能", 0, 15000),
            Triple("只是不同的思路体但也不一样，比如这个功能它可以直接Actions", 4000, 19000),
        )
        assertShown("RecentIn use的几个Tools，它们其实是不同的思路，体验", "也不一样，比如这个功能它可以直接Actions", s)
    }

    // 重叠太短", "沿用完开头就None可比的了:从窗口开头整份Use成New的
    @Test fun shortOverlapSwitchesAtTheWindowStart() {
        val s = stitch(Triple("甲乙丙丁戊己庚辛", 0, 8000), Triple("丙丁戊己庚辛壬癸", 2000, 10000))
        assertShown("甲乙", "丙丁戊己庚辛壬癸", s)
    }

    // New的一份在已Show的字里找不到(Speech input结果整个变了):按Time比例估窗口开头
    @Test fun unalignedTextFallsBackToTime() {
        assertShown("甲乙", "子丑寅卯辰巳", stitch(Triple("甲乙丙丁戊己庚辛壬癸", 0, 10000), Triple("子丑寅卯辰巳", 2000, 12000)))
        // Up一份None时长可比:不留
        assertShown(" ", "子丑", stitch(Triple("甲乙", 0, 0), Triple("子丑", 1000, 1000)))
    }

    // 不在英文单词Medium间Use,空格留在前半截
    @Test fun latinWordsAreNotSplit() {
        val s = stitch(
            Triple("比如Speak computer use 这个功能可以直接ActionsComputer", 0, 15000),
            Triple("computer use 这个功能可以直接ActionsComputer界面，但是", 1500, 16500),
        )
        assertShown("比如Speak computer ", "use 这个功能可以直接ActionsComputer界面，但是", s)
    }

    // 整句都是用空格分词的Text:在词和词之间Use,不把词拆开,也不重出词(New的一份开头的LargeSmall写变了照样对得Up)
    @Test fun spaceSeparatedTextSwitchesBetweenWords() {
        val s = stitch(
            Triple("I have been using a few tools lately because they take quite different approaches", 0, 15000),
            Triple("Using a few tools lately because they take quite different approaches and the experience", 1000, 16000),
        )
        assertShown("I have been using a few ", "tools lately because they take quite different approaches and the experience", s)
    }

    // 标点", "空格", "LargeSmall写不参与对Location
    @Test fun punctuationAndCaseAreIgnoredWhenAligning() {
        val s = stitch(
            Triple("Today，我们来聊一聊 API 的用法和它的限制还有价格", 0, 15000),
            Triple("我们来聊一聊api的用法，和它的限制还有价格以及", 1000, 16000),
        )
        assertShown("Today，我们来聊一聊 API ", "的用法，和它的限制还有价格以及", s)
    }

    @Test fun emptyPartialChangesNothingAndResetStartsOver() {
        val s = stitch(Triple("Today我们来聊一聊", 0, 15000), Triple("我们来聊一聊Voice", 1000, 16000))
        s.feed(" ", 2000, 17000)
        assertShown("Today", "我们来聊一聊Voice", s)
        s.reset()
        assertShown(" ", " ", s)
        s.feed("第二段", 19000, 20000)
        assertShown(" ", "第二段", s)
    }
}
