package com.wangzan101.vexia_zovex.cap.phone.shell.adb

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.net.ssl.SSLSockets
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.core.device.adb.AdbIdentity
import com.wangzan101.vexia_zovex.core.device.adb.AdbIdentitySource
import com.wangzan101.vexia_zovex.core.device.adb.AdbKeyStore
import com.wangzan101.vexia_zovex.core.device.adb.AdbTls
import com.wangzan101.vexia_zovex.core.device.adb.KeyingMaterialExporter
import com.wangzan101.vexia_zovex.core.device.adb.WrappedKeyFile
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.net.ssl.SSLException

internal fun adbPairingName(applicationId: String, model: String): String {
    val suffix = applicationId.substringAfter("com.wangzan101.vexia_zovex.", " ")
    return if (suffix.isEmpty()) "vexia_zovex@$model" else "vexia_zovex-$suffix@$model"
}

/** Android Up的 adb 身份与 TLS:钥匙用 Keystore 里的 AES 密钥Package装后放在 App 私有Directory;Export密钥走平台 TLS。 */
object AndroidAdb {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val WRAP_ALIAS = "vexia_zovex_adb_key_wrap"
    private const val TAG = "VexiaZovexAdbKey"

    // Device端Export时Don’t send context;TLS 1.3 里空 context 与Don’t send context 的结果相同(RFC 8446 §7.5)
    // 平台ExportAPI type要 Android 12;Built in shell 本身也只在 12 起启用
    val exporter = KeyingMaterialExporter { socket, label, length ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) throw SSLException("keying material export needs Android 12")
        SSLSockets.exportKeyingMaterial(socket, label, ByteArray(0), length) ?: throw SSLException("keying material export failed")
    }

    @Volatile private var source: AdbIdentitySource? = null

    /** 本进程唯一的一份身份Source:Pairing和Connection都从这里拿,拿到的是同一把钥匙。 */
    fun identities(context: Context): AdbIdentitySource = source ?: synchronized(this) {
        source ?: AdbIdentitySource(keyStore(context), { adbPairingName(BuildConfig.APPLICATION_ID, Build.MODEL) }) { msg, e ->
            VexiaZovexLog.w(TAG, msg, e)
        }.also { source = it }
    }

    /** Connection用的身份;存着的钥匙读不出时抛 [com.wangzan101.vexia_zovex.core.device.adb.AdbKeyUnreadableException]。 */
    fun identity(context: Context): AdbIdentity = identities(context).forConnect()

    /** Pairing用的身份:存着的钥匙读不出时Use一把New的(见 [AdbIdentitySource.forPairing])。 */
    fun pairingIdentity(context: Context): AdbIdentity = identities(context).forPairing()

    fun tls(identity: AdbIdentity) = AdbTls(identity, exporter)

    /** Delete钥匙和本进程里的缓存(「解除Pairing」用);Device那边的GrantRecords要由User在系统Settings里Undo。 */
    fun forget(context: Context) = identities(context).forget()

    /** 钥匙Files + Package装它的 Keystore 密钥:清掉时两样一起删。 */
    private fun keyStore(context: Context): AdbKeyStore {
        val file = WrappedKeyFile(File(context.applicationContext.noBackupFilesDir, "adb/adbkey.bin")) { wrappingKey() }
        return object : AdbKeyStore by file {
            override fun clear() {
                file.clear()
                runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(WRAP_ALIAS) }
            }
        }
    }

    private fun wrappingKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(WRAP_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(WRAP_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }
}
