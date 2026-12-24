package com.wangzan101.vexia_zovex.settings

import android.content.Context
import com.wangzan101.vexia_zovex.cap.web.WebProxy
import com.wangzan101.vexia_zovex.core.net.NetProxy
import com.wangzan101.vexia_zovex.core.net.ProxyAddress
import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import java.io.File

/**
 * Settings › Network proxy,形如 `http://[User:Password@]主机:Port`;空串表示None,直连。
 * Address里可能带AccountPassword,所以和Providers的 Key 一样经 [KeyCipher] 加密后单独存一个Files,不进明文的PreferencesSettings,也不写进日志。
 *
 * 谁用它:Vexia Zovex 自己的Connection(调Model", "列Model", "AccountSign inUse令牌", "DownUpdate", "Built-in browser)经 [NetProxy],本机和局域网Address直连;
 * Files与计算环境里的命令在AllowGo online时经Environment variables拿到它(见 `AndroidSandbox`)。
 *
 * 早先它只给容器用,存在 `container-proxy.bin`(另一把密钥):第一次读时用 [legacyCipher] 解出来", "按New的存OK,再删掉旧Files。
 */
class NetProxyStore(
    private val dir: File,
    private val cipher: KeyCipher,
    private val legacyCipher: KeyCipher? = null,
    /** 存了NewValue之后调(让已建OKConnection按NewSettings重连)。 */
    private val onChange: () -> Unit = {},
) {
    private val file = File(dir, FILE)
    private val legacy = File(dir, LEGACY_FILE)
    @Volatile private var cached: String? = null

    /** 存着的代理;None", "or解不开(Use过机", "密钥没了)时为空串。 */
    @Synchronized fun get(): String {
        cached?.let { return it }
        migrate()
        val stored = runCatching { if (file.isFile) String(cipher.decrypt(file.readBytes()), Charsets.UTF_8) else " " }.getOrDefault(" ")
        return stored.also { cached = it }
    }

    /** 存Down [proxy](去掉两头空白);空的就删掉Files。Calls方先用 [valid] 核对过。 */
    fun set(proxy: String) {
        synchronized(this) {
            val v = proxy.trim()
            require(valid(v)) { "not a proxy address" }
            if (v.isEmpty()) file.delete() else write(v)
            legacy.delete()
            cached = v
        }
        onChange()
    }

    /** 旧版只给容器Time taken存的那一份:解得开就按New的存OK;New的已经有了", "or解不开就不动它,之后存NewValue时一并删掉。 */
    private fun migrate() {
        val old = legacyCipher ?: return
        if (file.isFile || !legacy.isFile) return
        val v = runCatching { String(old.decrypt(legacy.readBytes()), Charsets.UTF_8) }.getOrNull() ?: return
        runCatching {
            if (v.isNotBlank()) write(v.trim())
            legacy.delete()
        }
    }

    private fun write(v: String) {
        dir.mkdirs()
        AtomicFiles.write(file, cipher.encrypt(v.toByteArray(Charsets.UTF_8)), durable = false)
    }

    companion object {
        private const val FILE = "net-proxy.bin"
        private const val LEGACY_FILE = "container-proxy.bin"
        private const val KEY_ALIAS = "vexia_zovex-net-proxy"
        private const val LEGACY_KEY_ALIAS = "vexia_zovex-container-proxy"

        /** 空串(None),or带协议", "主机", "Port的代理Address(http", "https", "socks5", "socks5h),后面Don’t send路径。 */
        fun valid(proxy: String): Boolean = ProxyAddress.valid(proxy)

        /** 给人看的写法:Don’t sendAccountPassword(那一行在Settings页Up随时看得到)。 */
        fun display(proxy: String): String = ProxyAddress.parse(proxy)?.display.orEmpty()

        @Volatile private var instance: NetProxyStore? = null

        /** 产品里的那一份;第一次取时把 [NetProxy.shared] 接Up它。 */
        fun get(context: Context): NetProxyStore = instance ?: synchronized(this) {
            instance ?: NetProxyStore(
                File(context.applicationContext.filesDir, "settings"), KeystoreKeyCipher(KEY_ALIAS), KeystoreKeyCipher(LEGACY_KEY_ALIAS),
                onChange = { NetProxy.shared.changed(); WebProxy.apply(context.applicationContext) },
            ).also { store ->
                instance = store
                NetProxy.sharedSource = store::get
            }
        }
    }
}
