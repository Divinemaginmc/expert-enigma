package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.wangzan101.vexia_zovex.settings.KeyCipher
import com.wangzan101.vexia_zovex.settings.KeystoreKeyCipher
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell
import com.wangzan101.vexia_zovex.cap.phone.shell.AppAudioKey
import com.wangzan101.vexia_zovex.cap.phone.a11y.AppCopyReader
import com.wangzan101.vexia_zovex.cap.phone.shell.SharedShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** 持久化的一组「原Value」;Value为 null 表示原本None这一项。NoneRecords时 [load] Back null。 */
interface MarkerStore {
    fun load(): Map<String, String?>?
    fun save(values: Map<String, String?>)
    fun clear()
}

/** 存在 SharedPreferences 里,同步Submit:必须先落盘再去Change系统Status。 */
class PrefsMarker(private val prefs: SharedPreferences, private val name: String) : MarkerStore {
    override fun load(): Map<String, String?>? {
        val keys = prefs.getStringSet("$name.keys", null) ?: return null
        return keys.associateWith { prefs.getString("$name.v.$it", null) }
    }

    override fun save(values: Map<String, String?>) {
        val e = prefs.edit()
        clearInto(e)
        e.putStringSet("$name.keys", values.keys.toSet())
        values.forEach { (k, v) -> e.putString("$name.v.$k", v) }
        e.commit()
    }

    override fun clear() {
        prefs.edit().also { clearInto(it) }.commit()
    }

    private fun clearInto(e: SharedPreferences.Editor) {
        prefs.all.keys.filter { it.startsWith("$name.") }.forEach { e.remove(it) }
    }
}

/** Mute所需的 shell Capabilities。参数是Mute的键(见 [AppAudioKey]):本来那份是Package名,另一份User里的那份带UpUser编号。 */
interface AudioPort {
    /** Current PLAY_AUDIO 模式;读不到Back null。 */
    fun mode(packageName: String): String?
    fun mute(packageName: String): Boolean
    fun setMode(packageName: String, mode: String): Boolean
    /** PLAY_AUDIO 拦不住时的第二条路:给它此刻在播的Play器套Mute曲线;Restore模式时一并撤掉。套不UpBack false。 */
    fun silence(packageName: String): Boolean = false
}

class ShellAudio(private val shell: IVexiaZovexShell) : AudioPort {
    override fun mode(packageName: String): String? = runCatching {
        val (pkg, user) = AppAudioKey.parse(packageName) ?: return null
        if (user == null) shell.getAudioMode(pkg) else shell.getAudioModeInUser(pkg, user)
    }.getOrNull()

    override fun mute(packageName: String): Boolean = runCatching {
        val (pkg, user) = AppAudioKey.parse(packageName) ?: return false
        if (user == null) shell.setAudioMuted(pkg, true) else shell.setAudioMutedInUser(pkg, user, true)
    }.getOrDefault(false)

    override fun setMode(packageName: String, mode: String): Boolean = runCatching {
        // 不合Format的键当作已Restore:留着也Restore不了
        val (pkg, user) = AppAudioKey.parse(packageName) ?: return true
        if (user == null) shell.setAudioMode(pkg, mode) else shell.setAudioModeInUser(pkg, user, mode)
    }.getOrDefault(false)

    override fun silence(packageName: String): Boolean = runCatching {
        val (pkg, user) = AppAudioKey.parse(packageName) ?: return false
        shell.silencePlayers(pkg, user ?: AppCopyReader.myUser)
    }.getOrDefault(false)
}

/**
 * 任务期间关掉目标 App 的Sound。Mute前把原模式写进持久化Records:shell Server随 Vexia Zovex 进程一起Until,
 * 它内存里的原Value会丢,只有这份Records能让Down次启动时Restore。
 *
 * 几个任务先后静同一个 App(同一个键)时共用一个原Value:后来的任务不读此刻的模式(那时已是 Vexia Zovex 写的MuteValue),
 * 而是抄已有Records里的原Value([priorElsewhere]);收尾时别的在跑的任务还静着它([heldElsewhere])就只删自己的Records", "不写回,
 * Last一个放手的任务才写回原Value。User要它出声(接管", "主屏Up看得见", "明确Restore)时用 [restore] 的 force,照样写回。
 */
class AudioMute(
    private val port: AudioPort,
    private val store: MarkerStore,
    /** 别的任务(在跑的or没Restore成的)Records里这个键的原Value;None为 null。 */
    private val priorElsewhere: (key: String) -> String? = { null },
    /** 别的在跑的任务还静着这个键。 */
    private val heldElsewhere: (key: String) -> Boolean = { false },
    /** 各任务的实例共用一把锁,读写Records不交错。 */
    private val lock: Any = Any(),
) {
    fun mute(packageName: String): Boolean = synchronized(lock) {
        val saved = store.load().orEmpty()
        if (packageName !in saved) {
            val prior = priorElsewhere(packageName) ?: port.mode(packageName) ?: return false
            store.save(saved + (packageName to prior))
        }
        port.mute(packageName)
    }

    /** 静Up了却还在出声时的第二条路(见 [AudioPort.silence]);Undo随 [restore] 一起由外壳做。 */
    fun silence(packageName: String): Boolean = port.silence(packageName)

    /**
     * 只Restore一个 App;Restore不了就留在Records里。没Mute过的视为已Restore。
     * Don’t send [force] 时别的在跑的任务还静着它就只删自己的Records;带 [force](User要它出声)照样写回原Value。
     */
    fun restore(packageName: String, force: Boolean = false): Boolean = synchronized(lock) {
        val saved = store.load().orEmpty()
        if (packageName !in saved) return true
        if ((force || !heldElsewhere(packageName)) && !port.setMode(packageName, saved[packageName] ?: "default")) return false
        val left = saved - packageName
        if (left.isEmpty()) store.clear() else store.save(left)
        true
    }

    /** RestoreRecords里的All apps(别的在跑的任务还静着的只删Records);Restore不了的留在Records里Down次再试。 */
    fun restoreAll(setMode: (String, String) -> Boolean = port::setMode): Boolean = synchronized(lock) {
        val saved = store.load() ?: return true
        val left = saved.filterNot { (pkg, mode) -> heldElsewhere(pkg) || setMode(pkg, mode ?: "default") }
        if (left.isEmpty()) store.clear() else store.save(left)
        left.isEmpty()
    }
}

/**
 * Vexia Zovex 借ClipboardPaste期间User原来的ClipboardText(和 Vexia Zovex 放进去的Text)的加密留底:外壳进程随 Vexia Zovex 一起被杀时,
 * 它内存里的原Clipboard就没了,Down次启动只能靠这份把User的Content还回去。用 [cipher] 加密后存成一段Text,还原后删掉。
 */
class ClipBackup(private val read: () -> String?, private val write: (String?) -> Unit, private val cipher: KeyCipher) {
    fun save(original: String, ours: String) {
        val plain = buildJsonObject { put("original", original); put("ours", ours) }.toString().toByteArray()
        write(Base64.getEncoder().encodeToString(cipher.encrypt(plain)))
    }

    /** (原来的Text, Vexia Zovex 放进去的Text);None留底", "or解不开(密钥已Use)时为 null。 */
    fun load(): Pair<String, String>? = runCatching {
        val data = read() ?: return null
        val o = Json.parseToJsonElement(String(cipher.decrypt(Base64.getDecoder().decode(data)))).jsonObject
        o.getValue("original").jsonPrimitive.content to o.getValue("ours").jsonPrimitive.content
    }.getOrNull()

    fun clear() = write(null)
}

/**
 * Vexia Zovex 异常退出后留Down的系统Change动(App Mute", "Paste期间暂时Use掉的Clipboard", "关掉的系统动画),在Down次启动时Restore。
 * MuteRecords每个任务一份(按 [TaskRun.key]),几个任务同时跑时各记各的Package。
 * 任务期间的Change动由任务自己收尾,Restore只处理没人收尾的那些:还在跑的任务([live])的Records不动,
 * 有任务在跑时也不还原Clipboard(那时它可能正借着ClipboardPaste)。
 * 由 App 建一份", "经 [Owner] 给出([live] 要在各任务间共用);等助手时用进程里共用的那条 [sharedShell]。
 */
class TaskRecovery(context: Context, private val sharedShell: SharedShell) {
    private val app = context.applicationContext
    private val clipCipher by lazy { KeystoreKeyCipher(CLIP_KEY_ALIAS) }

    /** Restore与任务开工时的登记共用,保证二者不交错。 */
    val lock = Mutex()

    /** 还在跑的任务;进程被杀后为空,所有Records都归Restore处理。 */
    private val live = ConcurrentHashMap.newKeySet<String>()

    /** 各任务的 [AudioMute] 共用的锁:先后静同一个 App 时原Value", "放手顺序都按AllRecords算。 */
    private val audioLock = Any()

    fun audioMute(shell: IVexiaZovexShell, runKey: String): AudioMute {
        val own = "${MUTED}_$runKey"
        fun records(names: Collection<String>) = names.filter { it != own }.mapNotNull { PrefsMarker(prefs(), it).load() }
        return AudioMute(
            ShellAudio(shell), marker(runKey),
            priorElsewhere = { key -> records(markerNames()).firstOrNull { key in it }?.let { it[key] ?: "default" } },
            heldElsewhere = { key -> records(liveNames()).any { key in it } },
            lock = audioLock,
        )
    }

    private fun marker(runKey: String) = PrefsMarker(prefs(), "${MUTED}_$runKey")

    /** 现有的AllMuteRecords名(含旧版的那一份)。 */
    private fun markerNames(): List<String> =
        prefs().all.keys.filter { it.startsWith(MUTED) && it.endsWith(".keys") }.map { it.removeSuffix(".keys") }

    private fun liveNames() = live.mapTo(HashSet()) { "${MUTED}_$it" }

    fun pending(): Boolean =
        markerNames().any { it !in liveNames() } ||
            (live.isEmpty() && (prefs().getBoolean(CLIP_HELD, false) || animations(null).holding))

    /** 系统动画的开关;[shell] 只在本进程None WRITE_SECURE_SETTINGS 时用。 */
    private fun animations(shell: IVexiaZovexShell?) = AnimationHold(GlobalSettings(app) { shell }, PrefsMarker(prefs(), ANIMATIONS))

    /** 任务收尾([endRun] 之后):None别的任务在跑了就还原系统动画;还原不了的留给Down次Restore。 */
    suspend fun releaseAnimations(shell: IVexiaZovexShell?) = lock.withLock {
        if (live.isEmpty()) withContext(Dispatchers.IO) {
            if (runCatching { animations(shell).restore() }.getOrDefault(false) != true) VexiaZovexLog.w(TAG, "animations not restored yet")
        }
    }

    /** 任务开工:先Restore没人收尾的遗留,再登记为在跑。 */
    suspend fun beginRun(shell: IVexiaZovexShell, runKey: String) = lock.withLock {
        withContext(Dispatchers.IO) { recoverWith(shell) }
        live += runKey
    }

    /** 任务收尾(自己的Mute已Restore)之后Calls;没Restore成的留在Records里,Down次由Restore处理。 */
    fun endRun(runKey: String) {
        live -= runKey
    }

    /** Paste期间Clipboard是 Vexia Zovex 的;进程在这期间Until,Down次启动让 shell 把User原来的Clipboard还回去。 */
    fun markClipHeld(held: Boolean) {
        prefs().edit().putBoolean(CLIP_HELD, held).apply { if (!held) remove(CLIP_BACKUP) }.commit()
    }

    private fun clipBackup() = ClipBackup(
        { prefs().getString(CLIP_BACKUP, null) },
        { v -> prefs().edit().apply { if (v == null) remove(CLIP_BACKUP) else putString(CLIP_BACKUP, v) }.commit() },
        clipCipher,
    )

    /** UseClipboardOK后留底;加密Error就不留(只是少了进程被杀后的还原)。 */
    fun saveClip(original: String, ours: String) {
        runCatching { clipBackup().save(original, ours) }.onFailure { VexiaZovexLog.w(TAG, "clipboard backup not saved", it) }
    }

    /** 已持有 [lock] 时Calls。 */
    fun recoverWith(shell: IVexiaZovexShell) {
        val records = markerNames().associateWith { PrefsMarker(prefs(), it) }
        val restored = synchronized(audioLock) { restoreRuns(records, ShellAudio(shell), liveNames()) }
        if (!restored) VexiaZovexLog.w(TAG, "muted apps not restored yet")
        if (live.isNotEmpty()) return
        if (!runCatching { animations(shell).restore() }.getOrDefault(false)) VexiaZovexLog.w(TAG, "animations not restored yet")
        // shell 进程还在就还原它记着的原Clipboard(Clipboard已被UserUse掉时它不会动);
        // shell 也被杀过就按加密留底还原,两步都只在Clipboard仍是 Vexia Zovex 的时才Use
        val inShell = runCatching { shell.restoreClip() }.getOrDefault(false)
        val fromBackup = restoreClip(clipBackup()) { o, u -> shell.restoreClipText(o, u) }
        if (inShell && fromBackup) markClipHeld(false)
    }

    /**
     * 启动时Calls:有遗留Change动就等Built-in helper连Up后Restore;等不到就留到Down次(系统动画本进程能写时不等助手)。
     * 等助手时不占锁,免得New任务跟着等;拿到锁后再确认一次还有None遗留。
     */
    suspend fun recover() {
        if (!pending()) return
        // 系统动画不靠助手:本进程有 WRITE_SECURE_SETTINGS 就先还原(Phone重启后助手往往不在)
        lock.withLock {
            if (live.isEmpty()) withContext(Dispatchers.IO) { runCatching { animations(null).restore() } }
        }
        if (!pending()) return
        val connection = sharedShell.acquire()
        try {
            val shell = withTimeoutOrNull(SHELL_WAIT_MS) { connection.shell.filterNotNull().first() } ?: return
            lock.withLock { if (pending()) recoverWith(shell) }
        } finally {
            sharedShell.release()
        }
    }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 给出进程里那一份的 Application。 */
    interface Owner {
        val taskRecovery: TaskRecovery
    }

    companion object {
        private const val TAG = "VexiaZovexTask"
        private const val PREFS = "task_recovery"
        private const val SHELL_WAIT_MS = 60_000L
        private const val CLIP_HELD = "clip_held"
        private const val CLIP_BACKUP = "clip_backup"
        private const val CLIP_KEY_ALIAS = "vexia_zovex-clip-backup"
        /** 旧Versions关动画前Remember的原Value(见 [AnimationHold]),还原完就清掉。 */
        private const val ANIMATIONS = "animations"
        /** 每个任务的MuteRecords名是 muted_<任务 key>;旧版只有一份,名为 muted,照样Restore。 */
        private const val MUTED = "muted"

        /**
         * Vexia Zovex 为干活关着系统动画时,User原来的动画时长缩放(没设过为 1);没关着时为 null。
         * Vexia Zovex 自己的界面按它决定要不要动效,不跟着 Vexia Zovex 临时设的 0 走。
         */
        fun userAnimatorScale(context: Context): Float? {
            val saved = PrefsMarker(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE), ANIMATIONS).load() ?: return null
            val key = android.provider.Settings.Global.ANIMATOR_DURATION_SCALE
            // 这一项已经还原(只剩别的项没还原)时按系统CurrentValue
            if (key !in saved) return null
            return saved[key]?.toFloatOrNull() ?: 1f
        }

        fun of(context: Context): TaskRecovery = (context.applicationContext as? Owner)?.taskRecovery
            ?: error("the Application (${context.applicationContext.javaClass.name}) must implement TaskRecovery.Owner to give the task recovery")

        /**
         * Restore [records](Records名 → Records)里不属于 [live] 的AllMute;都Restore了Back true。
         * 在跑的任务还静着的键只删遗留Records", "不写回:那个任务记着同一个原Value,收尾时它来写。
         */
        fun restoreRuns(records: Map<String, MarkerStore>, port: AudioPort, live: Set<String>): Boolean {
            val held = records.filterKeys { it in live }.values.flatMapTo(HashSet()) { it.load()?.keys.orEmpty() }
            // 同一Package和User的相同原Value只试一次。若遇到不同的原Value，仍按Records顺序Restore。
            val attempts = HashMap<String, Pair<String, Boolean>>()
            return records.filterKeys { it !in live }.values.map { store ->
                AudioMute(port, store, heldElsewhere = { it in held }).restoreAll { pkg, mode ->
                    val previous = attempts[pkg]
                    if (previous?.first == mode) previous.second
                    else port.setMode(pkg, mode).also { attempts[pkg] = mode to it }
                }
            }.all { it }
        }

        /** 按留底把User原来的Clipboard还回去;只有已还原", "UserCopied别的orNone留底时才删掉留底,读不到时留给Down次。 */
        fun restoreClip(backup: ClipBackup, restore: (original: String, ours: String) -> Boolean): Boolean {
            val (original, ours) = backup.load() ?: return true.also { backup.clear() }
            return runCatching { restore(original, ours) }
                .onSuccess { finished -> if (finished) backup.clear() }
                .getOrDefault(false)
        }
    }
}
