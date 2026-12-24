package com.wangzan101.vexia_zovex.cap.phone.a11y

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 等系统的一次回调,最多等 [timeoutMs]:回调到了交出它给的Value;过了时限还没到就不再等,Back null。
 * 系统的Notifications不保证一定到(手势Down发后Server被Link again", "目标那块Virtual display没了),None这道Up限Calls方会一直挂在这一步。
 * [start] 负责发起;它拿到的 [complete] Back false 表示已经不等了(过了时限,or协程被Cancel),Calls方据此收拾迟到的结果。
 * 协程被Cancel时照常以CancelUntil,不等到时限。纯逻辑,不碰安卓类,Test里用虚拟时钟。
 */
internal suspend fun <T> awaitSystemCallback(timeoutMs: Long, start: (complete: (T) -> Boolean) -> Unit): T? =
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            start { value ->
                if (cont.isActive) {
                    cont.resume(value)
                    true
                } else {
                    false
                }
            }
        }
    }

/** 系统本来就该回话的时刻之外多留的余量:Notifications跑在Server的主线程Up,界面卡顿时会拖后。 */
internal const val SYSTEM_CALLBACK_GRACE_MS = 5_000L

/** 等手势结果要等过整段手势:各笔里(起始偏移 + 时长)最晚Until的那一笔,再加 [SYSTEM_CALLBACK_GRACE_MS]。 */
internal fun gestureResultWaitMs(strokes: List<Pair<Long, Long>>): Long =
    (strokes.maxOfOrNull { (startAt, duration) -> startAt + duration } ?: 0L) + SYSTEM_CALLBACK_GRACE_MS
