package com.wangzan101.vexia_zovex.cap.phone.shell

import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import java.io.File

/**
 * 被 Vexia Zovex Mute的 App → Mute前的 PLAY_AUDIO 模式,同时落在Files里:Built-in helper进程在MuteMedium被杀", "
 * Phone重启后,Down次启动靠这份Records把Sound还回去。Mute时记", "RestoreOK后删;Files读写Error时退回只在内存里记。
 * 只有Records里的Package会被Restore,别人设的Value一概不碰。Records的键见 [AppAudioKey]:另一份User里的那份单独一项。
 */
class AudioMuteLedger(private val file: File?) {
    private val modes = LinkedHashMap<String, String>()

    init {
        val text = runCatching { file?.takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()
        modes.putAll(parse(text))
    }

    fun contains(packageName: String): Boolean = packageName in modes
    operator fun get(packageName: String): String? = modes[packageName]
    fun packages(): List<String> = modes.keys.toList()

    fun put(packageName: String, mode: String) {
        modes[packageName] = mode
        save()
    }

    fun remove(packageName: String) {
        if (modes.remove(packageName) != null) save()
    }

    /** 把Records里的每个PackageRestore成 [restoreMode];[write] Back true 才删Records,Error的留着Down次再试。Back是否AllRestore。 */
    fun restoreAll(write: (packageName: String, mode: String) -> Boolean): Boolean {
        packages().forEach { pkg -> if (write(pkg, restoreMode(modes.getValue(pkg)))) remove(pkg) }
        return modes.isEmpty()
    }

    private fun save() {
        val f = file ?: return
        runCatching {
            if (modes.isEmpty()) {
                f.delete()
            } else {
                if (!AtomicFiles.write(f, format(modes), durable = false, move = AtomicFiles.Move.Rename)) error("rename failed")
            }
        }
    }

    companion object {
        private val LINE = Regex(" ""([A-Za-z0-9_.]+(?:@[0-9]+)?) ([a-z_]+)" "")

        /**
         * Mute时写的 PLAY_AUDIO 模式。用 deny 而不是 ignore:ignore 只压Sound,App 仍「在播」", "仍占Audio焦点,
         * 会抢走前台 App 的Sound(#483/#228);deny 让它的Audio起不来。Test按这个Value核对,不另写字面量。
         */
        const val MUTED_MODE = "deny"

        /**
         * Restore时写回的模式。原来明确是 allow/ignore/deny 等的照原样写回;没Settings过(解析出 default)的写 allow:
         * 安卓里Audio系统只认 PLAY_AUDIO 为 allow 才放Sound,显式的 default 会让 App 一直没Sound,
         * 而没Settings过时系统取的DefaultValue本来就是 allow,写 allow 后 `appops get` 也回到「没Settings」。
         * Records里出现 default 只有两种Source:Mute前没Settings过,or旧Versions写坏后又被Remember,两种Change成 allow 都不会误伤。
         */
        fun restoreMode(prior: String?): String = if (prior.isNullOrEmpty() || prior == "default") "allow" else prior

        /** `appops get <pkg> PLAY_AUDIO` 的Output:"PLAY_AUDIO: ignore; time=..." → "ignore";"No operations." → null(没Settings过)。 */
        fun parseSetMode(output: String): String? = Regex(" ""PLAY_AUDIO:\s*([a-z_]+)" "").find(output)?.groupValues?.get(1)

        /** 回读Time zone分Not set(Default allow)与显式的 default。 */
        internal fun readMode(output: String): String? = parseSetMode(output)
            ?: Regex(" ""(?m)^Default mode: ([a-z_]+)$" "").find(output)?.groupValues?.get(1)
            ?: "allow".takeIf { output.trim() == "No operations." }

        internal fun format(modes: Map<String, String>): String = modes.entries.joinToString(" ") { "${it.key} ${it.value}\n" }

        internal fun parse(text: String): Map<String, String> =
            text.lineSequence().mapNotNull { LINE.matchEntire(it.trim())?.destructured }
                .associate { (pkg, mode) -> pkg to mode }
    }
}

/**
 * 一项Mute的键。PLAY_AUDIO 按「Package + User」分开设:本来那份(Vexia Zovex 所在User里的)就是Package名,
 * 装在另一份User里的那份(分身", "工作资料)是「Package名@User编号」,两份各记各的原Value", "各自Restore。
 */
object AppAudioKey {
    private val KEY = Regex(" ""([A-Za-z0-9_.]+)(?:@([0-9]+))?" "")

    /** [user] 为空是本来那份。 */
    fun of(packageName: String, user: Int?): String = if (user == null) packageName else "$packageName@$user"

    /** 拆回(Package名, User);本来那份User为空。不合Format的为 null。 */
    fun parse(key: String): Pair<String, Int?>? =
        KEY.matchEntire(key)?.destructured?.let { (pkg, user) -> pkg to user.takeIf { it.isNotEmpty() }?.toIntOrNull() }
}
