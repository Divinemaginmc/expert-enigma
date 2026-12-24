package com.wangzan101.vexia_zovex.cap.phone.setup

import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 能往后推的时限:从Last一次 [extend] 起算 [lengthMs]。[PairingCoordinator] 用它定看着Pairing多久,
 * User每次回到Pairing这件事Up(点「Open Wireless debugging」", "从停在Pairing一步的Steer页Leave)都从那时重New算。
 */
internal class SlidingDeadline(private val lengthMs: Long, private val now: () -> Long) {
    @Volatile private var until = 0L

    fun extend() {
        until = now() + lengthMs
    }

    /** 等 [job] 做完;等的时候时限可以被推后。做完为 true,时限先到为 false。 */
    suspend fun await(job: Job): Boolean {
        while (true) {
            val left = until - now()
            if (left <= 0) return false
            if (withTimeoutOrNull(left) { job.join() } != null) return true
        }
    }
}
