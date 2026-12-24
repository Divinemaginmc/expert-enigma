package com.wangzan101.vexia_zovex.diag

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VexiaZovexLogTest {
    private val files = Files.createTempDirectory("files").toFile()
    private val forwarded = mutableListOf<String>()

    @Before fun setUp() {
        VexiaZovexLog.clearForTest()
        VexiaZovexLog.logcat = { level, tag, msg, _ -> forwarded += "$level/$tag: $msg" }
    }

    @After fun tearDown() = VexiaZovexLog.clearForTest()

    /** 照常转给 logcat,同时留在环里;满了丢最旧的。 */
    @Test fun keepsTheNewestEntriesAndStillForwards() {
        repeat(VexiaZovexLog.CAPACITY + 10) { VexiaZovexLog.w("T", "#$it") }
        VexiaZovexLog.e("T", "bad", IllegalStateException("boom"))
        val recent = VexiaZovexLog.recent()
        assertEquals(VexiaZovexLog.CAPACITY, recent.size)
        assertTrue(recent.first(), recent.first().endsWith("W/T: #11"))
        assertTrue(recent.last(), recent.last().contains("E/T: bad | java.lang.IllegalStateException: boom"))
        assertEquals("E/T: bad", forwarded.last())
    }

    /** 落到 files/logs/recent.log;Down个进程起来时Up次的那份Rename chat成 previous.log。 */
    @Test fun flushWritesRecentAndInitKeepsThePreviousRun() {
        VexiaZovexLog.init(files)
        VexiaZovexLog.w("T", "before crash")
        VexiaZovexLog.flush()
        val logs = File(files, VexiaZovexLog.DIR)
        assertTrue(File(logs, VexiaZovexLog.RECENT).readText().contains("before crash"))
        VexiaZovexLog.init(files)
        assertTrue(File(logs, VexiaZovexLog.PREVIOUS).readText().contains("before crash"))
        assertTrue(VexiaZovexLog.files().any { it.name == VexiaZovexLog.PREVIOUS })
    }
}
