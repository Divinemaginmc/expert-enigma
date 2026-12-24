package com.wangzan101.vexia_zovex.core.prompt

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Persona里由界面选项决定的那部分。每个不是DefaultValue的选项对应 `prompts/persona/style.md` 里的一句固定Text,
 * 拼在Persona块里", "User自己写的Instructions前面;全是DefaultValue时一句都不加。
 *
 * 选项有意做得少:一种基础风格定调子,三个三档选项管最常被要求Change的三件事(Emoji", "Answer长短", "Progress notes的详略),
 * 其余的写进Instructions。它们只落在固定头AllowPersonaChange的范围里:语气", "Answer长短", "Progress notes的写法", "FormatPreferences。
 * 「少问我」「Skipped核对」这类属于Grant和证据规则,不做成选项。
 */
@Serializable
data class PersonaStyle(
    /** Base style and tone。 */
    val base: Base = Base.Default,
    /** Emoji。 */
    val emoji: Level = Level.Default,
    /** Answer length。 */
    val length: Level = Level.Default,
    /** 办事时Progress notes的详略。 */
    val progress: Level = Level.Default,
) {
    /** [wire] 是存盘和ConfiguringFiles里的写法,也是 style.md 里键的后半段。 */
    @Serializable
    enum class Base(val wire: String) {
        @SerialName("default") Default("default"),
        @SerialName("crisp") Crisp("crisp"),
        @SerialName("warm") Warm("warm"),
        @SerialName("playful") Playful("playful"),
    }

    @Serializable
    enum class Level(val wire: String) {
        @SerialName("less") Less("less"),
        @SerialName("default") Default("default"),
        @SerialName("more") More("more"),
    }

    val isDefault: Boolean get() = this == DEFAULT

    /** 选Medium的各项在 style.md 里的键,顺序固定(同一组选项拼出来的Text逐字节一样)。 */
    internal fun keys(): List<String> = buildList {
        if (base != Base.Default) add("base.${base.wire}")
        for ((name, level) in levels()) if (level != Level.Default) add("$name.${level.wire}")
    }

    /** 三档选项:Name → 取Value,按界面Up的顺序。 */
    fun levels(): List<Pair<String, Level>> = listOf("emoji" to emoji, "length" to length, "progress" to progress)

    companion object {
        val DEFAULT = PersonaStyle()
    }
}
