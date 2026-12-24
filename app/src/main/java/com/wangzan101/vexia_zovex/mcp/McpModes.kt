package com.wangzan101.vexia_zovex.mcp

import com.wangzan101.vexia_zovex.settings.McpSettings
import com.wangzan101.vexia_zovex.settings.McpUsbSettings
import com.wangzan101.vexia_zovex.settings.RelaySettings

/**
 * 局域网和 USB 共用的本地监Listen:局域网开着就绑所有网卡,只有 USB 开着就只绑回环。
 * Remote网关用独立的出站通道,不Change变本地监Listen范围;三个开关各管各的,Notifications「Turn off」会一起Turn off。
 * 不碰安卓API type,在ComputerUp测。
 */
object McpModes {
    /** Computer经 adb Open USB 方式(`am start-foreground-service -a`)。 */
    const val ACTION_USB_ON = "com.wangzan101.vexia_zovex.mcp.USB_ON"
    /** Computer经 adb 关掉 USB 方式。 */
    const val ACTION_USB_OFF = "com.wangzan101.vexia_zovex.mcp.USB_OFF"
    /** NotificationsUp的「Turn off」:本地监Listen和Remote通道都关。 */
    const val ACTION_TURN_OFF = "com.wangzan101.vexia_zovex.mcp.TURN_OFF"

    enum class Listen { Off, LoopbackOnly, PrivateNetworks }

    fun listen(network: Boolean, usb: Boolean): Listen = when {
        network -> Listen.PrivateNetworks
        usb -> Listen.LoopbackOnly
        else -> Listen.Off
    }

    /** Server收到的动作Change哪个开关;别的动作(含None动作)不Change,只按开关现状来。 */
    fun apply(action: String?, network: McpSettings, usb: McpUsbSettings, relay: RelaySettings? = null,
        tailscale: com.wangzan101.vexia_zovex.settings.TailscaleSettings? = null) {
        when (action) {
            ACTION_USB_ON -> usb.enable()
            ACTION_USB_OFF -> usb.disable()
            ACTION_TURN_OFF -> {
                try { network.setEnabled(false) }
                finally { try { usb.disable() } finally { try { relay?.setEnabled(false) } finally { if (tailscale?.config?.value?.on == true) tailscale.setEnabled(false) } } }
            }
        }
    }
}
