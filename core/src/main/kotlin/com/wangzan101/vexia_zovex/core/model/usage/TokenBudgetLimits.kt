package com.wangzan101.vexia_zovex.core.model.usage

/** User可设的 Token 预算范围；null 在Settings层表示不限制。 */
object TokenBudgetLimits {
    const val MIN = 10_000L
    const val MAX = 100_000_000L

    fun valid(value: Long): Boolean = value in MIN..MAX
}
