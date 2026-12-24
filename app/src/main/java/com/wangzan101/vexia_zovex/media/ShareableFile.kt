package com.wangzan101.vexia_zovex.media

import android.net.Uri

/** 一个可以交给别的 App Read的Files:content URI 与 MIME。 */
class ShareableFile(val uri: Uri, val mime: String)
