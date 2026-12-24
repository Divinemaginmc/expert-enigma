package com.wangzan101.vexia_zovex.cap.phone.shell.adb

import org.junit.Assert.assertEquals
import org.junit.Test

class AdbPairingNameTest {
    private val appId = "com.wangzan101.vexia_zovex"

    @Test
    fun defaultPackageKeepsOriginalName() {
        assertEquals("vexia_zovex@Pixel 8", adbPairingName(appId, "Pixel 8"))
        assertEquals("vexia_zovex@", adbPairingName(appId, ""))
    }

    @Test
    fun sideBySideInstallsIncludeThePackageSuffix() {
        assertEquals("vexia_zovex-dev@Pixel 8", adbPairingName("$appId.dev", "Pixel 8"))
        assertEquals("vexia_zovex-logs@Pixel 8", adbPairingName("$appId.logs", "Pixel 8"))
        assertEquals("vexia_zovex-qa.beta@Pixel 8", adbPairingName("$appId.qa.beta", "Pixel 8"))
        assertEquals("vexia_zovex-dev@", adbPairingName("$appId.dev", ""))
    }
}
