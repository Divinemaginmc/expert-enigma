package com.wangzan101.vexia_zovex.core.export

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

enum class ExportPhase { Preparing, Rendering, Packaging, Delivering }

data class ExportProgress(
    val phase: ExportPhase,
    val done: Int,
    val total: Int,
    val bytesWritten: Long = 0,
)

/** 后端往暂存Directory里写条目;路径由 [ExportNames.entryPath] 校验。 */
interface ExportSink {
    fun open(path: String): OutputStream
}

class DirectoryExportSink(private val root: File) : ExportSink {
    override fun open(path: String): OutputStream {
        val safe = ExportNames.entryPath(path)
        val file = File(root, safe)
        file.parentFile?.mkdirs()
        return FileOutputStream(file)
    }
}

/** 一种Format的渲染器;按Format编号查哪个后端由Calls方的映射决定。 */
interface ExportBackend {
    /** 写出的主Files是 `document.<extension>`。 */
    val extension: String

    suspend fun render(
        document: ExportDocument,
        assets: ExportAssetReader,
        sink: ExportSink,
        progress: (ExportProgress) -> Unit,
    )
}
