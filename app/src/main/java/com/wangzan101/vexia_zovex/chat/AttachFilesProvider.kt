package com.wangzan101.vexia_zovex.chat

import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider

/**
 * Conversations页Attachments用的 content:// Address(见 res/xml/attach_files.xml),不对外Export,只In use到时临时Grant:
 * - camera/:系统Camera拍的Photo写到这里(拍照时GrantCamera App 写这一个Files),Send时再Copy进Conversation workspaces;
 * - viewing/:点开已Send的Photo", "Files时从WorkspaceCopy出来的一份,交给 App 里的View页(orUser选的别的 App)Read onlyOpen。
 * Workspace本身不开放。除 camera/ 外Read only;不许删", "不许Insert。
 */
class AttachFilesProvider : FileProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r" && uri.pathSegments.firstOrNull() != CAMERA) throw SecurityException("read-only")
        return super.openFile(uri, mode)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        /** 和 attach_files.xml 里的 name 一致:Address的第一段。 */
        const val CAMERA = "camera"

        fun authority(packageName: String) = "$packageName.attachfiles"
    }
}
