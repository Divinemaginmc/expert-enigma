package com.wangzan101.vexia_zovex.core.cap.mcp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.Closeable
import java.io.IOException

/** 会话失效orConnection已断,请求None送到Server端:重连握手后可以安全Resend一次。 */
class McpSessionLostException(message: String) : IOException(message)

/**
 * 一条Connection的「已断」Status,三种传输共用:读循环Until(SSE 流断开", "stdio 进程退出)or会话失效(HTTP 404)时Mark。
 * 先Mark再让SuspendMedium的请求Error;New请求挂进Wait表之后", "Send之前查一次,已断就不发,也不会干等到超时。
 */
internal class McpLinkState {
    @Volatile var lost: Throwable? = null
        private set
    val alive: Boolean get() = lost == null

    fun markLost(cause: Throwable) {
        if (lost == null) lost = cause
    }

    fun ensureAlive() {
        lost?.let { throw McpSessionLostException("MCP connection lost: ${it.message ?: it.javaClass.simpleName}") }
    }
}

/** 能Send now JSON-RPC", "ReportConnection是否还活着的传输;[ResilientMcpEndpoint] 靠它判断何时重连。 */
interface McpRpcEndpoint : McpEndpoint, Closeable {
    val alive: Boolean
    suspend fun rpc(method: String, params: JsonObject): JsonObject

    override suspend fun call(name: String, arguments: JsonObject): McpResult = mcpCallTool(tools(), name, arguments, ::rpc)
    override suspend fun readResource(uri: String): McpResult = mcpRpcResult({ rpc("resources/read", buildJsonObject { put("uri", uri) }) }, ::mcpResourceResult)
    override suspend fun getPrompt(name: String, arguments: JsonObject): McpResult = mcpRpcResult({
        rpc("prompts/get", buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        })
    }, ::mcpPromptResult)
}

/**
 * 任务期间保持ConnectionReady:CurrentConnection已断(读循环Until", "会话失效)时先Reconnect握手再发;
 * 请求在Send前就发现Connection已断([McpSessionLostException])时,重连后Resend一次。
 * 已经Send去", "等Reply时断开的请求直接Error,不Resend(结果Unknown,避免重复副作用)。
 * Directory(tools/resources/prompts)沿用第一次Connection时的,和 [McpEndpoint] 的约定一致。
 */
class ResilientMcpEndpoint(
    first: McpRpcEndpoint,
    private val reconnect: suspend () -> McpRpcEndpoint,
) : McpRpcEndpoint {
    override val serverId: String = first.serverId
    override val instructions: String? = first.instructions
    private val tools = first.tools()
    private val resources = first.resources()
    private val prompts = first.prompts()
    private val mutex = Mutex()
    @Volatile private var current: McpRpcEndpoint = first
    @Volatile private var closed = false

    override val alive: Boolean get() = !closed
    override fun tools(): List<McpToolDescriptor> = tools
    override fun resources(): List<McpResourceDescriptor> = resources
    override fun prompts(): List<McpPromptDescriptor> = prompts

    override suspend fun rpc(method: String, params: JsonObject): JsonObject {
        val endpoint = current.let { if (it.alive) it else renew(it) }
        return try {
            endpoint.rpc(method, params)
        } catch (e: McpSessionLostException) {
            renew(endpoint).rpc(method, params)
        }
    }

    private suspend fun renew(stale: McpRpcEndpoint): McpRpcEndpoint = mutex.withLock {
        if (closed) throw McpClientException("MCP connection closed")
        if (current !== stale) return@withLock current
        runCatching { stale.close() }
        val fresh = try {
            reconnect()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw McpClientException("MCP server reconnect failed: ${e.message ?: e.javaClass.simpleName}", e)
        }
        current = fresh
        fresh
    }

    override fun close() {
        closed = true
        current.close()
    }
}

/** tools/call:三种传输和 [ResilientMcpEndpoint] 共用;网络", "协议错误变成 isError 结果,不抛到任务循环。 */
internal suspend fun mcpCallTool(
    tools: List<McpToolDescriptor>,
    name: String,
    arguments: JsonObject,
    rpc: suspend (String, JsonObject) -> JsonObject,
): McpResult {
    if (tools.none { it.name == name }) return McpResult("unknown MCP tool: $name", isError = true)
    return mcpRpcResult({
        rpc("tools/call", buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        })
    }, ::mcpToolResult)
}

internal suspend fun mcpRpcResult(request: suspend () -> JsonObject, parse: (JsonObject) -> McpResult): McpResult {
    val result = try {
        request()
    } catch (e: McpClientException) {
        return McpResult(e.message.orEmpty(), isError = true)
    } catch (e: IOException) {
        return McpResult("MCP server request failed: ${e.message ?: e.javaClass.simpleName}", isError = true)
    }
    return try {
        parse(result)
    } catch (e: Exception) {
        McpResult("MCP server returned an unreadable result: ${e.message ?: e.javaClass.simpleName}", isError = true)
    }
}
