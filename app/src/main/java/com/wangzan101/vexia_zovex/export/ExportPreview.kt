package com.wangzan101.vexia_zovex.export

import com.wangzan101.vexia_zovex.core.export.ExportWarning
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** 文本Preview直接BackContent；HTML Preview把本次暂存Directory的所有权交给Calls方。 */
sealed interface ExportPreview {
    val warnings: List<ExportWarning>

    data class Text(
        val formatId: String,
        val text: String,
        override val warnings: List<ExportWarning>,
        val truncated: Boolean = false,
    ) : ExportPreview

    data class Html(
        val directory: File,
        val entry: String,
        override val warnings: List<ExportWarning>,
    ) : ExportPreview {
        private val released = AtomicBoolean(false)

        /** Turn offPrevieworLeave面板时Calls；重复释放不会误删LaterPreview的Directory。 */
        fun release() {
            if (released.compareAndSet(false, true)) directory.deleteRecursively()
        }
    }
}
