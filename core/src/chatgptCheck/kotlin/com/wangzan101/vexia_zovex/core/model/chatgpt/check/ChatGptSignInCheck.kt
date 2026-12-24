package com.wangzan101.vexia_zovex.core.model.chatgpt.check

import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptAuth
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptSession
import com.wangzan101.vexia_zovex.core.model.chatgpt.ChatGptTokens
import com.wangzan101.vexia_zovex.core.model.chatgpt.SignInException
import com.wangzan101.vexia_zovex.core.model.chatgpt.SignInFailure
import com.wangzan101.vexia_zovex.core.model.chatgpt.signInWithChatGpt
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Capabilities
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.ModelCatalog
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelListResult
import com.wangzan101.vexia_zovex.core.model.ModelReply
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.ResponsesModel
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.ToolSpec
import com.wangzan101.vexia_zovex.core.model.Usage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * 桌面Up把「Sign in with ChatGPT」整条路走一遍:用 App 同一套Sign in", "列Model和 Responses 代码,对着 OpenAI 的真实Server,
 * OK在UpPhone之前先确认Server端这一侧没问题。用法见 docs/dev/chatgpt-signin-check.md。
 *
 * 本机标识和注册到的 client_id 存在 ~/.vexia_zovex-dev/chatgpt-check/(Directory 0700),多次运行沿用,和 App 一样。
 * 令牌", "Code", "ID 令牌一律不打印;Default只在内存里,`--keep` 才写到同一Directory的 session.json(0600)。
 *
 * 参数:`--timeout=<秒>` 等回调多久(Default 300);`--model=<slug>` 指定Model;`--keep` SaveSign in。
 */
fun main(args: Array<String>) {
    val opts = args.associate { a -> a.removePrefix("--").let { it.substringBefore('=') to it.substringAfter('=', " ") } }
    val timeoutSec = opts["timeout"]?.toLongOrNull()?.takeIf { it > 0 } ?: 300L
    val ok = runBlocking { Check(timeoutSec, opts["model"]?.takeIf { it.isNotBlank() }, "keep" in opts).run() }
    exitProcess(if (ok) 0 else 1)
}

private class Check(private val timeoutSec: Long, private val modelArg: String?, private val keep: Boolean) {
    private val dir = File(System.getProperty("user.home"), ".vexia_zovex-dev/chatgpt-check")
    private val hostFile = File(dir, "host.json")
    private val sessionFile = File(dir, "session.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder().readTimeout(120, TimeUnit.SECONDS).build()
    private val auth = ChatGptAuth(http)
    private val results = mutableListOf<Pair<String, Boolean>>()

    suspend fun run(): Boolean {
        println("== Vexia Zovex:Sign in with ChatGPT · 桌面检查 ==")
        println("工作Directory:${dir.absolutePath}(令牌不打印;${if (keep) "--keep:Until时SaveSign in" else "Default不Save令牌"})")
        prepareDir()
        val (hostId, savedClient) = registration()
        println("本机标识:${if (savedClient == null) "第一次运行,将注册New的 client" else "沿用已注册的 client"}")

        var session = signIn(hostId, savedClient) ?: return summary()
        val tokens = ChatGptTokens(auth, { session }, { session = it })

        val model = listModels(session.accessToken)
        if (model != null) {
            val caps = Capabilities(
                toolCalls = true, vision = model.vision ?: false,
                contextTokens = model.contextTokens ?: 128_000, reasoning = model.reasoning ?: false,
            )
            val responses = ResponsesModel(ChatGptAuth.API_BASE, tokens, model.id, caps, http, chatGptPlan = true)
            simpleCall(responses)
            toolRoundTrip(responses)
        }
        refresh(tokens) { session }
        if (keep) save(session)
        return summary()
    }

    // ---------- 1. 本机标识 ----------

    private fun prepareDir() {
        dir.mkdirs()
        runCatching { Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------")) }
    }

    private fun registration(): Pair<String, String?> {
        val saved = runCatching { json.parseToJsonElement(hostFile.readText()).jsonObject }.getOrNull()
        val host = saved?.get("hostId")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        val client = saved?.get("clientId")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        if (host != null) return host to client
        val fresh = ChatGptAuth.newHostId()
        writePrivate(hostFile, buildJsonObject { put("hostId", fresh) }.toString())
        return fresh to null
    }

    private fun rememberClient(hostId: String, clientId: String) {
        writePrivate(hostFile, buildJsonObject { put("hostId", hostId); put("clientId", clientId) }.toString())
        step("注册 client(client_id 已记到 ${hostFile.name})", true)
    }

    // ---------- 2–3. Sign in ----------

    private suspend fun signIn(hostId: String, clientId: String?): ChatGptSession? {
        // 只拿Up次的邮箱当Sign inNotes;Don’t send ID 令牌,打印出来的GrantAddress里就不会有令牌
        val previous = if (sessionFile.isFile) ChatGptSession.fromJson(sessionFile.readText())?.signedOut() else null
        return try {
            val s = signInWithChatGpt(
                auth, hostId, clientId, previous,
                openBrowser = { url -> openBrowser(url) },
                onRegistered = { rememberClient(hostId, it) },
                page = ::callbackPage,
                timeoutMs = timeoutSec * 1000,
            )
            step("收到回调(state 核对Pass)", true)
            step("用CodeUse令牌", true)
            step("验 ID 令牌(签名", "签发方", "受众", "过期", "nonce)", true)
            step("授予了 ${ChatGptAuth.PLAN_SCOPE}", true)
            println("    授予的Permissions:${s.scopes.joinToString(" ")}")
            println("    Account:${s.email.ifEmpty { "(ID 令牌里None邮箱)" }}")
            println("    Access tokenValid for:约 ${(s.expiresAtMs - System.currentTimeMillis()) / 1000} 秒;Refresh令牌:${if (s.refreshToken.isNotEmpty()) "有" else "None"}")
            s
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignInException) {
            step(signInStep(e.reason), false, explain(e))
            null
        } catch (e: Exception) {
            step("Sign in", false, "${e::class.simpleName}: ${e.message}")
            null
        }
    }

    private fun openBrowser(url: String) {
        println("GrantAddress(不含令牌):")
        println("    $url")
        val opened = runCatching {
            System.getProperty("os.name").lowercase().contains("mac") &&
                ProcessBuilder("open", url).inheritIO().start().waitFor(10, TimeUnit.SECONDS)
        }.getOrDefault(false)
        step(if (opened) "已在DefaultBrowserOpenGrant页" else "没能Turn on for meBrowser,请手动CopyUp面的AddressOpen", opened, null, record = false)
        println("Wait回调…(最多 $timeoutSec 秒;Ctrl+C Discard)")
    }

    private fun callbackPage(failure: SignInException?): String {
        val text = if (failure != null) "Sign inNoneOK(${failure.reason}),回到Terminal看原因。" else "Sign inDone,可以关掉这个页面,回到Terminal看结果。"
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>Vexia Zovex</title></head>" +
            "<body style=\"font-family:system-ui;margin:3em\"><p>$text</p></body></html>"
    }

    private fun signInStep(r: SignInFailure): String = when (r) {
        SignInFailure.Denied, SignInFailure.StateMismatch, SignInFailure.ClientMismatch, SignInFailure.NoClientId -> "核对回调"
        SignInFailure.TimedOut -> "Wait回调"
        SignInFailure.Exchange, SignInFailure.CodeExpired, SignInFailure.Region, SignInFailure.Blocked -> "用CodeUse令牌"
        SignInFailure.IdToken -> "验 ID 令牌"
        SignInFailure.NoPlanScope -> "授予 ${ChatGptAuth.PLAN_SCOPE}"
        SignInFailure.Network -> "Connection OpenAI Sign inServer"
    }

    // ---------- 4. 列Model ----------

    private suspend fun listModels(accessToken: String): ListedModel? {
        val listed = when (val r = ModelCatalog(http).openAiCompat(ChatGptAuth.API_BASE, accessToken)) {
            is ModelListResult.Ok -> r.models
            is ModelListResult.Failed -> {
                step("列Model(GET /v1/models)", false, r.message)
                return null
            }
        }
        step("列Model(GET /v1/models):${listed.size} 个", listed.isNotEmpty(), if (listed.isEmpty()) "列表是空的" else null)
        listed.forEach { m ->
            val flags = listOfNotNull(
                m.contextTokens?.let { "Context $it" }, m.vision?.let { if (it) "View image" else "不View image" },
                m.reasoning?.takeIf { it }?.let { "Reasoning" }, m.toolCalls?.let { if (it) "Tools" else "NoneTools" },
            )
            println("    ${m.id}${m.displayName.takeIf { it.isNotEmpty() && it != m.id }?.let { "  「$it」" }.orEmpty()}" +
                if (flags.isEmpty()) " " else "  (${flags.joinToString(",")})")
        }
        val chosen = if (modelArg != null) {
            listed.firstOrNull { it.id == modelArg } ?: ListedModel(modelArg).also { println("    注意:--model=$modelArg 不在列表里,照样试") }
        } else {
            // 优先挑ReasoningModel:Tool calling那一步要顺带验加密思考的回放
            listed.firstOrNull { it.usable && it.reasoning == true && it.toolCalls != false } ?: listed.firstOrNull { it.usable }
        }
        chosen?.let { println("    用Model:${it.id}") }
        return chosen
    }

    // ---------- 5. 一次简单Calls ----------

    private suspend fun simpleCall(model: ResponsesModel) {
        val name = "Responses Calls"
        try {
            val reply = model.complete(" ", listOf(Message(Role.User, listOf(Part.Text("Reply with the single word: pong")), Author.User)), emptyList())
            val text = reply.text()
            step(name, text.isNotBlank(), if (text.isBlank()) "Answer是空的" else null)
            println("    Answer:${text.trim().take(200)}")
            println("    ${usage(reply.usage)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            step(name, false, explain(e))
        }
    }

    // ---------- 6. Tool calling往返 ----------

    private suspend fun toolRoundTrip(model: ResponsesModel) {
        val tool = ToolSpec(
            "get_time", "Returns the current local time as an ISO-8601 string.",
            " ""{"type":"object","properties":{},"additionalProperties":false}" "",
        )
        val system = "You can call tools. When asked for the time, call get_time, then answer with the time it returned."
        val history = mutableListOf(Message(Role.User, listOf(Part.Text("What time is it now? Use the get_time tool.")), Author.User))
        try {
            val first = model.complete(system, history, listOf(tool))
            val call = first.parts.filterIsInstance<Part.ToolCall>().firstOrNull()
            if (call == null) {
                step("Tool calling:Model calls get_time", false, "ModelNoneCallsTools,直接Answer了:${first.text().take(120)}")
                return
            }
            step("Tool calling:Model calls了 ${call.name}(参数 ${call.argsJson.take(80)})", call.name == tool.name)
            println("    加密思考:${if (call.opaque != null) "有,Down一轮原样回放(store:false)" else "None(Model没给or不是ReasoningModel)"}")
            println("    ${usage(first.usage)}")
            val now = OffsetDateTime.now().withNano(0).toString()
            history += Message(Role.Assistant, first.parts, Author.Vexia Zovex)
            history += Message(Role.Tool, listOf(Part.ToolResult(call.id, " ""{"time":"$now"}" "", isError = false)), Author.Vexia Zovex)
            val second = model.complete(system, history, listOf(tool))
            val text = second.text()
            val more = second.parts.any { it is Part.ToolCall }
            step("Tool calling:收到 function_call_output 后作答", text.isNotBlank() && !more,
                when { more -> "Model又Calls了Tools"; text.isBlank() -> "Answer是空的"; else -> null })
            println("    Answer:${text.trim().take(300)}")
            println("    ${usage(second.usage)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            step("Tool calling往返", false, explain(e))
        }
    }

    // ---------- 7. UseNew令牌 ----------

    private suspend fun refresh(tokens: ChatGptTokens, current: () -> ChatGptSession) {
        val before = current()
        try {
            tokens.get(fresh = true)
            val after = current()
            step("用Refresh令牌UseNew令牌", true)
            println("    Access token${if (after.accessToken != before.accessToken) "已Update" else "没变"};" +
                "Refresh令牌${if (after.refreshToken != before.refreshToken) "已轮Use" else "没变"};" +
                "New的Valid for约 ${(after.expiresAtMs - System.currentTimeMillis()) / 1000} 秒")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            step("用Refresh令牌UseNew令牌", false, explain(e))
        }
    }

    private fun save(session: ChatGptSession) {
        writePrivate(sessionFile, session.toJson())
        println("SavedSign in到 ${sessionFile.absolutePath}(0600)")
    }

    // ---------- Output ----------

    private fun step(name: String, ok: Boolean, why: String? = null, record: Boolean = true) {
        println("${if (ok) "✓" else "✗"} $name")
        if (!ok && why != null) println("    原因:$why")
        if (record) results += name to ok
    }

    private fun summary(): Boolean {
        val failed = results.filterNot { it.second }
        println()
        println("== Small结:${results.size - failed.size}/${results.size} 步Pass ==")
        failed.forEach { println("✗ ${it.first}") }
        return failed.isEmpty() && results.isNotEmpty()
    }

    private fun ModelReply.text() = parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }

    private fun usage(u: Usage?) = u?.let { "用量:Input ${it.inputTokens}(缓存 ${it.cachedInputTokens}),Output ${it.outputTokens}" } ?: "用量:Server端没给"

    private fun writePrivate(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        runCatching { Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------")) }
        if (!tmp.renameTo(f)) {
            f.writeText(text)
            tmp.delete()
        }
    }
}

/** 把已知的错误Speak成人话。 */
private fun explain(e: Throwable): String = when (e) {
    is SignInException -> when (e.reason) {
        SignInFailure.Denied -> "Grant页Back了错误(${e.message?.substringAfter(": ", " ")}):" +
            "access_denied 是在Grant页点了Cancel;Grant页若写着「所需PermissionsUnavailable」,Speak明这个Account的套餐不能给Other App 用额度(需要 Go / Plus / Pro / Business;Business 还要Workspace管理员在管理Background › External access 里Allow)"
        SignInFailure.StateMismatch -> "回调里的 state 和这次发起的不一致(不是这次Sign in的回调)"
        SignInFailure.ClientMismatch -> "回调给出的 client_id 和Save的不一致:删掉 ~/.vexia_zovex-dev/chatgpt-check/host.json 里的 clientId 后重来"
        SignInFailure.NoClientId -> "第一次注册,回调里却None给出 client_id"
        SignInFailure.TimedOut -> "等回调超时:Browser里Not finishedSign in,or回调没回到 127.0.0.1"
        SignInFailure.Exchange -> "Use令牌被拒(${e.message?.substringAfter(": ", " ")}):redirect_uri or PKCE 不符,or别的原因"
        SignInFailure.CodeExpired -> "Use令牌被拒(${e.message?.substringAfter(": ", " ")}):Code过期", "已用过or和这次对不Up"
        SignInFailure.Region -> "Use令牌被拒(${e.message?.substringAfter(": ", " ")}):Current网络所在的地区不被Supported"
        SignInFailure.Blocked -> "Use令牌被拒(${e.message?.substringAfter(": ", " ")}):Back的是Web不是 JSON,请求被防护拦Down了"
        SignInFailure.IdToken -> "ID 令牌没Pass校验(${e.message?.substringAfter(": ", " ")})"
        SignInFailure.NoPlanScope -> "没授予 ${ChatGptAuth.PLAN_SCOPE}:这个Account的套餐不能在Other App 里用额度(需要 Go / Plus / Pro / Business;Business 还要Workspace管理员Allow),orGrant时没勾选"
        SignInFailure.Network -> "连不Up OpenAI Sign inServer(${e.message?.substringAfter(": ", " ")})"
    }
    is ModelError.ChatGptNotEligible -> "subscription_sharing_user_not_eligible:这个Account不能在Other App 里用 ChatGPT 额度(套餐", "地区orAccountStrategy不Allow)" +
        e.detail.takeIf { it.isNotEmpty() }?.let { ";Server端Speak:$it" }.orEmpty()
    is ModelError.ChatGptLimitReached -> "usage_limit_exceeded:ChatGPT 套餐给Other App 的额度到了Up限,等Restore后再试(用量见 ${ChatGptAuth.USAGE_URL})"
    is ModelError.SignInExpired -> "Refresh令牌已不能用(被注销", "过期or被重复Use),要Sign in again"
    is ModelError.Auth -> "令牌被拒or客户端Configuring不对(401/403", "client_id 不认)"
    is ModelError.ModelNotFound -> "model_not_found:这个Account用不了这个Model,New code(--model=…)"
    is ModelError.ContextTooLong -> "context_length_exceeded"
    is ModelError.Network -> "网络Connection failed:${e.cause?.message.orEmpty()}"
    is ModelError.Server -> "Server端Error(HTTP ${e.status}),稍后再试"
    is ModelError.BadResponse -> if (e.message.orEmpty().contains("Server端Not supported请求里的")) {
        "unsupported_capability:${e.message?.substringAfter("Server端Not supported请求里的 ")?.let { "请求里的 `$it` 这一项不被Supported" }}"
    } else e.message.orEmpty()
    else -> "${e::class.simpleName}: ${e.message}"
}
