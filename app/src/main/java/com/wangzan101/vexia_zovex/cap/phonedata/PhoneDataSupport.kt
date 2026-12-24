package com.wangzan101.vexia_zovex.cap.phonedata

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.wangzan101.vexia_zovex.core.device.shell.ShellCommandRunner
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import com.wangzan101.vexia_zovex.core.device.shell.PermissionCommands
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 一组Data要的运行时Permissions和PermissionsActions(appops);Built-in helper(shell)替 Vexia Zovex 授。
 * [vendorPermissions] 是部分系统另加的Permissions(安卓原版None):系统里定义了才算这一组要的,见 [ShellBroker.permissionsOf]。
 */
internal enum class Access(val permissions: List<String>, val appOps: List<String> = emptyList(), val vendorPermissions: List<String> = emptyList()) {
    Sms(listOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS), listOf("WRITE_SMS")),
    CallLog(listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)),
    Contacts(listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)),
    Calendar(listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)),
    Media(
        if (Build.VERSION.SDK_INT >= 33) listOf("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO")
        else listOf(Manifest.permission.READ_EXTERNAL_STORAGE),
        listOf("MANAGE_EXTERNAL_STORAGE"),
    ),
    Location(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)),
    Usage(emptyList(), listOf("GET_USAGE_STATS"), APP_LIST_PERMISSIONS),
    /** 已装Apply列表:安卓原版靠清单里的 QUERY_ALL_PACKAGES;有的系统另要User授「ReadApply列表」。 */
    Apps(emptyList(), vendorPermissions = APP_LIST_PERMISSIONS),
    Phone(listOf(Manifest.permission.READ_PHONE_STATE)),
    Settings(listOf(PermissionCommands.WRITE_SECURE_SETTINGS), listOf("WRITE_SETTINGS")),
    Health(HealthData.permissions),
    None(emptyList());
}

/** 部分系统(如努比亚", "Small米)另加的「ReadApply列表」运行时Permissions;没授时已装Apply列表里只有 Vexia Zovex 自己。 */
internal const val GET_INSTALLED_APPS = "com.android.permission.GET_INSTALLED_APPS"
private val APP_LIST_PERMISSIONS = listOf(GET_INSTALLED_APPS)

/** 这一组在本机要的运行时Permissions:原版的都要,厂商另加的只算系统里定义了的。 */
internal fun Access.applicablePermissions(defined: (String) -> Boolean): List<String> = permissions + vendorPermissions.filter(defined)

/**
 * 要跑的Grant命令:缺的运行时Permissions各一条 `pm grant`;PermissionsActions没设过,or [recheck](Calls方刚碰到 SecurityException,
 * 「设过了」的Records可能已过时:Useror系统又关掉了)时各一条 `appops set`。都不缺为空。
 */
internal fun grantCommands(pkg: String, user: Int, missing: List<String>, appOps: List<String>, opsApplied: Boolean, recheck: Boolean): List<String> {
    val ops = if (appOps.isNotEmpty() && (recheck || !opsApplied)) appOps else emptyList()
    return missing.map { "pm grant --user $user $pkg $it" } + ops.map { "appops set --user $user $pkg $it allow" }
}

/**
 * 已装Apply列表只看得到 Vexia Zovex 自己时不算读到:任何安卓Up至少还有系统组件(android", "系统界面等)。
 * 抛 SecurityException,交给补GrantRetry,仍不行Tools报 permission_missing,不把只有自己的列表当结果。
 */
internal fun <T> requireOtherApps(installed: List<T>, ownPackage: String, name: (T) -> String): List<T> {
    if (installed.none { name(it) != ownPackage }) throw SecurityException(
        "Android lets Vexia Zovex see only itself in the installed-apps list: reading the app list is not allowed " +
            "(some phones have a separate 'read installed apps' permission in Vexia Zovex's app permissions).",
    )
    return installed
}

/**
 * 经Built-in helper(shell)跑命令", "替 Vexia Zovex 授Permissions。助手不在", "命令Error时什么也不Change,Calls方照常往Down走:
 * 拿不到Permissions的读写会抛 SecurityException,Tools如实报 permission_missing,原来经界面的路照样能用。
 */
internal class ShellBroker(
    private val context: Context,
    private val runnerOf: () -> ShellCommandRunner?,
    /** Built-in helper的 Binder(连着时);录系统Sound", "读Clipboard用。 */
    val helper: () -> IVexiaZovexShell?,
) {
    private val pkg = context.packageName
    val user = Process.myUid() / 100_000
    private val runner get() = runCatching { runnerOf() }.getOrNull()

    /** 跑一条 shell 命令;Back (退出码, Output)。None能用的助手为 null。 */
    suspend fun run(command: String): Pair<Int?, String>? {
        currentCoroutineContext().ensureActive()
        val r = runner ?: return null
        val out = try {
            r.exec(PermissionCommands.checked(command))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return PermissionCommands.exitCode(out) to out.lines().filterNot { it.trim().startsWith(PermissionCommands.EXIT_MARK) }.joinToString("\n").trim()
    }

    suspend fun ok(command: String): Boolean = run(command)?.first == 0

    fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** 系统里有None定义这项Permissions(厂商另加的Permissions只在它们的系统Up有)。 */
    private fun defined(permission: String) = definedPermissions.getOrPut(permission) {
        runCatching { context.packageManager.getPermissionInfo(permission, 0) }.isSuccess
    }

    /** 这一组在本机要的运行时Permissions。 */
    fun permissionsOf(access: Access) = access.applicablePermissions(::defined)

    /**
     * 缺哪项补哪项;都有了就不碰助手。Back此刻运行时Permissions是否都有了(PermissionsActions不核对,只尽力设)。
     * PermissionsActions设过一次就Remember,之后不再经助手;[recheck] 为真(刚碰到 SecurityException)时不信这个Records,再设一次。
     */
    suspend fun ensure(access: Access, recheck: Boolean = false): Boolean {
        val permissions = permissionsOf(access)
        val missing = permissions.filterNot(::has)
        val commands = grantCommands(pkg, user, missing, access.appOps, access in opsApplied, recheck)
        if (commands.isEmpty()) return true
        commands.forEach { run(it) }
        if (access.appOps.isNotEmpty()) opsApplied += access
        return permissions.all(::has)
    }

    /** Built-in helper连Up时一次补齐([PhoneDataAutoGrant]):每一组都试一次,Back没授Up的Permissions。 */
    suspend fun ensureAll(): List<String> {
        Access.entries.forEach { ensure(it, recheck = true) }
        return Access.entries.flatMap(::permissionsOf).distinct().filterNot(::has)
    }

    private companion object {
        val opsApplied = java.util.Collections.synchronizedSet(mutableSetOf<Access>())
        val definedPermissions = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    }
}

internal fun JsonObject.s(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.i(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonObject.limit(default: Int = 50) = (i("limit") ?: default).coerceIn(1, 500)

/** ISO Date", "DateTime(本地Time zone)or毫秒Time戳;认不出为 null。 */
internal fun parseTime(raw: String?): Long? {
    val v = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    v.toLongOrNull()?.let { return if (it < 100_000_000_000L) it * 1000 else it }
    val zone = ZoneId.systemDefault()
    return runCatching { OffsetDateTime.parse(v).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(v.replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(v.replace(' ', 'T') + ":00").atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDate.parse(v).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
}

/** Time范围的终点:只给Date时取当天Last一毫秒(Calls处按「不晚于」比较),其余同 [parseTime]。 */
internal fun parseTimeEnd(raw: String?): Long? {
    val day = raw?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return parseTime(raw)
    return day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1
}

private val LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
internal fun iso(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(LOCAL)

/** 日历Time:全天事件按 UTC 的Date给(存储约定就是 UTC 零点),其余按本地Time。 */
internal fun calendarTime(ms: Long, allDay: Boolean): String =
    if (allDay) java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
    else iso(ms)

internal fun okResult(b: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = buildJsonObject { put("ok", true); b() }
internal fun failResult(code: String, message: String) = buildJsonObject { put("ok", false); put("error", code); put("message", message) }

/**
 * 写完读回:before", "after 照实给;changed 看前后是否不同;verified 看读回是否等于 [expected](没给时同 changed)。
 * 核对不Up时另标 state_change_unconfirmed,Model要先读一次再DownConclusion。
 */
internal fun readback(before: JsonElement?, after: JsonElement?, expected: JsonElement? = null, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
    put("ok", true)
    before?.let { put("before", it) }
    after?.let { put("after", it) }
    expected?.let { put("expected", it) }
    val changed = before != after
    val verified = if (expected != null) after == expected else changed
    put("changed", changed)
    put("verified", verified)
    if (!verified) put("state_change_unconfirmed", true)
    extra()
}

internal fun prim(v: String?): JsonElement = JsonPrimitive(v)
