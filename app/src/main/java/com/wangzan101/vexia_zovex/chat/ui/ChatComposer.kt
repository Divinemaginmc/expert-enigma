package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailure
import com.wangzan101.vexia_zovex.cap.sandbox.AttachmentFailureReason
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.ui.components.keepsKeyboard
import com.wangzan101.vexia_zovex.ui.components.pageBackground
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import dev.chrisbanes.haze.HazeState
import com.wangzan101.vexia_zovex.ui.components.GlassBar
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.voice.HoldToTalk
import com.wangzan101.vexia_zovex.voice.VoiceSource
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.voice.ui.VoiceBarCover
import com.wangzan101.vexia_zovex.voice.ui.VoiceConverting
import com.wangzan101.vexia_zovex.voice.ui.VoiceFloat
import com.wangzan101.vexia_zovex.voice.ui.VoicePlaceholder
import com.wangzan101.vexia_zovex.voice.ui.VoiceSheetHost
import com.wangzan101.vexia_zovex.voice.ui.holdToTalk
import com.wangzan101.vexia_zovex.voice.ui.rememberVoiceHold
import com.wangzan101.vexia_zovex.voice.ui.voiceState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * 玻璃胶囊Input栏:Left边「＋」,Right边Send(没Content时灰);任务在跑时多一个Stop,补充Messages先排在Input栏Up方。
 * Chat走前台:前台On it的事画在Conversations里那一轮Down面([deskTaskCards]);卡片滚出屏幕时Input栏Up方一行Notes([DeskPill]),Input栏不因为Background任务变忙。
 * 「＋」Open功能面板([onPlus],Conversations页里是从底部升起的列表)。待发的Attachments在Input栏Up方一排([PendingTray])。
 */
@Composable
internal fun Composer(
    modifier: Modifier,
    text: String,
    onText: (String) -> Unit,
    mode: ComposerMode,
    hasHistory: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    /** 前台在回话or它派出的事还在跑:和 [ComposerMode.Busy] 一样,没字时Right边是Stop。 */
    working: Boolean = false,
    /** 这个Conversations明确Queue", "Not started yet的Down一件。 */
    queued: List<com.wangzan101.vexia_zovex.task.QueuedFollowUp> = emptyList(),
    onQueueActions: (com.wangzan101.vexia_zovex.task.QueuedFollowUp) -> Unit = {},
    onCancelQueued: (String) -> Unit = {},
    onEditQueued: (String) -> Unit = {},
    onStartQueued: () -> Unit = {},
    /** Sandbox就绪时就有「＋」;点开是功能面板。 */
    onPlus: (() -> Unit)? = null,
    /** AttachmentsEnabled但此刻不能加:「＋」还在,点了只给Notes。 */
    attachBlocked: Boolean = false,
    attachments: List<PendingAttachment> = emptyList(),
    importing: Boolean = false,
    rejected: List<AttachmentFailure> = emptyList(),
    overLimit: Int = 0,
    onRemove: (String) -> Unit = {},
    onDismissRejected: () -> Unit = {},
    /** Input框Up方的本ConversationsMain model入口。 */
    /** Input框Up方的待发Quoted列表;每条一张Small条,× 去掉,Down面一行写批注。 */
    quote: QuoteMessage.Quotes? = null,
    onRemoveQuote: (Int) -> Unit = {},
    onNoteQuote: (Int, String) -> Unit = { _, _ -> },
    /** Active in-place message edit session, if any. */
    editing: EditingMessage? = null,
    onCancelEdit: () -> Unit = {},
    /** 这个Conversations单独选了Model时「＋」旁的Small标签;用DefaultModel时不Show。 */
    mainModel: MainModelUi = MainModelUi(),
    onMainModel: () -> Unit = {},
    onResetMainModel: () -> Unit = {},
    editRequest: Int = 0,
    /** Input栏后面那层Content的画面;为 null 时Input栏不做Blur", "用不透明底。 */
    haze: HazeState? = null,
    reduceMotion: Boolean = false,
    /** Input框聚焦Status变化:空Conversations的示例跟它同步进退,不等收键盘的动画放完。 */
    onFieldFocusChanged: (Boolean) -> Unit = {},
    /** Hold to talk从这里开会话;null 时Input框只能Type。 */
    voice: VoiceSource? = null,
    /** Speak完的字;Calls方把它接在已有的字后面,不AutomaticSend。 */
    onVoiceText: (String) -> Unit = {},
    /** 松开在「Listening」卡片里(「Let go to send」)Speak完的字:Calls方接Up已有的字Send now出。没给时None「Let go to send」。 */
    onVoiceSend: ((String) -> Unit)? = null,
    /** 「Voice input isn’t ready」里的「Pick one」:到Settings里选转Text。 */
    onPickSpeech: () -> Unit = {},
    /** 「Voice input isn’t ready」里的「Download an offline voice pack」:到Offline voice packs那一页。 */
    onOpenVoicePacks: () -> Unit = {},
    /** Listen筒按钮:进Voice call;为 null 时不Show。 */
    /** 任务在跑时Speak的话交给谁:卡片顶Up写「插话给『…』」。 */
    steerTarget: String? = null,
    /** 按着Talk时为 true:ConversationsContent跟着虚化。 */
    onVoiceHolding: (Boolean) -> Unit = {},
    sendFromIme: Boolean = false,
    draftKey: String? = null,
    /** 前台On it", "此刻卡片不在屏幕Up的几件:有就在Input栏Up方一行Notes。 */
    deskHidden: List<com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView> = emptyList(),
    /** 点那行Notes:滚回那件事的卡片。 */
    onTaskOpen: (String) -> Unit = {},
) {
    val c = VexiaZovexTheme.colors
    var fieldFocused by remember { mutableStateOf(false) }
    // 底部从页面底色淡出到透明,Input栏是浮在Up面的玻璃
    val fade = remember(c) { Brush.verticalGradient(0f to c.bg.copy(alpha = 0f), 0.25f to c.bg, 1f to c.bg) }
    val busy = mode == ComposerMode.Busy
    val context = LocalContext.current
    // Attachments功能开着就保留「＋」;此刻不能加时只Notes,不Expand面板
    val showAttach = (onPlus != null || attachBlocked) && editing == null
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember { FocusRequester() }
    val ime = WindowInsets.ime
    val nav = WindowInsets.navigationBars
    // 「Let go to send」和Send键一样Send now出
    val vh = androidx.compose.runtime.key(draftKey) { rememberVoiceHold(voice, onVoiceText, onVoiceSend?.let { send -> { text -> send(text) } }) }
    val vState = voiceState(vh)
    val voiceHolding = vh?.holding == true
    LaunchedEffect(voiceHolding) { onVoiceHolding(voiceHolding) }
    LaunchedEffect(editRequest) {
        if (editRequest > 0) {
            field.requestFocus()
            keyboard?.show()
        }
    }
    // Input框聚焦时Long-pressing留给系统的选字", "Paste(悬浮", "分体", "实体键盘也一样);没聚焦时Input框Up盖一层Hold to talk的手势
    val voiceGesture = vh != null && (!fieldFocused || voiceHolding)
    // 键盘从弹着到Collapse(Back键", "键盘自己的Collapse键):Input框跟着失焦,又能Hold to talk。只看键盘的变化,实体键盘(从不弹出)不受影响
    LaunchedEffect(ime, density, vh != null) {
        if (vh == null) return@LaunchedEffect
        var wasUp = false
        // 有的Input法在动画", "切候选栏时会短暂报 0 High度：马Up失焦会把正在打的字框收掉，Collapse要持续一会儿才算
        snapshotFlow { ime.getBottom(density) > 0 }.collectLatest { up ->
            val dropped = wasUp && !up
            wasUp = up
            if (dropped) {
                delay(IME_HIDE_SETTLE_MS)
                if (ime.getBottom(density) <= 0 && fieldFocused) focus.clearFocus()
            }
        }
    }
    // Input框外面的字一变(Speak完填进来", "点了示例),光标放到末尾,接着Speakor接着打都在后面
    var fieldValue by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val shownValue = if (fieldValue.text == text) fieldValue else TextFieldValue(text, TextRange(text.length))
    Box(
        modifier.fillMaxWidth()
            .pageBackground(c.bg, fade)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(start = ComposerInset, end = ComposerInset, top = 10.dp, bottom = 6.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            DeskPill(deskHidden, reduceMotion, haze, onTaskOpen)
            FollowUpTray(
                queued, active = mode != ComposerMode.Idle,
                onEdit = onEditQueued, onCancel = onCancelQueued, onStartNow = onStartQueued, onActions = onQueueActions,
            )
            editing?.let { EditMessageBanner(it, onCancelEdit, Modifier.padding(bottom = 6.dp)) }
            quote?.let { q -> QuoteList(q, onRemoveQuote, onNoteQuote, Modifier.padding(bottom = 6.dp)) }
            if (attachments.isNotEmpty()) PendingTray(attachments, onRemove, Modifier.padding(bottom = 2.dp))
            if (importing || rejected.isNotEmpty() || overLimit > 0) {
                Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (importing) Text(AttachCopy.IMPORTING, style = VexiaZovexType.Caption, color = c.ink3)
                    if (rejected.isNotEmpty() || overLimit > 0) {
                        val attachmentLimitLabel = trPlural(R.plurals.settings_attachment_file_limit_mb_n,
                            (com.wangzan101.vexia_zovex.cap.sandbox.Attachments.MAX_BYTES shr 20).toInt())
                        val why = listOfNotNull(
                            rejected.takeIf { it.isNotEmpty() }?.map { failure ->
                                when (failure.reason) {
                                    AttachmentFailureReason.TOO_LARGE -> stringResource(R.string.chat_attach_too_large, failure.name, attachmentLimitLabel)
                                    AttachmentFailureReason.LOW_DEVICE_SPACE -> stringResource(R.string.chat_attach_low_device_space, failure.name)
                                    AttachmentFailureReason.WORKSPACE_LIMIT -> stringResource(R.string.chat_attach_workspace_limit, failure.name)
                                    AttachmentFailureReason.IO_ERROR -> stringResource(R.string.chat_attach_io_error, failure.name)
                                }
                            }?.joinToString("\n"),
                            overLimit.takeIf { it > 0 }?.let(AttachCopy::overLimit),
                        ).joinToString("\n")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(why, Modifier.weight(1f), style = VexiaZovexType.Caption, color = c.warn)
                            TextLink(stringResource(R.string.ok_got_it), onDismissRejected)
                        }
                    }
                }
            }
            if (vh != null) {
                val title = if (busy && !steerTarget.isNullOrBlank()) stringResource(R.string.voice_steer_to, steerTarget)
                else stringResource(R.string.voice_listening)
                VoiceFloat(vh, vState, title, haze, reduceMotion)
            }
            Box(Modifier.fillMaxWidth()) {
            // 实底卡片:半透明玻璃在两行身后衬的底不一致会显出两个色,Input栏不走High斯Blur
            GlassBar(Modifier.fillMaxWidth().keepsKeyboard()) {
                val canSend = if (editing != null) EditableMessageParts.canSave(editing.originalGoal, text)
                else AttachTray.canSend(text, attachments, importing)
                // 空着(没点进去", "没字", "也没AttachmentsQuoted这些)时一行:＋ / Notes / 话筒 / Send;点进去or有字变两行:
                // 第一行纯Input,第二行按钮,字再多按钮排布也不动。同一个Input框只挪Location,切Use时不丢焦点
                val chipShown = mainModel.available && mainModel.label != null && (mainModel.override != null || mainModel.fallback)
                val oneLine = !fieldFocused && text.isEmpty() && attachments.isEmpty() && quote == null && editing == null && !chipShown
                ComposerLayout(oneLine, reduceMotion, Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth()) {
                        val converting = vState is HoldToTalk.State.Converting
                        if (text.isEmpty() && !converting) {
                            if (vh != null) VoicePlaceholder(mode)
                            else Text(ChatCopy.placeholder(mode, hasHistory), style = VexiaZovexType.Body, color = c.ink3, maxLines = 1)
                        }
                        BasicTextField(
                            shownValue,
                            { v -> fieldValue = v; if (v.text != text) onText(v.text) },
                            Modifier.fillMaxWidth().testTag("composer-field").focusRequester(field)
                                .alpha(if (converting) 0f else 1f)
                                .onFocusChanged { fieldFocused = it.isFocused; onFieldFocusChanged(it.isFocused) },
                            textStyle = VexiaZovexType.Body.copy(color = c.ink, textDirection = TextDirection.Content),
                            cursorBrush = SolidColor(c.accent),
                            maxLines = 5,
                            keyboardOptions = if (sendFromIme) KeyboardOptions(imeAction = ImeAction.Send) else KeyboardOptions.Default,
                            keyboardActions = if (sendFromIme) KeyboardActions(onSend = {
                                val ready = if (editing != null) EditableMessageParts.canSave(editing.originalGoal, text)
                                else AttachTray.canSend(text, attachments, importing)
                                if (ready) onSend()
                            }) else KeyboardActions.Default,
                        )
                        // Providers松开后在转:Input框里转圈,转OK字填进来
                        if (converting) VoiceConverting(Modifier.align(Alignment.CenterStart))
                        if (voiceGesture && vh != null) {
                            Box(Modifier.matchParentSize().holdToTalk(vh) { field.requestFocus(); keyboard?.show() })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (showAttach) {
                            val label = AttachCopy.ADD
                            val blockedHint = stringResource(R.string.attach_blocked_running)
                            Box(
                                Modifier.size(VexiaZovexSize.IconButton).clip(CircleShape)
                                    .clickable(enabled = !importing, onClickLabel = label, onClick = {
                                        if (attachBlocked) {
                                            Toast.makeText(context, blockedHint, Toast.LENGTH_SHORT).show()
                                        } else onPlus?.invoke()
                                    }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(VexiaZovexIcons.Plus, label, Modifier.size(20.dp), tint = c.ink)
                            }
                        }
                        MainModelChip(mainModel, onClick = onMainModel, onReset = onResetMainModel, Modifier.padding(start = 2.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 话筒常驻:按住才Listen,TappingNotes按住(引擎Unavailable则直接弹Speak明页);键盘出来以后Long-pressingInput框留给系统选字
                        if (vh != null) {
                            val hint = stringResource(R.string.voice_hold_to_talk)
                            Box(
                                Modifier.size(VexiaZovexSize.IconButton).testTag("composer-mic").holdToTalk(vh) { if (vh.engineUsable) vh.toast = hint else vh.explainUnavailable() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(VexiaZovexIcons.Mic, hint, Modifier.size(VexiaZovexSize.Icon), tint = c.ink)
                            }
                        }
                        // Working时(任务在跑", "Vexia Zovex 在回话or派出的事在跑)没字就Stop;写了字Stop让位给Send,Send去的话交给 Vexia Zovex
                        if ((busy || working) && !canSend) {
                            Box(
                                Modifier.size(VexiaZovexSize.IconButton).clip(CircleShape)
                                    .clickable(onClickLabel = stringResource(R.string.chat_stop), onClick = onStop),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(VexiaZovexIcons.Stop, stringResource(R.string.chat_stop), Modifier.size(26.dp), tint = c.ink)
                            }
                        }
                        if (!(busy || working) || canSend) {
                            // 可发时黑底白Arrow(主Actions);空Input灰底灰Arrow——Send是主行动,空态也有圆底和＋/话筒拉开层级,但灰Arrow表明还Unavailable。全用 token,深色主题Automatic反转
                            Box(
                                Modifier.size(VexiaZovexSize.IconButton)
                                    .clip(CircleShape)
                                    .background(if (canSend) c.ink else c.neutralSoft)
                                    .clickable(enabled = canSend, onClickLabel = stringResource(R.string.chat_send)) { onSend() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(VexiaZovexIcons.Up, stringResource(R.string.chat_send), Modifier.size(20.dp), tint = if (canSend) c.bg else c.ink3)
                            }
                        }
                    }
                }
            }
            if (vh != null) VoiceBarCover(vh, vState, reduceMotion, Modifier.matchParentSize())
            }
            if (vh != null) VoiceSheetHost(vh, onPickSpeech, onOpenVoicePacks)
        }
    }
}

/**
 * Input栏里三块的摆法:[content] 依次是Input框", "Left边的按钮(＋", "Model标签)", "Right边的按钮(话筒", "Send / Stop)。
 * [oneLine] 时排成一行,Input框夹在两组按钮Medium间", "竖着居Medium;否则Input框单占第一行,按钮在第二行LeftRight两头。
 * 两种之间按比例插Value,High度和Location一起滑过去;三块始终是同一批节点,Input框不会因为Use行重建而丢焦点。
 */
@Composable
private fun ComposerLayout(oneLine: Boolean, reduceMotion: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val t by androidx.compose.animation.core.animateFloatAsState(
        if (oneLine) 0f else 1f,
        if (reduceMotion) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(220),
        label = "composer-lines",
    )
    androidx.compose.ui.layout.Layout(content, modifier) { ms, cs ->
        val w = cs.maxWidth
        val lead = ms[1].measure(cs.copy(minWidth = 0, minHeight = 0))
        val trail = ms[2].measure(cs.copy(minWidth = 0, minHeight = 0))
        val row = maxOf(lead.height, trail.height, VexiaZovexSize.IconButton.roundToPx())
        // 两行时TextLeft缘对齐＋图标可视Left缘(40dp 按钮内 20dp 图标居Medium,字形自身再内缩约 4dp),Up面留 4
        val twoStart = 14.dp.roundToPx()
        val twoEnd = 8.dp.roundToPx()
        val twoTop = 4.dp.roundToPx()
        val oneStart = lead.width + 4.dp.roundToPx()
        val oneEnd = trail.width + 4.dp.roundToPx()
        fun mix(a: Int, b: Int) = (a + (b - a) * t).toInt()
        val start = mix(oneStart, twoStart)
        val fieldW = (w - start - mix(oneEnd, twoEnd)).coerceAtLeast(0)
        val field = ms[0].measure(androidx.compose.ui.unit.Constraints(minWidth = fieldW, maxWidth = fieldW))
        val oneH = maxOf(row, field.height)
        val twoH = twoTop + field.height + row
        val h = mix(oneH, twoH)
        layout(w, h) {
            field.placeRelative(start, mix((oneH - field.height) / 2, twoTop))
            val rowTop = mix((oneH - row) / 2, twoTop + field.height)
            lead.placeRelative(0, rowTop + (row - lead.height) / 2)
            trail.placeRelative(w - trail.width, rowTop + (row - trail.height) / 2)
        }
    }
}

/** 键盘High度报 0 之后要持续这么久才当作User真的Collapse了键盘。 */
private const val IME_HIDE_SETTLE_MS = 450L
