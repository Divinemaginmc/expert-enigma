package com.wangzan101.vexia_zovex.core.mcp

import com.wangzan101.vexia_zovex.core.remote.RemoteAccess
import kotlinx.serialization.json.Json
import com.wangzan101.vexia_zovex.core.remote.RemoteTaskApi
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Via USB 的Computer connection:Computer用 adb Open", "只在本机回环Up监Listen,Computer经 `adb forward` 连进来。
 * 这里是和Computer之间的约定:Connection信息Files的Content", "ComputerUp跑的Script。都只用安卓原版 sh 和 toybox 里有的命令。
 */
object McpUsb {
    /** Connection信息Files名,放在 App 的外部FilesDirectory里:安卓 11 起别的 App 读不到,ComputerVia USB debugging以 shell 身份读。 */
    const val INFO_FILE = "mcp-usb.json"

    /** ComputerUp跑的ScriptFiles名,和「Start from a computer」的Script放在一起。 */
    const val SCRIPT = "connect-computer.sh"

    private val pretty = Json { prettyPrint = true }

    /**
     * Connection信息:ComputerUp的 MCP 客户端要填的Address和Request headers,加Up要先跑的Port转发。
     * [boot] 是这次开机的编号(和 shell 里 `settings get global boot_count` 读到的一样),Script据此认出不是Up次开机留Down的旧Files。
     */
    fun info(port: Int, token: String, boot: String): String = pretty.encodeToString(
        kotlinx.serialization.json.JsonObject.serializer(),
        buildJsonObject {
            put("api_version", 1)
            put("api_url", "http://127.0.0.1:$port${RemoteTaskApi.ROOT}")
            put("transport", "streamable-http")
            put("url", "http://127.0.0.1:$port${McpRpc.PATH}")
            putJsonObject("headers") { put("Authorization", "Bearer $token") }
            put("token", token)
            put("port", port)
            put("forward", forward(port))
            put("boot", boot)
        },
    ) + "\n"

    /** ComputerUp把本机Port转到Phone回环Port的命令;拔插USB cable后要再跑一次。 */
    fun forward(port: Int) = "adb forward tcp:$port tcp:$port"

    /**
     * ComputerVia USB debugging跑的Script(`adb shell sh <scriptPath>`,关掉时末尾加 `off`)。Don’t send任何口令or令牌,可以一直放着。
     * Open:先跑一次「Start from a computer」的Script [helperScript](Phone助手不在就起,在就Speak一句),
     * 再以 shell 身份起 Vexia Zovex 的前台Server [component]", "动作 [onAction],等到这次开机的Connection信息Files [infoPath] 写OK,把它打出来。
     * 关掉:起同一Server", "动作 [offAction],等Connection信息Files被删掉(令牌随之作废)。
     * 不是 shell 身份时不跑:Server只收持有 shell 级Permissions的Calls方,普通 App 起不了它。
     */
    fun script(scriptPath: String, helperScript: String, infoPath: String, component: String, onAction: String, offAction: String, port: Int): String {
        val again = "adb shell sh $scriptPath"
        return " ""
            |#!/system/bin/sh
            |# Written by Vexia Zovex. Lets AI tools on a computer use Vexia Zovex over USB: $again   (turn off: $again off)
            |if [ "${'$'}(id -u)" != "2000" ]; then
            |  echo "Run this from a computer over USB: $again"
            |  exit 1
            |fi
            |info=${quote(infoPath)}
            |if [ "${'$'}1" = "off" ]; then
            |  out=${'$'}(am start-foreground-service -n ${quote(component)} -a ${quote(offAction)} 2>&1)
            |  case "${'$'}out" in *rror*|*xception*) echo "${'$'}out"; exit 1 ;; esac
            |  i=0
            |  while [ -f "${'$'}info" ]; do
            |    i=${'$'}((i + 1))
            |    if [ ${'$'}i -gt 10 ]; then echo "Vexia Zovex did not confirm. Open Vexia Zovex > Settings > Computer access (MCP) and turn off USB there."; exit 1; fi
            |    sleep 1
            |  done
            |  echo "Computer access over USB is off. The old token no longer works."
            |  exit 0
            |fi
            |if [ -f ${quote(helperScript)} ]; then
            |  sh ${quote(helperScript)} || echo "Phone control is not ready yet; tasks that operate apps wait until it is."
            |fi
            |boot=${'$'}(settings get global boot_count 2>/dev/null)
            |out=${'$'}(am start-foreground-service -n ${quote(component)} -a ${quote(onAction)} 2>&1)
            |case "${'$'}out" in *rror*|*xception*) echo "${'$'}out"; echo "Is Vexia Zovex installed and up to date?"; exit 1 ;; esac
            |i=0
            |until grep -q "\"boot\": *\"${'$'}boot\" " "${'$'}info" 2>/dev/null; do
            |  i=${'$'}((i + 1))
            |  if [ ${'$'}i -gt 15 ]; then echo "Vexia Zovex did not open the connection. Open Vexia Zovex > Settings > Computer access (MCP) to see why, then run this again."; exit 1; fi
            |  sleep 1
            |done
            |echo "Computer access over USB is on. On the computer, run: ${forward(port)}"
            |echo "Then add this MCP server (Streamable HTTP) to your AI tool:"
            |cat "${'$'}info"
            |" "".trimMargin()
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
