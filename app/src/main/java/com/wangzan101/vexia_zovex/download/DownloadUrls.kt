package com.wangzan101.vexia_zovex.download

import com.wangzan101.vexia_zovex.about.VexiaZovexLinks
import com.wangzan101.vexia_zovex.about.UpdateMirror
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * DownloadAddress的白名单,App Update和Voice packs共用。Address只能是「官方Address」本身,or「Built in/UserAdd的镜像前缀 + 官方Address」。
 * 镜像本身仍由User信任;Download完照样校验LargeSmall", "摘要(UpdatePackage还验签名),Address放宽不会让别的Files装进来。
 *
 * - UpdatePackage([suffix] 为 `.apk`):官方Address只能是 Vexia Zovex 仓库的 HTTPS 发布Attachments。
 * - Voice packs([suffix] 为空):官方Address是清单给出的 Release AddressorUp游Address,Calls方传入这个Files的精确Address。
 *   Release Address同样是 Vexia Zovex 仓库的发布Attachments;Up游Address只认 HuggingFace 固定Submit(`/resolve/<Submit>/`),
 *   以及清单里单独写明", "同样固定Submit的 GitHub 原始Files(License证原文)。镜像只镜像 GitHub 发布Attachments。
 */
object DownloadUrls {
    private val release = "${VexiaZovexLinks.RELEASES}/download/".toHttpUrl()
    private val commit = "[0-9a-f]{40}"
    /** Up游主机和它的固定Submit路径形式:`/<作者>/<仓库>/resolve/<Submit>/…`", "`/<作者>/<仓库>/<Submit>/…`。 */
    private val upstream = mapOf(
        "huggingface.co" to Regex("/[^/]+/[^/]+/resolve/$commit/.+"),
        "raw.githubusercontent.com" to Regex("/[^/]+/[^/]+/$commit/.+"),
    )

    /** [url] 是 Vexia Zovex 仓库的 HTTPS 发布Attachments,且以 [suffix] 结尾(不分LargeSmall写;为空不限)。 */
    fun requireRelease(url: String, suffix: String?) {
        val parsed = url.toHttpUrl()
        requireHttps(parsed)
        require(parsed.host == release.host)
        require(parsed.encodedPath.startsWith(release.encodedPath))
        requireSuffix(parsed, suffix)
    }

    /**
     * [url] 只能是 [official] 本身,or [mirrors] 里某个前缀 + [official]。
     * [suffix] 为 `.apk` 时是UpdatePackage的规则;为空时是Voice packs的规则,[official] 可以是 Release orUp游Address。
     * 不合格抛 [IllegalArgumentException]。
     */
    fun requireTrusted(url: String, official: String, mirrors: List<UpdateMirror>, suffix: String?) {
        if (url == official) {
            if (suffix != null) requireRelease(url, suffix) else requireOfficialPackUrl(url)
            return
        }
        require(mirrors.any { url == it.prefix + official }) { "not an official or configured mirror URL" }
        // UpdatePackage的官方AddressCalls方已先验过;Voice packs有两种官方Address,镜像只能套在 Release AddressUp。
        if (suffix == null) requireRelease(official, null)
        val parsed = url.toHttpUrl()
        require(parsed.isHttps)
        require(parsed.username.isEmpty() && parsed.password.isEmpty())
        requireSuffix(parsed, suffix)
    }

    private fun requireOfficialPackUrl(url: String) {
        val parsed = url.toHttpUrl()
        if (parsed.host == release.host) return requireRelease(url, null)
        requireHttps(parsed)
        val path = requireNotNull(upstream[parsed.host]) { "not a trusted voice-pack host" }
        require(parsed.query == null && parsed.fragment == null)
        require(path.matches(parsed.encodedPath))
    }

    private fun requireHttps(parsed: HttpUrl) {
        require(parsed.isHttps && parsed.port == 443)
        require(parsed.username.isEmpty() && parsed.password.isEmpty())
    }

    private fun requireSuffix(parsed: HttpUrl, suffix: String?) {
        if (suffix != null) require(parsed.encodedPath.endsWith(suffix, ignoreCase = true))
    }
}
