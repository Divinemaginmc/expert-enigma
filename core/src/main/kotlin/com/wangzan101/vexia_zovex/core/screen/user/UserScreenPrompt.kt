package com.wangzan101.vexia_zovex.core.screen.user

import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 带着User屏幕的一句话给Model时的写法,只在这里。和Photos里的Images(Attachments,照旧是Files)分开:
 * - User这句话本身写成「User刚截Down他正在看的屏幕(App,时刻),None附言 / 附言:…」(不让Screenshot时照实Speak没截到);
 * - 屏Up的字和编号是另一段Context([detail]),None附言时再带Up按屏幕猜意图的规矩;
 * - 之前几轮里的屏幕只剩一行([earlier]):App", "时刻和屏Up开头几个字,要再看按编号回看。
 */
object UserScreenPrompt {
    /** 之前几轮里那一屏留几个字的开头。 */
    const val GIST_CHARS = 40

    private val TIME = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.ENGLISH)

    fun time(at: Long, zone: ZoneId): String = TIME.format(Instant.ofEpochMilli(at).atZone(zone))

    /** User这句话:[screen] 为 null 是Screenshot已经不在了。 */
    fun said(id: String, screen: UserScreen?, words: String, zone: ZoneId): String {
        if (screen == null) return listOf(Feedback.format("user_screen.missing", "id" to id), words).filter(String::isNotBlank).joinToString("\n")
        val vars = arrayOf("app" to screen.app, "time" to time(screen.takenAt, zone), "words" to words)
        return when {
            screen.blocked && words.isEmpty() -> Feedback.format("user_screen.blocked", *vars)
            screen.blocked -> Feedback.format("user_screen.blocked_with_words", *vars)
            words.isEmpty() -> Feedback.format("user_screen.sent", *vars)
            else -> Feedback.format("user_screen.sent_with_words", *vars)
        }
    }

    /**
     * this screen的Details(Context正文):编号", "App", "时刻", "屏Up的字(套Up不可信Mark:屏Up的字是别人or App 写的);
     * [noWords] 时接Up按屏幕猜意图的规矩,[askVision] 时Speak看不到图可以问Vision model。不让Screenshot的页面只Speak截不到该怎么回。
     */
    fun detail(screen: UserScreen, noWords: Boolean, askVision: Boolean, zone: ZoneId): String {
        if (screen.blocked) return Feedback["user_screen.blocked_reply"]
        val lines = if (screen.lines.isEmpty()) Feedback["user_screen.no_text"]
            else Untrusted.wrap(screen.lines.joinToString("\n") { "(${it.x},${it.y}) ${it.text}" })
        val head = Feedback.format(
            "user_screen.detail", "id" to screen.id, "app" to screen.app,
            "package" to (screen.packageName?.takeIf { it != screen.app }?.let { "($it)" }.orEmpty()),
            "time" to time(screen.takenAt, zone), "lines" to lines,
        )
        return listOfNotNull(head, Feedback["user_screen.ask_vision"].takeIf { askVision }, Feedback["user_screen.no_words"].takeIf { noWords })
            .joinToString("\n\n")
    }

    /** 之前几轮里的一屏收成一行;Screenshot已经不在时只Speak不在了。 */
    fun earlier(id: String, screen: UserScreen?, zone: ZoneId): String {
        if (screen == null) return Feedback.format("user_screen.missing", "id" to id)
        val vars = arrayOf("id" to id, "app" to screen.app, "time" to time(screen.takenAt, zone))
        if (screen.blocked) return Feedback.format("user_screen.earlier_blocked", *vars)
        val gist = gist(screen) ?: return Feedback.format("user_screen.earlier_blank", *vars)
        return Feedback.format("user_screen.earlier", *vars, "gist" to gist)
    }

    /** 屏Up开头的几个字(Skipped很短的零碎),给之前几轮那一行用;None字为 null。 */
    fun gist(screen: UserScreen): String? {
        val text = screen.lines.map { it.text }.filter { it.length >= 2 }.joinToString(" ").ifEmpty { return null }
        return if (text.length <= GIST_CHARS) text else text.takeWhole(GIST_CHARS) + "…"
    }

    /** 之前一轮里UserSpeak的话:屏幕那一行Use成 [earlier],附言接在后面(一行)。Don’t send屏幕的原样Back。 */
    fun collapse(text: String, lookup: (String) -> UserScreen?, zone: ZoneId): String {
        val p = UserScreenMessage.parse(text)
        if (!p.hasScreen) return text
        return (p.screens.map { earlier(it, lookup(it), zone) } + p.words.replace('\n', ' ')).filter(String::isNotBlank).joinToString(" ")
    }
}
