package com.wangzan101.vexia_zovex.core.cap.phone.skydive

import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import kotlinx.coroutines.channels.ReceiveChannel
import okhttp3.OkHttpClient
import java.io.Closeable

/** 调 Skydive 用的令牌和 ChatGPT Account id(Request headers ChatGPT-Account-ID)。 */
data class SkydiveCredentials(val accessToken: String, val accountId: String)

/** 没Sign in", "orSign in已失效要Sign in again。 */
class SkydiveSignInNeeded(message: String = "Skydive sign-in needed") : Exception(message)

/**
 * App 一侧给的 Skydive 入口:Account令牌", "发请求用的 HTTP 客户端,以及在这个任务的Phone屏Up开一路 WebRTC Connection。
 */
interface SkydivePort {
    val http: OkHttpClient

    /** Current令牌;[fresh] 时先Refresh(Up次被拒)。没Sign in抛 [SkydiveSignInNeeded]。 */
    suspend fun credentials(fresh: Boolean = false): SkydiveCredentials

    /** 这块屏有None自己的桌面(找 App", "回主页);None为 null,相应的Instructions如实回「做不到」。 */
    val launcher: SkydiveLauncher? get() = null

    /** 握手报给Server端的客户端Versions。 */
    val clientVersion: String get() = SkydiveProtocol.CLIENT_VERSION

    /** 握手被拒后问一次有NoneUpdate的客户端Versions号;None", "问不到为 null。 */
    suspend fun newerClientVersion(): String? = null

    /** 开一路Connection:Video取这个任务的Phone屏,建OKData通道", "收齐候选Address后给出 offer。 */
    suspend fun open(): SkydiveLink
}

/** 屏自己的桌面页。 */
fun interface SkydiveLauncher {
    /** 回到桌面;[search] 时光标放进找 App 的Search框,Back时已经能Type。 */
    suspend fun show(search: Boolean): ActionResult
}

/** 一路 WebRTC Connection(App 一侧实现)。用完 [close]。 */
interface SkydiveLink : Closeable {
    val offerSdp: String
    /** Send去的Video画面LargeSmall(像素);Model给的坐标按它算。 */
    val videoWidth: Int
    val videoHeight: Int

    /** 填UpServer端的 answer。 */
    suspend fun accept(answerSdp: String)

    /** 等Data通道Open;[timeoutMs] 内没开Back false。 */
    suspend fun awaitOpen(timeoutMs: Long): Boolean

    /** Data通道收到的TextMessages;Connection断了Turn off。 */
    val messages: ReceiveChannel<String>

    /** 发一条TextMessages;通道没开Back false。 */
    fun send(text: String): Boolean
}
