package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.graphics.Bitmap
import android.view.Display
import android.view.accessibility.AccessibilityWindowInfo
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.normalize
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenText
import com.wangzan101.vexia_zovex.media.BitmapImageOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/**
 * 截DownUser此刻在主屏Up看着的那一屏,连同前台 App 和屏Up的字(见 [UserScreenText]:先读None障碍树,不够Time taken认画面Up的字)。
 * 屏Up有防截屏窗口(Screenshot报错,or截出来几乎全黑而屏Up有 App 窗口)时不留画面,只Remember是哪个 App", "截不到。
 * Vexia Zovex 自己的浮层要不要先藏起来由Calls方定(见 [OverlayHost.conceal]);读树时浮层", "Input法本来就不算。
 */
internal object MainScreenCapture {
    private const val TAG = "VexiaZovexScreenCapture"
    private const val JPEG_QUALITY = 88
    /** 认字最多等这么久:超时就只用树里的字。 */
    private const val OCR_WAIT_MS = 4_000L

    sealed interface Result {
        class Captured(val shot: CapturedScreen) : Result
        /** 前台是 Vexia Zovex 自己:不截。 */
        data object Self : Result
        data object Unavailable : Result
    }

    /**
     * 只View窗口根的归属,不遍历文本。[strict](「App access」里禁用了 App)时有认不出归属的窗口就RefuseShare;
     * 没禁用任何 App 时认不出的窗口(游戏", "过场", "弹窗)不碍事,只带认得出的。
     */
    fun sourcePackages(service: ScreenAccessibility, strict: Boolean): Set<String>? {
        val windows = service.windowsOn(Display.DEFAULT_DISPLAY).filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        if (windows.isEmpty()) return null
        val packages = windows.map { it.root?.packageName?.toString() }
        if (strict && packages.any { it.isNullOrBlank() }) return null
        return packages.filterNot { it.isNullOrBlank() }.filterNotNull().toSet()
    }

    /** Screenshot(Calls方已把浮层藏OK)。读树要在Screenshot的同一时刻:截完马Up读。 */
    suspend fun shoot(service: ScreenAccessibility): Pair<ScreenAccessibility.MainShot, ScreenRead?> {
        val shot = service.takeMainScreenshot()
        val read = runCatching { readTree(service) }.getOrNull()
        return shot to read
    }

    /** Read only树", "不Screenshot:画面由别处给(Default数字助理拿到的Screenshot),再交给 [build]。 */
    fun read(service: ScreenAccessibility): ScreenRead? = runCatching { readTree(service) }.getOrNull()

    /** 截Down的画面和树Edit成一屏(在Background:编码", "认字);[topInset]/[bottomInset] 是Status栏", "导航条占掉的像素。 */
    suspend fun build(
        service: ScreenAccessibility, shot: ScreenAccessibility.MainShot, read: ScreenRead?,
        topInset: Int, bottomInset: Int, appLabel: (String) -> String,
    ): Result = withContext(Dispatchers.Default) {
        val pkg = read?.topPackage
        if (pkg == service.packageName) {
            (shot as? ScreenAccessibility.MainShot.Ok)?.bitmap?.recycle()
            return@withContext Result.Self
        }
        val now = System.currentTimeMillis()
        val label = pkg?.let(appLabel)
        when (shot) {
            is ScreenAccessibility.MainShot.Failed -> {
                VexiaZovexLog.w(TAG, "screenshot failed: ${shot.code}")
                Result.Unavailable
            }
            ScreenAccessibility.MainShot.Secure -> Result.Captured(CapturedScreen(null, UserScreen(" ", now, pkg, label, blocked = true)))
            is ScreenAccessibility.MainShot.Ok -> {
                val bmp = shot.bitmap
                try {
                    val jpeg = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray()
                    // 安卓 12 以前防截屏的窗口截出来是黑的:屏Up有 App 窗口而画面几乎全黑就当作截不到,不发黑图
                    if (read?.anyAppWindow != false && BitmapImageOps.isMostlyBlack(jpeg)) {
                        return@withContext Result.Captured(CapturedScreen(null, UserScreen(" ", now, pkg, label, blocked = true)))
                    }
                    val snap = read?.let { snapshotOf(it, bmp.width, bmp.height) }
                    val ocr = if (snap != null && UserScreenText.needsOcr(snap)) recognize(bmp) else null
                    val (lines, fromOcr) = snap?.let {
                        UserScreenText.lines(it, ocr, top = normalize(topInset, bmp.height), bottom = normalize(bmp.height - bottomInset, bmp.height))
                    } ?: (emptyList<com.wangzan101.vexia_zovex.core.screen.user.ScreenLine>() to false)
                    Result.Captured(CapturedScreen(jpeg, UserScreen(" ", now, pkg, label, lines = lines, fromOcr = fromOcr)))
                } finally {
                    bmp.recycle()
                }
            }
        }
    }

    /** 主屏Up属于 App 的窗口(Status栏", "导航栏", "Input法", "浮层不算)读成元素。 */
    private fun readTree(service: ScreenAccessibility): ScreenRead {
        val windows = service.windowsOn(Display.DEFAULT_DISPLAY).filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val m = service.resources.displayMetrics
        val size = runCatching { service.overlays().area() }.getOrNull()
        return ScreenReader.read(windows, size?.width ?: m.widthPixels, size?.height ?: m.heightPixels)
    }

    private fun snapshotOf(r: ScreenRead, width: Int, height: Int) = ScreenSnapshot(
        snapshotId = "user-screen", packageName = r.topPackage, elements = r.entries.map { it.element },
        width = width, height = height, hasWindow = r.anyAppWindow, windows = r.windows,
    )

    internal fun snapshot(read: ScreenRead, width: Int, height: Int) = snapshotOf(read, width, height)

    private suspend fun recognize(bmp: Bitmap) = try {
        withTimeoutOrNull(OCR_WAIT_MS) { PhoneOcr.read(bmp.copy(Bitmap.Config.ARGB_8888, false)) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        VexiaZovexLog.w(TAG, "text recognition failed", e)
        null
    }
}
