package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.graphics.Bitmap
import android.view.Gravity
import android.widget.Toast
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.phone.a11y.MainScreenCapture
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayConceal
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayPlacement
import com.wangzan101.vexia_zovex.cap.phone.a11y.OverlayWindow
import com.wangzan101.vexia_zovex.cap.phone.a11y.PhoneOcr
import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.capsule.CapsuleController.Companion.TAG
import com.wangzan101.vexia_zovex.capsule.region.RegionBitmap
import com.wangzan101.vexia_zovex.capsule.region.RegionCaptureOverlay
import com.wangzan101.vexia_zovex.capsule.region.RegionDelivery
import com.wangzan101.vexia_zovex.capsule.region.RegionEdit
import com.wangzan101.vexia_zovex.capsule.region.RegionInputState
import com.wangzan101.vexia_zovex.capsule.region.RegionText
import com.wangzan101.vexia_zovex.capsule.region.regionDelivery
import com.wangzan101.vexia_zovex.capsule.region.RegionCaptureAttach
import com.wangzan101.vexia_zovex.capsule.region.regionCaptureFinish
import com.wangzan101.vexia_zovex.capsule.region.regionInputAfter
import com.wangzan101.vexia_zovex.capsule.region.spansOf
import com.wangzan101.vexia_zovex.chat.ui.screenThumbnail
import com.wangzan101.vexia_zovex.core.screen.uistate.VisibleTextLine
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenText
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.media.BitmapImageOps
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.animationsOff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Long-pressing卡片里的Camera:藏起自己的浮层后马Up截整屏,铺成 1:1 冻结帧让User框选。Cancel不Change已有Input和待发图。 */
internal fun CapsuleController.startRegionCapture() {
    if (capturing) return
    capturing = true
    val snapshot = inputUi
    scope.launch { runRegionCapture(snapshot, into = null) }
}

/**
 * 藏起浮层后截整屏并框选。[into] 为空时挂回Current已开的卡片(CameraLong-pressing);
 * 为扇形「Ask about this screen」挑OK那张Chat卡片时,Done才Open它并挂Up选区,Cancel不Open", "不ChangeInput。
 * Calls前须已把 [capturing] 立为 true,框选期间胶囊和扇形都保持藏着。
 */
internal suspend fun CapsuleController.runRegionCapture(snapshot: CardInputUi, into: CardView.Chat?) {
    val job = currentCoroutineContext().job
    regionSession.begin(job)
    var conceal: OverlayConceal? = null
    var bitmap: Bitmap? = null
    var pending: PendingScreen? = null
    var confirmed = false
    try {
        val fresh = takeFreshShot(keepHidden = true)
        if (fresh != null) {
            conceal = fresh.conceal
            when (val shot = fresh.shot) {
                is ScreenAccessibility.MainShot.Failed -> VexiaZovexLog.w(TAG, "region screenshot failed: ${shot.code}")
                is ScreenAccessibility.MainShot.Secure -> {
                    pending = blockedScreen(fresh)
                    confirmed = true
                }
                is ScreenAccessibility.MainShot.Ok -> {
                    val bmp = shot.bitmap
                    bitmap = bmp
                    if (BitmapImageOps.isMostlyBlack(bmp)) {
                        bmp.recycle()
                        bitmap = null
                        pending = blockedScreen(fresh)
                        confirmed = true
                    } else {
                        val screenW = fresh.area.width.takeIf { it > 0 } ?: bmp.width
                        val screenH = fresh.area.height.takeIf { it > 0 } ?: bmp.height
                        val snap = fresh.read?.let { MainScreenCapture.snapshot(it, screenW, screenH) }
                        val edit = editRegion(bmp, fresh.area.insetTop, fresh.area.insetBottom)
                        val crop = edit?.crop
                        val delivery = regionDelivery(edit)
                        // Done只挂Up待发图,不CallsSend,也不写入系统Photos。
                        if (delivery == RegionDelivery.Restore || edit == null || crop == null) {
                            confirmed = false
                        } else if (fresh.sources.any { !(context.applicationContext as VexiaZovexApp).appAccess.current().canShare(it) }) {
                            Toast.makeText(context, tr(R.string.appaccess_share_expired), Toast.LENGTH_SHORT).show()
                            confirmed = false
                        } else {
                            // Speech input放到Done之后。框选过程Medium不拷整图", "不做 OCR。
                            val recognized = if (snap != null && UserScreenText.needsOcr(snap)) recognizeRegion(bmp) else null
                            val spans = spansOf(
                                fresh.read?.entries?.map { it.element }.orEmpty(),
                                screenW, screenH, recognized, bmp.width, bmp.height,
                            )
                            val captured = withContext(Dispatchers.Default) { encodeRegion(bmp, edit, spans, fresh) }
                            val thumb = captured.jpeg?.let { bytes -> withContext(Dispatchers.Default) { screenThumbnail(bytes) } }
                            pending = PendingScreen(captured, thumb)
                            confirmed = true
                        }
                    }
                }
            }
        }
    } finally {
        regionSession.finished(job)
        bitmap?.let { if (!it.isRecycled) it.recycle() }
        conceal?.restore()
        capturing = false
        syncWindowVisibility()
        syncPanelWindow()
    }
    val finish = regionCaptureFinish(fromAskScreen = into != null, confirmed = confirmed, cardOpen = expanded, inputOpen = snapshot.open)
    when (finish.attach) {
        RegionCaptureAttach.OpenTarget -> {
            val target = into ?: return
            pinned = target
            open()
            refresh()
            inputUi = inputUi.copy(open = false, screen = pending)
            if (confirmed) {
                flash++
                wake()
            }
        }
        RegionCaptureAttach.StageOnCard -> {
            if (pending != null && pending.shot.screen.blocked) {
                inputUi = snapshot.copy(open = false, screen = pending)
            } else {
                restoreRegionInput(snapshot, pending)
            }
            if (confirmed) {
                flash++
                wake()
            }
        }
        RegionCaptureAttach.RestoreCard -> restoreRegionInput(snapshot, null)
        RegionCaptureAttach.None -> Unit
    }
    if (finish.reopenInput) openInput()
    refresh()
}

/** Cancel留Down原来的待发图;确认只把待发图Use成选区,Input框里的字不动。 */
internal fun CapsuleController.restoreRegionInput(snapshot: CardInputUi, pending: PendingScreen?) {
    val previous = if (snapshot.screen != null) PREVIOUS_SCREEN else null
    val replacement = if (pending != null) REGION_SCREEN else null
    val after = regionInputAfter(RegionInputState(snapshot.draft, snapshot.open, previous), replacement)
    val screen = if (after.screenToken == REGION_SCREEN) pending else snapshot.screen
    // open 先写成 false,OK让 openInput 真正把焦点和Input法要回来
    inputUi = snapshot.copy(draft = after.draft, open = false, screen = screen)
}

private fun CapsuleController.blockedScreen(fresh: FreshShot): PendingScreen {
    val pkg = fresh.read?.topPackage
    val shot = CapturedScreen(null, UserScreen(" ", System.currentTimeMillis(), pkg, pkg?.let { appLabel(it) }, blocked = true), fresh.sources)
    return PendingScreen(shot, null)
}

private suspend fun recognizeRegion(bmp: Bitmap): List<VisibleTextLine>? = withContext(Dispatchers.Default) {
    val copy = runCatching { bmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return@withContext null
    readOcr(copy)
}

private suspend fun readOcr(copy: Bitmap): List<VisibleTextLine>? = try {
    // PhoneOcr 会回收这份副本。原图留给冻结帧,确认前不做第二次Speech input。
    PhoneOcr.read(copy)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    VexiaZovexLog.w(TAG, "region text recognition failed", e)
    null
}

private fun CapsuleController.encodeRegion(
    bitmap: Bitmap,
    edit: RegionEdit,
    spans: List<com.wangzan101.vexia_zovex.capsule.region.RegionSpan>,
    fresh: FreshShot,
): CapturedScreen {
    val cropped = RegionBitmap.render(bitmap, edit.crop, edit.marks)
    try {
        val jpeg = RegionBitmap.jpeg(cropped)
        val (lines, fromOcr) = RegionText.apply(spans, edit.marks, edit.crop)
        val pkg = fresh.read?.topPackage
        return CapturedScreen(
            jpeg,
            UserScreen(" ", System.currentTimeMillis(), pkg, pkg?.let { appLabel(it) }, lines = lines, fromOcr = fromOcr),
            fresh.sources,
        )
    } finally {
        if (!cropped.isRecycled) cropped.recycle()
    }
}

private suspend fun CapsuleController.editRegion(bitmap: Bitmap, insetTop: Int, insetBottom: Int): RegionEdit? =
    suspendCancellableCoroutine { cont ->
        val host = windowOn?.overlays()
        if (host == null) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        var window: OverlayWindow? = null
        fun finish(result: RegionEdit?, rotated: Boolean) {
            if (!cont.isActive) return
            val w = window
            window = null
            w?.close()
            if (rotated) Toast.makeText(context, tr(R.string.region_capture_rotated), Toast.LENGTH_SHORT).show()
            cont.resume(result)
        }
        val opened = host.open(OverlayPlacement(Gravity.TOP or Gravity.START), secure = true) {
            VexiaZovexTheme(reduceMotion = animationsOff(context)) {
                RegionCaptureOverlay(
                    bitmap = bitmap,
                    insetTopPx = insetTop,
                    insetBottomPx = insetBottom,
                    onCancel = { finish(null, false) },
                    onConfirm = { finish(it, false) },
                    onRotated = { finish(null, true) },
                    onIme = { show -> window?.setFocusable(true, showIme = show) },
                )
            }
        }
        if (opened == null) {
            if (cont.isActive) cont.resume(null)
            return@suspendCancellableCoroutine
        }
        window = opened
        regionSession.attach { opened.close() }
        opened.setFullScreen(true)
        opened.fillContent()
        opened.setFocusable(true, showIme = false)
        opened.onBack { finish(null, false) }
        cont.invokeOnCancellation { opened.close() }
    }

private const val PREVIOUS_SCREEN = "previous"
private const val REGION_SCREEN = "region"
