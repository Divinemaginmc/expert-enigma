package com.wangzan101.vexia_zovex.settings

/** Background image的Blur程度。 */
enum class SkinBlur {
    Off, Light, Strong;

    companion object {
        fun parse(s: String?): SkinBlur = entries.firstOrNull { it.name == s } ?: Light
    }
}

/**
 * Background image(皮肤)的Settings。Images本身在 `files/skin/`(见 `ui/theme/SkinImage.kt`),这里只是怎么Show它。
 *
 * - [version]:0 是None图(纯色底),每Choose another image图New codeNewValue,界面据此重New读图。
 * - [scrim]:盖在图Up的页面底色遮罩,百分比,限定在 [MIN_SCRIM]–[MAX_SCRIM],Text靠它看得清。
 * - [focus]:Images裁剪时露出的Location,-1 最Up", "0 居Medium", "1 最Down。
 * - [accentFromImage] Open且Import时取到了颜色([hue],色相 0–360)时,Accent color跟着Images走,NoneSettings里选的。
 */
data class SkinSpec(
    val version: Long = 0L,
    val scrim: Int = DEFAULT_SCRIM,
    val blur: SkinBlur = SkinBlur.Light,
    val focus: Float = 0f,
    val accentFromImage: Boolean = true,
    val hue: Float? = null,
) {
    val active: Boolean get() = version != 0L

    /** 此刻要用Images的颜色做Accent color时是它的色相,否则为 null。 */
    val accentHue: Float? get() = hue.takeIf { active && accentFromImage }

    companion object {
        const val MIN_SCRIM = 75
        const val MAX_SCRIM = 92
        const val DEFAULT_SCRIM = 82
    }
}
