package com.wangzan101.vexia_zovex.capsule




import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import com.wangzan101.vexia_zovex.chat.ui.FollowUpMode
import androidx.compose.ui.graphics.ImageBitmap
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexMotion
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.voice.HoldToTalk
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull

internal val CardShape = RoundedCornerShape(22.dp)
internal val ScreenShape = RoundedCornerShape(14.dp)
internal val BubbleShape = RoundedCornerShape(16.dp, 16.dp, 5.dp, 16.dp)
internal val ScreenWidth = 104.dp
internal val ZoomWidth = 300.dp
internal val Title = TextStyle(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
internal val Sub = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
internal val Body = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp)
internal val Strong = Body.copy(fontWeight = FontWeight.SemiBold)
internal val Step = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)

/** 卡片Up的固定Speak法(按钮", "链接", "Reading the screen描述)。 */
object CardCopy {
    val STOP: String get() = tr(R.string.chat_stop)
    val TAKE_OVER: String get() = tr(R.string.action_take_over)
    val RESUME: String get() = tr(R.string.chat_continue)
    val APPROVE_ONCE_ONLY: String get() = tr(R.string.card_approve_once)
    val APPROVE_FOR_TASK: String get() = tr(R.string.confirm_allow_task)
    val DECLINE: String get() = tr(R.string.action_decline)
    val SEE_PROCESS: String get() = tr(R.string.card_see_process)
    val BACK_TO_VEXIA_ZOVEX: String get() = tr(R.string.card_back_to_vexia_zovex)
    val SEND: String get() = tr(R.string.chat_send)
    val NEW_CHAT: String get() = tr(R.string.chat_new)
    val CONTINUE_LAST: String get() = tr(R.string.card_continue_last)
    val COLLAPSE: String get() = tr(R.string.collapse)
    val SCREEN: String get() = tr(R.string.card_screen)
    val SCREEN_LABEL: String get() = tr(R.string.card_screen_label)
    val ZOOMED: String get() = tr(R.string.card_zoomed)
    val ZOOM_HINT: String get() = tr(R.string.card_zoom_hint)
    val HIDE_CAPSULE: String get() = tr(R.string.capsule_hide)

    /** 关掉胶囊后的Notes:到哪里Open again(「Settings › Floating capsule」,Name和Settings里的一致)。 */
    /** 关掉胶囊后的Notes:在哪里Open again;[tile] 时(Open了「Available in Quick Settings」)也Speak可以点Fast捷Settings磁贴。 */
    fun hiddenHint(tile: Boolean = false): String =
        if (tile) tr(R.string.capsule_hidden_hint_tile, tr(R.string.settings_title), tr(R.string.capsule_settings_title), tr(R.string.capsule_tile_label))
        else tr(R.string.capsule_hidden_hint, tr(R.string.settings_title), tr(R.string.capsule_settings_title))
}

/** 卡片Up的按钮;都转成任务Server现有的动作(见 [CapsuleController])。[runKey] 是按Down时那件事的编号。 */
interface CardActions {
    fun collapse()
    fun stop(runKey: String)
    fun takeOver(runKey: String)
    fun resume(runKey: String)
    fun answer(runKey: String, text: String)
    fun approve(runKey: String, requestKey: Int)
    /** Approve,并且这次任务内同类的不再问;Default同 [approve]。 */
    fun approveForTask(runKey: String, requestKey: Int) = approve(runKey, requestKey)
    fun decline(runKey: String, requestKey: Int)
    fun openVexiaZovex(conversationId: String)
    fun zoom(on: Boolean)
    /** 点了底部的Input框:这时浮层才Change成能接收键盘。 */
    fun openInput()
    fun draft(text: String)
    /** SendInput框里的话(交给谁见 [CapsuleCards.input])。 */
    fun send()
    /** 空闲卡片:[fresh] 为 true 开New chat,false 接着Recent的Conversations。 */
    fun freshChat(fresh: Boolean)
    /** Conversations卡片滚到了顶:往前多加载几轮。 */
    fun loadEarlier()
    /** Input框Left边的截屏按钮:卡片先藏起来,截DownUser此刻的屏幕,挂在Input框Up面。 */
    fun captureScreen()
    /** Long-pressing截屏按钮:冻结Current画面后框选。点按仍走 [captureScreen],Long-pressing不会再点按一次。 */
    fun captureRegion() {}
    /** Attachments条Up的 ×:Remove this screenshot。 */
    fun dropScreen()
    /** 留在Background运行的那一页的卡片Up的「Close page」。 */
    fun closeKeptPage() {}
    /** 卡片最底Down的「Turn off capsule」:Settings里的开关Change成Turn off,胶囊和卡片当场收掉(任务照常跑", "照常发Notifications)。 */
    fun hideCapsule() {}
    /** 空闲卡片Up的「教 Vexia Zovex」。 */
    fun teach() {}
    /** 空闲卡片Up的「Voice chat」:Open Vexia Zovex 直进通话页。 */
    fun voiceChat() {}
    /** 胶囊卡片里切Use「Steer / Queue」。 */
    fun setFollowUpMode(mode: FollowUpMode) {}
}

/** 截Down来", "挂在Input框Up面等着发的一屏:[thumb] 是缩略图(不让Screenshot的页面None)。 */
data class PendingScreen(val shot: CapturedScreen, val thumb: ImageBitmap?)

/**
 * 卡片底部Input框此刻的Look:[open] 时是能Type的框(浮层能接收键盘),否则是一行Notes,点了才Open;
 * [screen] 是截Down来挂在Up面的那一屏(随Down一句Send,只发它也行)。
 */
data class CardInputUi(val open: Boolean = false, val draft: String = " ", val screen: PendingScreen? = null,
    /** 任务Running这句话交给谁;卡片CollapseorSend后回到Steer。 */
    val followUpMode: FollowUpMode = FollowUpMode.Steer) {
    /** 写了字or挂着一屏:可以发。 */
    val canSend: Boolean get() = draft.isNotBlank() || screen != null

    /** 卡片Collapse", "胶囊藏起时:Input框Collapse,截Down的那一屏不留,没Send的字留着,Down次Expand接着Change。 */
    fun collapsed(): CardInputUi = CardInputUi(draft = draft)

    /** Speak的话接在没Send的字后面(和Conversations页Input框同一个接法)。 */
    fun withSpoken(text: String): CardInputUi = copy(draft = HoldToTalk.join(draft, text))
}

/**
 * 点开胶囊的卡片,Don’t sendStatus,只Speak一件事(挑哪件见 [CapsuleCards.of])。
 * 任务卡片([CardView.Detail])Left边是Virtual displaySmall画面 [preview](只有那件事有画面时才有),Right边按Status放步骤", "要You做的事和按钮;
 * Conversations卡片([CardView.Chat])是那个Conversations的来回 [thread](还在读时为 null,Medium间先空着)。
 * Conversations卡片固定 [height] High(看得见的卡片,不含阴影边;不给时按屏幕High度的 [CardDocking.SHARE]),不随Content变;任务卡片
 * 按ContentHigh", "最多 [height],Down面不留空——任务卡片Medium间那段取Small画面(按画面的宽High比)和Right边Text里High的那个。干活Medium的步骤最多和Small画面
 * 一样High(None yet画面时按主屏的宽High比算,画面来了卡片不跳),步骤再多卡片也不变High:最New一步在底Down,旧的往Up滚着看;别的Content放不Down就在里面滚,
 * 要You点的按钮和Input框固定在Down面。High度变了(Use卡片", "Content变了)时一Down到位:浮层窗口跟着ContentLargeSmall,只变一次,不逐帧Change窗口;Up边不动(见 [CardDocking])。
 * Expand", "Collapse的动效在外面套([OverlayMotion])。
 * [onHandle] 报Title栏在窗口里的Location(像素):按着它能拖卡片。
 * [zoomed] 时整张Use成放Large的画面,Tapping回来。[elapsed] 把From时刻Use成Time taken(每秒Update)。
 */
@Composable
fun CapsuleCard(
    card: CardView,
    preview: Bitmap?,
    zoomed: Boolean,
    actions: CardActions,
    elapsed: @Composable (Long?) -> String?,
    modifier: Modifier = Modifier,
    input: CardInputUi = CardInputUi(),
    thread: ChatThread? = null,
    height: Dp = Dp.Unspecified,
    onHandle: (Rect) -> Unit = {},
    /** 这个Conversations明确Queue", "Not started yet的件数;卡片UpShow一行,点它到Conversations页管理。 */
    queuedCount: Int = 0,
    onQueued: (() -> Unit)? = null,
) {
    val field = CapsuleCards.input(card)
    // 任务还在进行(干活Medium", "Vexia Zovex 问You", "等条件)时,Stop和Conversations页一样放在Input框Right边,不另占一个按钮
    val stopKey = CapsuleCards.stopKey(card)
    val h = if (height == Dp.Unspecified) (LocalConfiguration.current.screenHeightDp * CardDocking.SHARE).dp else height
    val report by rememberUpdatedState(onHandle)
    val handle = Modifier.testTag("capsule-header").onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        report(Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()))
    }
    val inputRow: @Composable () -> Unit = {
        field?.let { InputRow(it, input, actions, stop = stopKey?.let { k -> { actions.stop(k) } }) }
    }
    Box(modifier.padding(CapsuleShadowRoom)) {
        when {
            zoomed && preview != null -> Zoomed(preview, actions)
            card is CardView.Detail -> Detail(card, preview, actions, elapsed, h, handle, inputRow, queuedCount, onQueued)
            card is CardView.Chat -> ChatCard(card, thread, actions, elapsed, h, handle, inputRow, queuedCount, onQueued)
            card is CardView.Kept -> KeptCard(card, preview, actions, h, handle)
        }
    }
}

/**
 * 浮层里的东西出现", "Collapse的动效(卡片ExpandCollapse,Collapse后一颗回到边Up):浮层窗口一Down就是Last的LargeSmall和Location,里面的东西只靠图层的
 * 缩放和透明度从 [origin] 那边长出来(按此刻的LargeSmall给出方位,例如卡片从胶囊那边),真From出来时调 [onOpened];
 * [open] 变成 false 时缩回那边", "淡掉,做完调 [onClosed]。
 * 只动图层,不Change布局,也就不逐帧Change窗口。关了动画时直接到位,Collapse时马Up调 [onClosed]。
 * Expand", "Collapse都等不了没完没了的帧:浮层收不到Down一帧时超时就位(见 [runOverlayOpen]", "[runOverlayClose]),不把卡片留在半开。
 */
@Composable
fun OverlayMotion(
    open: Boolean, origin: (Size) -> TransformOrigin, onClosed: () -> Unit, onOpened: () -> Unit = {},
    /** 这一Down直接到位", "不动效:从贴边半圆出来的一颗要跟手,等它淡入", "Zoom in着像卡住。 */
    instant: Boolean = false,
    content: @Composable () -> Unit,
) {
    val still = VexiaZovexTheme.reduceMotion || instant
    val shown = remember { Animatable(if (still) 1f else 0f) }
    val closed by rememberUpdatedState(onClosed)
    val opened by rememberUpdatedState(onOpened)
    val from by rememberUpdatedState(origin)
    LaunchedEffect(open, still) {
        if (open) {
            if (still) {
                shown.snapTo(1f)
                opened()
            } else {
                var openedCalled = false
                var finished = false
                runOverlayOpen(still) {
                    // 刚出来那一帧要排版", "窗口UseLargeSmall,最慢:等它画完再起步,动画的头几帧不被它吃掉
                    if (shown.value == 0f) repeat(SETTLE_FRAMES) { withFrameNanos { } }
                    openedCalled = true
                    opened()
                    shown.animateTo(1f, tween(CARD_IN_MS, easing = VexiaZovexMotion.Decelerate))
                    finished = true
                }
                // 帧停了(浮层收不到Down一帧)时Up面走不完:Value归位", "回调补Up,卡片不留在半开的缩放Up,窗口Status也不卡在 opening(#323)
                if (!finished) shown.snapTo(1f)
                if (!openedCalled) opened()
            }
        } else {
            runOverlayClose(still) {
                shown.animateTo(0f, tween(CARD_OUT_MS, easing = FastOutLinearInEasing))
                // 让完全看不见的那一帧先画出来,再UseContent", "挪窗口,不留一帧半透明的卡片
                withFrameNanos { }
            }
            // 动画帧停了也不能把Medium间帧永远留在屏Up;收尾回调负责UseContent", "收回窗口Status。
            if (!still) shown.snapTo(0f)
            closed()
        }
    }
    Box(
        Modifier.graphicsLayer {
            val v = shown.value
            val scale = CARD_FROM_SCALE + (1f - CARD_FROM_SCALE) * v
            scaleX = scale
            scaleY = scale
            // 透明度走得比缩放Fast:一出来就看得清,Collapse时Last才淡完
            alpha = (v * 2f).coerceAtMost(1f)
            transformOrigin = from(size)
        },
    ) { content() }
}

/**
 * 等Collapse动画和Last一帧,但浮层拿不到Later帧时也必须收尾。Wait时长Follow the system的动画速度;
 * 极Large的慢动作倍率最多按十倍算,避免窗口StatusNone限期停在 closing。
 */
internal suspend fun runOverlayClose(reduceMotion: Boolean, animate: suspend () -> Unit) {
    if (reduceMotion) return
    val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor
        ?.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(10f) ?: 1f
    withTimeoutOrNull((CARD_OUT_MS * scale).toLong() + CLOSE_GRACE_MS) { animate() }
}

/**
 * 等Expand动画走完,但浮层拿不到Later帧时也必须落位:与Collapse([runOverlayClose])同一形状,帧停超时后由Calls处
 * 直接把Value归位并补UpExpand回调。Wait时长Follow the system的动画速度;极Large的慢动作倍率最多按十倍算,避免卡在Medium间缩放的TimeNone限长。
 */
internal suspend fun runOverlayOpen(reduceMotion: Boolean, animate: suspend () -> Unit) {
    if (reduceMotion) return
    val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor
        ?.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(10f) ?: 1f
    withTimeoutOrNull((CARD_IN_MS * scale).toLong() + OPEN_GRACE_MS) { animate() }
}

private const val CARD_IN_MS = 240
private const val CARD_OUT_MS = 180
private const val CLOSE_GRACE_MS = 500L
private const val OPEN_GRACE_MS = 500L
private const val CARD_FROM_SCALE = 0.6f
private const val SETTLE_FRAMES = 2

/** 卡片此刻的缩放档位:由 [CapsuleController] 随Settings流装进(缩放本身靠Use [LocalDensity],见 [Density.zoomed])。 */
val LocalCapsuleCardScale = staticCompositionLocalOf { CapsuleCardScale.DEFAULT }

/** 卡片缩放:dp 与 sp 等比放Large(哪个分量起作用以 CapsuleCardScaleDensityTest 的实测为准)。 */
internal fun Density.zoomed(factor: Float): Density = Density(density * factor, fontScale * factor)

@Composable
internal fun cardWidth() = LocalCapsuleCardScale.current.width(LocalConfiguration.current.screenWidthDp)
