package com.wangzan101.vexia_zovex.mcp

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 「用 Tailscale」的子进程要知道Current网络:安卓 11 起普通程序读不了网卡列表(netlink 被拦),也None /etc/resolv.conf。
 * 这里从系统读Default网络的网卡", "Address和 DNS,拼成子进程认的 JSON;Default网络or它的Address变了就再交一次。
 */
internal class TailscaleNetwork(context: Context, private val changed: (String) -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var last: String? = null

    /** Now的网络(None网时网卡为空,子进程照样能起,等有网再连)。 */
    fun current(): String = describe(connectivity.activeNetwork?.let { connectivity.getLinkProperties(it) })

    @Synchronized fun start() {
        if (callback != null) return
        val observer = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) = report(describe(lp))
            override fun onLost(network: Network) = report(describe(null))
        }
        runCatching { connectivity.registerDefaultNetworkCallback(observer); callback = observer }
    }

    private fun report(net: String) {
        if (net == last) return
        last = net
        changed(net)
    }

    @Synchronized fun stop() {
        callback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        callback = null; last = null
    }

    companion object {
        fun describe(lp: LinkProperties?): String {
            val name = lp?.interfaceName
            val addrs = lp?.linkAddresses.orEmpty().mapNotNull { a -> a.address.hostAddress?.substringBefore('%')?.let { "$it/${a.prefixLength}" } }
            return buildJsonObject {
                put("ifaces", if (name == null) JsonArray(emptyList()) else buildJsonArray {
                    add(buildJsonObject { put("name", name); put("addrs", JsonArray(addrs.map(::JsonPrimitive))) })
                })
                put("default", name.orEmpty())
                put("dns", JsonArray(lp?.dnsServers.orEmpty().mapNotNull { it.hostAddress?.let(::JsonPrimitive) }))
            }.toString()
        }
    }
}
