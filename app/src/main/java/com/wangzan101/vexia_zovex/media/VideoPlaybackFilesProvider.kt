package com.wangzan101.vexia_zovex.media

import androidx.core.content.FileProvider

/** 把缓存里为PlayCopy出来的一份Video以Read only content:// Address交给系统Play器;Workspace本身不开放。 */
class VideoPlaybackFilesProvider : FileProvider()