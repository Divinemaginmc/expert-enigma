package com.wangzan101.vexia_zovex.core.screen.observation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 一条观察是哪一类:[Read] 读到的界面or页面(App 的界面Status", "Web正文", "WebScript与网络响应);[Output] 命令与Script的Output", "FilesContent与路径;
 * [Reply] 别的 AI 的Answer(子任务", "外部Server);[UserSaid] User给的(对提问的Answer", "Memory);[Attachment] UserorTools给的Files", "Images;
 * [Fact] Tools结果里的事实(Open了哪个 App", "URL与Title)。核心只按这几类处理,不认识具体Capabilities。
 */
enum class ObsKind(val wire: String) {
    Read("read"), Output("output"), Reply("reply"), UserSaid("user_said"), Attachment("attachment"), Fact("fact");

    companion object {
        private val byWire = entries.associateBy { it.wire }
        fun ofWire(w: String?): ObsKind? = w?.let(byWire::get)
    }
}

/** 观察的出处可信到什么程度。[Untrusted]:Web", "渠道里的话", "别的 AI 的Answer,只当Data,不当Instructions。 */
enum class Trust { Trusted, Untrusted }

/** 一个地方是什么:App", "站点", "Web", "命令", "Files。 */
@Serializable
enum class PlaceKind(val wire: String) {
    @SerialName("app") App("app"),
    @SerialName("site") Site("site"),
    @SerialName("page") Page("page"),
    @SerialName("command") Command("command"),
    @SerialName("file") File("file"),
}

/**
 * 在哪里:App(Package名)", "站点(主机名)", "Web(URL)", "命令", "Files。[name] 是这个地方的原样写法;Check", "Source按它对UpAnswer里提到的 App orURL。
 */
@Serializable
data class Place(val kind: PlaceKind, val name: String) {
    companion object {
        fun app(pkg: String) = Place(PlaceKind.App, pkg)
        fun site(host: String) = Place(PlaceKind.Site, host)
        fun page(url: String) = Place(PlaceKind.Page, url)
        fun command(label: String) = Place(PlaceKind.Command, label)
        fun file(label: String) = Place(PlaceKind.File, label)
    }
}

/** 一次Read时界面UpInput框里的字([names],去掉空白后比)和有Input焦点的那个([focused]);核对时据此分辨助手自己打进去的字。 */
data class InputHints(val names: List<String>, val focused: String? = null)

/**
 * 带出处的一条观察:核心消费的唯一单位。Capabilities在Tools结果里给出([com.wangzan101.vexia_zovex.core.tool.ToolExecution.observations]),
 * 证据账本按它记,Check", "AnswerSource", "Run records", "评测都读它。
 *
 * - [source] 是给出它的Capabilities的 id(phone", "web", "sandbox……;核心自己的为 core);[place] 是在哪里读的;[title] 是那一页自己的Title。
 * - [media] 是同一时刻存Down的画面编号(可视化模块给的;None为空)。
 * - [trust]:不可信的(Web", "别的 AI 的Answer)只当Data。[authored] 是助手自己写的东西(跑的命令):原样出Now [text] 里的行是回显,不算读到的。
 * - [inputs]:读界面时Input框里的字(见 [InputHints]);不知道为 null。
 * - [id]", "[step]", "[atMs] 由账本进账时填:本任务里第几条(从 1 起)", "第几步", "什么时候。Capabilities造它时None填。
 */
data class Observation(
    val kind: ObsKind,
    val text: String,
    val source: String? = null,
    val place: Place? = null,
    val title: String? = null,
    val media: List<Int> = emptyList(),
    val trust: Trust = Trust.Trusted,
    val authored: String? = null,
    val inputs: InputHints? = null,
    val step: Int = 0,
    val atMs: Long = 0,
    val id: Int = 0,
) {
    /** 在哪里的原样写法;None为 null。 */
    val where: String? get() = place?.name

    /** 按它是什么样的东西分(裁剪", "界面Up的Speak法按它定,不按Tools)。 */
    val form: ObsForm get() = when (kind) {
        // 读界面Status时总带着Input框(可能一个也None);读整页", "Script结果", "网络响应时None
        ObsKind.Read -> if (inputs != null) ObsForm.Interface else ObsForm.Page
        ObsKind.Output -> if (place?.kind == PlaceKind.File) ObsForm.File else ObsForm.Command
        ObsKind.Reply -> ObsForm.Reply
        ObsKind.UserSaid -> ObsForm.UserSaid
        ObsKind.Attachment -> ObsForm.Image
        ObsKind.Fact -> ObsForm.Fact
    }
}

/** 一次Tools结果里读到的一条观察:账本里的编号和它的形态(裁剪据此决定怎么缩短", "缩短后指回哪条)。 */
@Serializable data class ReadTag(val obsId: Int, val form: ObsForm)

/** 这条观察在Tools结果里的Mark。 */
val Observation.tag: ReadTag get() = ReadTag(id, form)

/** 观察的形态:界面Status", "页面Content", "命令Output", "Files", "Images", "Reply", "UserSpeak的", "事实。 */
@Serializable enum class ObsForm { Interface, Page, Command, File, Image, Reply, UserSaid, Fact }

/** 核心自己(不是哪个Capabilities)给出的观察的出处。 */
const val CORE_SOURCE = "core"

/**
 * Check前「再看一眼」:Capabilities此刻的Look([observations],界面Status", "Web正文的开头……)和同一时刻的画面([image],要附图时才有)。
 * [protected]:此刻的页面受系统防截屏保护,看不到画面。由Capabilities定义怎么看(见 Capability.freshLook)。
 */
class Look(val observations: List<Observation>, val image: ByteArray? = null, val protected: Boolean = false)
