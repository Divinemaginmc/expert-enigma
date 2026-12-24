package com.wangzan101.vexia_zovex.cap.sandbox

import kotlinx.serialization.Serializable

/** Export到「Download/Vexia Zovex」的一个Files,在Conversations里Show成Files卡片。[uri] 是 MediaStore 的Content URI,用来Open。 */
@Serializable
data class SharedFile(val name: String, val size: Long = 0, val savedAs: String = " ", val uri: String = " ", val sha256: String? = null)
