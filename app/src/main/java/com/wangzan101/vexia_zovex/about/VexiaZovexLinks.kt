package com.wangzan101.vexia_zovex.about

import java.net.URLEncoder

/** Vexia Zovex 对外的Address都在这里:仓库", "问题", "Check for updates用的两个Source。UseAddress只Change这一处。 */
object VexiaZovexLinks {
    const val REPO = "https://github.com/wangzan101/Vexia Zovex"
    const val REPO_LABEL = "github.com/wangzan101/Vexia Zovex"
    const val README = "$REPO#readme"
    const val RELEASES = "$REPO/releases"
    const val NEW_ISSUE = "$REPO/issues/new"
    const val X = "https://x.com/wangzan101"
    const val X_HANDLE = "@wangzan101"
    /** Check for updates只问 GitHub 发布页(不Sign in,Hourly有次数限制)。 */
    const val LATEST_RELEASE_API = "https://api.github.com/repos/wangzan101/Vexia Zovex/releases/latest"

    /** 反馈时预先填进问题模板的Device与Versions信息。 */
    data class Device(
        val manufacturer: String,
        val model: String,
        val androidRelease: String,
        val sdk: Int,
        val versionName: String,
        val build: String,
    )

    /** 问题模板 .github/ISSUE_TEMPLATE/bug_report.yml;仓库关了空白问题,反馈必须指向模板。 */
    const val BUG_TEMPLATE = "bug_report.yml"

    /** 预先填进问题模板的字段(键是模板里的字段 id):Vexia Zovex Versions", "机型", "安卓Versions。 */
    fun issueFields(d: Device): Map<String, String> {
        return linkedMapOf(
            "vexia_zovex-version" to "${d.versionName} (${d.build})",
            "model" to com.wangzan101.vexia_zovex.core.device.DeviceIdentity.modelName(d.manufacturer, d.model),
            "system" to "${d.androidRelease} (SDK ${d.sdk})",
        )
    }

    /** New问题的Address:Open问题模板并预填字段;参数按 URL 编码(空格写成 %20)。 */
    fun issueUrl(d: Device): String =
        "$NEW_ISSUE?template=$BUG_TEMPLATE&" + issueFields(d).entries.joinToString("&") { (k, v) -> "$k=${encode(v)}" }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
