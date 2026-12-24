package com.wangzan101.vexia_zovex.core.cap.image

import com.wangzan101.vexia_zovex.core.model.GeneratedImage
import com.wangzan101.vexia_zovex.core.model.ImageCapabilities
import com.wangzan101.vexia_zovex.core.model.ImageReference
import com.wangzan101.vexia_zovex.core.model.ImageRequest
import com.wangzan101.vexia_zovex.core.model.ImageResponse

/**
 * ImagesCapabilities的 App 侧实现:调Image model", "把产物写进Workspace", "把Workspace里的图存进Photos。
 * Workspace路径的规范化", "符号链接检查", "Files句柄核实都由 App 侧做;核心只认 `/workspace/...` 这种路径。
 */
interface ImagePort {
    /** Current选的Image model名，只用于Records。 */
    val modelName: String

    /** the current modelWhat it can do；Tools在发请求前按它RefuseNot supported的Calls。 */
    val capabilities: ImageCapabilities

    /** 发一次Generate/Change图请求；Error抛 [com.wangzan101.vexia_zovex.core.model.ModelError] or [com.wangzan101.vexia_zovex.core.model.ImageError]。 */
    suspend fun generate(request: ImageRequest): ImageResponse

    /** 读Workspace里的一张参考图；路径越界", "不是Images", "太Large时抛 [com.wangzan101.vexia_zovex.core.model.ImageError]。 */
    suspend fun readReference(path: String): ImageReference

    /** 把一张图写进Workspace `/workspace/out/images/`，Back最终路径和字节数；写入经Workspace gate，不覆盖", "不跟随链接。 */
    suspend fun store(image: GeneratedImage, nameHint: String?, prompt: String): StoredImage

    /** 把Workspace里的一张图存进Photos `Pictures/Vexia Zovex`，BackPhotos路径和 content URI。 */
    suspend fun saveToGallery(path: String, name: String?): SavedImage
}

/** 已经写进Workspace的一张图。 */
class StoredImage(val path: String, val bytes: Int, val width: Int, val height: Int)

/** 已经存进Photos的一张图。 */
class SavedImage(val savedAs: String, val uri: String, val bytes: Long)
