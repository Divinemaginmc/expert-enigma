package com.wangzan101.vexia_zovex.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeakedToolCallTest {
    // 和真实Tools列表一样,把 wait", "find 这种也是常用词的Tools名排在前面
    private val tools = listOf("wait", "find", "ask_user", "web_read_page", "phone_observe")

    /** XML 写法的Calls,Server端没解析,原样成了正文。 */
    @Test fun xmlStyleCallIsFound() {
        val text = "<tool_call>\n<function=ask_user>\n<parameter=question>\nThink先确认一Down:是要开户,还是Learn more集合竞价?\n</parameter>\n</function>\n</tool_call>"
        assertEquals("ask_user", LeakedToolCall.find(text, tools))
    }

    @Test fun jsonStyleCallIsFound() {
        val text = "<tool_call>\n{\"name\": \"web_read_page\", \"arguments\": {}}\n</tool_call>"
        assertEquals("web_read_page", LeakedToolCall.find(text, tools))
    }

    @Test fun otherMarkersAreFound() {
        assertEquals("phone_observe", LeakedToolCall.find("[TOOL_CALLS][{\"name\": \"phone_observe\", \"arguments\": {}}]", tools))
        assertEquals("phone_observe", LeakedToolCall.find("<｜tool▁calls▁begin｜><｜tool▁call▁begin｜>function<｜tool▁sep｜>phone_observe", tools))
    }

    /** User问的就是这些Format:Answer里提到Mark,但没提到这次的任何Tools,是WorksAnswer。 */
    @Test fun markupWithoutAKnownToolIsNotALeak() {
        assertNull(LeakedToolCall.find("有的Model写Tool calling时用 `<tool_call>` Package起来,里面是 `<function=Name>`。", tools))
    }

    /** Answer里提到Tools名(例如Speak明做过什么),NoneCallsMark,也不算。 */
    @Test fun toolNameWithoutMarkupIsNotALeak() {
        assertNull(LeakedToolCall.find("我用 phone_observe 看过屏幕,安卓Versions是 14。", tools))
    }

    /** Mark前面的话里出现和Tools同名的常用词(wait", "find)不算:报的是Mark后面真正被Calls的那个Tools。 */
    @Test fun toolNameIsTakenAfterTheMarker() {
        val text = "Wait, let me find the page first.\n<tool_call>\n<function=web_read_page>\n</function>\n</tool_call>"
        assertEquals("web_read_page", LeakedToolCall.find(text, tools))
    }

    /** Tools名只是别的词的一部分时不算提到了这个Tools。 */
    @Test fun toolNameMustBeAWholeWord() {
        assertNull(LeakedToolCall.find("<tool_call>{\"name\": \"ask_user_later\"}</tool_call>", tools))
        assertNull(LeakedToolCall.find("<tool_call>{\"name\": \"my_ask_user\"}</tool_call>", tools))
    }
}
