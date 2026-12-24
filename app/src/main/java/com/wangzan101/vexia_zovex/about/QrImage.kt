package com.wangzan101.vexia_zovex.about

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.wangzan101.vexia_zovex.R

/** 作者的WeChat二维码(随 App 打Package,Use码只Use res/drawable-nodpi/wechat_qr.jpg)。 */
object QrImage {
    val RES = R.drawable.wechat_qr
    private const val FILE_NAME = "Vexia Zovex-author-wechat.jpg"

    /**
     * 存进Photos的 Pictures/Vexia Zovex。经 MediaStore 写自己New的Images不要存储Permissions(安卓 10 起如此,Vexia Zovex 最LowSupported安卓 11)。
     * 写完前标成待定,别的 App 看不到半张图;Error时删掉那一条。
     */
    fun saveToPictures(context: Context): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Vexia Zovex")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return false
        return runCatching {
            resolver.openOutputStream(uri)!!.use { out -> context.resources.openRawResource(RES).use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            true
        }.getOrElse {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }
}
