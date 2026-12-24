package com.wangzan101.vexia_zovex.about

import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider

/**
 * 走Network proxy时由 Vexia Zovex 自己Down的安装Package,交给系统安装器用的 content:// Address(系统DownloadServerDown的那份由它自己给Address)。
 * 只覆盖UpdatePackageDirectory(见 res/xml/update_files.xml),Read only,不对外Export,安装时临时Grant。
 */
class UpdateFilesProvider : FileProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("read-only")
        return super.openFile(uri, mode)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
