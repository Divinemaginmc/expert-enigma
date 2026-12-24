package com.wangzan101.vexia_zovex.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Play请求的代次令牌:每次NewPlay请求(begin)使之前所有代次作废,主动Stop(invalidate)同理。
 * 旧请求的Write fileDone回调和 MediaPlayer 回调(prepared/completion/error/focus)先用 [owns] 比对,
 * 对不Up就直接丢弃——跨页面", "Fast速切Use时旧请求不会串到New请求Up。
 * 只在主线程读写。
 */
internal class PlaybackTickets {
    private var generation = 0L
    private val _reading = MutableStateFlow(false)
    /** Chat页和Notifications共用，合成", "分段间隙和Play都可以停。普通Audio不ShowRead aloud控制。 */
    val reading = _reading.asStateFlow()

    /** NewPlay请求:作废之前所有代次,Back本次的代次。 */
    fun begin(readAloud: Boolean = false): Long {
        val ticket = ++generation
        _reading.value = readAloud
        return ticket
    }

    /** 主动Stop:已经Send", "还在路Up的回调(如 prepare Done)一律作废。 */
    fun invalidate() {
        generation++
        _reading.value = false
    }

    /** [ticket] 是不是Current代次:是才Allow它ChangePlay器Status。 */
    fun owns(ticket: Long): Boolean = ticket == generation
}
