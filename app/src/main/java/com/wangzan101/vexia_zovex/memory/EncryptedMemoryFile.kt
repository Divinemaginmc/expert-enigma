package com.wangzan101.vexia_zovex.memory

import android.security.keystore.UserNotAuthenticatedException
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryItem
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryPersistence
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.KeyCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStoreException
import java.security.ProviderException

/**
 * 整份Memory存成 `memory/memory.bin`,经 [cipher] 读写;正式用 `PlainData.codec("vexia_zovex-memory")`:明文,随系统备份Use机带走
 * (旧的密文读一次后Change写成明文,见 [com.wangzan101.vexia_zovex.backup.PlainData])。
 * 写临时Files后原子Rename chat,Files要么是完整密文要么不变。
 * 解不开(密钥丢了)orContent坏了:不覆盖,Rename chat另存,从空From,[brokenNotice] 给界面Notes用。
 */
class EncryptedMemoryFile(
    dir: File,
    private val cipher: KeyCipher,
    private val clock: () -> Long,
) : MemoryPersistence {
    private val memDir = File(dir, "memory")
    private val file = File(memDir, FILE)
    private val tmp = File(memDir, "$FILE.tmp")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(MemoryItem.serializer())

    private val _brokenNotice = MutableStateFlow<String?>(null)
    /** 另存的坏Files名;null = 没出过问题。 */
    val brokenNotice: StateFlow<String?> = _brokenNotice.asStateFlow()

    @Synchronized
    override fun load(): List<MemoryItem> {
        if (!file.exists()) return emptyList()
        val bytes = file.readBytes() // 读不了是 IO 故障,照常抛出,不当作坏Files处理
        return try {
            json.decodeFromString(serializer, cipher.decrypt(bytes).toString(Charsets.UTF_8))
        } catch (e: Exception) {
            // 密钥库一时Unavailable(没解锁", "繁忙)不等于Files坏了:抛出,Down次再读,绝不另存
            if (e is UserNotAuthenticatedException || e is KeyStoreException || e is ProviderException) throw e
            // 密钥失效", "认证Error", "截断", "JSON 坏:都另存,别让Down一次写入盖掉
            moveAside()
            emptyList()
        }
    }

    @Synchronized
    override fun save(items: List<MemoryItem>) {
        memDir.mkdirs()
        val bytes = cipher.encrypt(json.encodeToString(serializer, items).toByteArray(Charsets.UTF_8))
        // 先落到磁盘再Rename chat:断电时不会留DownChange了名却是空的Files
        AtomicFiles.write(file, bytes, durable = true, temp = tmp)
    }

    /** 「AllClear」:删MemoryFiles(含另存的坏Files)。密钥重建由Calls方删别名后做。 */
    @Synchronized
    fun wipe() {
        memDir.listFiles()?.forEach { it.delete() }
        _brokenNotice.value = null
    }

    private fun moveAside() {
        _brokenNotice.value = AtomicFiles.quarantine(file, AtomicFiles.Quarantine.MoveBroken, now = clock())!!.name
    }

    private companion object {
        const val FILE = "memory.bin"
    }
}
