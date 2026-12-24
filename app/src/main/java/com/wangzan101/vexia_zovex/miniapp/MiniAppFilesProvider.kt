package com.wangzan101.vexia_zovex.miniapp

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * Mini apps页面里「Share」「Open」一个 data/files Down的Files：先Copy到 `cache/miniapp-share/<随机>/` 再以Read onlyAddress交出去，
 * Mini apps自己的DataDirectory从不直接对外。Copy件随系统清缓存清掉，[copy] 时也顺手删掉一天前的。
 */
class MiniAppFilesProvider : FileProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("read-only")
        return super.openFile(uri, mode)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val DIR = "miniapp-share"
        private const val KEEP_MS = 24 * 60 * 60 * 1000L

        /**
         * 把 [file] Make a copy交出去用的Read onlyAddress，Copy件叫 [name]（Default原名；当Text看时加 .txt）；
         * Files不在抛 [java.io.FileNotFoundException]。
         */
        fun copy(context: Context, file: File, name: String = file.name): Uri {
            if (!file.isFile) throw java.io.FileNotFoundException(file.name)
            return write(context, name) { file.copyTo(it) }
        }

        /** 在一个New的随机Directory里由 [fill] 写出叫 [name] 的Files，Back它的Read onlyAddress（Export的Package也走这里）。 */
        fun write(context: Context, name: String, fill: (File) -> Unit): Uri {
            val root = File(context.cacheDir, DIR)
            val cutoff = System.currentTimeMillis() - KEEP_MS
            root.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            val out = File(root, UUID.randomUUID().toString()).apply { mkdirs() }.resolve(name)
            fill(out)
            return getUriForFile(context, "${context.packageName}.miniappfiles", out)
        }
    }
}
