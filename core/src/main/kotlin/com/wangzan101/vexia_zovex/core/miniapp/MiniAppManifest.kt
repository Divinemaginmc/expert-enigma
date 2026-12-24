package com.wangzan101.vexia_zovex.core.miniapp

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** 读写 app.json 用的 Json：不认识的键直接报错（清单写错字要早发现），DefaultValue不写出去。 */
val MiniAppJson = Json { ignoreUnknownKeys = false; encodeDefaults = false }

/** uses 里能声明的额外Capabilities：ai 调Light model", "net 页面Go online", "task 派 Vexia Zovex 去办", "script Script动作。 */
val KNOWN_USES = setOf("ai", "net", "task", "script")

/** Mini apps的清单 app.json（设计稿 §6.2）。是否合法由 [ManifestCheck] 判断，解析只管形状。 */
@Serializable
data class MiniAppManifest(
    val schema: Int = 1,
    val name: String,
    val description: String = " ",
    /** 给 Vexia Zovex 看的「什么时候用", "怎么用」，进开局索引。 */
    val forVexiaZovex: String = " ",
    val tables: Map<String, TableDecl> = emptyMap(),
    val actions: Map<String, ActionDecl> = emptyMap(),
    val feeds: List<FeedDecl> = emptyList(),
    val uses: Set<String> = emptySet(),
    /** 界面入口，相对VersionsDirectory。 */
    val ui: String = "ui/index.html",
    /** Quoted的组件库Versions。 */
    val lib: Int = 1,
)

@Serializable
data class TableDecl(val columns: Map<String, ColumnDecl>)

@Serializable
data class ColumnDecl(
    val type: ColType,
    val required: Boolean = false,
    /** 缺省Value；time 列可写 "now"", ""today"，date 列可写 "today"（随写入时刻变，见 [Values.defaultDependsOnNow]）。 */
    val default: JsonElement? = null,
    /** enum 列可选的Value。 */
    val values: List<String> = emptyList(),
    /** ref 列指向的本Apply的表。 */
    val ref: String? = null,
)

/** 列类型（设计稿 §6.3）：money 存整数分", "time 存毫秒", "date 存 yyyy-MM-dd", "file 存 data/files/ Down的相对路径。 */
@Serializable
enum class ColType { text, number, money, bool, time, date, `enum`, ref, json, file }

/** 动作种类（设计稿 §7.1）；前三种是写动作。 */
@Serializable
enum class ActionKind { insert, update, delete, query, aggregate, ask_vexia_zovex, ai, script }

@Serializable
data class ActionDecl(
    val title: String,
    val kind: ActionKind,
    val table: String? = null,
    /** 收哪些列当参数；不写时 insert 收表的All列。 */
    val params: List<String>? = null,
    /** 参数名 → "<列> <比较符>"，如 "from": "at >="。 */
    val filters: Map<String, String> = emptyMap(),
    /** "<列>" or "<列> asc|desc"。 */
    val orderBy: String? = null,
    val limit: Int? = null,
    val groupBy: List<String> = emptyList(),
    val count: Boolean = false,
    val sum: List<String> = emptyList(),
    val avg: List<String> = emptyList(),
    val min: List<String> = emptyList(),
    val max: List<String> = emptyList(),
    /** ask_vexia_zovex 派给 Vexia Zovex 的目标模板。 */
    val goal: String? = null,
    /** ai 动作的Notes词模板。 */
    val prompt: String? = null,
    /** ai 动作的Output交给哪个写动作。 */
    val then: String? = null,
    /** script 动作的Script，相对VersionsDirectory。 */
    val file: String? = null,
    /** script 动作运行前跑的Read only查询：Name → SQL。 */
    val inputs: Map<String, String> = emptyMap(),
    /** script 动作Allow经哪些写动作写入。 */
    val writes: List<String> = emptyList(),
)

/** Data source（设计稿 §9）：什么时候（on）+ 怎么取（goal orNotifications正则）+ 经哪个写动作写（then）。 */
@Serializable
data class FeedDecl(
    val id: String,
    val title: String,
    val on: FeedOn,
    val then: String,
    /** Scheduled", "Web check这两种由None人在场的 Run 去办的目标。 */
    val goal: String? = null,
    /** 固定填进写动作的参数。 */
    val fill: Map<String, JsonElement> = emptyMap(),
    /** Notifications正则没取全参数时用Light model再抽一次。 */
    val ai: Boolean = false,
)

/** 三种触发恰OK写一种。 */
@Serializable
data class FeedOn(val schedule: ScheduleOn? = null, val webCheck: WebCheckOn? = null, val notification: NotificationOn? = null)

/** weekdays 1..7 对应周一到周日。 */
@Serializable
data class ScheduleOn(val everyMinutes: Int? = null, val dailyAt: List<String> = emptyList(), val weekdays: List<Int> = emptyList())

@Serializable
data class WebCheckOn(val condition: String, val everyMinutes: Int)

/** apps 是绑定项（Export时Clear）；match 的命名组直接成为写动作的参数。 */
@Serializable
data class NotificationOn(val apps: List<String> = emptyList(), val match: String)

/** ask_vexia_zovex 的 goal", "ai 的 prompt 里的 `{{参数名}}`（花括号里两侧可以有空格）。 */
private val PLACEHOLDER = Regex("\\{\\{\\s*([^{}\\s]+)\\s*\\}\\}")

/** 模板里Quoted到的参数名，按出现先后", "去重。 */
fun templateParams(template: String): List<String> = PLACEHOLDER.findAll(template).map { it.groupValues[1] }.distinct().toList()

/**
 * 按 [values] 填模板：每个 `{{参数名}}` 一次Use成Value（Value里再出现的 `{{…}}` 不会再被Use）；
 * [values] 里None的参数名原样留着，Calls方先用 [templateParams] 查齐。
 */
fun fillTemplate(template: String, values: Map<String, String>): String =
    PLACEHOLDER.replace(template) { m -> values[m.groupValues[1]] ?: m.value }

/** 解析 app.json；只查 JSON 形状，Content是否合法另用 [ManifestCheck.issues]。 */
fun parseManifest(text: String): Result<MiniAppManifest> = runCatching { MiniAppJson.decodeFromString(MiniAppManifest.serializer(), text) }
