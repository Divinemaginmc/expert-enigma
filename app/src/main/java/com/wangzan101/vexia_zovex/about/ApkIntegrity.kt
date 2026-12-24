package com.wangzan101.vexia_zovex.about

import com.wangzan101.vexia_zovex.download.DownloadUrls
import java.io.File
import java.security.MessageDigest

/** UpdatePackage没Pass校验时为什么Refuse;界面按这个给出不同的Speak明。 */
class ApkRejected(val reason: Reason) : Exception(reason.name) {
    enum class Reason {
        /** LargeSmall", "SHA-256 对不Up,or者根本读不出安装Package。 */
        Corrupt,
        /** 不是 Vexia Zovex,or者Versions不比已装的New。 */
        NotNewer,
        /** 签名证书和已装的 Vexia Zovex 不同。 */
        Signer,
    }
}

/**
 * DownloadAddress只接受官方仓库的 HTTPS 发布Attachments。之后的跳转(到 GitHub 的Attachments存储)由系统DownloadServer处理", "我们管不到,
 * 所以Download完的Files一律再验:LargeSmall与 SHA-256(发布元Data给了才验)", "Package名", "Versions号", "签名证书。
 */
internal object ApkIntegrity {
    fun requireOfficialUrl(url: String) = DownloadUrls.requireRelease(url, ".apk")

    /**
     * DownloadAddress只能是官方发布Attachments,or「Built in/UserAdd的镜像前缀 + 官方AttachmentsAddress」。
     * 镜像本身仍由User信任;Download完照样校验LargeSmall", "摘要和签名,Address放宽不会让别的Package装进来。
     */
    fun requireTrustedDownloadUrl(url: String, officialUrl: String, mirrors: List<UpdateMirror>) =
        DownloadUrls.requireTrusted(url, officialUrl, mirrors, ".apk")

    /** 给了摘要就必须是 sha256 且对得Up;别的写法也算对不Up,不放过。 */
    fun verify(file: File, size: Long?, digest: String?) {
        corruptUnless(file.isFile && file.length() > 0)
        if (size != null) corruptUnless(file.length() == size)
        if (digest != null) {
            corruptUnless(digest.matches(Regex("sha256:[0-9a-fA-F]{64}")))
            corruptUnless(sha256(file).equals(digest.substringAfter(':'), ignoreCase = true))
        }
    }

    fun requireReleaseVersion(archiveVersion: String?, releaseVersion: String) {
        corruptUnless(archiveVersion != null && AppVersion.compare(archiveVersion, releaseVersion) == 0)
    }

    /**
     * NewPackage的签名证书(各证书 SHA-256)要和已装的一致;NewPackage轮Use过签名时,已装的证书要在它的签名历史里。
     * 系统安装器也会拦,这里提前拦Down是为了给出Speak得清的Notes。
     */
    fun requireSameSigner(installed: Set<String>, archive: Set<String>, archiveHistory: Set<String>) {
        if (installed.isEmpty() || archive.isEmpty()) throw ApkRejected(ApkRejected.Reason.Signer)
        if (archive != installed && !archiveHistory.containsAll(installed)) throw ApkRejected(ApkRejected.Reason.Signer)
    }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()

    private fun sha256(file: File): String {
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                sha.update(buffer, 0, count)
            }
        }
        return sha.digest().hex()
    }

    private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it) }

    private fun corruptUnless(ok: Boolean) {
        if (!ok) throw ApkRejected(ApkRejected.Reason.Corrupt)
    }
}
