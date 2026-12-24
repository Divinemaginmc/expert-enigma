package com.wangzan101.vexia_zovex.core.cap.phone.skydive

import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable

/** 从ConnectionUp收到的一件事,已经按「要做什么」分OK;用法不同的会话([SkydiveSession]", "[SkydiveLive])只管各自怎么反应。 */
internal sealed interface Inbound {
    data class Commands(val commands: List<Pending>) : Inbound
    data class Said(val text: String) : Inbound
    /** Connection到此为止。 */
    data class Ended(val end: SkydiveEnd, val detail: String) : Inbound
    /** 等了这么久NoneMessages。 */
    data object Quiet : Inbound
    /** None处理的Messages(类型记在 [SkydiveConnection.otherEvents])。 */
    data object Ignored : Inbound
}

internal sealed interface Connected {
    data class Ok(val connection: SkydiveConnection) : Connected
    data class Failed(val end: SkydiveEnd, val detail: String?, val sessionId: String? = null, val screenFailure: ActionResult.Failed? = null) : Connected
}

/**
 * 一条连OK Skydive Connection:握手", "收Messages", "执行Instructions并回执都在这里,任务里的一次性会话和Realtime操控页共用。
 */
internal class SkydiveConnection private constructor(
    val sessionId: String,
    private val link: SkydiveLink,
    val driver: SkydiveDriver,
    private val now: () -> Long,
) : Closeable {
    /** 收到过的", "没处理的事件类型(看Server端还发了什么)。 */
    val otherEvents = linkedSetOf<String>()

    fun say(text: String): Boolean = link.send(SkydiveProtocol.textAppend(text))

    /** Down一件事;[timeoutMs] 内None为 [Inbound.Quiet],为 null 一直等。 */
    suspend fun next(timeoutMs: Long? = null): Inbound {
        val text = try {
            if (timeoutMs == null) link.messages.receive()
            else withTimeoutOrNull(timeoutMs) { link.messages.receive() } ?: return Inbound.Quiet
        } catch (e: ClosedReceiveChannelException) {
            return Inbound.Ended(SkydiveEnd.Closed, "connection_closed")
        }
        return when (val ev = SkydiveProtocol.parse(text)) {
            is ServerEvent.Commands -> Inbound.Commands(ev.commands)
            is ServerEvent.Error -> {
                if (ev.code in QUOTA_ERRORS) {
                    Inbound.Ended(SkydiveEnd.Failed, listOfNotNull(ev.code, ev.message).joinToString(": ").take(300))
                } else {
                    otherEvents += "error:${ev.code}"
                    Inbound.Ignored
                }
            }
            ServerEvent.Closed -> Inbound.Ended(SkydiveEnd.Closed, "server_closed")
            is ServerEvent.Other -> {
                if (ev.type.isNotEmpty()) otherEvents += ev.type
                skydiveSpokenText(ev.raw)?.let { Inbound.Said(it) } ?: Inbound.Ignored
            }
            ServerEvent.SessionCreated, ServerEvent.InputAccepted, is ServerEvent.Safety -> Inbound.Ignored
        }
    }

    /**
     * 按顺序执行一批Instructions并回执;Back这批里有None「Done」(computer.stop)。
     * [skip] 每条执行前问一次:给出原因就不执行,原因写进回执。[before]", "[after] 只对真的执行了的调。
     */
    suspend fun execute(
        commands: List<Pending>,
        skip: () -> String? = { null },
        before: (Command) -> Unit = {},
        after: (Command, String?) -> Unit = { _, _ -> },
    ): Boolean {
        val results = commands.map { p ->
            val code = skip()?.also { driver.letGo() } ?: run {
                before(p.command)
                try {
                    driver.execute(p.command, now)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "error_${e.javaClass.simpleName}".take(60)
                }.also { after(p.command, it) }
            }
            CommandResult(p.id, code == null, now(), code)
        }
        if (results.isNotEmpty()) link.send(SkydiveProtocol.results(results))
        return commands.any { it.command == Command.Stop }
    }

    override fun close() = link.close()

    companion object {
        const val OPEN_TIMEOUT_MS = 15_000L
        /** 额度用完一类:再等也不会OK,会话到此为止。别的错误Remember来接着跑。 */
        private val QUOTA_ERRORS = setOf("rate_limit_exceeded", "usage_limit_reached", "insufficient_quota")

        /** 从取令牌到Data通道Open。没连Up时Connection已关掉,原因在 [Connected.Failed] 里;Cancel照常往外抛。 */
        suspend fun open(port: SkydivePort, screen: ScreenPort, model: String, url: String, now: () -> Long): Connected {
            var link: SkydiveLink? = null
            var opened = false
            try {
                val creds = port.credentials()
                // Phone屏还没建时先建起来(任务第一步就用 Skydive 时会这样;peek 只看", "不建),再读一次拿到屏幕LargeSmall
                val ready = screen.ensureDisplay()
                if (ready is ActionResult.Failed) return Connected.Failed(SkydiveEnd.Failed, ready.reason, screenFailure = ready)
                val snap = screen.peek()
                val l = port.open().also { link = it }
                val ok = when (val h = skydiveHandshake(port, l, creds, model, url)) {
                    null -> return Connected.Failed(SkydiveEnd.Failed, "bad_handshake_response")
                    is Handshake.Refused -> return Connected.Failed(h.end, h.detail)
                    is Handshake.Ok -> h
                }
                l.accept(ok.answer)
                if (!l.awaitOpen(OPEN_TIMEOUT_MS)) return Connected.Failed(SkydiveEnd.Closed, "data_channel_not_open", ok.sessionId)
                val driver = SkydiveDriver(screen, l.videoWidth, l.videoHeight, snap.width.coerceAtLeast(1), snap.height.coerceAtLeast(1), port.launcher)
                opened = true
                return Connected.Ok(SkydiveConnection(ok.sessionId, l, driver, now))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SkydiveSignInNeeded) {
                return Connected.Failed(SkydiveEnd.SignInNeeded, e.message)
            } catch (e: Exception) {
                return Connected.Failed(SkydiveEnd.Failed, e.message ?: e.javaClass.simpleName)
            } finally {
                if (!opened) link?.close()
            }
        }
    }
}
