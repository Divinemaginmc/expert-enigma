package com.wangzan101.vexia_zovex.cap.phone.skydive

import android.content.Context
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.display.AgentDisplay
import com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveCredentials
import com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydiveLink
import com.wangzan101.vexia_zovex.core.cap.phone.skydive.SkydivePort
import okhttp3.OkHttpClient

/**
 * 任务里的 Skydive 入口:令牌由 [credentials] 给(Settings里Sign in的那份),Video取这个任务的Phone屏 [display]。
 * 屏还没建时 [SkydivePort.open] 之前会话Ready任务Virtual display,屏这时一定在。
 */
internal class AndroidSkydivePort(
    private val context: Context,
    override val http: OkHttpClient,
    private val display: () -> AgentDisplay?,
    private val credentials: suspend (Boolean) -> SkydiveCredentials,
) : SkydivePort {
    override suspend fun credentials(fresh: Boolean): SkydiveCredentials = credentials.invoke(fresh)

    override val clientVersion get() = (context.applicationContext as VexiaZovexApp).skydiveVersions.current
    override suspend fun newerClientVersion() = (context.applicationContext as VexiaZovexApp).skydiveVersions.fetch()

    override suspend fun open(): SkydiveLink {
        val d = display() ?: error("phone screen not ready")
        return SkydiveWebRtc.open(context, d.width, d.height) { w -> d.latestFrameScaled(w) }
    }

    companion object {
        fun supported(context: Context) = SkydiveWebRtc.supported(context)
    }
}
