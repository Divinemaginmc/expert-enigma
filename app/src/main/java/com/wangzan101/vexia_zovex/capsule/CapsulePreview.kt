package com.wangzan101.vexia_zovex.capsule

import android.graphics.Bitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow

/** 卡片Up的Small画面每秒最多几张。 */
const val PREVIEW_FPS = 5

/**
 * 卡片Small画面要推的帧:每 [intervalMs] 至多一张,Medium间来的只留最New的;和Up一张推过的一样([same])就不推。
 * 只在卡片Expand时收,Collapse时Cancel,不收就不推。
 */
fun <T : Any> Flow<T>.previewFrames(intervalMs: Long = 1_000L / PREVIEW_FPS, same: (T, T) -> Boolean = { a, b -> a === b }): Flow<T> = flow {
    var last: T? = null
    conflate().collect { f ->
        val prev = last
        if (prev != null && (prev === f || same(prev, f))) return@collect
        last = f
        emit(f)
        delay(intervalMs)
    }
}

/**
 * New的一帧和Up一张一样(同一张图,or尺寸相同", "像素都相同)就不推:Web画面每次给的是New拷贝。
 * Virtual display那边旧帧会被回收,所以先看 [Bitmap.isRecycled],别拿回收了的图去比像素。
 */
fun sameFrame(a: Bitmap, b: Bitmap): Boolean =
    a === b || !a.isRecycled && !b.isRecycled && a.width == b.width && a.height == b.height && a.sameAs(b)
