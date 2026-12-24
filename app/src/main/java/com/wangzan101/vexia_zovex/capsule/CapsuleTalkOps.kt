package com.wangzan101.vexia_zovex.capsule

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.voice.ui.VoiceCopy
import com.wangzan101.vexia_zovex.voice.HoldToTalk
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.voice.SpeechFailure
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.NOTE_SENT_MS
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.NOTE_SHORT_MS
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.NOTE_LONG_MS

// 胶囊:Hold to talk与Talk结果", "Notes条
/** 此刻能不能在胶囊UpTalk:有面板窗口", "不是「Your turn」那一条", "Voice input没设成None。 */
internal fun CapsuleController.canTalk(): Boolean = panelWindow != null && !isBar() && !edgeHidden &&
    (context.applicationContext as VexiaZovexApp).speech.choice.value != SpeechChoice.Off

/** 扇形「Talk」Listening:None手指按着,面板Up有能点的「Cancel」([cancelTalk])。 */
internal fun CapsuleController.talkCancellable(): Boolean = talk.active && !talk.byTouch && !talk.released && talkInto != null

/** 扇形「Talk」面板Up点了「Cancel」:这一段丢掉,不发,也不Expand卡片(和Long-pressingTalk拖到Cancel松开一样)。 */
internal fun CapsuleController.cancelTalk() {
    if (!talkCancellable()) return
    talk.finish(CapsuleVoice.Drop.Cancel)
    talkIdle?.cancel()
    talkIdle = null
    talkInto = null
}

/** Reading the screen的「Talk」:没在Speak就From(None手指,只能Send),在Speak就Send。 */
internal fun CapsuleController.toggleTalk() {
    if (talk.active && !talk.byTouch && !talk.released) talk.finish(CapsuleVoice.Drop.Send)
    else beginTalk(byTouch = false)
}

/**
 * FromSpeak。Speak给谁按 [expand] 会Expand的那张卡片(空闲图标Up先去读Recent那段Conversations,读到后面板顶Up那句跟着Use);
 * 扇形「Talk」给了 [into] 时就是那张Chat卡片(有任务在进行时是New chat),记在 [talkInto],Speak完发给它。
 * None录音Permissions(胶囊弹不了Permissions框)", "Voice input用不了时不录,胶囊UpSpeak一句,TappingOpen Vexia Zovex。
 */
internal fun CapsuleController.beginTalk(byTouch: Boolean, into: CardView.Chat? = null) {
    val v = view ?: return
    // 松开后还在转时可以重New按:Up一段由 talk.begin 丢掉
    if (capturing || (talk.active && !talk.released) || !canTalk()) return
    wake()
    clearNote()
    val loading = if (into == null && (v.kind == CapsuleKind.Idle || v.kind == CapsuleKind.Notice)) scope.async { loadIdle() } else null
    when (val b = talk.begin(CapsuleVoice.title(into ?: CapsuleCards.of(model.cardRuns(), follow, idle)), byTouch)) {
        CapsuleTalk.Begin.Started -> {
            // 每一段都重记:Long-pressingTalk", "Reading the screen的「Talk」Don’t send [into],不会接着Up一段扇形「Talk」的目标
            talkInto = into
            talkIdle?.cancel()
            talkIdle = loading
            loading?.let {
                scope.launch {
                    val chat = it.await()
                    if (talk.active && talkIdle === it) talk.title = CapsuleVoice.title(CapsuleCards.of(model.cardRuns(), follow, chat))
                }
            }
        }
        CapsuleTalk.Begin.NoPermission -> {
            loading?.cancel()
            showNote(tr(R.string.capsule_voice_need_mic), CapsuleKind.Failed, opensVexiaZovex = true, NOTE_LONG_MS)
        }
        is CapsuleTalk.Begin.Unavailable -> {
            loading?.cancel()
            showNote(tr(R.string.capsule_voice_not_ready), CapsuleKind.Failed, opensVexiaZovex = true, NOTE_LONG_MS)
        }
    }
}

/** Speak完了:按松开时的落点SendorOpen卡片;没Listen清", "Error时胶囊UpSpeak一句(Speak法和Input栏一样)。 */
internal fun CapsuleController.spoken(drop: CapsuleVoice.Drop, state: HoldToTalk.State) {
    val idleJob = talkIdle
    talkIdle = null
    val into = talkInto
    talkInto = null
    when (state) {
        is HoldToTalk.State.Done -> scope.launch {
            idleJob?.let { idle = it.await() }
            if (drop == CapsuleVoice.Drop.Edit) editSpoken(state.text, into) else sendSpoken(state.text, into)
        }
        is HoldToTalk.State.Problem -> {
            idleJob?.cancel()
            when (val why = state.why) {
                null -> showNote(VoiceCopy.NO_MATCH, CapsuleKind.Failed, opensVexiaZovex = false, NOTE_SHORT_MS)
                SpeechFailure.NoPermission -> showNote(tr(R.string.capsule_voice_need_mic), CapsuleKind.Failed, opensVexiaZovex = true, NOTE_LONG_MS)
                // 缺Permissions的是Speech inputServer:胶囊UpSpeak不清,带到 Vexia Zovex 里(在那里Hold to talk会有Speak明和去它Settings页的按钮)
                is SpeechFailure.ServiceNoPermission ->
                    showNote(tr(R.string.capsule_voice_service_need_mic), CapsuleKind.Failed, opensVexiaZovex = true, NOTE_LONG_MS)
                is SpeechFailure.Unavailable -> showNote(tr(R.string.capsule_voice_not_ready), CapsuleKind.Failed, opensVexiaZovex = true, NOTE_LONG_MS)
                else -> showNote(VoiceCopy.failure(why), CapsuleKind.Failed, opensVexiaZovex = false, NOTE_LONG_MS)
            }
        }
        else -> idleJob?.cancel()
    }
}

/**
 * 松开Send now出:发给 [expand] 会Expand的那张卡片里的Conversations(和Send屏幕同一套),胶囊Up闪「已插话 / 已Answer / 已Send:…」。
 * 那张卡片NoneInput框(要You接管", "Approve)时不发,Expand卡片,字先放进Input框。给了 [into](扇形「Talk」)时发给它,不再挑。
 */
internal fun CapsuleController.sendSpoken(text: String, into: CardView.Chat? = null) {
    val target = into ?: CapsuleCards.of(model.cardRuns(), follow, idle)
    val kind = target?.let(CapsuleCards::input)?.kind
    if (target == null || kind == null) {
        open()
        inputUi = inputUi.withSpoken(text)
        refresh()
        return
    }
    submit(target, kind, text, CapsuleCards.conversationOf(target), inputUi.followUpMode)
    showNote(CapsuleVoice.sent(kind, text), CapsuleKind.Done, opensVexiaZovex = false, NOTE_SENT_MS)
    refresh()
}

/** 拖到「Edit」松开:Expand卡片([into] 给了时是那张),字在Input框里", "键盘弹出,Change完自己发。 */
internal fun CapsuleController.editSpoken(text: String, into: CardView.Chat? = null) {
    if (into != null) pinned = into
    open()
    inputUi = inputUi.withSpoken(text)
    refresh()
    if (card?.let(CapsuleCards::input) != null) openInput()
}

internal fun CapsuleController.showNote(text: String, kind: CapsuleKind, opensVexiaZovex: Boolean, ms: Long) {
    note = CapsuleNote(text, kind, opensVexiaZovex, ++noteCount)
    wake()
    noteJob?.cancel()
    noteJob = scope.launch {
        delay(ms)
        note = null
        fade()
    }
}

internal fun CapsuleController.clearNote() {
    noteJob?.cancel()
    note = null
}
