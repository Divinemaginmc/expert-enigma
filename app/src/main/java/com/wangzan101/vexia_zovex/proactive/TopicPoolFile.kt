package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.proactive.TopicPoolData
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.KeyCipher
import java.io.File
import java.io.IOException

/**
 * 归纳出来的话题池,整份存成 `proactive/topics.bin`(明文,正式用 `PlainData.codec("vexia_zovex-proactive-topics")`)。
 * 里面只有话题名", "种类", "计数和Time,NoneNotifications原文。照 [com.wangzan101.vexia_zovex.memory.EncryptedMemoryFile] 的How-tos:
 * 写临时Files后原子Rename chat;确实坏了就Rename chat另存,从空From;这会儿读不了的(密钥库忙", "取钥Error)照常抛出,Files不动(哪些算坏见 [StoreCodec])。
 * 另存的旧Files界面Up看不到", "也读不回来,只是留个底:User删任何东西时一并删掉([dropBroken]),「Clear all」时整份删([wipe])。
 */
class TopicPoolFile(dir: File, private val cipher: KeyCipher, private val clock: () -> Long = System::currentTimeMillis) : TopicPoolStore {
    private val poolDir = File(dir, "proactive")
    private val file = File(poolDir, FILE)
    private val tmp = File(poolDir, "$FILE.tmp")

    /** 读出来;NoneFiles为空池。坏Files另存后也是空池。 */
    @Synchronized
    override fun load(): TopicPoolData {
        if (!file.exists()) return TopicPoolData()
        val bytes = file.readBytes() // 读不了是 IO 故障,照常抛出
        return StoreCodec.read(bytes, cipher, TopicPoolData.serializer(), VERSION) ?: run {
            moveAside()
            TopicPoolData()
        }
    }

    @Synchronized
    override fun save(data: TopicPoolData) {
        poolDir.mkdirs()
        val bytes = cipher.encrypt(StoreCodec.write(TopicPoolData.serializer(), data, versionOf(data)))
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
        /**
         * 这份存盘Now的写法是第几版;读到Update的就不碰(见 [StoreCodec])。Change了写法", "旧代码读了会Erroror丢东西时加一。
         * 第 2 版:多了并掉的话题名([TopicPoolData.merged])。只认第 1 版的代码读得进来,但Down一次存盘就把它丢了,
         * 并掉的Name又会被另起成一个话题。
         */
        const val VERSION = 2

        /** 这份Content要按第几版写:None并掉的Name时和第 1 版写出来的一模一样,就还写 1(Use回旧Versions照常读得出来)。 */
        fun versionOf(data: TopicPoolData): Int = if (data.merged.isEmpty()) 1 else VERSION
        const val FILE = "topics.bin"
        const val KEY_ALIAS = "vexia_zovex-proactive-topics"
    }
}
