package com.wangzan101.vexia_zovex.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PersonalHistoryImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun personalFile(files: File, body: String) =
        File(files, "personal/main-v1.json").apply { parentFile!!.mkdirs(); writeText(body) }

    /** 旧的Personal Assistant主Conversations搬成一条普通Conversations:每句User的话一轮,后面的Reply(含后来送达的Task results)接在Answer里;搬完旧Directory删掉。 */
    @Test fun oldPersonalHistoryBecomesOneOrdinaryConversation() {
        val files = tmp.newFolder("files")
        personalFile(files, " ""{"messages":[
            {"id":"0","role":"assistant","text":"欢迎","at":1},
            {"id":"1","role":"user","text":"帮我查电量","at":10,"taskId":null},
            {"id":"2","role":"assistant","text":"OK，我去查","at":11},
            {"id":"3","role":"assistant","text":"电量 80%","at":20,"taskId":"t1"},
            {"id":"4","role":"user","text":"谢谢","at":30}
        ],"tasks":[{"id":"t1","conversationId":"c1","title":"查电量","goal":"查电量","sourceId":"1","at":10}],"summary":"x","covered":0}" "")
        File(files, "personal/replays/t1").mkdirs()
        val store = ConversationStore(tmp.newFolder("chats"))

        assertTrue(PersonalHistoryImport.run(files, store, "Personal Assistant"))

        val turns = store.turns(PersonalHistoryImport.CONVERSATION_ID)
        assertEquals(listOf("帮我查电量", "谢谢"), turns.map { it.userText })
        assertEquals("欢迎\n\nOK，我去查\n\n电量 80%", turns[0].outcome)
        assertEquals(10L, turns[0].atMs)
        assertEquals("Personal Assistant", store.title(PersonalHistoryImport.CONVERSATION_ID))
        assertFalse(File(files, "personal").exists())
    }

    /** 再跑一次(比如搬到一半被杀", "orRestore了旧备份)不会覆盖已经搬OKConversations。 */
    @Test fun runningAgainNeverOverwritesTheImportedConversation() {
        val files = tmp.newFolder("files")
        val store = ConversationStore(tmp.newFolder("chats"))
        personalFile(files, " ""{"messages":[{"id":"1","role":"user","text":"第一次","at":1}]}" "")
        PersonalHistoryImport.run(files, store, "Personal Assistant")
        personalFile(files, " ""{"messages":[{"id":"1","role":"user","text":"第二次","at":1}]}" "")

        assertFalse(PersonalHistoryImport.run(files, store, "Personal Assistant"))
        assertEquals(listOf("第一次"), store.turns(PersonalHistoryImport.CONVERSATION_ID).map { it.userText })
        assertFalse(File(files, "personal").exists())
    }

    @Test fun recoveryCopySurvivesImportAndLaterStartupWithoutHistory() {
        val files = tmp.newFolder("files")
        val store = ConversationStore(tmp.newFolder("chats"))
        val history = personalFile(files, " ""{"messages":[{"role":"user","text":"NewRecords"}]}" "")
        val recovery = File(history.path + ".unreadable-111").apply { writeText("旧Records") }
        val replay = File(files, "personal/replays/t1").apply { mkdirs() }

        assertTrue(PersonalHistoryImport.run(files, store, "Personal Assistant"))
        assertFalse(history.exists())
        assertFalse(replay.exists())
        assertEquals("旧Records", recovery.readText())
        assertFalse(PersonalHistoryImport.run(files, store, "Personal Assistant"))
        assertEquals("旧Records", recovery.readText())
    }

    @Test fun nothingToImportLeavesConversationsAlone() {
        val files = tmp.newFolder("files")
        val store = ConversationStore(tmp.newFolder("chats"))
        assertFalse(PersonalHistoryImport.run(files, store, "Personal Assistant"))
        assertFalse(store.exists(PersonalHistoryImport.CONVERSATION_ID))
    }
}
