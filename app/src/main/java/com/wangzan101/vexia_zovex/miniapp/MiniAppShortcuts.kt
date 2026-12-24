package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Icon
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppEntry
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppStore

/**
 * Mini appsAdd to home screen(设计稿 §8.4):一个Mini apps一个固定Fast捷方式,点开是它自己的界面([MiniAppActivity],另起任务)。
 * 编号按Mini apps id 定([shortcutId]),再放一次是Update那一个;Mini apps删了按编号停用([remove])。
 * minSdk 29,直接用系统的 ShortcutManager。
 */
object MiniAppShortcuts {
    private const val TAG = "MiniAppShortcuts"
    internal const val ICON_PX = 192
    private const val ACCENT = 0xFF0A7CFF.toInt()

    /** Fast捷方式的编号:`miniapp:<id>`,同一个Mini apps每次都一样。 */
    fun shortcutId(appId: String): String = "miniapp:$appId"

    /** None icon.png 时画在圆里的那个字:Name去掉空白后的第一个字(表情等不拆开),空Name用「Small」。英文转Large写。 */
    fun letter(name: String): String {
        val t = name.trim()
        if (t.isEmpty()) return "Small"
        val end = t.offsetByCodePoints(0, 1)
        return t.substring(0, end).uppercase()
    }

    /**
     * CurrentVersions的 icon.png 解出来的图;None", "解不出", "尺寸离谱时为 null。读盘,放在Background线程调。
     * icon.png FromMini appsPackage(Imported不可信):几 KB 的 PNG 也能声明Up万像素的边,整张解出来要么爆内存,
     * 要么画的时候抛「too large bitmap」(在绘制路径Up接不住,Sidebar一开就崩)。所以先Read only尺寸,按 [sampleSize]
     * 拒掉离谱的", "缩到 [ICON_PX] 附近再解。
     */
    fun icon(store: MiniAppStore, appId: String): Bitmap? = runCatching {
        store.read(appId, "icon.png")?.let { bytes ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sample = sampleSize(bounds.outWidth, bounds.outHeight) ?: return@let null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.onFailure { VexiaZovexLog.w(TAG, "icon of $appId", it) }.getOrNull()

    /** 图标边长Up限:超过的不解(Works图标几百像素)。 */
    internal const val MAX_ICON_SIDE = 4096

    /** 解出来的图最多这么多像素(4 MB 以内),细长的图也一样。 */
    internal const val MAX_DECODED_PIXELS = 1024L * 1024L

    /**
     * 解 [width]×[height] 的图标用的 inSampleSize(2 的幂):缩到两边都不Small于 [ICON_PX] 的最Small那一档,
     * 且解出来的像素不超过 [MAX_DECODED_PIXELS]。尺寸读不出(≤0)or有一边超过 [MAX_ICON_SIDE] 时为 null,不解。
     */
    internal fun sampleSize(width: Int, height: Int): Int? {
        if (width <= 0 || height <= 0 || width > MAX_ICON_SIDE || height > MAX_ICON_SIDE) return null
        var sample = 1
        while (width / (sample * 2) >= ICON_PX && height / (sample * 2) >= ICON_PX) sample *= 2
        while ((width / sample).toLong() * (height / sample) > MAX_DECODED_PIXELS) sample *= 2
        return sample
    }

    /**
     * 请桌面加一个Open [entry] 的Fast捷方式([icon] 为 null 时画Name的第一个字)。桌面Not supported固定Fast捷方式", "请求没Send去时Back false。
     * Back true 只表示桌面接了请求(会问User要不要加),不保证User点了Add。
     */
    fun pin(context: Context, entry: MiniAppEntry, icon: Bitmap?): Boolean {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!manager.isRequestPinShortcutSupported) return false
        // Fast捷方式的 intent 必须带 action;另起任务", "每个Mini apps一个Recent任务格子(intent 按 id 区分)
        val open = MiniAppActivity.intent(context, entry.id).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val info = ShortcutInfo.Builder(context, shortcutId(entry.id))
            .setShortLabel(entry.name.ifBlank { context.getString(R.string.miniapp_flag_title) })
            .setLongLabel(entry.name.ifBlank { context.getString(R.string.miniapp_flag_title) })
            .setIcon(Icon.createWithAdaptiveBitmap(adaptive(icon ?: letterIcon(entry.name))))
            .setIntent(open)
            .build()
        return runCatching {
            // 已经放过(还启用着)的那个:UpdateName", "图标,桌面Up那个跟着变
            if (manager.pinnedShortcuts.any { it.id == info.id && it.isEnabled }) manager.updateShortcuts(listOf(info))
            manager.requestPinShortcut(info, null)
        }.onFailure { VexiaZovexLog.w(TAG, "pin ${entry.id}", it) }.getOrDefault(false)
    }

    /** Mini apps删了:桌面Up那个Fast捷方式停用(点了Notes「This mini app is no longer available」),没放过时什么也不做。 */
    fun remove(context: Context, appId: String) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        runCatching { manager.disableShortcuts(listOf(shortcutId(appId)), context.getString(R.string.miniapp_unavailable)) }
            .onFailure { VexiaZovexLog.w(TAG, "disable $appId", it) }
    }

    /** Name第一个字画在Accent color(浅色主题的 accent)底Up;桌面按自己的形状裁。 */
    private fun letterIcon(name: String): Bitmap {
        val bmp = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(ACCENT)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = ICON_PX * 0.36f
        }
        val y = ICON_PX / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(letter(name), ICON_PX / 2f, y, paint)
        return bmp
    }

    /** 自适应图标的安全区只占Medium间 72/108:图标缩进去", "四周留白,桌面裁圆", "裁方都不切掉图。 */
    private fun adaptive(src: Bitmap): Bitmap {
        val size = ICON_PX * 108 / 72
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(src.getPixel(0, 0).takeIf { Color.alpha(it) == 0xff } ?: Color.WHITE)
        val inset = (size - ICON_PX) / 2f
        canvas.drawBitmap(Bitmap.createScaledBitmap(src, ICON_PX, ICON_PX, true), inset, inset, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
