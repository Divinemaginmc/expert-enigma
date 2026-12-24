package com.wangzan101.vexia_zovex.task

import java.io.File

/** 账本读不出来时 `AtomicFiles.quarantine(CopyCorrupt)` 留Down的现场Files,New的在后。 */
internal fun File.corruptCopies(): List<File> =
    parentFile?.listFiles { f -> f.name.startsWith("$name.corrupt-") }.orEmpty().sortedBy { it.name }
