package com.wangzan101.vexia_zovex.memory

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxDirs
import com.wangzan101.vexia_zovex.cap.sandbox.SandboxState
import com.wangzan101.vexia_zovex.cap.sandbox.SkillsSync
import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.core.cap.sandbox.SandboxStatus
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryItem
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryNote
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryStore
import com.wangzan101.vexia_zovex.core.learn.memory.ProfileStore
import com.wangzan101.vexia_zovex.core.learn.memory.TaskMemoryStore
import com.wangzan101.vexia_zovex.core.learn.skills.SkillNote
import com.wangzan101.vexia_zovex.backup.PlainData
import com.wangzan101.vexia_zovex.skills.PersonalSkillFiles
import com.wangzan101.vexia_zovex.knowledge.AppKnowledgeFiles
import com.wangzan101.vexia_zovex.knowledge.FileScreenMapStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID

/** 一次运行Until后结果卡片Down的Notes;按运行编号挂到那一问一答Up。 */
data class RunNotes(
    val conversationId: String,
    val runId: String,
    val memoryNotes: List<MemoryNote> = emptyList(),
    val usedMemory: List<String> = emptyList(),
    val skillNotes: List<SkillNote> = emptyList(),
)

/**
 * Open「Memory与Skills」的请求(结果卡片Up点「Take a look」):[draftId] 是要看的Skills草稿;
 * [import] 是系统Share来的SkillsFiles,进来就OpenImport页Preview它。
 */
data class MemoryOpen(val draftId: String? = null, val import: com.wangzan101.vexia_zovex.skills.ui.SkillImportRequest? = null)

/**
 * Memory存储", "个人Skills", "开关与结果卡片Notes。由 App 建一份", "经 [Owner] 给出:并行的几个任务共用同一个 [MemoryStore],
 * 写入由它自己的锁串行。第一次取用会读盘解密,别在主线程Up调。
 */
class MemoryRuntime(context: Context) {
    private val app = context.applicationContext

    private var file: EncryptedMemoryFile? = null
    private var store: MemoryStore? = null
    private var skills: PersonalSkillFiles? = null
    private var profile: ProfileStore? = null
    private var appKnowledge: AppKnowledgeFiles? = null
    private var screenMaps: FileScreenMapStore? = null
    private var taskMemoryFile: TaskMemoryFile? = null
    private var taskMemory: TaskMemoryStore? = null

    /** 任务收尾后的学习在这里跑:不随Server退出而Cancel。 */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _notes = MutableStateFlow<Map<String, RunNotes>>(emptyMap())
    /** 运行编号 → Notes;界面据此在结果卡片DownShow。 */
    val notes: StateFlow<Map<String, RunNotes>> = _notes.asStateFlow()

    private val _open = MutableStateFlow<MemoryOpen?>(null)
    val openRequest: StateFlow<MemoryOpen?> = _open.asStateFlow()

    fun requestOpen(o: MemoryOpen?) { _open.value = o }

    fun publish(n: RunNotes) = _notes.update { it + (n.runId to n) }

    /**
     * Memory条目,给结果卡片现取NotesText。第一次取Time taken在Background读盘解密,读出之前是空的;
     * 之后跟着存储变。
     */
    fun items(): StateFlow<List<MemoryItem>> {
        val out = MutableStateFlow<List<MemoryItem>>(emptyList())
        scope.launch(Dispatchers.IO) { runCatching { store() }.getOrNull()?.items?.collect { out.value = it } }
        return out.asStateFlow()
    }

    @Synchronized fun file(): EncryptedMemoryFile =
        file ?: EncryptedMemoryFile(app.filesDir, PlainData.codec(KEY_ALIAS), System::currentTimeMillis).also { file = it }

    @Synchronized fun store(): MemoryStore =
        store ?: MemoryStore(
            file(), System::currentTimeMillis, { UUID.randomUUID().toString() },
        ).also { store = it }

    @Synchronized fun skills(): PersonalSkillFiles =
        skills ?: PersonalSkillFiles(app.filesDir).also { skills = it }

    @Synchronized fun profile(): ProfileStore =
        profile ?: ProfileStore(FileProfileBackend(File(app.filesDir, "memory/profile.bin"), PlainData.codec(KEY_ALIAS)), ids = { UUID.randomUUID().toString() }).also { profile = it }

    @Synchronized fun appKnowledge(): AppKnowledgeFiles =
        appKnowledge ?: AppKnowledgeFiles(app.filesDir).also { appKnowledge = it }

    @Synchronized fun screenMaps(): FileScreenMapStore =
        screenMaps ?: FileScreenMapStore(app.filesDir).also { screenMaps = it }

    @Synchronized fun taskMemoryFile(): TaskMemoryFile =
        taskMemoryFile ?: TaskMemoryFile(app.filesDir, PlainData.codec(KEY_ALIAS), System::currentTimeMillis).also { taskMemoryFile = it }

    @Synchronized fun taskMemory(): TaskMemoryStore =
        taskMemory ?: TaskMemoryStore(taskMemoryFile(), System::currentTimeMillis, { UUID.randomUUID().toString() }).also { taskMemory = it }

    /**
     * 「AllClear」:Memory", "另存的坏Files", "个人Skills与草稿都删掉,并重建Memory密钥;Conversations里的MemoryNotes也去掉。
     * Last同步一次Sandbox的SkillsDirectory,Import skills的Script和参考资料不留在里面;Calls方放到Background线程Up。
     */
    fun wipeAll() {
        wipeFiles()
        // 不拿着本对象的锁去等:同步要排SandboxDirectory的License,等的期间别的任务还要取Memory和个人Skills
        runCatching { runBlocking { SkillsSync.sync(SandboxDirs(app)) { SandboxState.get(app).status.value is SandboxStatus.Ready } } }
            .onFailure { VexiaZovexLog.w(TAG, "skill sync after clearing everything failed", it) }
    }

    @Synchronized private fun wipeFiles() {
        store().clearAll()
        file().wipe()
        taskMemory().clearAll()
        taskMemoryFile().wipe()
        skills().clearAll()
        File(app.filesDir, "knowledge/app-drafts").deleteRecursively()
        File(app.filesDir, "knowledge/apps").deleteRecursively()
        stripMemory(null)
        _notes.update { m -> m.mapValues { (_, n) -> n.copy(skillNotes = emptyList()) } }
    }

    /** 删掉了这些Memory([ids] 为 null = All):结果卡片和ConversationsFiles里不再提它们。 */
    fun stripMemory(ids: Set<String>?) {
        fun keep(id: String) = ids != null && id !in ids
        _notes.update { m -> m.mapValues { (_, n) -> n.copy(memoryNotes = n.memoryNotes.filter { keep(it.memoryId) }, usedMemory = n.usedMemory.filter(::keep)) } }
        runCatching { ConversationStore.shared(app).stripMemory(ids) }
    }

    /** 给出进程里那一份的 Application。 */
    interface Owner {
        val memory: MemoryRuntime
    }

    companion object {
        const val KEY_ALIAS = "vexia_zovex-memory"
        private const val TAG = "MemoryRuntime"

        fun of(context: Context): MemoryRuntime = (context.applicationContext as? Owner)?.memory
            ?: error("the Application (${context.applicationContext.javaClass.name}) must implement MemoryRuntime.Owner to give the memory runtime")
    }
}
