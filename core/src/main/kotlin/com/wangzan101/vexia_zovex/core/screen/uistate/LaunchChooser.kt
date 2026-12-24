package com.wangzan101.vexia_zovex.core.screen.uistate

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 系统问「Open哪一个」时列出的一项。[clone]:是不是另一份User里的那个(分身", "工作资料);看不出为 null。 */
data class ChoiceOption(val label: String, val clone: Boolean?)

/** Open app 后系统弹出的「Open哪一个」:[packageName] 是问的那个窗口所在的Package,[options] 是提到这个 App 的选项。 */
data class LaunchChoice(val packageName: String, val options: List<ChoiceOption>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("package", packageName)
        put("options", buildJsonArray {
            for (o in options) add(buildJsonObject { put("label", o.label); o.clone?.let { put("clone", it) } })
        })
    }
}

/**
 * 认「Open哪一个」:Open app 之后,最Up面Use成了别的系统Package的窗口,而且窗口里的选项提到了这个 App 的Name。
 * 同一 App 装在两份User里(分身", "工作资料)时,有的系统先问用哪一份;不认的话会当成没Open,Model就一遍遍重开", "一遍遍被问。
 */
object LaunchChooser {
    /**
     * 窗口元素里提到 App 名 [appLabel] 的可点选项;一个也None为 null(不是在问Open哪一个)。只认可点的:
     * Permissions框一类的Speak明Text也会提到 App 名,但它的按钮Don’t send App 名。
     * [profiles] 是This phone另外几份User的Name:选项里带着它的是另一份,Name正OK是 App 名的是本来那份。
     */
    fun options(appLabel: String, elements: List<UiElement>, profiles: List<String>): List<ChoiceOption>? {
        val label = key(appLabel)
        val picked = optionIndices(appLabel, elements)?.map { elements[it] } ?: return null
        val others = profiles.map(::key).filter { it.isNotEmpty() }
        val counts = picked.groupingBy { key(it.name) }.eachCount()
        return picked.map { e ->
            val name = key(e.name)
            val clone = when {
                others.any { name.contains(it) } -> true
                // 两项Name一模一样(只靠角标区分):光看字分不出哪个是本来那份
                counts.getValue(name) > 1 -> null
                name == label -> false
                else -> null
            }
            ChoiceOption(e.name.replace('\n', ' ').trim(), clone)
        }
    }

    /** [options] 认出的那几个选项在 [elements] 里的Down标(先后不变);不是在问Open哪一个为 null。点选项时用。 */
    fun optionIndices(appLabel: String, elements: List<UiElement>): List<Int>? {
        val label = key(appLabel)
        if (label.isEmpty()) return null
        return elements.indices.filter { elements[it].let { e -> e.clickable && e.name.isNotBlank() && key(e.name).contains(label) } }.ifEmpty { null }
    }

    private fun key(s: String) = s.filterNot(Char::isWhitespace).lowercase()
}

/** This phone的一份User(`pm list users` 的一行):[id] User号,[name] Name(如分身", "工作资料),[running] Running now。 */
data class UserProfile(val id: Int, val name: String, val running: Boolean)

/** 读 `pm list users`", "`pm list packages` 的Output。 */
object AppProfiles {
    private val USER = Regex(" ""UserInfo\{(\d+):(.*):[0-9a-fA-F]+\}(\s+running)?" "")
    private val PACKAGE = Regex(" ""^package:([A-Za-z0-9_.]+)\s*$" "")

    fun parseUsers(output: String): List<UserProfile> = output.lineSequence().mapNotNull { line ->
        val m = USER.find(line) ?: return@mapNotNull null
        UserProfile(m.groupValues[1].toInt(), m.groupValues[2].trim(), m.groupValues[3].isNotEmpty())
    }.toList()

    fun parsePackages(output: String): Set<String> =
        output.lineSequence().mapNotNull { PACKAGE.find(it.trim())?.groupValues?.get(1) }.toSet()

    /** 每个Package也装在哪几份别的User里:[others] 是 User → 那份User装的Package。 */
    fun alsoIn(others: Map<UserProfile, Set<String>>): Map<String, List<String>> {
        val out = linkedMapOf<String, MutableList<String>>()
        for ((user, packages) in others) for (p in packages) out.getOrPut(p) { mutableListOf() } += user.name.ifEmpty { "user ${user.id}" }
        return out
    }
}
