package com.wangzan101.vexia_zovex.media

import android.graphics.Bitmap
import java.nio.ByteBuffer

/**
 * 把 ImageReader 的一帧(RGBA_8888)拷进按行跨度(rowStride / pixelStride)分配的位图 [target]。
 * Last一行可能Don’t send对齐填充,缓冲比整块位图短:这时先垫进一块等长的缓冲再拷,不让 copyPixelsFromBuffer 抛异常。
 * [scratch] 是Up次垫用的缓冲;Back这次用的(可能是New的),Calls方存Down来Down一帧传回。
 */
fun copyStridedFrame(target: Bitmap, src: ByteBuffer, scratch: ByteBuffer?): ByteBuffer? {
    src.rewind()
    val needed = target.byteCount
    if (src.remaining() >= needed) {
        target.copyPixelsFromBuffer(src)
        return scratch
    }
    val s = scratch?.takeIf { it.capacity() == needed } ?: ByteBuffer.allocateDirect(needed)
    s.clear()
    s.put(src)
    s.rewind()
    target.copyPixelsFromBuffer(s)
    return s
}
