package com.wangzan101.vexia_zovex.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.wangzan101.vexia_zovex.ui.components.DetailNote
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.web.WebProxy
import com.wangzan101.vexia_zovex.core.net.ProxyAddress
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.NetProxyStore
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/**
 * Settings › Network proxy 的文案(纯函数,便于Test)。Address只写协议", "主机", "Port,Don’t sendAccountPassword(这一行随时看得到)。
 * 只在Settings首页这一处Change;Files与计算环境页那一行只是引过来看。
 */
object NetProxyCopy {
    val TITLE: String get() = tr(R.string.net_proxy)
    val SUMMARY: String get() = tr(R.string.net_proxy_summary)
    val HINT: String get() = tr(R.string.net_proxy_hint)
    val INVALID: String get() = tr(R.string.net_proxy_invalid)

    /** Advanced那一行Right边:没设写「Not set」,设了写Address。 */
    fun value(proxy: String): String = NetProxyStore.display(proxy).ifEmpty { tr(R.string.settings_not_set) }

    /**
     * 那一行Down面的Speak明:平时不写;只给容器用的写法", "Browser用不Up时照实Speak。
     * [browser] 为空表示还没查出Browser这边的情况。
     */
    fun subtitle(proxy: String, browser: WebProxy.Mode?): String? {
        val address = ProxyAddress.parse(proxy)
        return when {
            address != null && !address.forApp -> tr(R.string.net_proxy_container_only)
            browser == WebProxy.Mode.Unsupported -> tr(R.string.net_proxy_browser_unsupported)
            browser == WebProxy.Mode.SocksWithCredentials -> tr(R.string.net_proxy_browser_socks_auth)
            else -> null
        }
    }
}

/** ChangeNetwork proxy:一个Input框,空着表示None;写得不对时就地Speak怎么写,不存。 */
@Composable
fun NetProxyDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val ok = NetProxyStore.valid(text)
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(NetProxyCopy.TITLE) },
        text = {
            Column {
                DetailNote(NetProxyCopy.SUMMARY, NetProxyCopy.HINT, Modifier.padding(bottom = 4.dp))
                VexiaZovexTextField(
                    text, { text = it }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("net-proxy-input"),
                    singleLine = true, isError = !ok, placeholder = { Text("http://127.0.0.1:7890") },
                )
                if (!ok) Text(NetProxyCopy.INVALID, Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.bad)
            }
        },
        confirmButton = { TextButton({ onSave(text) }, enabled = ok) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
