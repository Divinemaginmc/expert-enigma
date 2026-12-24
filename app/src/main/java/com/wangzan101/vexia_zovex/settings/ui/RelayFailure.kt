package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.core.remote.RelayGateway

/** PairingError的原因:网关Refuse了Pairing code", "网关限流,还是别的(没连Up", "网关Back别的错)。 */
enum class RelayFailure { PairingRejected, PairingRateLimited, Generic }

/**
 * 「Pairing」这一步里网关明Speak的原因各有各的Notes:401/403 加 invalid_pairing_code 是Pairing code被拒,access_denied 是Pairing太频繁;
 * 连不Up", "网关Back别的错", "BackContent不对都按通用Error。开关", "解除Pairing这些Something went wrong时一律走通用Notes,不受影响。
 */
internal fun relayFailure(pairing: Boolean, e: Throwable): RelayFailure {
    val failure = e as? RelayGateway.Failure ?: return RelayFailure.Generic
    return when {
        !pairing -> RelayFailure.Generic
        failure.unauthorized -> RelayFailure.PairingRejected
        failure.rateLimited -> RelayFailure.PairingRateLimited
        else -> RelayFailure.Generic
    }
}
