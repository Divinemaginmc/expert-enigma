package com.wangzan101.vexia_zovex.core.prompt

import com.wangzan101.vexia_zovex.core.agent.BatchRunner
import com.wangzan101.vexia_zovex.core.testing.PromptSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import com.wangzan101.vexia_zovex.core.testing.BATCHABLE
import com.wangzan101.vexia_zovex.core.assembly.allTools

/** prompts/ 的分层规矩(见 prompts/README.md):High层不点Tools名", "每个Tools一份Speak明", "None多余的Files", "反馈自成一体;各层LargeSmall写进金样。 */
class PromptLayoutTest {
    private val root = File("src/main/resources/prompts")
    private fun files(layer: String) = File(root, layer).listFiles().orEmpty().filter { it.isFile }.map { it.name }.toSet()
    private fun size(layer: String) = File(root, layer).listFiles().orEmpty().filter { it.isFile }.sumOf { it.readBytes().size }

    private val toolNames = allTools().map { it.name } + BatchRunner.spec(BATCHABLE).name
    /** 也是普通英文词的Tools名:system/ 里照常当词用,不算点名。 */
    private val plainWords = setOf("phone_screenshot", "phone_back", "wait", "phone_tap", "phone_scroll", "phone_swipe")

    @Test fun systemLayerNamesNoTools() {
        for (f in files("system")) {
            val text = File(root, "system/$f").readText()
            val named = toolNames.filter { it !in plainWords && Regex("(?<![A-Za-z_])${Regex.escape(it)}(?![A-Za-z_])").containsMatchIn(text) }
            assertTrue("system/$f names tools $named; tool rules belong in capabilities/ or tools/", named.isEmpty())
        }
    }

    /** 通用Tools的总规则一直都在,不点名任何Capabilities的Tools(None那种Capabilities时也照样出现)。 */
    @Test fun generalNamesNoCapabilityTool() {
        val text = File(root, "capabilities/general.md").readText()
        val named = allTools().filter { it.capability != null }.map { it.name }
            .filter { Regex("(?<![A-Za-z_])${Regex.escape(it)}(?![A-Za-z_])").containsMatchIn(text) }
        assertTrue("capabilities/general.md names capability tools $named; put them in that capability's section", named.isEmpty())
    }

    @Test fun everyToolHasExactlyOneDescriptionFile() {
        val used = allTools().associate { it.name to it.promptFile } + (BatchRunner.spec(BATCHABLE).name to "do_steps")
        val defs = allTools().associate { it.name to it.description } + (BatchRunner.spec(BATCHABLE).name to BatchRunner.spec(BATCHABLE).description)
        for ((tool, file) in used) {
            assertTrue("$tool: missing prompts/tools/$file.md", File(root, "tools/$file.md").isFile)
            // Speak明确实出自这份Files:模板里的占位符Use成「任意Text」后能对Up
            val template = File(root, "tools/$file.md").readText().trim()
            val pattern = template.split(Regex("\\{\\{[a-z0-9_]+}}")).joinToString(".+") { Regex.escape(it) }
            assertTrue("$tool does not load prompts/tools/$file.md", Regex(pattern).matches(defs.getValue(tool)))
        }
        assertEquals("orphan or missing files in prompts/tools", used.values.map { "$it.md" }.toSet(), files("tools"))
    }

    /** 入口Tools(Capabilities那一组收着时也提供的)各有一份短Speak明,None多余的;短Speak明只点名本任务登记的Tools。 */
    @Test fun everyEntryToolHasShortDescription() {
        val entries = allTools().filter { it.entry != null }.map { it.name }
        assertEquals(setOf("phone_system_command", "phone_launch_app", "phone_list_apps", "phone_set_alarm", "phone_set_timer", "phone_add_calendar_event", "phone_calendar_bulk_insert", "web_navigate", "web_read_page", "run_command", "audio_generate", "audio_transcribe", "speak", "image_generate", "video_frames", "video_generate", "phone_data_read", "phone_take_user_app", "miniapp_open"), entries.toSet())
        assertEquals(entries.map { "$it.md" }.toSet(), files("entries"))
        for (e in entries) {
            val text = File(root, "entries/$e.md").readText()
            val named = Regex("(?<![A-Za-z_])(?:phone|web)_[a-z_]+").findAll(text).map { it.value }.filter { it !in toolNames }.toList()
            assertTrue("entries/$e.md names unknown tools $named", named.isEmpty())
        }
    }

    @Test fun noOrphanFiles() {
        assertEquals(setOf("identity.md", "principles.md", "group_owner.md", "group_member.md"), files("system"))
        assertEquals((listOf("phone", "app-access", "batch", "web", "sandbox", "audio", "transcribe", "image", "video", "general", "inline-screen", "channels", "groups", "handover", "root", "device_files", "mcp-lookup", "phonedata", "miniapp", "skydive")).map { "$it.md" }.toSet(), files("capabilities"))
        assertEquals(Feedback.FILES.map { "$it.md" }.toSet(), files("feedback"))
        val roles = setOf("app_classifier", "describe", "task_stages", "locate", "memory_extract", "route_match", "route_decision", "skill_draft", "app_knowledge", "app_knowledge_input", "verifier", "outcome_judge", "user_screen", "view_image", "stop_summary", "conversation_title", "teach_skill", "notice_triage", "notice_learn", "notice_notes", "notice_day", "notice_week", "notice_month", "front_desk", "front_desk_phone", "front_desk_via", "front_desk_text", "desk_follow_through", "miniapp_ai", "miniapp_extract", "miniapp_suggest")
        assertEquals(roles.map { "$it.md" }.toSet(), files("roles"))
        roles.forEach { assertTrue(Prompts.role(it).isNotBlank()) }
        assertEquals(setOf("README.md"), root.listFiles().orEmpty().filter { it.isFile }.map { it.name }.toSet())
    }

    /** 写出来给User看的东西(Skills", "App 知识", "Memory)要跟着User的Language:这几份角色Speak明是Chinese,得明Speak,否则Model照着写Chinese。 */
    @Test fun learnedTextFollowsTheUsersLanguage() {
        listOf("skill_draft", "teach_skill", "app_knowledge", "memory_extract").forEach {
            assertTrue("$it None写明用User的Language", Prompts.role(it).contains("所用的Language写"))
        }
    }

    /** 反馈Directory里的每个键都有代码In use(按错误码的Speak明整段按前缀取)。 */
    @Test fun noOrphanFeedbackKeys() {
        val code = File("src/main/kotlin").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val unused = Feedback.keys.filter { k -> "\"$k\" " !in code && !(k.startsWith("failure.") && "\"failure.\" " in code) }
        assertTrue("feedback keys not used by any code: $unused", unused.isEmpty())
    }

    /**
     * 每条反馈自成一体:首尾Don’t send空白(Read时首尾的Use行本来就会去掉,靠它们分隔的拼法会悄悄丢字),
     * 代码也不拿一条反馈和别的字用 + or字符串模板拼;要拼就在模板里写OK分隔,用 {{占位符}} 填。
     */
    @Test fun feedbackEntriesAreSelfContained() {
        for (f in Feedback.FILES) for ((k, v) in Feedback.parse(File(root, "feedback/$f.md").readText())) {
            assertTrue("feedback $k starts or ends with whitespace", v == v.trim())
        }
        val problems = mutableListOf<String>()
        for (file in File("src/main/kotlin").walk().filter { it.extension == "kt" }) {
            val s = file.readText()
            for (m in Regex(" ""Feedback(\[|\.format\()" "").findAll(s)) {
                val end = closing(s, m.range.last)
                val before = s.substring(0, m.range.first).trimEnd()
                val after = s.substring(end + 1).trimStart()
                if (before.endsWith("+") || after.startsWith("+") || before.endsWith("\${")) problems += "${file.name}: ${s.substring(m.range.first, end + 1).take(60)}"
            }
            // 取反馈的Name(val X get() = Feedback…", "fun x(…) = Feedback.format…)也不能拿去拼
            val names = Regex(" ""val ([A-Z_0-9]+): String get\(\) = Feedback" "").findAll(s).map { it.groupValues[1] } +
                Regex(" ""fun ([a-zA-Z0-9]+)\([^)]*\) = Feedback\.format" "").findAll(s).map { it.groupValues[1] }
            for (n in names.toSet()) {
                val used = Regex(" ""(\+\s*$n\b)|(\b$n\s*\+)|(\$$n\b)|(\$\{$n\b)" "")
                // 别的Files也可能用
                File("src/main/kotlin").walk().filter { it.extension == "kt" }.forEach { g ->
                    used.find(g.readText())?.let { problems += "${g.name}: ${it.value} concatenates feedback $n" }
                }
            }
        }
        assertTrue("feedback used as part of a concatenation: $problems", problems.isEmpty())
    }

    /** 从开括号 [open] 起找Pairing的闭括号;Skipped字符串。 */
    private fun closing(s: String, open: Int): Int {
        var depth = 0
        var i = open
        while (i < s.length) {
            when (s[i]) {
                '"' -> { i++; while (s[i] != '"') { if (s[i] == '\\') i++; i++ } }
                '(', '[' -> depth++
                ')', ']' -> if (--depth == 0) return i
            }
            i++
        }
        error("unbalanced at $open")
    }

    /**
     * 各层的LargeSmall(字节,UTF-8)写进Notes词表面的金样(prompt-surface/sizes.txt):不设硬Up限,
     * 增长在Submit的差异里看得到,审的时候判断该不该。
     */
    @Test fun layerSizesRendered() {
        val text = buildString {
            for (layer in listOf("system", "capabilities", "tools", "entries", "feedback", "roles")) {
                appendLine("$layer: ${size(layer)} bytes, ${files(layer).size} files")
            }
        }
        print(text)
        PromptSurface.check("sizes", text)
    }
}
