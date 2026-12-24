package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.proactive.ContactPoolData
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.KeyCipher
import java.io.File
import java.io.IOException

/**
 * 归纳出来的联系人,整份存成 `proactive/contacts.bin`(明文,正式用 `PlainData.codec("vexia_zovex-proactive-contacts")`),
 * 和话题池([TopicPoolFile])分开放", "各用各的密钥。里面有别人的Show名(NotificationsTitle)", "类型和关系的票", "日子", "连着的话题 id,
 * 还有删掉后「不再Records」的身份 id;NoneMessages原文。照 [com.wangzan101.vexia_zovex.memory.EncryptedMemoryFile] 的How-tos:
 * 写临时Files后原子Rename chat;确实坏了就Rename chat另存,从空From;这会儿读不了的(密钥库忙", "取钥Error)照常抛出,Files不动(哪些算坏见 [StoreCodec])。
 * 另存的旧Files和 [TopicPoolFile] 的一样,User删东西时一并删掉。
 */
class ContactPoolFile(dir: File, private val cipher: KeyCipher, private val clock: () -> Long = System::currentTimeMillis) : ContactPoolStore {
    private val poolDir = File(dir, "proactive")
    private val file = File(poolDir, FILE)
    private val tmp = File(poolDir, "$FILE.tmp")

    /** 读出来;NoneFiles为空的。坏Files另存后也是空的。 */
    @Synchronized
    override fun load(): ContactPoolData {
        if (!file.exists()) return ContactPoolData()
        val bytes = file.readBytes() // 读不了是 IO 故障,照常抛出
        return StoreCodec.read(bytes, cipher, ContactPoolData.serializer(), VERSION) ?: run {
            moveAside()
            ContactPoolData()
        }
    }

    @Synchronized
    override fun save(data: ContactPoolData) {
        poolDir.mkdirs()
        val bytes = cipher.encrypt(StoreCodec.write(ContactPoolData.serializer(), data, VERSION))
        AtomicFiles.write(file, bytes, durable = true, temp = tmp)
    }

    /** 删掉另存的旧Files(`$FILE.broken-…`)。 */
    @Synchronized
    override fun dropBroken() {
        poolDir.listFiles { f -> f.name.startsWith("$FILE.broken-") }.orEmpty().forEach(::delete)
    }

    /** 整份删掉:Files", "临时Files", "另存的旧Files。 */
    @Synchronized
    override fun wipe() {
        delete(file)
        delete(tmp)
        dropBroken()
    }

    private fun delete(f: File) {
        if (f.exists() && !f.delete()) throw IOException("could not delete ${f.name}")
    }

    private fun moveAside() {
        AtomicFiles.quarantine(file, AtomicFiles.Quarantine.MoveBroken, now = clock())
    }

    companion object {
        /** 这份存盘Now的写法是第几版;读到Update的就不碰(见 [StoreCodec])。Change了写法", "旧代码读了会Erroror丢东西时加一。 */
        const val VERSION = 1
        const val FILE = "contacts.bin"
        const val KEY_ALIAS = "vexia_zovex-proactive-contacts"
    }
}
