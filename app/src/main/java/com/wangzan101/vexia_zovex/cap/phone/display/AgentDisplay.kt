package com.wangzan101.vexia_zovex.cap.phone.display

import com.wangzan101.vexia_zovex.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.wangzan101.vexia_zovex.media.copyStridedFrame
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Agent 专用的Virtual display。画面Output到本进程的 ImageReader,Screenshot不依赖None障碍ScreenshotAPI type。
 * 帧处理限速到 ≤10 帧/秒:来帧时若离Up次处理不足 100ms 就延后到期再取最New一帧,
 * 期间旧帧由 acquireLatestImage 丢弃。
 */
class AgentDisplay(
    private val shell: IVexiaZovexShell,
    @Volatile private var bufferWidth: Int,
    @Volatile private var bufferHeight: Int,
    private var dpi: Int,
    private val displayManager: DisplayManager,
) {
    private val thread = HandlerThread("agent-display").apply { start() }
    private val handler = Handler(thread.looper)
    private var reader = ImageReader.newInstance(bufferWidth, bufferHeight, PixelFormat.RGBA_8888, 2)

    val displayId: Int

    // ImageReader UseCurrent缓冲区的物理尺寸;Apply的逻辑坐标随Virtual display旋转,与主屏的方向None关。
    private val geometry get() = DisplayFrameGeometry(bufferWidth, bufferHeight,
        displayManager.getDisplay(displayId)?.rotation ?: Surface.ROTATION_0)
    val width: Int get() = geometry.width
    val height: Int get() = geometry.height

    private val _frames = MutableStateFlow<Bitmap?>(null)
    /** Live view:限速 ≤10 帧/秒,普通Preview短边 ≤360，双栏调整Virtual display后短边 ≤720。 */
    val frames: StateFlow<Bitmap?> = _frames.asStateFlow()

    private val frameLock = Any()
    private var fullFrame: Bitmap? = null // 带行填充的整帧,宽 = rowStride / pixelStride
    private var scratch: ByteBuffer? = null // 缓冲比整帧短时垫用,只在帧线程Up动
    private var hasFrame = false
    private var frameGeometry = DisplayFrameGeometry(bufferWidth, bufferHeight, Surface.ROTATION_0)
    private var lastProcessedAt = 0L
    private var pending = false
    /** Virtual display生产者的单调时钟纳秒Time戳，与整帧和缩略帧一起在 frameLock Down发布。 */
    private var frameTimestampNanos = 0L
    @Volatile private var released = false

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    @Volatile private var previewLimit = PREVIEW_SHORT_SIDE
    @Volatile private var interactive = false
    @Volatile private var activeFrameIntervalMs = FRAME_INTERVAL_MS
    private fun effectivePreviewLimit(): Int = if (interactive) maxOf(previewLimit, INTERACTIVE_SHORT_SIDE) else previewLimit
    internal val previewWidth get() = geometry.let { it.previewSize(it.previewWidth(effectivePreviewLimit())).first }
    internal val previewHeight get() = geometry.let { it.previewSize(it.previewWidth(effectivePreviewLimit())).second }

    private val process = Runnable {
        pending = false
        lastProcessedAt = SystemClock.uptimeMillis()
        processLatest()
    }
    private val refreshPreview = Runnable { refreshPreviewFrame() }

    init {
        val id = try {
            shell.createDisplay(reader.surface, bufferWidth, bufferHeight, dpi)
        } catch (t: Throwable) {
            closeLocal()
            throw t
        }
        if (id < 0) {
            closeLocal()
            throw IllegalStateException("createDisplay failed")
        }
        displayId = id
        ScreenAccessibility.eventClock(displayId)
        reader.setOnImageAvailableListener({ schedule() }, handler)
        // 建屏期间可能已经有帧排进来;先有正确的屏号,再处理这些帧。
        handler.post { schedule() }
    }

    /** 在帧线程UpUse接收器，保持同一 displayId 和Apply任务；Error时ResumeUse旧画面。 */
    suspend fun resize(newWidth: Int, newHeight: Int, newDpi: Int): Boolean = kotlin.coroutines.suspendCoroutine { continuation ->
        if (released) { continuation.resumeWith(Result.success(false)); return@suspendCoroutine }
        val posted = handler.post {
            if (released) { continuation.resumeWith(Result.success(false)); return@post }
            val target = geometry.resized(newWidth, newHeight)
            if (bufferWidth == target.bufferWidth && bufferHeight == target.bufferHeight && dpi == newDpi) {
                continuation.resumeWith(Result.success(true)); return@post
            }
            var next: ImageReader? = null
            val resized = try {
                next = ImageReader.newInstance(target.bufferWidth, target.bufferHeight, PixelFormat.RGBA_8888, 2)
                if (!shell.resizeDisplay(displayId, next.surface, target.bufferWidth, target.bufferHeight, newDpi)) false else {
                    reader.setOnImageAvailableListener(null, null)
                    reader.close()
                    synchronized(frameLock) {
                        previewLimit = 720
                        bufferWidth = target.bufferWidth
                        bufferHeight = target.bufferHeight
                        dpi = newDpi
                        fullFrame?.recycle()
                        fullFrame = null
                        hasFrame = false
                        frameTimestampNanos = 0L
                        _frames.value = null
                    }
                    reader = next
                    next = null
                    reader.setOnImageAvailableListener({ schedule() }, handler)
                    schedule()
                    true
                }
            } catch (_: Exception) { false }
            finally { next?.close() }
            continuation.resumeWith(Result.success(resized))
        }
        if (!posted) continuation.resumeWith(Result.success(false))
    }

    private fun schedule() {
        if (pending || released) return
        pending = true
        val wait = lastProcessedAt + activeFrameIntervalMs - SystemClock.uptimeMillis()
        if (wait > 0) handler.postDelayed(process, wait) else handler.post(process)
    }

    /**
     * 动态切Use交互High刷模式(720p @ ~30fps)与Background省电档:
     * UserExpandSmall窗Turn on操控时升至High帧率与清晰Preview,退出后立即回落到基础档(保留双栏 resize 后的 previewLimit)。
     */
    fun setInteractiveQuality(interactive: Boolean) {
        val nextInterval = if (interactive) INTERACTIVE_FRAME_INTERVAL_MS else FRAME_INTERVAL_MS
        val upgraded = (interactive && !this.interactive) || nextInterval < activeFrameIntervalMs
        this.interactive = interactive
        activeFrameIntervalMs = nextInterval
        if (upgraded && !released) {
            handler.post(refreshPreview)
        }
    }

    private fun processLatest() {
        if (released) return
        val image = try {
            reader.acquireLatestImage()
        } catch (t: Throwable) {
            // 没拿到New帧时沿用现有null/New鲜度保护;留Down取帧Error证据,不把旧帧当New帧。
            VexiaZovexLog.w(TAG, "acquireLatestImage failed: ${t.javaClass.simpleName}", t)
            null
        } ?: return
        try {
            val plane = image.planes[0]
            val strideWidth = plane.rowStride / plane.pixelStride
            val capturedGeometry = geometry
            synchronized(frameLock) {
                var bmp = fullFrame
                if (bmp == null || bmp.width != strideWidth) {
                    bmp?.recycle()
                    bmp = Bitmap.createBitmap(strideWidth, bufferHeight, Bitmap.Config.ARGB_8888)
                    fullFrame = bmp
                }
                // Last一行可能Don’t send填充,缓冲比整块位图短:直接拷会抛异常,copyStridedFrame 先垫等长的缓冲
                scratch = copyStridedFrame(bmp!!, plane.buffer, scratch)
                hasFrame = true
                // 限速or线程调度会延后消费，不能把Copy位图的时刻记成帧时刻。
                frameTimestampNanos = image.timestamp
                frameGeometry = capturedGeometry
                _frames.value = uprightDisplayFrame(bmp, capturedGeometry, capturedGeometry.previewWidth(effectivePreviewLimit()), paint)
            }
        } finally {
            image.close()
        }
    }

    /** 最New一帧的整幅 PNG;还没收到画面时Back null。 */
    fun latestFramePng(): ByteArray? {
        val crop = latestFrameBitmap() ?: return null
        return try {
            ByteArrayOutputStream().also { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        } finally {
            crop.recycle()
        }
    }

    /** 最New已发布帧的单调时钟纳秒Time戳。 */
    fun lastFrameAt(): Long? = synchronized(frameLock) {
        frameTimestampNanos.takeIf { !released && it > 0 }
    }

    /** OCR Use原始尺寸的画面副本，避免 PNG 编码和解码；Calls方负责 recycle。 */
    fun latestFrameBitmap(): Bitmap? = synchronized(frameLock) {
        val bmp = fullFrame
        if (!hasFrame || bmp == null) null else uprightDisplayFrame(bmp, frameGeometry, paint = paint)
    }

    /** 最New一帧转正后缩到宽 [width] 的副本(ChatGPT Skydive 推流用);None yet画面为 null。Calls方负责 recycle。 */
    fun latestFrameScaled(width: Int): Bitmap? = synchronized(frameLock) {
        val bmp = fullFrame
        if (!hasFrame || bmp == null || released) null else uprightDisplayFrame(bmp, frameGeometry, width, paint)
    }

    /** 静态页面未触发New帧时，直接从缓存整帧按Current清晰度重New发布缩略Preview帧。 */
    private fun refreshPreviewFrame(): Bitmap? = synchronized(frameLock) {
        val bmp = fullFrame
        if (released || !hasFrame || bmp == null) return null
        uprightDisplayFrame(bmp, frameGeometry, frameGeometry.previewWidth(effectivePreviewLimit()), paint).also {
            _frames.value = it
        }
    }

    fun release() {
        if (released) return
        released = true
        ScreenAccessibility.releaseDisplayClock(displayId)
        runCatching { shell.releaseDisplay(displayId) }
        closeLocal()
        _frames.value = null
    }

    private fun closeLocal() {
        released = true
        handler.removeCallbacks(process)
        handler.removeCallbacks(refreshPreview)
        // 在帧线程Up收尾,避免与Working on it的帧并发
        handler.post {
            reader.close()
            synchronized(frameLock) {
                fullFrame?.recycle()
                fullFrame = null
                hasFrame = false
            }
        }
        thread.quitSafely()
    }

    private companion object {
        const val TAG = "AgentDisplay"
        const val PREVIEW_SHORT_SIDE = 360
        const val FRAME_INTERVAL_MS = 100L
        const val INTERACTIVE_SHORT_SIDE = 720
        const val INTERACTIVE_FRAME_INTERVAL_MS = 33L
    }
}
