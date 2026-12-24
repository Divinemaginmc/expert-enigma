package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.core.remote.RelayGateway
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/**
 * PairingError时,只有网关明确RefusePairing code才Notes「Pairing codeNone效or已过期」,其余一律是通用Error。
 * 开关", "解除PairingError不会因为网关Back 401/403 而ChangeSpeakPairing code有问题。
 */
class RelayFailureTest {
    private val rejected = RelayGateway.Failure(unauthorized = true)
    private val unreachable = RelayGateway.Failure()
    private val other = IOException("storage unavailable")

    @Test fun rejectedPairingCodeIsItsOwnReason() {
        assertEquals(RelayFailure.PairingRejected, relayFailure(pairing = true, rejected))
    }

    @Test fun gatewayAndNetworkTroubleStayGeneric() {
        assertEquals(RelayFailure.Generic, relayFailure(pairing = true, unreachable))
        assertEquals(RelayFailure.Generic, relayFailure(pairing = true, other))
    }

    @Test fun onlyPairingCanBeReportedAsARejectedCode() {
        assertEquals(RelayFailure.Generic, relayFailure(pairing = false, rejected))
        assertEquals(RelayFailure.Generic, relayFailure(pairing = false, unreachable))
        assertEquals(RelayFailure.Generic, relayFailure(pairing = false, other))
    }

    /** 网关限流时该做的是等一分钟:单独一种原因,不落到让人去查Address", "网络和Pairing code的通用NotesUp。 */
    @Test fun rateLimitedPairingIsItsOwnReason() {
        assertEquals(RelayFailure.PairingRateLimited, relayFailure(pairing = true, RelayGateway.Failure(rateLimited = true)))
    }

    @Test fun rateLimitingIsOnlyReportedWhilePairing() {
        assertEquals(RelayFailure.Generic, relayFailure(pairing = false, RelayGateway.Failure(rateLimited = true)))
    }
}
