package com.wangzan101.vexia_zovex.mcp.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.remote.OAuthClientInfo
import com.wangzan101.vexia_zovex.core.remote.RelayState
import com.wangzan101.vexia_zovex.core.remote.RemoteTransport
import com.wangzan101.vexia_zovex.core.remote.TokenClientInfo
import com.wangzan101.vexia_zovex.core.remote.TokenClients
import com.wangzan101.vexia_zovex.core.remote.TokenKind
import com.wangzan101.vexia_zovex.chat.ConversationSummary
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.chat.ui.conversationTime
import com.wangzan101.vexia_zovex.core.remote.TailscaleNode
import com.wangzan101.vexia_zovex.mcp.McpRuntime
import com.wangzan101.vexia_zovex.mcp.McpServerState
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.RowActions
import com.wangzan101.vexia_zovex.ui.components.ValueTone
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/*
 * 「让 AI 用 Vexia Zovex」各页。别的 AI 都经 MCP 连 Vexia Zovex,路Default是Remote connection(Tailscale),别的路(USB, Wi-Fi, self-hosted gateway)收在「Other ways to connect」。
 * 一层一页:主页顶Up一行是Remote connection(就绪时一行,要处理时Use成Speak明卡),Down面「Connect a new AI」「和 Vexia Zovex 的Conversations」,
 * 再Down面Connected AIs 一个一行(Name后面的Small标签是Connected),点进去是它自己那页;最底Down「Other ways to connect」。
 * 这里只是展示和User动作回调,连法", "鉴权都在 McpRuntime,页面不碰。
 */

/** 页内的几页;主页之外都从主页点进去,Back一层一层回来。 */
internal enum class ConnectPage { Home, Remote, Ai, Conversations, Add, Other, Gateway, Cli }

/** 一份Read only的页面Fast照。 */
internal data class ConnectAiUi(
    val server: McpServerState,
    val usb: Boolean,
    val wifi: Boolean,
    val port: Int,
    val addresses: List<String> = emptyList(),
    /** Down一次Copy要Send去的令牌(CopySetup instructions", "Request headers", "Configuring", "Command line时才算数,Copy完New code)。 */
    val token: String? = null,
    /** Remote用 Tailscale(This phone带了它", "没SwitchSelf-hosted gateway);否则Remote是Self-hosted gateway。 */
    val tailscaleMode: Boolean = true,
    /** 点过「Sign in to Tailscale」", "还没退出。 */
    val tailscaleOn: Boolean = false,
    val tailscale: TailscaleNode.State = TailscaleNode.State.Off,
    val relayPaired: Boolean = false,
    val relayEnabled: Boolean = false,
    val relayState: RelayState = RelayState.Off,
    /** Remote的公网Address(Don’t send结尾斜杠),None yet时为空。 */
    val publicBase: String? = null,
    /** 经Grant接入的 AI(Web版 AI 走Code那一路)。 */
    val clients: List<OAuthClientInfo> = emptyList(),
    /** 凭令牌连进来过的 AI(MCP", "Command line),Last used的在前。 */
    val tokenClients: List<TokenClientInfo> = emptyList(),
    val code: String = " ",
    /** 「和 Vexia Zovex 的Conversations」有几段。 */
    val conversations: Int = 0,
    /** 接入的 AI 交来的Conversations(New的在前),单个 AI 那页按Name挑出它的。 */
    val conversationList: List<ConversationSummary> = emptyList(),
    /** 点开的是哪个 AI([ConnectedAi.key])。 */
    val selected: String? = null,
    /** 「发一段话」Copy的那段Speak明。 */
    val prompt: String = " ",
) {
    /** Connected AIs:经Code的和凭令牌的放一起,Last used的在前。 */
    val ais: List<ConnectedAi> get() = (clients.map {
        ConnectedAi("oauth:${it.id}", it.name, RemoteTransport.Relay, ConnectHow.Code, it.host.takeIf { h -> h.isNotEmpty() }, it.approvedAt, it.lastUsedAt)
    } + tokenClients.map {
        val how = when (it.kind) {
            TokenKind.Usb -> ConnectHow.Usb
            TokenKind.Shared -> ConnectHow.Shared
            TokenKind.Own -> when (it.source) {
                TokenClients.FROM_HEADER -> ConnectHow.Header
                TokenClients.FROM_CONFIG -> ConnectHow.Config
                TokenClients.FROM_CLI -> ConnectHow.Cli
                else -> ConnectHow.Message
            }
        }
        ConnectedAi("token:${it.id}", it.name, it.via, how, null, it.firstAt, it.lastAt)
    }).sortedByDescending { it.lastAt ?: it.firstAt }
    val aiCount: Int get() = clients.size + tokenClients.size
    /** 点开的那个 AI;已Remove时为 null。 */
    val selectedAi: ConnectedAi? get() = selected?.let { k -> ais.firstOrNull { it.key == k } }
    val remoteOn: Boolean get() = if (tailscaleMode) tailscaleOn else relayPaired && relayEnabled
    val remoteReady: Boolean get() = remoteOn && (if (tailscaleMode) tailscale is TailscaleNode.State.Ready else relayState == RelayState.Online)
    /** Remote就绪时别的 AI 连的Address。 */
    val remoteMcp: String? get() = publicBase?.takeIf { remoteReady }?.let { it.trimEnd('/') + "/mcp" }
    val local: Boolean get() = usb || wifi
    private val localFailure: String? get() = (server as? McpServerState.Failed)?.message?.takeIf { local }
    /** 只在身边时的Address:USB 是本机回环(ComputerUp adb forward 过来),Wi-Fi 是第一个Address on this network。 */
    val localMcp: String? get() = when {
        wifi -> addresses.firstOrNull()?.let { McpRuntime.url(it, port) }
        usb -> McpRuntime.url("127.0.0.1", port)
        else -> null
    }
    /** 「填Configuring」用的Address:Remote就绪用Remote,否则开了 Wi-Fi 用Address on this network;USB 要先在ComputerUp转Port,不给。 */
    val configUrl: String? get() = remoteMcp ?: if (wifi) addresses.firstOrNull()?.let { McpRuntime.url(it, port) } else null
    /** 「发一段话」Copy出去的Speak明里有NoneAddress:Remote就绪时才有;没开Remote时只有令牌(McpScreen 拼Speak明用的是同一个条件)。 */
    val setupMessageHasAddress: Boolean get() = remoteMcp != null

    /** 主页顶Up那张卡Speak什么。 */
    val hero: ConnectHero get() {
        val ts = tailscale
        return when {
            remoteReady -> ConnectHero.Ready(remoteMcp!!, (ts as? TailscaleNode.State.Ready)?.user.takeIf { tailscaleMode })
            remoteOn && tailscaleMode -> when (ts) {
                is TailscaleNode.State.Login -> ConnectHero.Login(ts.url)
                is TailscaleNode.State.Funnel -> ConnectHero.Funnel(ts.user, ts.url)
                is TailscaleNode.State.Failed -> ConnectHero.TailscaleFailed
                else -> ConnectHero.Starting
            }
            remoteOn -> ConnectHero.Gateway(relayState)
            localFailure != null -> ConnectHero.LocalFailed(localFailure!!)
            local -> ConnectHero.Local(localMcp.takeIf { server is McpServerState.Listening })
            else -> ConnectHero.Off
        }
    }
}

/** 怎么接进来的:Code", "Copy的Setup instructions / Request headers / Configuring / Command line令牌", "Old shared token", "USB cable。 */
internal enum class ConnectHow { Code, Message, Header, Config, Cli, Shared, Usb }

/** 「Connected AIs」里的一个。[key] 是 `oauth:编号` or `token:编号`;[name] 是它报的Name(凭令牌的没报时为空)。 */
internal data class ConnectedAi(
    val key: String, val name: String, val via: RemoteTransport, val how: ConnectHow, val host: String?,
    val firstAt: Long, val lastAt: Long?,
) {
    /** 经USB cable的拔线就断,不在这Remove;别的都能单个Remove。 */
    val removable: Boolean get() = how != ConnectHow.Usb
}

internal sealed interface ConnectHero {
    /** Remote就绪;[user] 是 Tailscale Account(用Self-hosted gateway时为空)。 */
    data class Ready(val address: String, val user: String?) : ConnectHero
    data object Starting : ConnectHero
    data class Login(val url: String) : ConnectHero
    data class Funnel(val user: String, val url: String) : ConnectHero
    data object TailscaleFailed : ConnectHero
    /** 用Self-hosted gateway", "开着但还没连Up。 */
    data class Gateway(val state: RelayState) : ConnectHero
    /** Remote没开,只开了 USB or Wi-Fi;Address为空时还在开。 */
    data class Local(val address: String?) : ConnectHero
    data class LocalFailed(val message: String) : ConnectHero
    data object Off : ConnectHero
}

/** 页面Up的User动作。 */
internal class ConnectActions(
    val go: (ConnectPage) -> Unit = {},
    val home: () -> Unit = {},
    val copy: (String) -> Unit = {},
    val openUrl: (String) -> Unit = {},
    val startTailscale: () -> Unit = {},
    val cancelTailscale: () -> Unit = {},
    val logoutTailscale: () -> Unit = {},
    val usb: (Boolean) -> Unit = {},
    val wifi: (Boolean) -> Unit = {},
    val fixPort: () -> Unit = {},
    val copyConfig: () -> Unit = {},
    /** 刚把带令牌的东西Copy出去了:把那个令牌Remember来([TokenClients] 的Source),New codeNew的备着。 */
    val issue: (String) -> Unit = {},
    val newCode: () -> Unit = {},
    val openAi: (String) -> Unit = {},
    /** Remove一个 AI([ConnectedAi.key])。 */
    val removeAi: (String) -> Unit = {},
    val openConversation: ((String) -> Unit)? = null,
    val openDocs: () -> Unit = {},
)

/** 页Title。 */
@Composable
internal fun ConnectPage.title(): String = stringResource(when (this) {
    ConnectPage.Home -> R.string.mcp_title
    ConnectPage.Remote -> R.string.mcp_relay_row
    ConnectPage.Ai -> R.string.connect_ais
    ConnectPage.Conversations -> R.string.mcp_external_title
    ConnectPage.Add -> R.string.connect_add
    ConnectPage.Other -> R.string.connect_other
    ConnectPage.Gateway -> R.string.connect_gateway
    ConnectPage.Cli -> R.string.connect_cli
})

// ---- 主页 ----

@Composable
internal fun ColumnScope.ConnectHome(ui: ConnectAiUi, a: ConnectActions, busy: Boolean = false, now: Long = System.currentTimeMillis()) {
    Hero(ui, a, busy)
    val ais = ui.ais
    // 还没开OK(Sign in", "开公网这几步)又None AI 时,整页只有Up面那张Steer卡
    val setup = ui.hero.let { it is ConnectHero.Off || it is ConnectHero.Login || it is ConnectHero.Funnel || it is ConnectHero.Starting }
    if (!setup || ais.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        GroupCard {
            ListRow(VexiaZovexIcons.Plus, stringResource(R.string.connect_add), stringResource(R.string.connect_add_sub), first = true,
                onClick = { a.go(ConnectPage.Add) }, modifier = Modifier.testTag("connect-add")) { RowChevron() }
        }
        if (ais.isNotEmpty() || ui.conversations > 0) {
            Spacer(Modifier.height(12.dp))
            GroupCard {
                ListRow(VexiaZovexIcons.ListChecks, stringResource(R.string.mcp_external_title), first = true,
                    onClick = { a.go(ConnectPage.Conversations) }, modifier = Modifier.testTag("external-conversations-open")) {
                    if (ui.conversations > 0) RowValue(stringResource(R.string.mcp_external_count, ui.conversations))
                    RowChevron()
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        GroupLabel(stringResource(R.string.connect_ais))
        GroupCard(Modifier.testTag("connect-ais")) {
            if (ais.isEmpty()) ListRow(null, stringResource(R.string.connect_ais_empty), first = true)
            ais.forEachIndexed { i, ai ->
                val time = ai.lastAt?.let { stringResource(R.string.relay_web_used, ago(it, now)) }
                    ?: stringResource(R.string.relay_web_approved, ago(ai.firstAt, now))
                ListRow(null, aiLabel(ai), time, first = i == 0, titleMaxLines = 1, titleTag = viaTag(ai.via),
                    onClick = { a.openAi(ai.key) }, modifier = Modifier.testTag("connect-ai-$i")) { RowChevron() }
            }
        }
        if (ais.isNotEmpty()) FooterNote(stringResource(R.string.connect_ais_foot))
    }
    Spacer(Modifier.height(12.dp))
    GroupCard {
        ListRow(VexiaZovexIcons.Link, stringResource(R.string.connect_other), stringResource(R.string.connect_other_sub), first = true,
            onClick = { a.go(ConnectPage.Other) }, modifier = Modifier.testTag("connect-other")) { RowChevron() }
    }
}

/** 多久以前:一分钟以内写「just now」,不写「0 分钟前」。 */
@Composable
private fun ago(t: Long, now: Long): String =
    if (now - t < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.connect_just_now)
    else DateUtils.getRelativeTimeSpanString(t, now, DateUtils.MINUTE_IN_MILLIS).toString()

/** Name后面的Small标签:经哪条路接进来的。 */
@Composable
private fun viaTag(via: RemoteTransport): String = when (via) {
    RemoteTransport.Relay -> stringResource(R.string.connect_tag_remote)
    RemoteTransport.Network -> "Wi-Fi"
    RemoteTransport.Usb -> "USB"
}

/** 列表和单个 AI 那页的Title:经Code的用它登记的Name,凭令牌的把报的NameUse成人认得的写法,没报的写「Unnamed AI」。 */
@Composable
internal fun aiLabel(ai: ConnectedAi): String = when {
    ai.how == ConnectHow.Code -> ai.name
    ai.name.isEmpty() -> stringResource(R.string.connect_unnamed)
    else -> clientLabel(ai.name)
}

@Composable
private fun Hero(ui: ConnectAiUi, a: ConnectActions, busy: Boolean) {
    val h = ui.hero
    val open = if (ui.tailscaleMode) a.startTailscale else ({ a.go(ConnectPage.Gateway) })
    GroupCard(Modifier.testTag("connect-hero")) {
        when (h) {
            // 就绪时只要一行:Address在「Connect a new AI」里拿,Account", "退出在点进去的那页
            is ConnectHero.Ready -> ListRow(VexiaZovexIcons.Globe, stringResource(R.string.mcp_relay_row), first = true, tone = TileTone.Ok,
                onClick = { a.go(if (ui.tailscaleMode) ConnectPage.Remote else ConnectPage.Gateway) },
                modifier = Modifier.testTag("connect-remote")) {
                RowValue(stringResource(R.string.connect_ready_value), ValueTone.Ok)
                RowChevron()
            }
            is ConnectHero.Login -> {
                ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_login_title), first = true, tone = TileTone.Warn)
                HeroBody(stringResource(R.string.ts_login_sub)) {
                    VexiaZovexButton(stringResource(R.string.ts_login), { a.openUrl(h.url) }, Modifier.fillMaxWidth().testTag("ts-login"))
                    Cancel(busy, a.cancelTailscale)
                }
            }
            is ConnectHero.Funnel -> {
                ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_funnel_pending), first = true, tone = TileTone.Warn)
                HeroBody(stringResource(R.string.ts_funnel_body, h.user)) {
                    if (h.url.isNotEmpty()) VexiaZovexButton(stringResource(R.string.ts_funnel), { a.openUrl(h.url) }, Modifier.fillMaxWidth().testTag("ts-funnel"))
                }
            }
            ConnectHero.Starting -> {
                ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_starting), first = true)
                HeroBody { Cancel(busy, a.cancelTailscale) }
            }
            ConnectHero.TailscaleFailed -> {
                ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_failed), stringResource(R.string.connect_down_body), first = true, tone = TileTone.Bad,
                    onClick = { a.go(ConnectPage.Remote) }, modifier = Modifier.testTag("connect-remote")) { RowChevron() }
            }
            is ConnectHero.Gateway -> {
                ListRow(VexiaZovexIcons.Globe, stringResource(relayStatus(h.state)), first = true,
                    tone = if (h.state == RelayState.Unauthorized || h.state == RelayState.Incompatible) TileTone.Bad else TileTone.Neutral,
                    onClick = { a.go(ConnectPage.Gateway) }, modifier = Modifier.testTag("connect-remote")) { RowChevron() }
            }
            is ConnectHero.LocalFailed -> {
                ListRow(VexiaZovexIcons.Exclaim, stringResource(R.string.mcp_failed, h.message), first = true, tone = TileTone.Bad) {
                    Pill(stringResource(R.string.mcp_change_port), a.fixPort, "connect-fix-port")
                }
            }
            is ConnectHero.Local -> ListRow(VexiaZovexIcons.Usb, stringResource(if (h.address == null) R.string.mcp_starting else R.string.connect_local_title),
                stringResource(R.string.connect_local_hint), first = true) {
                Pill(stringResource(R.string.connect_go_open), open, "connect-open-remote", enabled = !busy)
            }
            ConnectHero.Off -> {
                ListRow(VexiaZovexIcons.Globe, stringResource(R.string.connect_intro_title), first = true)
                HeroBody(stringResource(if (ui.tailscaleMode) R.string.connect_intro_body else R.string.connect_intro_body_gateway)) {
                    if (ui.tailscaleMode) VexiaZovexButton(stringResource(R.string.ts_login_title), a.startTailscale,
                        Modifier.fillMaxWidth().testTag("ts-start"), enabled = !busy)
                    else VexiaZovexButton(stringResource(R.string.connect_setup_remote), { a.go(ConnectPage.Gateway) },
                        Modifier.fillMaxWidth().testTag("connect-setup-gateway"))
                }
            }
        }
    }
}

private fun relayStatus(state: RelayState): Int = when (state) {
    RelayState.Online -> R.string.relay_online
    RelayState.Unauthorized -> R.string.relay_unauthorized
    RelayState.Incompatible -> R.string.relay_incompatible
    RelayState.Offline -> R.string.relay_offline
    else -> R.string.relay_connecting
}

@Composable
private fun HeroBody(text: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (text != null) Text(text, style = VexiaZovexType.Body, color = VexiaZovexTheme.colors.ink2)
        content()
    }
}

@Composable
private fun Cancel(busy: Boolean, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        VexiaZovexButton(stringResource(R.string.ts_cancel), onCancel, kind = ButtonKind.Text, size = ButtonSize.Small, enabled = !busy,
            modifier = Modifier.testTag("ts-cancel"))
    }
}

/** 行Right边的灰胶囊:点了做一件事(Copy", "New code", "Turn on)。整个「让 AI 用 Vexia Zovex」只用这一种按钮Look。 */
@Composable
private fun Pill(text: String, onClick: () -> Unit, tag: String? = null, enabled: Boolean = true) {
    VexiaZovexButton(text, onClick, kind = ButtonKind.Tonal, size = ButtonSize.Small, enabled = enabled,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier)
}

/** 会断开Connection的动作:红字。 */
@Composable
private fun Danger(text: String, onClick: () -> Unit, tag: String? = null) {
    Text(text, (if (tag != null) Modifier.testTag(tag) else Modifier).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
        .padding(horizontal = 6.dp, vertical = 6.dp), style = VexiaZovexType.Body, color = VexiaZovexTheme.colors.bad)
}

/** 一行:可选的Title,Down面一个等宽的Value(Address", "令牌),Right边「Copy」。 */
@Composable
private fun ValueRow(title: String?, value: String, copy: (String) -> Unit, shown: String = value, tag: String? = null,
                     copyTag: String? = tag?.let { "$it-action" }, enabled: Boolean = true, more: @Composable () -> Unit = {}) {
    val c = VexiaZovexTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            if (title != null) Text(title, style = VexiaZovexType.Body, color = c.ink)
            Text(shown, if (tag != null) Modifier.testTag(tag) else Modifier, style = VexiaZovexType.Hint, color = c.ink2,
                fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.mcp_copy), { copy(value) }, copyTag, enabled)
            more()
        }
    }
}

/** 编号的一步:Left边Circle里的数,做什么,Down面是要用的Value,Right边一个胶囊。不是第一步时Up面一条从Text处From的细线。 */
@Composable
private fun StepRow(n: String?, title: String, first: Boolean = false, value: (@Composable () -> Unit)? = null, action: @Composable () -> Unit) {
    val c = VexiaZovexTheme.colors
    Column {
        if (!first) Box(Modifier.fillMaxWidth().padding(start = if (n != null) 48.dp else 16.dp).height(0.5.dp).background(c.hair))
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            // None序号时不留序号位:接法里要Copy的几样不分先后
            if (n != null) Box(Modifier.padding(end = 12.dp).size(20.dp).border(1.dp, c.ink3.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
                Text(n, style = VexiaZovexType.Hint.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = c.ink2)
            }
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = VexiaZovexType.Body, color = c.ink)
                value?.invoke()
            }
            action()
        }
    }
}

@Composable
private fun Mono(text: String, tag: String? = null) {
    Text(text, if (tag != null) Modifier.testTag(tag) else Modifier, style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink2,
        fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private fun masked(token: String) = token.take(6) + "…" + token.takeLast(4)

// ---- Remote connection(Tailscale) ----

@Composable
internal fun ColumnScope.ConnectRemote(ui: ConnectAiUi, a: ConnectActions, busy: Boolean = false) {
    var confirm by remember { mutableStateOf(false) }
    val ts = ui.tailscale
    GroupCard {
        when (ts) {
            is TailscaleNode.State.Ready -> {
                ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_ready_title), stringResource(R.string.ts_ready_sub, ts.user), first = true, tone = TileTone.Ok)
                ListRow(null, stringResource(R.string.connect_mcp_address)) { Mono("${ts.url}/mcp", "ts-address") }
            }
            is TailscaleNode.State.Failed -> ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_failed), first = true, tone = TileTone.Bad)
            is TailscaleNode.State.Funnel -> ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_wait_funnel, ts.user), first = true, tone = TileTone.Warn)
            else -> ListRow(VexiaZovexIcons.Globe, stringResource(R.string.ts_starting), first = true)
        }
    }
    if (ui.tailscaleOn) {
        Spacer(Modifier.height(12.dp))
        GroupCard {
            ListRow(null, stringResource(R.string.ts_logout), first = true, titleColor = VexiaZovexTheme.colors.bad,
                onClick = if (busy) null else ({ confirm = true }), modifier = Modifier.testTag("ts-logout"))
        }
        FooterNote(stringResource(R.string.ts_logout_sub))
    }
    if (confirm) VexiaZovexDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.ts_logout)) }, text = { Text(stringResource(R.string.ts_logout_body)) },
        confirmButton = { TextButton({ confirm = false; a.logoutTailscale() }) { Text(stringResource(R.string.ts_logout)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } })
}

// ---- 一个 AI ----

/** 它是谁", "Set up with", "交来的Conversations,最Down面Remove。用以前共用令牌的,Remove会连着别的一起断开,先问一句。 */
@Composable
internal fun ColumnScope.ConnectAiDetail(ui: ConnectAiUi, a: ConnectActions, now: Long = System.currentTimeMillis()) {
    val context = LocalContext.current
    val ai = ui.selectedAi ?: run { ListRow(null, stringResource(R.string.connect_ai_gone), first = true); return }
    var confirm by remember { mutableStateOf(false) }
    val date = { t: Long -> DateUtils.formatDateTime(context, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH) }
    GroupCard(Modifier.testTag("connect-ai-info")) {
        ListRow(null, stringResource(R.string.connect_ai_via), first = true) { RowValue(stringResource(when (ai.via) {
            RemoteTransport.Usb -> R.string.connect_via_usb
            RemoteTransport.Network -> R.string.connect_via_wifi
            RemoteTransport.Relay -> R.string.connect_via_remote
        })) }
        ListRow(null, stringResource(R.string.connect_ai_how)) { RowValue(stringResource(when (ai.how) {
            ConnectHow.Code -> R.string.connect_how_code
            ConnectHow.Message -> R.string.connect_how_message
            ConnectHow.Header -> R.string.connect_how_header
            ConnectHow.Config -> R.string.connect_how_config
            ConnectHow.Cli -> R.string.connect_how_cli
            ConnectHow.Shared -> R.string.connect_how_shared
            ConnectHow.Usb -> R.string.connect_how_usb
        })) }
        ai.host?.let { ListRow(null, stringResource(R.string.connect_ai_from)) { RowValue(it) } }
        ListRow(null, stringResource(R.string.connect_ai_first)) { RowValue(date(ai.firstAt)) }
        ai.lastAt?.let { ListRow(null, stringResource(R.string.connect_ai_last)) {
            RowValue(ago(it, now))
        } }
    }
    val mine = ui.conversationList.filter { it.belongsTo(ai) }
    Spacer(Modifier.height(8.dp))
    GroupLabel(stringResource(R.string.connect_ai_convs))
    GroupCard(Modifier.testTag("connect-ai-convs")) {
        if (mine.isEmpty()) ListRow(null, stringResource(R.string.connect_ai_no_convs), first = true)
        mine.forEachIndexed { i, c ->
            ListRow(null, ChatCopy.plainTitle(c.title), c.updatedAt.takeIf { it != 0L }?.let { conversationTime(it, now) },
                first = i == 0, titleMaxLines = 1, onClick = a.openConversation?.let { open -> { open(c.id) } },
                modifier = Modifier.testTag("connect-ai-conv-$i"))
        }
    }
    Spacer(Modifier.height(12.dp))
    if (ai.removable) {
        // 用以前共用令牌的不止它一个时,先Speak清会一起断开
        val sharing = if (ai.how == ConnectHow.Shared) ui.ais.filter { it.how == ConnectHow.Shared && it.key != ai.key } else emptyList()
        val label = aiLabel(ai)
        GroupCard {
            ListRow(null, stringResource(R.string.connect_ai_remove, label), first = true, titleColor = VexiaZovexTheme.colors.bad,
                onClick = { if (sharing.isEmpty()) a.removeAi(ai.key) else confirm = true }, modifier = Modifier.testTag("connect-ai-remove"))
        }
        FooterNote(stringResource(R.string.connect_remove_foot))
        if (confirm) {
            val others = sharing.map { aiLabel(it) }.joinToString(stringResource(R.string.connect_list_sep))
            VexiaZovexDialog(onDismissRequest = { confirm = false },
                title = { Text(stringResource(R.string.connect_ai_remove, label)) },
                text = { Text(stringResource(R.string.connect_shared_body, others)) },
                confirmButton = { TextButton({ confirm = false; a.removeAi(ai.key) }) { Text(stringResource(R.string.relay_web_remove)) } },
                dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } })
        }
    } else FooterNote(stringResource(R.string.connect_usb_unplug))
}

/** 这段Conversations是不是这个 AI 交来的:按它报的Name对(经Code的按登记名);Command line开的Conversations(`mcp-` 开头)归「Command line」。 */
private fun ConversationSummary.belongsTo(ai: ConnectedAi): Boolean {
    val v = via?.takeIf { it.isNotBlank() }
    if (v == null) return ai.name == "vexia_zovex-cli" && origin == ConversationSummary.Origin.Computer
    return if (ai.how == ConnectHow.Code) v == ai.name else ai.name.isNotEmpty() && TokenClients.normalize(v) == ai.name
}

// ---- Connect a new AI ----

/** 客户端报的NameUse成人认得的写法;不认识的原样Show。 */
@Composable
private fun clientLabel(raw: String): String = when (raw.lowercase()) {
    "vexia_zovex-cli" -> stringResource(R.string.connect_client_cli)
    "claude-code" -> "Claude Code"
    "codex", "codex-mcp-client" -> "Codex"
    "cursor", "cursor-vscode" -> "Cursor"
    else -> raw
}

/**
 * Connect a new AI:顶Up一段话Speak能接哪些 AI,Down面三种接法三选一(不按产品分:同一个 AI 往往几种都行),按用得多少排:
 * Enter the address and token", "只填URL加Code", "发一段Setup instructions。块与块之间写「or」,Title前是图标不是序号,读起来不是三步。
 */
@Composable
internal fun ColumnScope.ConnectAdd(ui: ConnectAiUi, a: ConnectActions) {
    val c = VexiaZovexTheme.colors
    Text(stringResource(R.string.connect_add_intro), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp),
        style = VexiaZovexType.Hint, color = c.ink2)
    val mcp = ui.remoteMcp
    Way(VexiaZovexIcons.Key, stringResource(R.string.connect_way_header), "connect-way-config") {
        val url = ui.configUrl
        val token = ui.token
        if (url != null && token != null) {
            StepRow(null, stringResource(R.string.connect_step_server_url), first = true, value = { Mono(url) }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy(url) }, "connect-server-url-action")
            }
            StepRow(null, stringResource(R.string.connect_step_header_name), value = { Mono(HEADER) }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy(HEADER) }, "connect-header-name-action")
            }
            StepRow(null, stringResource(R.string.connect_step_header_value), value = { Mono("Bearer " + masked(token)) }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy("Bearer $token"); a.issue(TokenClients.FROM_HEADER) }, "connect-header-value-action")
            }
            OrSeparator(stringResource(R.string.connect_or_config))
            ListRow(null, stringResource(R.string.connect_way_config_field), stringResource(R.string.connect_config_has_all), first = true) {
                Pill(stringResource(R.string.mcp_copy), a.copyConfig, "connect-copy-config-action")
            }
        } else NeedRemote(a)
    }
    WayOr()
    Way(VexiaZovexIcons.Link, stringResource(R.string.connect_way_url), "connect-way-url") {
        if (mcp != null) {
            StepRow(null, stringResource(R.string.connect_step_url), first = true, value = { Mono(mcp, "connect-web-address") }) {
                Pill(stringResource(R.string.mcp_copy), { a.copy(mcp) }, "connect-web-address-action")
            }
            StepRow(null, stringResource(R.string.connect_step_code), value = {
                Text(ui.code.chunked(3).joinToString(" "), Modifier.testTag("relay-web-code"),
                    style = VexiaZovexType.Title.copy(fontSize = 20.sp, letterSpacing = 3.sp), color = c.ink)
            }) { Pill(stringResource(R.string.relay_web_new_code), a.newCode, "relay-web-code-action") }
        } else NeedRemote(a)
    }
    WayOr()
    Way(VexiaZovexIcons.Message, stringResource(R.string.connect_way_text), "connect-way-text") {
        StepRow(null, stringResource(R.string.connect_step_message), first = true, value = {
            Text(stringResource(if (ui.setupMessageHasAddress) R.string.connect_text_has_token else R.string.connect_text_token_only),
                style = VexiaZovexType.Hint, color = c.ink3)
        }) { Pill(stringResource(R.string.mcp_copy), { a.copy(ui.prompt); a.issue(TokenClients.FROM_MESSAGE) }, "computer-copy-ai-action") }
    }
}

/** 两种接法之间的「or」:Use一种接法,不是Next。 */
@Composable
private fun WayOr() {
    Text(stringResource(R.string.connect_or), Modifier.fillMaxWidth().padding(bottom = 8.dp), style = VexiaZovexType.Hint,
        color = VexiaZovexTheme.colors.ink3, textAlign = TextAlign.Center)
}

/** 别的 AI 填的Request headers名:和 MCP config里的一样。 */
private const val HEADER = "Authorization"

/** 「or者」:一段空白,一条Medium间写字的细线,Down面是另一种用法,不像Next。 */
@Composable
private fun OrSeparator(text: String) {
    val c = VexiaZovexTheme.colors
    Box(Modifier.fillMaxWidth().height(6.dp).background(c.fill))
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(0.5.dp).background(c.hair))
        Text(text, Modifier.padding(horizontal = 10.dp), style = VexiaZovexType.Hint, color = c.ink3)
        Box(Modifier.weight(1f).height(0.5.dp).background(c.hair))
    }
}

@Composable
private fun NeedRemote(a: ConnectActions) {
    StepRow("!", stringResource(R.string.connect_need_remote), first = true) { Pill(stringResource(R.string.connect_go_open), a.home) }
}

/** 一种接法:图标和接法名(要You做什么),Down面每样要Copy的一行。 */
@Composable
private fun Way(icon: ImageVector, title: String, tag: String, content: @Composable ColumnScope.() -> Unit) {
    val c = VexiaZovexTheme.colors
    GroupCard(Modifier.testTag(tag)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 15.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = c.ink2)
            Text(title, Modifier.padding(start = 10.dp), style = VexiaZovexType.BodyStrong, color = c.ink)
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hair))
        content()
    }
}

// ---- Other ways to connect ----

@Composable
internal fun ColumnScope.ConnectOther(ui: ConnectAiUi, a: ConnectActions) {
    GroupLabel(stringResource(R.string.connect_near_group))
    GroupCard(note = if (ui.wifi) stringResource(R.string.mcp_wifi_foot) else null) {
        ListRow(VexiaZovexIcons.Usb, stringResource(R.string.mcp_usb_title), stringResource(R.string.mcp_usb_sub), first = true,
            onClick = { a.usb(!ui.usb) }) { VexiaZovexSwitch(ui.usb, a.usb, Modifier.testTag("mcp-usb")) }
        ListRow(VexiaZovexIcons.Wifi, stringResource(R.string.mcp_network_title), stringResource(R.string.mcp_wifi_sub),
            onClick = { a.wifi(!ui.wifi) }) { VexiaZovexSwitch(ui.wifi, a.wifi, Modifier.testTag("mcp-enabled")) }
        (ui.server as? McpServerState.Failed)?.takeIf { ui.local }?.let { f ->
            ListRow(VexiaZovexIcons.Exclaim, stringResource(R.string.mcp_failed, f.message), tone = TileTone.Bad) {
                Pill(stringResource(R.string.mcp_change_port), a.fixPort)
            }
        }
        // 开了 Wi-Fi:Address on this network列在开关Down面,TappingCopy
        if (ui.wifi) {
            if (ui.addresses.isEmpty()) ListRow(VexiaZovexIcons.Link, stringResource(R.string.mcp_no_address))
            ui.addresses.forEach { address ->
                ValueRow(stringResource(R.string.connect_local_address), "http://$address:${ui.port}", a.copy, tag = "computer-address")
            }
        }
    }
    GroupLabel(stringResource(R.string.connect_far_group))
    GroupCard {
        ListRow(VexiaZovexIcons.Cloud, stringResource(R.string.connect_gateway), stringResource(R.string.connect_gateway_sub), first = true,
            onClick = { a.go(ConnectPage.Gateway) }, modifier = Modifier.testTag("connect-gateway")) {
            if (!ui.tailscaleMode && ui.relayPaired) RowValue(stringResource(R.string.connect_in_use))
            RowChevron()
        }
    }
    Spacer(Modifier.height(12.dp))
    GroupCard {
        ListRow(VexiaZovexIcons.Terminal, stringResource(R.string.connect_cli), stringResource(R.string.connect_cli_sub), first = true,
            onClick = { a.go(ConnectPage.Cli) }, modifier = Modifier.testTag("connect-cli")) { RowChevron() }
    }
}

// ---- Command line and Skill ----

@Composable
internal fun ColumnScope.ConnectCli(ui: ConnectAiUi, a: ConnectActions) {
    GroupCard {
        ValueRow(stringResource(R.string.mcp_token), ui.token.orEmpty(), { a.copy(it); a.issue(TokenClients.FROM_CLI) },
            shown = ui.token?.let(::masked) ?: "…", copyTag = "connect-cli-token", enabled = ui.token != null)
        ListRow(null, stringResource(R.string.connect_cli_docs), onClick = a.openDocs,
            modifier = Modifier.testTag("computer-manual")) { RowChevron() }
    }
    FooterNote(stringResource(R.string.connect_cli_body))
}
