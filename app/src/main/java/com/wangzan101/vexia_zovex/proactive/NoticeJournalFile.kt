package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.proactive.NoticeJournal
import com.wangzan101.vexia_zovex.core.proactive.NoticeJournalData
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.KeyCipher
import java.io.File
import java.io.IOException

/**
 * Notifications日志(当日Messages归纳用的Notifications原文,见 [com.wangzan101.vexia_zovex.core.proactive.NoticeJournal])整份加密成
 * `proactive/journal.bin`(AES-GCM,正式用 `KeystoreKeyCipher("vexia_zovex-proactive-journal")`),和话题池", "联系人各用各的密钥。
 * 里面是Notifications的Title和正文,最多留两天。写临时Files后原子Rename chat。
 *
 * 和话题池不同的一点:确实坏了的Files**直接删掉**,不Rename chat另存——这是别人发来的原文,不留一份看不见", "删不掉的副本。
 * 这会儿读不了的(密钥库忙", "取钥Error)照常抛出,Files不动(哪些算坏见 [StoreCodec]);一直读不了", "Files又已两天没写过的,删掉。
 */
class NoticeJournalFile(dir: File, private val cipher: KeyCipher, private val clock: () -> Long = System::currentTimeMillis) : NoticeJournalStore {
    private val poolDir = File(dir, "proactive")
    private val file = File(poolDir, FILE)
    private val tmp = File(poolDir, "$FILE.tmp")

    /** 读出来;NoneFiles", "orFiles坏了(已删)为 null。 */
    @Synchronized
    override fun load(): NoticeJournalData? {
        if (!file.exists()) return null
        val data = try {
            StoreCodec.read(file.readBytes(), cipher, NoticeJournalData.serializer(), VERSION)
        } catch (e: Exception) {
            // 这会儿读不了:Files不动,照常抛出。但原文只该留两天——这份Files两天没被写过,里面就全是过了期的,
            // 一直读不了也不能让它一直躺着:删掉
            if (clock() - file.lastModified() > NoticeJournal.KEEP_MS) wipe()
            throw e
        }
        if (data == null) wipe()
        return data
    }

    @Synchronized
    override fun save(data: NoticeJournalData) {
        poolDir.mkdirs()
        val bytes = cipher.encrypt(StoreCodec.write(NoticeJournalData.serializer(), data, VERSION))
        AtomicFiles.write(file, bytes, durable = true, temp = tmp)
    }

    /** 整份删掉(Files和临时Files);读不出来时也能删。 */
    @Synchronized
    override fun wipe() {
        for (f in listOf(file, tmp)) if (f.exists() && !f.delete()) throw IOException("could not delete ${f.name}")
    }

    companion object {
        /** 这份存盘Now的写法是第几版;读到Update的就不碰(见 [StoreCodec])。Change了写法", "旧代码读了会Erroror丢东西时加一。 */
        const val VERSION = 1
        const val FILE = "journal.bin"
        const val KEY_ALIAS = "vexia_zovex-proactive-journal"
    }
}
