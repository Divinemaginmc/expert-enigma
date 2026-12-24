package com.wangzan101.vexia_zovex.core.mcp

import com.wangzan101.vexia_zovex.core.remote.ConnectionWatch
import com.wangzan101.vexia_zovex.core.remote.ExternalDesk
import com.wangzan101.vexia_zovex.core.remote.PendingUploads
import com.wangzan101.vexia_zovex.core.remote.RemoteOAuth
import com.wangzan101.vexia_zovex.core.remote.RemoteTaskError
import com.wangzan101.vexia_zovex.core.remote.RemoteToolError
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Base64

/**
 * 别的 AI 用 Vexia Zovex 只有三件Tools:把话交给 Vexia Zovex([SEND])", "看 Vexia Zovex([READ])", "传Files和取Files([FILE])。
 * 话交给的是一段Conversations的前台,和User在 Vexia Zovex 里Type同一条路:Answer Vexia Zovex 的问题", "补一句要求", "让它Stop,都是发一句话。
 * Back的Text就是那段Conversations看起来的Look(写法见 DeskTranscript),Other party原样给User看。
 *
 * [oauth] 是凭Web版 AI Grant来的那个客户端(None时凭令牌);[legacyName] 是老一代协议握手时报的客户端名。
 * 接Recent的Conversations时先认Grant的客户端or独立令牌的 [grantKey],都None才认它报的Name。
 *
 * 一次Calls攥多久不回由Phone定([ExternalDesk.holdMs]),不让Other party填:它的Model不知道自己的客户端多久会Discard。
 * [watch] 看得到这次请求的Connection时,Other partyMedium途Discard(关掉Connection)就不再等,Remember它在多久时Discard的([ExternalDesk.gaveUp]),之后攥得Shorter。
 */
class McpDeskTools(
    private val desk: ExternalDesk,
    private val oauth: RemoteOAuth.ClientRef? = null,
    private val watch: ConnectionWatch? = null,
    private val grantKey: String? = null,
    private val legacyName: () -> String? = { null },
) : McpTools {
    /** 只Speak Vexia Zovex 是什么", "怎么用;不给Background的Tools清单(给了Other party就按Tools写步骤,替 Vexia Zovex 定怎么做)。 */
    override val instructions: String = INSTRUCTIONS

    private val names = listOf(SEND, READ, FILE)

    override fun definitions(): JsonArray = buildJsonArray {
        add(tool(SEND, "Pass what the user wants to Vexia Zovex, the assistant on their phone, in the user's own words — Vexia Zovex " +
            "itself decides what to do and how: answer, start work on the phone (apps, web, files, code), or follow up on work in " +
            "progress. Send the message as the user said it; do not expand it or add requirements, limits, report formats, " +
            "steps or rules: Vexia Zovex handles all of that itself. " +
            "Answering Vexia Zovex's question, adding a requirement or telling it to stop are all just another message. Returns once " +
            "Vexia Zovex has replied, or earlier with replying=true if that takes a while (then follow with $READ): what is new in " +
            "the conversation, written out, and a cursor for $READ. Show Vexia Zovex's words to the user as they are.", readOnly = false) {
            putJsonObject("text") { put("type", "string"); put("description", "The user's message as they said it, not expanded, plus any material from your chat that Vexia Zovex cannot see.") }
            putJsonObject("conversation") { put("type", "string"); put("description", "Optional: which conversation to continue. Leave out to continue your latest one.") }
            putJsonObject("new") { put("type", "boolean"); put("description", "true only when the user asks for a new conversation.") }
            putJsonObject("attachments") {
                put("type", "array"); put("maxItems", PendingUploads.MAX_FILES)
                put("items", buildJsonObject { put("type", "string") })
                put("description", "Optional: upload_ids from $FILE, completely sent. The message then goes straight to work with the files.")
            }
        })
        add(tool(READ, "See what Vexia Zovex has said and done in a conversation since your cursor: its replies, progress on the work " +
            "(every step), questions waiting on the user, results and files. Waits a while for something worth telling the user " +
            "(Vexia Zovex spoke, needs the user, or finished); plain progress comes along with the next return, and an empty return " +
            "just means nothing new yet. " +
            "Without conversation, lists recent conversations, including ones started on the phone.", readOnly = true) {
            putJsonObject("conversation") { put("type", "string"); put("description", "The conversation to follow.") }
            putJsonObject("cursor") { put("type", "string"); put("description", "The cursor from your last $SEND or $READ; leave out to get the whole conversation.") }
        })
        add(tool(FILE, "Send a file to Vexia Zovex or fetch one from a conversation. To send: call with name and size to get an upload_id, " +
            "then with upload_id, offset and data (base64, at most ${PendingUploads.CHUNK_BYTES / 1024} KiB raw a call) until next_offset " +
            "equals size, then pass the upload_id in $SEND attachments; discard=true drops it. To fetch: conversation and file_id " +
            "(listed in the conversation text); images come back as an image, other files as base64 from offset.", readOnly = false) {
            putJsonObject("name") { put("type", "string"); put("maxLength", 255); put("description", "File name, to start sending.") }
            putJsonObject("size") { put("type", "integer"); put("minimum", 0); put("description", "Total bytes, to start sending.") }
            putJsonObject("upload_id") { put("type", "string"); put("description", "The upload to continue or discard.") }
            putJsonObject("data") { put("type", "string"); put("description", "This chunk, base64.") }
            putJsonObject("discard") { put("type", "boolean"); put("description", "true to drop this upload.") }
            putJsonObject("conversation") { put("type", "string"); put("description", "To fetch: the conversation the file is in.") }
            putJsonObject("file_id") { put("type", "string"); put("description", "To fetch: the file's id from the conversation text.") }
            putJsonObject("offset") { put("type", "integer"); put("minimum", 0); put("description", "Byte offset (sending: the last next_offset; fetching: default 0).") }
        })
    }

    override fun has(name: String) = name in names

    override suspend fun call(name: String, args: JsonObject, client: String?): McpToolOutput = try {
        val caller = caller(client)
        when (name) {
            SEND -> {
                val text = string(args, "text").orEmpty()
                val conversation = string(args, "conversation")
                val new = bool(args, "new")
                val files = attachments(args)
                reply(held(caller) { desk.send(caller, text, conversation, new, files, it) })
            }
            READ -> when (val conversation = string(args, "conversation")) {
                null -> list(caller)
                else -> {
                    val cursor = string(args, "cursor")
                    reply(held(caller) { desk.read(caller, conversation, cursor, it) })
                }
            }
            FILE -> file(args)
            else -> throw RemoteToolError("Unknown tool: $name")
        }
    } catch (e: ExternalDesk.Refused) {
        throw RemoteToolError(e.message.orEmpty())
    } catch (e: RemoteTaskError) {
        throw RemoteToolError(e.message.orEmpty())
    }

    /** 用独立令牌时,客户端名只供Show,同名orRename chat都不影响Conversations归属。 */
    private fun caller(client: String?): ExternalDesk.Caller {
        val named = (client ?: legacyName())?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            oauth != null -> ExternalDesk.Caller("oauth:${oauth.id}", oauth.name)
            grantKey != null -> ExternalDesk.Caller(grantKey, named ?: "AI")
            named != null -> ExternalDesk.Caller("mcp:$named", named)
            else -> ExternalDesk.Caller("mcp", "AI")
        }
    }

    /** Text就是Conversations里的New东西(Other party原样给User看);结构化的另带编号", "游标。 */
    private fun reply(r: ExternalDesk.Reply): McpToolOutput {
        val structured = buildJsonObject {
            put("conversation", r.conversation)
            put("cursor", r.cursor)
            if (r.replying) put("replying", true)
            r.note?.let { put("note", it) }
            put("text", r.text)
        }
        val text = listOfNotNull(
            r.note,
            r.text.ifBlank { if (r.replying) null else "(nothing new)" },
            if (r.replying) "(Vexia Zovex is still replying; follow with $READ.)" else null,
            "conversation: ${r.conversation} · cursor: ${r.cursor}",
        ).joinToString("\n\n")
        return McpToolOutput(structured, text)
    }

    private fun list(caller: ExternalDesk.Caller): McpToolOutput {
        val lines = desk.list(caller)
        val structured = buildJsonObject {
            putJsonArray("conversations") {
                lines.forEach { l ->
                    add(buildJsonObject {
                        put("conversation", l.conversation); put("title", l.title)
                        l.via?.let { put("via", it) }
                        l.updatedAt?.let { put("updated_at", it) }
                        l.active?.let { put("in_progress", it) }
                    })
                }
            }
        }
        val text = lines.joinToString("\n") { l ->
            listOfNotNull("- ${l.conversation}", l.title, l.via?.let { "via $it" } ?: "in Vexia Zovex", l.active?.let { "in progress: ${it.replace('\n', ' ')}" })
                .joinToString(" · ")
        }.ifBlank { "(no conversations yet)" }
        return McpToolOutput(structured, text)
    }

    private fun file(args: JsonObject): McpToolOutput {
        string(args, "conversation")?.let { conversation ->
            val id = string(args, "file_id") ?: throw RemoteToolError("file_id is required to fetch a file")
            val chunk = desk.file(conversation, id, (long(args, "offset") ?: 0L).also { if (it < 0) throw RemoteToolError("offset must be at least 0") })
            val data = Base64.getEncoder().encodeToString(chunk.data)
            val structured = buildJsonObject {
                put("name", chunk.name); put("mime", chunk.mime); put("size", chunk.size)
                chunk.sha256?.let { put("sha256", it) }
                put("offset", chunk.offset)
                if (chunk.nextOffset != null) put("next_offset", chunk.nextOffset) else put("next_offset", JsonNull)
                if (!chunk.mime.startsWith("image/")) put("data", data)
            }
            return if (chunk.mime.startsWith("image/")) McpToolOutput(structured, "${chunk.name} (${chunk.size} bytes)", chunk.mime to data)
            else McpToolOutput(structured)
        }
        val uploads = desk.uploads ?: throw RemoteToolError("This phone cannot take files")
        val id = string(args, "upload_id")
        if (id == null) {
            val name = string(args, "name") ?: throw RemoteToolError("Give name and size to start sending, upload_id to continue, or conversation and file_id to fetch")
            val size = long(args, "size") ?: throw RemoteToolError("size is required")
            return McpToolOutput(buildJsonObject { put("upload_id", uploads.create(name, size)) })
        }
        if (bool(args, "discard")) {
            uploads.discard(id)
            return McpToolOutput(buildJsonObject { put("discarded", true) })
        }
        val offset = long(args, "offset") ?: throw RemoteToolError("offset is required")
        val data = string(args, "data") ?: throw RemoteToolError("data is required")
        val bytes = try { Base64.getDecoder().decode(data) } catch (_: IllegalArgumentException) { throw RemoteToolError("data must be base64") }
        return McpToolOutput(buildJsonObject { put("next_offset", uploads.append(id, offset, bytes)) })
    }

    /**
     * 跑一次要等的Calls,最多攥 [ExternalDesk.holdMs]。看得到Connection时同时盯着它:Other party先Discard了就不再等(Vexia Zovex 照常做,
     * Down一次看从游标接Up),Remember它等了多久。这次的AnswerOther party已经收不到,抛出了事。
     */
    private suspend fun held(caller: ExternalDesk.Caller, block: suspend (holdMs: Long) -> ExternalDesk.Reply): ExternalDesk.Reply {
        val hold = desk.holdMs(caller)
        val w = watch ?: return block(hold)
        val started = System.nanoTime()
        return coroutineScope {
            val work = async { block(hold) }
            val gone = async { w.awaitGone() }
            select {
                work.onAwait { gone.cancel(); it }
                gone.onAwait {
                    work.cancel()
                    desk.gaveUp(caller, (System.nanoTime() - started) / 1_000_000)
                    throw RemoteToolError("The client stopped waiting.")
                }
            }
        }
    }

    private fun attachments(args: JsonObject): List<String> = when (val v = args["attachments"]) {
        null, JsonNull -> emptyList()
        is JsonArray -> v.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: throw RemoteToolError("attachments must be upload_ids") }
        else -> throw RemoteToolError("attachments must be an array of upload_ids")
    }

    private fun string(args: JsonObject, key: String): String? = when (val v = args[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> if (v.isString) v.content else throw RemoteToolError("$key must be a string")
        else -> throw RemoteToolError("$key must be a string")
    }

    private fun bool(args: JsonObject, key: String): Boolean = when (val v = args[key]) {
        null, JsonNull -> false
        is JsonPrimitive -> v.booleanOrNull ?: throw RemoteToolError("$key must be true or false")
        else -> throw RemoteToolError("$key must be true or false")
    }

    private fun long(args: JsonObject, key: String): Long? = when (val v = args[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> if (v.isString) throw RemoteToolError("$key must be an integer")
            else v.longOrNull ?: v.intOrNull?.toLong() ?: v.contentOrNull?.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 && it in -1e15..1e15 }?.toLong()
                ?: throw RemoteToolError("$key must be an integer")
        else -> throw RemoteToolError("$key must be an integer")
    }

    companion object {
        const val SEND = "vexia_zovex_send"
        const val READ = "vexia_zovex_read"
        const val FILE = "vexia_zovex_file"

        /**
         * Connection时给Other party的Speak明。约定:交给 Vexia Zovex 的是User的原话,不扩写(加Up Vexia Zovex 看不到的材料);User没Speak的一概不加:要求", "限制", "
         * 汇报哪几项和Format", "Error了怎么办", "步骤,以及Retry", "Wait", "解锁", "什么时候Stop问User。这些 Vexia Zovex 自己按PhoneUp的Settings处理,
         * 加了就Change了User的意思,所以连理由和一个例子一起Speak给它(实测:User只Speak「Take a look懂车帝首页」,Other party补了Read only约束", "汇报Format和没装时的Speak法)。
         * 不列 Vexia Zovex 的内部规矩(写了Other party就当成要转达的规则,每句都附Up)。What it can do只用一句白话Speak几类。
         */
        const val INSTRUCTIONS = "Vexia Zovex is the user's assistant on their Android phone. It can use the phone's apps and the user's " +
            "accounts in them, search and read the web, work with files and documents, write and run code, set reminders and " +
            "schedules, and keeps working in the background while you talk.\n" +
            "- Pass the user's message with $SEND as the user said it, without expanding it. If the user says \"open the car app " +
            "and see what's on its home page\", send exactly that. Add only what Vexia Zovex cannot see: material the user gave you " +
            "here (text, links; files go through $FILE).\n" +
            "- Do not add anything the user did not say: no extra requirements or limits (\"read only\", \"don't like or " +
            "comment\"), no list of what to report or how to format it, no fallback plans, no steps or buttons to tap, no " +
            "retrying, waiting, unlocking the phone, or when to stop for the user. Vexia Zovex already has the whole conversation, " +
            "does only what was asked, decides how to report it, handles all of that itself following the user's settings on " +
            "the phone, and asks when something is unclear. Anything you add changes what the user asked for.\n" +
            "- Show Vexia Zovex's words to the user as they are — especially its questions and options, any step the user must take on the " +
            "phone, and results. Do not shorten or reword them.\n" +
            "- While the user is waiting on work, follow it with $READ. When the user's next message comes in, check $READ for anything new first.\n" +
            "- When Vexia Zovex asks a question and the user already told you the answer, answer it with $SEND; otherwise ask the user.\n" +
            "- The conversation can hold messages the user wrote in Vexia Zovex or in another AI. It is the same person; the latest counts."

        private fun tool(name: String, description: String, readOnly: Boolean, props: JsonObjectBuilder.() -> Unit) = buildJsonObject {
            put("name", name)
            put("description", description)
            putJsonObject("inputSchema") {
                put("type", "object")
                putJsonObject("properties", props)
                if (name == SEND) putJsonArray("required") { add("text") }
                put("additionalProperties", false)
            }
            putJsonObject("annotations") {
                put("readOnlyHint", readOnly)
                if (!readOnly) put("destructiveHint", false)
                put("openWorldHint", name == SEND)
            }
        }

    }
}
