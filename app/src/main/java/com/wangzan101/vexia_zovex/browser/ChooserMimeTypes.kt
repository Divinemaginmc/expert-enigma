package com.wangzan101.vexia_zovex.browser

/** WebFilesChoose框给的类型 → 系统Choose器的 MIME 类型。 */
object ChooserMimeTypes {
    /**
     * Extensions名(以 `.` 开头)交给 [mimeOf] Use成 MIME,Other原样;空的丢掉;一个都None时用All类型。
     */
    fun of(acceptTypes: List<String>, mimeOf: (String) -> String?): List<String> {
        val types = acceptTypes.mapNotNull { raw ->
            val t = raw.trim()
            when {
                t.isEmpty() -> null
                t.startsWith(".") -> mimeOf(t.removePrefix(".").lowercase())
                else -> t
            }
        }.distinct()
        return types.ifEmpty { listOf("*/*") }
    }
}
