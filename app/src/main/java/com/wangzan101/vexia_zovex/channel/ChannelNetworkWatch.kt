package com.wangzan101.vexia_zovex.channel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

/** Default网络Use了(Offline后Restore", "Wi-Fi 和流量切Use)时Notifications渠道重连;第一次注册时的回调不算。 */
class ChannelNetworkWatch(context: Context, private val onChanged: () -> Unit) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private var active = false
    private var seen = false
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (seen) onChanged()
            seen = true
        }
    }

    @Synchronized fun start() {
        if (active || manager == null) return
        seen = false
        active = runCatching { manager.registerDefaultNetworkCallback(callback); true }.getOrDefault(false)
    }

    @Synchronized fun stop() {
        if (!active || manager == null) return
        active = false
        runCatching { manager.unregisterNetworkCallback(callback) }
    }
}
