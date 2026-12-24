package com.wangzan101.vexia_zovex.files.ui

import com.wangzan101.vexia_zovex.chat.FileSource
import com.wangzan101.vexia_zovex.cap.sandbox.SharedFile

/** Files库Select:key 只由Source身份决定,Refresh索引后仍能对Up。 */
internal object LibrarySelection {
    fun inputKey(conversationId: String, path: String): String = "in:$conversationId:$path"

    /** 有 URI 的产物按 URI 合并;None URI 的只能用SourceLocation区分。 */
    fun outputKey(file: SharedFile, source: FileSource): String =
        if (file.uri.isNotBlank()) "out:uri:${file.uri}"
        else "out:src:${source.conversationId}:${source.turnIndex}:${source.runId}:${source.steerIndex}:${file.savedAs}:${file.size}"

    fun toggle(selected: Set<String>, key: String): Set<String> =
        if (key in selected) selected - key else selected + key

    /** Select all只作用于Current筛选出来的行;这些行都选着时Cancel它们。 */
    fun toggleAll(selected: Set<String>, visible: List<String>): Set<String> {
        val keys = visible.toSet()
        return if (keys.isNotEmpty() && keys.all { it in selected }) selected - keys else selected + keys
    }

    /** Refresh后去掉已经不存在的行。 */
    fun prune(selected: Collection<String>, valid: Collection<String>): Set<String> {
        val keys = valid.toSet()
        return selected.filterTo(mutableSetOf()) { it in keys }
    }
}
