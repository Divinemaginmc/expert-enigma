package com.wangzan101.vexia_zovex.core.general

import com.wangzan101.vexia_zovex.core.screen.observation.ObsKind
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.screen.observation.Trust
import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.prompt.Prompts
import com.wangzan101.vexia_zovex.core.tool.AgentTool
import com.wangzan101.vexia_zovex.core.tool.Args
import com.wangzan101.vexia_zovex.core.tool.Concurrency
import com.wangzan101.vexia_zovex.core.tool.Risk
import com.wangzan101.vexia_zovex.core.tool.ToolContext
import com.wangzan101.vexia_zovex.core.tool.ToolDef
import com.wangzan101.vexia_zovex.core.tool.ToolExecution
import com.wangzan101.vexia_zovex.core.tool.Verb
import com.wangzan101.vexia_zovex.core.tool.fail
import com.wangzan101.vexia_zovex.core.tool.okObj
import com.wangzan101.vexia_zovex.core.tool.str
import com.wangzan101.vexia_zovex.core.screen.user.UserScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenPrompt
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.put
import java.time.ZoneId

const val VIEW_USER_SCREEN = "view_user_screen"

/**
 * 再看User发来的一屏(按编号,这个Conversations里的都行):App", "时刻", "屏Up的字;Main model看得到图时附UpScreenshot,
 * 看不到图而有Vision model时,带着问题问Vision model那张Screenshot(和Reading the screen用的是同一个Vision model,只是看的是存Down的那张,不是此刻的屏)。
 * 只在这次的话or之前几轮里带着User的屏幕时提供。
 */
internal object ViewUserScreen : AgentTool {
    override val verb = Verb.ViewUserScreen
    override val risk = Risk.Read
    override val concurrency = Concurrency.ParallelSafe
    override val def = ToolDef(VIEW_USER_SCREEN,
        Prompts.tool(VIEW_USER_SCREEN),
        mapOf(
            "id" to str("The screen's id, as given with the screen (Screen id) or in the earlier turns."),
            "question" to str("What you want to know about it, 1-300 characters. Needed when you cannot see images: the vision model answers it from the screenshot."),
        ), listOf("id"))

    private val ROLE: String by lazy { Prompts.role("user_screen") }

    override fun available(ctx: ToolContext): Boolean {
        if (ctx.config.userScreens == null) return false
        val spec = ctx.config.runSpec ?: return false
        return UserScreenMessage.has(spec.goal) ||
            spec.priorTurns.any { t -> UserScreenMessage.has(t.userText) || t.steers.any(UserScreenMessage::has) }
    }

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val id = a.str("id", max = 64)!!.trim()
        val question = a.str("question", max = 300)?.trim()
        val source = ctx.config.userScreens!!
        val screen = read { source.screen(id) } ?: return fail("screen_not_found", Feedback["user_screen_not_found"])
        val zone = ZoneId.systemDefault()
        if (screen.blocked) return ToolExecution(okObj {
            put("id", id); put("app", screen.app); put("time", UserScreenPrompt.time(screen.takenAt, zone)); put("blocked", true)
            put("message", Feedback["user_screen.blocked_reply"])
        })
        val png = read { source.image(id) }
        val sees = ctx.config.visionEnabled && png != null
        val vision = ctx.config.vision
        val answer = if (!sees && question != null && png != null && vision != null) read { vision.ask(ROLE, question, listOf(png)) } else null
        val text = textOf(screen)
        val content = okObj {
            put("id", id); put("app", screen.app); screen.packageName?.let { put("package", it) }
            put("time", UserScreenPrompt.time(screen.takenAt, zone))
            put("text", Untrusted.wrap(text))
            if (sees) put("imageAttached", true)
            answer?.let { put("seen", Untrusted.wrap(it)) }
            when {
                sees || answer != null -> Unit
                png == null -> put("note", Feedback["user_screen_no_image"])
                vision == null -> put("note", Feedback["user_screen_text_only"])
                question == null -> put("note", Feedback["user_screen_ask"])
                else -> put("note", Feedback["user_screen_vision_failed"])
            }
        }
        val seen = Observation(ObsKind.Read, listOfNotNull(text, answer).joinToString("\n"),
            place = screen.packageName?.let(Place::app), trust = Trust.Untrusted)
        return ToolExecution(content, images = if (sees) listOf(png!!) else emptyList(), observations = listOf(seen))
    }

    /** 屏Up的字,一行一个,前面是Medium心点。 */
    fun textOf(screen: UserScreen): String = screen.lines.joinToString("\n") { "(${it.x},${it.y}) ${it.text}" }

    private inline fun <T> read(block: () -> T?): T? =
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
}
