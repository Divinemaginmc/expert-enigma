package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.ui.components.DirectionalIcon
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile
import com.wangzan101.vexia_zovex.task.ConfirmationCopy
import com.wangzan101.vexia_zovex.takeover.Takeover
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexCard
import com.wangzan101.vexia_zovex.ui.components.cardSurface
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.viewer.FileViewer
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.voice.VoicePlayback
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.settings.ui.StatusCopy
import com.wangzan101.vexia_zovex.ui.MarkdownText

/**
 * 要You动手的几张卡片(接管", "Approve一次", "Pause)Up按钮落到哪件任务:Chat页自己的一问一答用 [of],
 * 正On it的一件事(按它的编号)由主Chat的问题卡给,点了只作用于那一件。
 */
internal class NeedOps(
    val cancel: () -> Unit, val resume: () -> Unit, val takeOver: () -> Unit, val handBack: () -> Unit,
    val finishedMyself: () -> Unit, val skip: () -> Unit, val approve: (Int) -> Unit, val decline: (Int) -> Unit,
    val approveForTask: (Int) -> Unit = approve,
) {
    companion object {
        fun of(vm: ChatViewModel) = NeedOps(vm::cancel, vm::resume, vm::takeOver, vm::handBack, vm::finishedMyself, vm::skip, vm::approve, vm::decline,
            vm::approveForTask)
    }
}

/** 接管", "Approve一次", "Pause这三张卡片;[title] 给了就盖过DefaultTitle(主Chat的问题卡带Up这件事的Name)。其余Status不画。 */
@Composable
internal fun NeedStatusCard(status: ExchangeStatus, stage: Takeover.Stage, ops: NeedOps, title: String? = null) {
    when (status) {
        is ExchangeStatus.NeedsTakeover -> {
            val label = takeoverReasonLabel(status.reason)
            val heading = title ?: if (label != null) stringResource(R.string.takeover_title_reason, stringResource(label)) else stringResource(R.string.takeover_title)
            val handedOver = stage == Takeover.Stage.HandedOver
            val text = if (handedOver) stringResource(R.string.takeover_handed_over_hint) else status.message
            // Pay的商品", "金额", "Address单独成行:这张卡片就是Pay前的确认
            val body = listOfNotNull(text, StatusCopy.paymentLines(status.item, status.amount, status.address)).joinToString("\n")
            NeedCard(heading, body, footer = { TextLink(stringResource(R.string.action_cancel_task), ops.cancel) }) {
                if (handedOver) {
                    CardButton(stringResource(R.string.action_finished_myself), onClick = ops.finishedMyself)
                    CardButton(stringResource(R.string.action_hand_back), primary = true, onClick = ops.handBack)
                } else {
                    CardButton(stringResource(R.string.action_skip), onClick = ops.skip)
                    CardButton(stringResource(R.string.action_take_over), primary = true, onClick = ops.takeOver)
                }
            }
        }
        // 花钱的Actions每次Approve just this once;其余([ExchangeStatus.NeedsConfirmation.taskWide])还能这次任务内同类都Approve
        is ExchangeStatus.NeedsConfirmation -> NeedCard(status.title, status.body + "\n" + ConfirmationCopy.NOTE) {
            CardButton(stringResource(R.string.chat_refuse), onClick = { ops.decline(status.key) })
            if (status.taskWide) CardButton(stringResource(R.string.confirm_allow_task), onClick = { ops.approveForTask(status.key) })
            CardButton(stringResource(R.string.chat_allow_once), primary = true, onClick = { ops.approve(status.key) })
        }
        is ExchangeStatus.Paused -> NeedCard(title ?: stringResource(if (status.resumable) R.string.chat_paused else R.string.chat_waiting_for_you), status.why) {
            CardButton(stringResource(R.string.action_cancel_task), onClick = ops.cancel)
            if (status.resumable) CardButton(stringResource(R.string.chat_continue), primary = true, onClick = ops.resume)
        }
        else -> Unit
    }
}

@StringRes
fun takeoverReasonLabel(reason: String): Int? = when (reason) {
    "captcha" -> R.string.takeover_reason_captcha
    "login" -> R.string.takeover_reason_login
    "access_blocked" -> R.string.takeover_reason_access_blocked
    "payment" -> R.string.takeover_reason_payment
    "decision" -> R.string.takeover_reason_decision
    else -> null
}

/**
 * 一轮直接开跑的任务办完后的回话(和前台的回话同一种灰块,None头", "None尾部按钮,短的贴字宽):Done是Answer,
 * Could not finish it是原因,Stop是补Up的交代(还在写时一行Small字)。On it时不画:进度和Needs you的事都在任务卡片里([TaskCard])。
 * Long-pressing整块Answer弹Menu;Copy", "Quoted的只是Answer的字。
 */
@Composable
internal fun TurnReply(
    status: ExchangeStatus,
    /** Answer的Long-pressingMenu认这一条用的(见 [MessageArea])。 */
    key: String,
    /** Answer里的 /workspace Quoted卡片点开要走这个Chat workspaces。 */
    conversationId: String?,
) {
    val text = when (status) {
        is ExchangeStatus.Done -> status.answer
        is ExchangeStatus.Failed -> status.reason
        is ExchangeStatus.Cancelled -> status.summary
        else -> null
    }
    if (status is ExchangeStatus.Cancelled && status.summarizing && text == null) {
        Text(
            StatusCopy.STOP_SUMMARIZING, Modifier.padding(start = 2.dp, bottom = ReplyGap),
            style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink3,
        )
        return
    }
    if (text.isNullOrBlank()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Box(Modifier.padding(bottom = ReplyGap)) {
        AnswerArea(key, text, Modifier.answerSurface()) {
            Column {
                (status as? ExchangeStatus.Done)?.unverifiedLine?.let { line ->
                    Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(18.dp).background(VexiaZovexTheme.colors.warnSoft, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(VexiaZovexIcons.Exclaim, null, Modifier.size(11.dp), tint = VexiaZovexTheme.colors.warn)
                        }
                        Text(line, style = VexiaZovexType.Caption, fontWeight = FontWeight.SemiBold, color = VexiaZovexTheme.colors.ink2)
                    }
                }
                MarkdownText(text, AnswerText.copy(color = VexiaZovexTheme.colors.ink))
                OutputRefs(text, conversationId) { item ->
                    val id = conversationId ?: return@OutputRefs
                    scope.launch { if (!AttachFiles.openSent(context, id, item.path)) Toast.makeText(context, AttachCopy.GONE, Toast.LENGTH_SHORT).show() }
                }
            }
        }
    }
}

/** 这一轮Generate的Audio:Name/稿子开头", "时长", "Play/Stop;点整张卡Play,再点Stop。 */
@Composable
internal fun GeneratedAudioCards(audios: List<com.wangzan101.vexia_zovex.core.agent.GeneratedAudio>, vm: ChatViewModel, owner: String? = null) {
    val playback by vm.voice.collectAsState()
    val playing = playback is VoicePlayback.Playing || playback is VoicePlayback.Loading
    val c = VexiaZovexTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        audios.forEach { a ->
            Row(
                Modifier.fillMaxWidth().cardSurface(c, VexiaZovexShapes.Card).clip(VexiaZovexShapes.Card)
                    .clickable(role = Role.Button) { if (playing) vm.stopSpeaking() else vm.playAudio(a.path, owner) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(36.dp).background(c.neutralSoft, FileTileShape), contentAlignment = Alignment.Center) {
                    Icon(VexiaZovexIcons.Sound, null, Modifier.size(20.dp), tint = c.ink)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        a.text?.lineSequence()?.firstOrNull()?.take(80)?.takeIf { it.isNotBlank() } ?: stringResource(R.string.chat_audio),
                        style = FileName, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(
                            a.durationMs?.let { secondsLabel(it) },
                            stringResource(if (playing) R.string.chat_audio_stop else R.string.chat_audio_play),
                        ).joinToString(" · "),
                        style = FileMeta, color = if (playing) c.accent else c.ink3, maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 这一轮Generate的Video:首帧封面", "时长", "点开用系统Play器。Files在 [owner] 那条Chat workspaces里(null 为CurrentConversations)。 */
@Composable
internal fun GeneratedVideoCards(videos: List<com.wangzan101.vexia_zovex.core.agent.GeneratedVideo>, vm: ChatViewModel, owner: String? = null) {
    val c = VexiaZovexTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        videos.forEach { v ->
            val poster by produceState<android.graphics.Bitmap?>(null, v.path, owner) { value = vm.loadVideoPoster(v.path, owner) }
            Row(
                Modifier.fillMaxWidth().cardSurface(c, VexiaZovexShapes.Card).clip(VexiaZovexShapes.Card)
                    .clickable(role = Role.Button) { vm.playVideo(v.path, owner) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(64.dp, 40.dp).background(c.neutralSoft, FileTileShape).clip(FileTileShape),
                    contentAlignment = Alignment.Center,
                ) {
                    val frame = poster
                    if (frame != null) Image(frame.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(VexiaZovexIcons.Camera, null, Modifier.size(20.dp), tint = c.ink)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        v.prompt?.lineSequence()?.firstOrNull()?.take(80)?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.chat_video),
                        style = FileName, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(
                            v.durationMs?.let { secondsLabel(it) },
                            v.width.takeIf { it > 0 }?.let { w -> "$w×${v.height}" },
                            stringResource(R.string.chat_video_play),
                        ).joinToString(" · "),
                        style = FileMeta, color = c.ink3, maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun secondsLabel(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/** 终态后旧现场已经释放:两个按钮都开New运行,区别只是是否沿用摘要里的已确认进度。 */

/** 为 true 时 [NeedCard] 画在任务卡里面:不再自带白卡,Change成一块浅橙底([deskTaskCards] 里那件事自己在问)。 */
internal val LocalNeedInline = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * 「需要You」卡片(Needs you", "提问", "确认", "Pause", "锁屏", "被拦Down):白卡,Title前一个橙色圆点,Down面Speak明;
 * [options] 是一列可点的答案;按钮并排,次要的在Left(浅色)", "主要的在Right(Blue);[footer] 在最Down面。
 */
@Composable
internal fun NeedCard(
    title: String,
    body: String,
    footer: (@Composable () -> Unit)? = null,
    options: (@Composable () -> Unit)? = null,
    buttons: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = VexiaZovexTheme.colors
    val inline = LocalNeedInline.current
    val container: @Composable (@Composable () -> Unit) -> Unit = { body ->
        if (inline) Box(Modifier.fillMaxWidth().background(c.warnSoft, VexiaZovexShapes.Tile)) { body() }
        else VexiaZovexCard(Modifier.padding(top = 8.dp, bottom = 12.dp)) { body() }
    }
    container {
        Column(Modifier.padding(horizontal = if (inline) 12.dp else 16.dp, vertical = if (inline) 12.dp else 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(c.warnSolid, CircleShape))
                Text(title, style = NeedTitle, color = c.ink)
            }
            Text(body, Modifier.padding(top = 6.dp), style = CardBody, color = c.ink2)
            if (options != null) {
                Column(Modifier.padding(top = 14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { options() }
            }
            if (buttons != null) {
                Row(
                    Modifier.padding(top = 14.dp).fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) { buttons() }
            }
            footer?.let { Box(Modifier.padding(top = 10.dp).fillMaxWidth(), contentAlignment = Alignment.Center) { it() } }
        }
    }
}

@Composable
internal fun RowScope.CardButton(text: String, primary: Boolean = false, onClick: () -> Unit) {
    VexiaZovexButton(
        text, onClick, Modifier.weight(1f).fillMaxHeight(),
        kind = if (primary) ButtonKind.Primary else ButtonKind.Tonal, size = ButtonSize.Medium, maxLines = 2,
    )
}

@Composable
internal fun TextLink(text: String, onClick: () -> Unit) {
    Text(text, Modifier.clip(VexiaZovexShapes.Pill).clickable(onClick = onClick).padding(4.dp), style = VexiaZovexType.Caption, color = VexiaZovexTheme.colors.ink3)
}

/** 任务交给User的Files:Small卡片,Name", "LargeSmall,存到了Phone的再写存放处;点了能看的在 App 里Open([FileViewer]),其余交给系统里能Open它的 App。 */
@Composable
internal fun FileCards(files: List<SharedFile>) {
    val context = LocalContext.current
    val c = VexiaZovexTheme.colors
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (f in files) {
            Row(
                Modifier.fillMaxWidth().cardSurface(c, VexiaZovexShapes.Card).clip(VexiaZovexShapes.Card)
                    .clickable(onClickLabel = stringResource(R.string.chat_open), role = Role.Button) { openShared(context, f) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(36.dp).background(c.neutralSoft, FileTileShape), contentAlignment = Alignment.Center) {
                    Icon(VexiaZovexIcons.Doc, null, Modifier.size(20.dp), tint = c.ink)
                }
                Column(Modifier.weight(1f)) {
                    Text(f.name, style = FileName, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        // 放在Conversations里的(Couldn\'t save to the phone)只写LargeSmall
                        listOf(ChatViewModel.sizeLabel(f.size), f.savedAs.substringBeforeLast('/', " ")).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = FileMeta, color = c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                DirectionalIcon(VexiaZovexIcons.Chevron, null, Modifier.size(VexiaZovexSize.SmallIcon), tint = c.ink3)
            }
        }
    }
}

private fun openShared(context: Context, f: SharedFile) = FileViewer.open(context, Uri.parse(f.uri), f.name)

// ---------- Input栏 ----------
