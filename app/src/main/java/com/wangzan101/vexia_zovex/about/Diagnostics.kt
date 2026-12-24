package com.wangzan101.vexia_zovex.about

import com.wangzan101.vexia_zovex.core.device.adb.ConnectCandidates
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.PairingDiscovery
import com.wangzan101.vexia_zovex.core.device.shell.PhoneSetupFlow
import com.wangzan101.vexia_zovex.core.device.shell.A11yLossRecord
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestart
import com.wangzan101.vexia_zovex.core.device.shell.HelperRestoreReport
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryCapability
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryConsent
import com.wangzan101.vexia_zovex.core.device.shell.RepairOutcome
import com.wangzan101.vexia_zovex.core.device.shell.SetupInputs
import com.wangzan101.vexia_zovex.core.device.shell.SetupStep
import com.wangzan101.vexia_zovex.settings.AccessibilityState
import com.wangzan101.vexia_zovex.settings.ChatGptSignInFailureRecord
import java.net.URI

/**
 * 「Copy diagnostics」那一刻读到的Status。只放排查要用的:Versions", "机型", "Phone control每一步的Status", "Model的API type类型和Address", "
 * Recent几次运行的结局;不放 Key", "Sign in", "ChatContent", "任务目标和屏幕Content,也不放 IP", "Port和 Wi-Fi 名。
 * Steer页的几项直接是Steer页自己的Input [setup](同一份Status机算出步骤),不另算一遍。
 */
data class DiagnosticsSnapshot(
    val generatedAtMs: Long,
    val app: App,
    val device: Device,
    val setup: SetupInputs,
    val phone: Phone,
    val recovery: Recovery,
    val models: Models,
    val runs: List<Run>,
    val update: Update,
    /** Speech to text:选了什么", "PhoneSpeech input的情况;旧的Calls处不给就不写这一段。 */
    val speech: Speech? = null,
    /** Recent的崩溃Records(Vexia Zovex 自己记的和系统Remember的退出),New的在前。 */
    val crashes: List<Crash> = emptyList(),
    /** 这次进程起来时是不是因为连着崩Skipped了Automatic拉起。 */
    val crashLoop: Boolean = false,
    /** 环形日志里Recent的警告和错误(旧的在前)。 */
    val recentLog: List<String> = emptyList(),
    /** 这个进程的冷启动耗时(主线程Up各步);旧的Calls处不给就不写这一段。 */
    val startup: com.wangzan101.vexia_zovex.diag.StartupReport? = null,
) {
    /** 一次崩溃:Time", "类别(crash", "anr", "native", "lowmemory)", "哪个进程", "一行Title(异常类名和Messages)。 */
    data class Crash(val atMs: Long, val kind: String, val process: String, val headline: String)

    data class App(val versionName: String, val build: String, val installer: String?, val language: String)

    data class Device(
        val manufacturer: String,
        val model: String,
        val androidRelease: String,
        val sdk: Int,
        val abis: List<String>,
        /** Sandbox(Runtime)的Status:Not supported时写原因。 */
        val sandbox: String,
        /** 系统皮肤与Versions,见 [com.wangzan101.vexia_zovex.core.device.DeviceProfile.rom]。 */
        val rom: String? = null,
    )

    data class Phone(
        val accessibility: AccessibilityState,
        /** 系统Settings里「Wireless debugging」那一项;这一项读不到为 null。 */
        val wirelessDebuggingSetting: Boolean?,
        val connect: ConnectCandidates?,
        /** 系统里已有的Pairing codeNotifications频道(id 到重要程度);一个都没建为空。是否Ready以 [SetupInputs.pairingChannel] 为准。 */
        val pairingChannels: Map<String, Int>,
        val attentionChannelImportance: Int?,
        val wifiConnected: Boolean?,
        /** Recent一次PairingorConnection failed的原文(渲染时脱敏)。 */
        val lastError: String?,
        /**
         * 另一份User里的 App(分身", "工作资料):Built-in helper对每份别的User的判定(编号", "Mark", "类型", "资料组,不含Name)和能Open的另一份有几个;
         * 助手没连着or问不到为 null。
         */
        val appCopies: String? = null,
        /** Pairing钥匙在这个进程里的状况(没用过", "读回", "New", "读不出及原因);读不到为 null。 */
        val adbKey: String? = null,
        /** 这个进程里Recent一次任务Until时 Vexia Zovex 屏Up的 App 留Down", "关掉了几个(只有个数,不列Package名);None yet过为 null。 */
        val appsAfterTask: String? = null,
        /** Recent启动助手到达的固定阶段;这次进程还没启动过为 null。 */
        val helperLaunchStage: String? = null,
        /** 本次启动尝试的 Binder 交接Refuse;NotShell 只带固定Calls方类别,None具体 UID。 */
        val helperHandoffRejection: String? = null,
        /** Built-in helper注入Press key的状况([com.wangzan101.vexia_zovex.core.device.shell.KeyInjection.diagnostics]);旧的Calls处不给就不写。 */
        val keyInjection: String? = null,
    )

    data class Recovery(
        val consent: RecoveryConsent,
        val writeSecureSettings: Boolean,
        /** 系统电池优化里 Vexia Zovex 是不是不Restricted制;读不到为 null。 */
        val ignoringBatteryOptimizations: Boolean?,
        val lastRestore: String?,
        /** Built-in helper在 Vexia Zovex 被杀后把它拉起来的Records(助手交接时报来);None为 null。 */
        val helperRestores: HelperRestoreReport? = null,
        /** Up一次 Vexia Zovex 启动时发现Accessibility service被拿掉or没绑定;None为 null。 */
        val lastA11yLoss: A11yLossRecord? = null,
        /** Turn on for meFailed的几项和系统给的原因。 */
        val autoFailures: Map<RecoveryCapability, String> = emptyMap(),
        /** Up一次Automatic重启Accessibility service的结果;没试过为 null。 */
        val lastRepair: RepairOutcome? = null,
        /** 替UserTurn on Wireless debuggingStop的原因和系统给的Speak明;没Stop为 null。 */
        val autoOnBlocked: String? = null,
    )

    data class Models(
        val providers: List<Provider>,
        val main: RoleModel?,
        val vision: RoleModel?,
        val light: RoleModel?,
        val chatGptSignedIn: Boolean,
        /** 这次运行以来Recent一次Sign in with ChatGPTError(Speak明已脱敏);None为 null。 */
        val chatGptLastFailure: ChatGptSignInFailureRecord? = null,
        /** AccountSign in(xAI)Recent一次Sign inError;None为 null。 */
        val accountLastFailure: ChatGptSignInFailureRecord? = null,
    )

    /** 一个Providers:API type类型", "Address(只取主机名)", "列过几个Model(没列过为 null)。 */
    data class Provider(val kind: String, val baseUrl: String, val listedModels: Int?)

    data class RoleModel(val model: String, val baseUrl: String)

    /** 一次运行:FromTime", "结局", "Error的类别(不是原话)", "走了几步", "用的Model。 */
    data class Run(val startedAtMs: Long, val outcome: String, val failKind: String?, val judged: String?, val steps: Int, val model: String?)

    data class Update(val status: String, val latest: String?, val available: String?)

    /**
     * [choice] 是User的Choose(auto", "system", "off,orProvidersModel「Model @ Address」);[systemAvailable]", "[onDevice] 是系统Speak的Capabilities,
     * [silent] 是记成了不响应;[remembered] 是点名试Pass的Speech inputServer;[services] 是PhoneUp登记的Speech inputServer,每个一行
     * (带着它所在的Apply有None录音Permissions);[defaultService] 是系统设的DefaultSpeech inputServer(没设", "读不出来为 null)。
     */
    data class Speech(
        val choice: String,
        val systemAvailable: Boolean,
        val onDevice: Boolean,
        val silent: Boolean,
        val remembered: String?,
        val services: List<String>,
        val defaultService: String? = null,
    )
}

/** 把 [DiagnosticsSnapshot] 写成一段Plain text:分段顺序固定,英文键,发到WeChator GitHub 都OK读。Last整段再过一遍脱敏。 */
object Diagnostics {
    const val HEADER = "Vexia Zovex Diagnostics / Vexia Zovex diagnostics"

    fun render(s: DiagnosticsSnapshot): String = sanitize(buildString {
        appendLine(HEADER)
        appendLine("generated: ${java.time.Instant.ofEpochMilli(s.generatedAtMs).truncatedTo(java.time.temporal.ChronoUnit.MINUTES)}")

        section("App")
        line("version", "${s.app.versionName} (build ${s.app.build})")
        line("installer", s.app.installer ?: "unknown")
        line("language", s.app.language)

        section("Device")
        val d = s.device
        line("model", com.wangzan101.vexia_zovex.core.device.DeviceIdentity.modelName(d.manufacturer, d.model))
        line("android", "${d.androidRelease} (SDK ${d.sdk})")
        d.rom?.let { line("rom", it) }
        line("abi", d.abis.joinToString(", ").ifEmpty { "unknown" })
        line("arm64 sandbox", if ("arm64-v8a" in d.abis) "supported (${d.sandbox})" else "not supported (${d.sandbox})")

        section("Phone control")
        phone(s)

        section("Recovery")
        val r = s.recovery
        for (c in RecoveryCapability.entries) {
            line(capability(c), consent(r.consent, c) + r.autoFailures[c]?.let { " — failed: ${it.take(MAX_ERROR)}" }.orEmpty())
        }
        line("write secure settings", if (r.writeSecureSettings) "granted" else "not granted")
        line("battery optimization", when (r.ignoringBatteryOptimizations) { true -> "unrestricted"; false -> "restricted"; null -> "unreadable" })
        line("last reboot restore", r.lastRestore ?: "none")
        line("restored by helper", r.helperRestores?.let { h ->
            (if (h.lastRestoredAtMs > 0) "${ago(s.generatedAtMs - h.lastRestoredAtMs)}, ${h.recent} recently" else "never") +
                (if (h.gaveUpAtMs > 0) ", backed off ${ago(s.generatedAtMs - h.gaveUpAtMs)}" else " ")
        } ?: "never")
        r.lastRepair?.let { o ->
            line("accessibility auto restart", (if (o.restarted) "ok" else "failed") + " ${ago(s.generatedAtMs - o.atMillis)}, ${o.attempts} attempts" +
                o.error?.let { " — ${it.take(MAX_ERROR)}" }.orEmpty())
        }
        r.autoOnBlocked?.let { line("auto wireless debugging stopped", it.take(MAX_ERROR)) }
        line("accessibility on start", r.lastA11yLoss?.let { "${it.loss.name.lowercase()} ${ago(s.generatedAtMs - it.atMs)}" } ?: "ok")

        section("Models")
        val m = s.models
        line("providers", if (m.providers.isEmpty()) "none" else "${m.providers.size}")
        m.providers.forEach { p -> appendLine("- ${p.kind} ${host(p.baseUrl)}" + (p.listedModels?.let { " ($it models listed)" } ?: " ")) }
        line("main", m.main?.let(::role) ?: "not set")
        line("vision", m.vision?.let(::role) ?: "off")
        line("light", m.light?.let(::role) ?: "off")
        line("ChatGPT sign-in", yes(m.chatGptSignedIn))
        m.chatGptLastFailure?.let { f ->
            line("ChatGPT last sign-in failure", "${ago(s.generatedAtMs - f.atMs)}: ${f.kind}" +
                (f.code?.let { " (code $it)" } ?: " ") + f.detail.takeIf { it.isNotBlank() }?.let { " — ${it.take(MAX_ERROR)}" }.orEmpty())
        }
        m.accountLastFailure?.let { f ->
            line("account last sign-in failure", "${ago(s.generatedAtMs - f.atMs)}: ${f.kind}" +
                (f.code?.let { " (code $it)" } ?: " ") + f.detail.takeIf { it.isNotBlank() }?.let { " — ${it.take(MAX_ERROR)}" }.orEmpty())
        }

        s.speech?.let { v ->
            section("Speech")
            line("speech to text", v.choice)
            line("built-in recognition", if (!v.systemAvailable) "none" else "present" + (if (v.onDevice) ", on-device" else " ") + (if (v.silent) ", marked no response" else " "))
            v.remembered?.let { line("recognition service used", it) }
            line("default recognition service", v.defaultService ?: "not set")
            line("recognition services", if (v.services.isEmpty()) "none" else "${v.services.size}")
            v.services.forEach { appendLine("- $it") }
        }

        section("Recent runs")
        if (s.runs.isEmpty()) appendLine("none")
        s.runs.forEach { run ->
            appendLine(
                "- ${ago(s.generatedAtMs - run.startedAtMs)}: ${run.outcome}" +
                    (run.failKind?.let { " ($it)" } ?: " ") + (run.judged?.let { ", judged $it" } ?: " ") +
                    ", ${run.steps} steps" + (run.model?.takeIf { it.isNotBlank() }?.let { ", $it" } ?: " "),
            )
        }

        section("Crashes")
        line("crash loop on start", if (s.crashLoop) "yes, background auto start skipped" else "no")
        if (s.crashes.isEmpty()) appendLine("none recorded")
        s.crashes.forEach { c ->
            appendLine("- ${ago(s.generatedAtMs - c.atMs)}: ${c.kind}" + (c.process.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()) +
                c.headline.takeIf { it.isNotBlank() }?.let { " — ${it.take(MAX_ERROR)}" }.orEmpty())
        }

        s.startup?.let { st ->
            section("Cold start")
            line("onCreate", "${st.onCreateMs} ms")
            st.sinceProcessStartMs?.let { line("since process start", "$it ms") }
            line("slowest steps", st.slowest().joinToString { "${it.name} ${it.ms} ms" }.ifEmpty { "none" })
        }

        section("Recent warnings")
        if (s.recentLog.isEmpty()) appendLine("none")
        s.recentLog.forEach { appendLine(it.take(MAX_LOG_LINE)) }

        section("Update")
        line("last check", s.update.status)
        line("latest seen", s.update.latest ?: "none")
        line("update available", s.update.available ?: "no")
    }.trimEnd() + "\n")

    private fun StringBuilder.phone(s: DiagnosticsSnapshot) {
        val i = s.setup
        val p = s.phone
        val view = PhoneSetupFlow.view(i)
        line("helper", shell(i.status))
        line("helper restart", when (i.restart) {
            HelperRestart.Wireless -> "wireless debugging (paired)"
            HelperRestart.UsbCommand -> "USB start command"
            HelperRestart.LocalPort -> "local adb tcpip port (authorized)"
            HelperRestart.Shizuku -> "Shizuku"
            HelperRestart.None -> "not set up"
        })
        line("setup", "phase=${view.phase}" + (view.current?.let { ", current=${step(it)}" } ?: " "))
        line("steps", SetupStep.entries.joinToString(", ") { "${it.ordinal + 1} ${view.marks[it]}" })
        view.suspect?.let { line("suspect", step(it.step) + if (it.unreadable) " (switch unreadable)" else " ") }
        line("confirmed by user", i.confirmed.sortedBy { it.ordinal }.joinToString(", ") { step(it) }.ifEmpty { "none" })
        if (i.accessibilitySkipped) line("accessibility step", "skipped")
        if (i.repair) line("repair", "yes")
        line("developer options", onOff(i.developerOptions))
        if (i.developerSettingsMissing) line("developer options page", "missing")
        if (i.wirelessMissing) line("wireless debugging setting", "missing")
        line("USB debugging", onOff(i.usbDebugging))
        line("wireless debugging", p.wirelessDebuggingSetting?.let(::onOff) ?: "unreadable")
        line("accessibility", when (p.accessibility) {
            AccessibilityState.On -> "on (bound)"
            AccessibilityState.EnabledNotRunning -> "enabled, not bound"
            AccessibilityState.Off -> "off"
        })
        line("restricted settings", if (i.restrictedSettings) "may block" else "no")
        line("pairing service", when (i.discovery) {
            is PairingDiscovery.Found -> "found"
            PairingDiscovery.Searching -> "searching"
            PairingDiscovery.Idle -> "not found / not searching"
        })
        line("connect service", p.connect?.let { c ->
            "cached ${c.cache}, property ${c.property}, mDNS ${c.mdns} candidates; " +
                (if (c.scanned) "scan: ${c.scanOpen} open, ${c.scanAdb} adb; " else "scan: not run; ") +
                "manual: " + (if (c.manual) "yes" else "no") + "; " +
                if (c.connected) "connected" else "none connected"
        } ?: "not tried in this session")
        line("notifications", if (i.notificationsAllowed) "allowed" else "blocked")
        line("pairing channel", "${i.pairingChannel} (" +
            (if (p.pairingChannels.isEmpty()) "not created" else p.pairingChannels.entries.joinToString(", ") { "${it.key}=${importance(it.value)}" }) + ")")
        view.notifyIssue?.let { line("pairing notification issue", it.name) }
        line("attention channel", importance(p.attentionChannelImportance))
        line("Wi-Fi", when (p.wifiConnected) { true -> "connected"; false -> "not connected"; null -> "unknown" })
        line("last error", p.lastError?.takeIf { it.isNotBlank() }?.take(MAX_ERROR) ?: "none")
        line("helper launch stage", p.helperLaunchStage ?: "not tried in this session")
        line("helper handoff rejection", p.helperHandoffRejection ?: "none")
        p.keyInjection?.let { line("key injection", it) }
        line("adb key status", p.adbKey ?: "unknown")
        line("app copies", p.appCopies ?: "unknown")
        p.appsAfterTask?.let { line("apps after task", it) }
    }

    private fun StringBuilder.section(name: String) {
        appendLine()
        appendLine("[$name]")
    }

    private fun StringBuilder.line(key: String, value: String) {
        appendLine("$key: $value")
    }

    private fun step(s: SetupStep) = "${s.ordinal + 1} ${s.name}"

    private fun shell(s: BuiltinShellStatus): String = when (s) {
        is BuiltinShellStatus.Failed -> "Failed (reason=${s.reason}, fix=${s.fix})"
        else -> s.toString()
    }

    private fun capability(c: RecoveryCapability) = when (c) {
        RecoveryCapability.Accessibility -> "auto accessibility"
        RecoveryCapability.BatteryWhitelist -> "battery whitelist"
        RecoveryCapability.RestoreAfterReboot -> "restore after reboot"
        RecoveryCapability.AutoWirelessDebugging -> "auto wireless debugging"
    }

    private fun consent(r: RecoveryConsent, c: RecoveryCapability) =
        (if (r.wants(c)) "on" else "off by user") + ", " + (if (r.isApplied(c)) "applied" else "not applied")

    private fun role(r: DiagnosticsSnapshot.RoleModel) = "${r.model} @ ${host(r.baseUrl)}"

    /** Address只留主机名(路径", "查询里可能有别的东西);解析不了就不写。 */
    fun host(url: String): String = runCatching { URI(url.trim()).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: "(unparsed host)"

    private fun onOff(b: Boolean) = if (b) "on" else "off"

    private fun yes(b: Boolean) = if (b) "yes" else "no"

    /** Notifications频道的重要程度,按系统的取Value:0 关", "1 最Low", "2 Low", "3 Default", "4 High。 */
    private fun importance(i: Int?) = when (i) {
        null -> "not created"
        0 -> "off"
        1 -> "min"
        2 -> "low"
        3 -> "default"
        4, 5 -> "high"
        else -> "$i"
    }

    fun ago(ms: Long): String {
        val m = (ms / 60_000).coerceAtLeast(0)
        return when {
            m < 1 -> "just now"
            m < 60 -> "${m}m ago"
            m < 48 * 60 -> "${m / 60}h ago"
            else -> "${m / (24 * 60)}d ago"
        }
    }

    private const val MAX_ERROR = 200
    private const val MAX_LOG_LINE = 600

    private val IP = Regex(" ""\b\d{1,3}(\.\d{1,3}){3}\b(:\d{1,5})?" "")
    /** 完整写法(至少五段)or带「::」的缩写;Time里的 12:30:05 不算。 */
    private val IPV6 = Regex(" ""\[?(?:\b(?:[0-9A-Fa-f]{1,4}:){4,7}[0-9A-Fa-f]{1,4}\b|[0-9A-Fa-f]{0,4}::[0-9A-Fa-f:]*[0-9A-Fa-f])(?:%\w+)?\]?(:\d{1,5})?" "")
    private val PORT = Regex(" ""(?i)\bport\s*[=:]?\s*\d{2,5}\b" "")
    private val EMAIL = Regex(" ""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}" "")
    private val SECRET_PAIR = Regex(" ""(?i)\b(api[_-]?key|key|token|secret|password|passwd|authorization|cookie)\b(\s*[=:]\s*)\S+" "")

    /** Last一遍:IP(带Port)", "IPv6", "Port号", "邮箱", "像Credentials的「名=Value」,再交给 [Redactor](Key", "JWT", "又长又杂的串)。 */
    fun sanitize(text: String): String {
        var out = IP.replace(text, "<ip>")
        out = IPV6.replace(out, "<ip>")
        out = PORT.replace(out, "port <n>")
        out = EMAIL.replace(out, "<email>")
        out = SECRET_PAIR.replace(out) { m -> m.groupValues[1] + m.groupValues[2] + Redactor.MASK }
        return Redactor.pageData(out)
    }
}
