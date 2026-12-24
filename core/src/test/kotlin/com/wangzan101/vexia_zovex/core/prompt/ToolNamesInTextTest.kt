package com.wangzan101.vexia_zovex.core.prompt

import com.wangzan101.vexia_zovex.core.assembly.allTools
import com.wangzan101.vexia_zovex.core.assembly.knownToolNames
import com.wangzan101.vexia_zovex.core.assembly.knownTools
import com.wangzan101.vexia_zovex.core.assembly.legacyNames
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeIndex
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import com.wangzan101.vexia_zovex.core.tool.Verb
import org.junit.Test
import java.io.File

/**
 * 随 App 发布的知识", "Skills", "Notes词里提到的Tools名都得是Now登记的:
 * 带屏幕前缀的(phone_…", "web_…)", "Rename chat前的旧名(browser_…", "launch_app 一类)", "反引号里的旧名都算提到Tools。
 * 也守着旧名对照表:每个旧名都对得UpNow的Tools。
 */
class ToolNamesInTextTest {
    private val roots = listOf("src/main/resources/knowledge", "src/main/resources/skills", "src/main/resources/prompts").map(::File)
    private val known = knownToolNames()
    private val legacy = legacyNames()
    private val prefixed = Regex("(?<![A-Za-z0-9_{.=&/-])(?:phone|web|browser)_[a-z0-9_]*[a-z0-9](?![A-Za-z0-9_])")
    private val word = Regex("(?<![A-Za-z0-9_`{.=&/-])[a-z][a-z0-9]*(?:_[a-z0-9]+)+(?![A-Za-z0-9_`}])")
    private val ticked = Regex("`([a-z][a-z0-9_]*)`")

    @Test fun everyToolMentionIsARegisteredTool() {
        val bad = mutableListOf<String>()
        for (root in roots) for (f in root.walkTopDown().filter { it.isFile && it.extension in setOf("md", "json") }) {
            val text = f.readText()
            val mentions = prefixed.findAll(text).map { it.value } +
                word.findAll(text).map { it.value }.filter { legacy.replacements(it).isNotEmpty() } +
                ticked.findAll(text).map { it.groupValues[1] }.filter { legacy.replacements(it).isNotEmpty() }
            mentions.filter { it !in known }.distinct().forEach { bad += "${f.path}: $it" }
        }
        assertTrue("tool names that are not registered:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /**
     * 知识和Skills里叫Model去跑的东西都得真有:Script路径(`scripts/x.py`", "`sites/a.b/scripts/x.py`", "单Write file名 `x.py`)
     * 要对得Up清单里标为可运行的Script;当成命令来用的标识符(反引号里的 `a_b` 前后是「用 / 运行 / Calls / command / Script」这类Speak法,
     * or写成 `a_b(` Calls的Look)要是登记的Tools", "Tools的参数or头部的键。
     */
    @Test fun everyCommandMentionExists() {
        val bad = commandMentions(File("src/main/resources"))
        assertTrue("commands or scripts that do not exist:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    private fun commandMentions(resources: File): List<String> {
        val runnable = GuideCatalog.loadBundled().runnableScripts()
        val byFileName = runnable.map { it.substringAfterLast('/') }.toSet()
        val allowed = known + allTools().flatMap { it.def.props.keys } + KnowledgeIndex.KEYS
        val bad = mutableListOf<String>()
        for (dir in listOf("knowledge", "skills")) for (f in File(resources, dir).walkTopDown().filter { it.isFile && it.extension == "md" }) {
            val rel = f.relativeTo(resources).invariantSeparatorsPath
            // 条目Directory,和 run_bundled_script 的 skill 参数同一写法:skills/documents", "skills/documents
            val entry = rel.removePrefix("knowledge/").split('/').take(2).joinToString("/")
            val text = f.readText()
            for (m in scriptPath.findAll(text)) {
                val path = m.value.removePrefix("/opt/vexia_zovex/skills/").let { if (it.startsWith("scripts/")) "$entry/$it" else it }
                if (path !in runnable) bad += "$rel: ${m.value}"
            }
            scriptFile.findAll(text).map { it.value }.filter { it !in byFileName }.forEach { bad += "$rel: $it" }
            for (m in tickedIdentifier.findAll(text)) {
                val name = m.groupValues[1]
                if (name in allowed) continue
                val before = text.substring(maxOf(0, m.range.first - 16), m.range.first).split('\n', '。', '；', ';').last()
                val after = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 9))
                if (callBefore.containsMatchIn(before) || callAfter.containsMatchIn(after)) bad += "$rel: $name"
            }
            called.findAll(text).map { it.groupValues[1] }.filter { it !in known }.forEach { bad += "$rel: $it(" }
        }
        return bad.distinct()
    }

    private val scriptPath = Regex("[A-Za-z0-9_./-]*scripts/[A-Za-z0-9_./-]+\\.(?:py|mjs|js|sh|ts)(?![A-Za-z0-9_])")
    private val scriptFile = Regex("(?<![A-Za-z0-9_./-])[a-z0-9_-]+\\.(?:py|mjs|sh)(?![A-Za-z0-9_])")
    private val tickedIdentifier = Regex("`([a-z][a-z0-9]*(?:_[a-z0-9]+)+)`")
    private val callBefore = Regex("用|跑|Calls|运行|执行|Pass|命令|Script|Tools|\\b(?:run|call|invoke|via|command|script|tool)s?\\b", RegexOption.IGNORE_CASE)
    private val callAfter = Regex("^(?:\\(|\\s*的?(?:Tools|命令|Script)|\\s*(?:command|script|tool)s?\\b)", RegexOption.IGNORE_CASE)
    private val called = Regex("(?<![A-Za-z0-9_.`])([a-z][a-z0-9]*(?:_[a-z0-9]+)+)\\(")

    @Test fun legacyTableFollowsTheRule() {
        assertEquals(listOf("phone_tap", "web_tap"), legacy.replacements("tap"))
        assertEquals(listOf("phone_launch_app"), legacy.replacements("launch_app"))
        assertEquals(listOf("web_navigate"), legacy.replacements("browser_navigate"))
        assertEquals(listOf("web_wait_for"), legacy.replacements("browser_wait"))
        // Name没变的不在表里
        assertTrue(legacy.replacements("finish").isEmpty() && legacy.replacements("run_command").isEmpty())
        // 每个旧名都对得UpNow的Tools,同一个旧名对Up的Tools做同一件事;拆成知识", "Skills两个的除外
        val split = setOf(setOf(Verb.KnowledgeSearch, Verb.SkillSearch), setOf(Verb.KnowledgeRead, Verb.SkillRead))
        for (old in legacy.names) {
            val now = legacy.replacements(old)
            assertTrue(old, now.isNotEmpty() && now.all { it in known })
            val verbs = now.map { knownTools().verb(it) }.toSet()
            assertTrue(old, verbs.size == 1 || verbs in split)
        }
    }

    @Test fun rewriteChangesOnlyToolMentions() {
        assertEquals("用 `phone_launch_app` Open,再 `phone_tap` / `web_tap` 按钮;tap 一Down", legacy.rewrite("用 `launch_app` Open,再 `tap` 按钮;tap 一Down"))
        assertEquals("先 web_navigate 再 phone_type_text / web_type_text", legacy.rewrite("先 browser_navigate 再 type_text"))
        assertEquals("not_a_tool 与 phone_tap 不动", legacy.rewrite("not_a_tool 与 phone_tap 不动"))
    }
}
