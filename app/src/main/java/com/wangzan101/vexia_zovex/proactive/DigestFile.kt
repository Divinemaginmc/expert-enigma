package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.proactive.DigestData
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import com.wangzan101.vexia_zovex.settings.KeyCipher
import java.io.File
import java.io.IOException

/**
 * 当日Messages归纳攒Down的句子(见 [com.wangzan101.vexia_zovex.core.proactive.DigestPool])整份存成 `proactive/digest.bin`
 * (明文,正式用 `PlainData.codec("vexia_zovex-proactive-digest")`,随系统备份Use机带走)。句子是Model照着Notifications写的,Speak的是别人发来的事:
 * 和Notifications日志一样,确实坏了的Files直接删掉,不Rename chat另存;这会儿读不了的(密钥库忙", "取钥Error)照常抛出,Files不动——
 * 哪些算坏见 [StoreCodec]。
 */
class DigestFile(dir: File, private val cipher: KeyCipher) : DigestStore {
    private val poolDir = File(dir, "proactive")
    private val file = File(poolDir, FILE)
    private val tmp = File(poolDir, "$FILE.tmp")

    @Synchronized
    override fun load(): DigestData {
        if (!file.exists()) return DigestData()
        val bytes = file.readBytes() // 读不了是 IO 故障,照常抛出
        return StoreCodec.read(bytes, cipher, DigestData.serializer(), VERSION) ?: run {
            wipe()
            DigestData()
        }
    }

    @Synchronized
    override fun save(data: DigestData) {
        poolDir.mkdirs()
        val bytes = cipher.encrypt(StoreCodec.write(DigestData.serializer(), data, VERSION))
        AtomicFiles.write(file, bytes, durable = true, temp = tmp)
    }

    @Synchronized
    override fun wipe() {
        for (f in listOf(file, tmp)) if (f.exists() && !f.delete()) throw IOException("could not delete ${f.name}")
    }

    companion object {
        /** 这份存盘Now的写法是第几版;读到Update的就不碰(见 [StoreCodec])。Change了写法", "旧代码读了会Erroror丢东西时加一。 */
        const val VERSION = 1
        const val FILE = "digest.bin"
        const val KEY_ALIAS = "vexia_zovex-proactive-digest"
    }
}
