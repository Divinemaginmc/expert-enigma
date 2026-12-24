package com.wangzan101.vexia_zovex.core.model

data class Capabilities(
    val toolCalls: Boolean,
    val vision: Boolean,
    val contextTokens: Int,
    val reasoning: Boolean,
    /**
     * View image定位(在ScreenshotUp框出元素)的准度已经过Verify。没Verify的Model框出来的点,find_visually 要另有佐证才交出去。
     */
    val groundingVerified: Boolean = false,
    /** Server端怎样复用相同的Notes词开头(省钱", "提速);由适配器按它决定请求里带Don’t send缓存Mark。 */
    val promptCaching: PromptCaching = PromptCaching.Implicit,
    /** Providers明确公布的一次请求ImagesUp限;Unknown时不猜。 */
    val maxImages: Int = Int.MAX_VALUE,
    /** 可选的本地压缩触发点，按整份请求的 token 数计。 */
    val compactionTriggerTokens: Int? = null,
    /** 按往返轮数触发压缩:活着的Tools往返超过 keepRecent + 这个Value就折(null=不按轮数,只按LargeSmall)。 */
    val compactionEveryRounds: Int? = null,
    /**
     * 这个Model一次Reply最多多少 token(Built inModel资料的 `limit.output`,见 [ModelFacts]);null 是不知道。
     * 适配器和Context预留都经 [OutputLimit] 取用,不直接读它。
     */
    val maxOutputTokens: Int? = null,
)

/**
 * [Implicit]:Server端Automatic按相同开头复用,请求里None标。[Explicit]:要在MessagesUp标出缓存到哪里(cache_control),
 * 不标就不复用。[None]:不复用。
 */
enum class PromptCaching(val wire: String) {
    Implicit("implicit"), Explicit("explicit"), None("none");

    companion object {
        fun of(wire: String?): PromptCaching = entries.firstOrNull { it.wire == wire } ?: Implicit
    }
}

enum class ModelRole { Main, Vision, Light }
