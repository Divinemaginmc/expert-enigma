package com.wangzan101.vexia_zovex.calls

import com.wangzan101.vexia_zovex.R

/** The phone app supplies the label. Exact aliases avoid treating names or button text as a category. */
enum class IncomingCallType(val title: Int, private vararg val labels: String) {
    TAKEOUT(R.string.calls_type_takeout, "外卖", "外卖配送", "Food delivery", "外卖骑手", "餐饮外卖", "送餐Server", "送餐"),
    PARCEL(R.string.calls_type_parcel, "Delivery", "Delivery物流", "物流Delivery", "Delivery配送", "DeliveryServer", "Delivery员"),
    DELIVERY(R.string.calls_type_delivery, "配送", "物流", "物流Phone", "Delivery送餐", "Delivery", "Delivery/外卖", "Delivery／外卖", "Delivery/送餐", "Delivery", "外卖", "Deliveryor外卖", "Delivery"),
    SALES(R.string.calls_type_sales, "广告", "Sales and advertising", "Sales and advertisingPhone", "Phone推销", "营销Phone", "推销Phone", "广告营销", "推销"),
    BROKER(R.string.calls_type_broker, "房产Medium介", "房产Medium介Phone", "房地产Medium介", "Medium介", "Medium介Phone"),
    FINANCIAL_SALES(R.string.calls_type_financial_sales, "保险理财", "保险推销", "理财推销"),
    SPAM(R.string.calls_type_spam, "骚扰", "Spam", "Spam", "Suspected spam"),
    FRAUD(R.string.calls_type_fraud, "诈骗", "诈骗Phone", "欺诈Phone", "钓鱼", "钓鱼Phone"),
    HIGH_RISK(R.string.calls_type_high_risk, "High风险", "High风险Phone", "High risk"),
    BUSINESS(R.string.calls_type_business, "银行", "银行客服", "银行Server", "运营商", "运营商客服", "运营商Server", "客服热线", "客服Phone", "客服Incoming", "企业Incoming", "商家Incoming", "企业号码"),
    TRANSPORT(R.string.calls_type_transport, "出租车", "网约车");

    companion object {
        private val byLabel = entries.flatMap { type -> type.labels.map { it.lowercase() to type } }.toMap()
        private const val count = "[0-9]{1,5}(?:位User|个User|人|次)"
        private val prefix = Regex("^(?:(?:该号码|此号码)?(?:已被|被|已有|已)?$count(?:Mark|标注)(?:为|成)?|(?:号码Mark|IncomingMark)[：:])\\s*[：:]?\\s*")
        private val suffix = Regex("\\s*(?:[（(]\\s*(?:$count(?:Mark|标注)|[^（）()]{1,10}(?:Mark|标注))\\s*[）)]|$count(?:Mark|标注))$")
        private val bareSource = Regex("\\s*[（(][^（）()]{1,10}[）)]$")

        internal fun fromLabel(text: String, requireMark: Boolean = false): IncomingCallType? {
            if (text.length !in 2..80) return null
            val raw = text.trim()
            var word = raw.replaceFirst(prefix, " ")
            repeat(2) {
                word = word.replaceFirst(suffix, " ").trim()
                // 已确认是Mark语境时，末尾括号视为Source署名一并剥掉（不点名具体Source）
                if (word.contains(Regex("Mark|标注"))) word = word.replaceFirst(bareSource, " ").trim()
            }
            if (requireMark && word == raw) return null
            word = word.removeSurrounding("“", "”").removeSurrounding("「", "」").removeSurrounding("【", "】")
                .removeSurrounding("\" ").trim().removePrefix("疑似").removePrefix("涉嫌")
            return byLabel[word.lowercase()]
        }
    }
}

/** Evidence belongs to one Telecom Call. Disagreement for that call is sticky until it ends. */
internal class IncomingTypeEvidence {
    private var key: String? = null
    private val types = mutableSetOf<IncomingCallType>()

    fun accept(number: String?, displayedNumbers: Set<String>, labels: Set<IncomingCallType>): Boolean {
        val current = CallPolicy.incomingMatchKey(number) ?: return false
        if (displayedNumbers.singleOrNull() != current || labels.isEmpty()) return false
        if (key != null && key != current) return false
        key = current
        return types.addAll(labels)
    }

    fun typeFor(number: String?): IncomingCallType? =
        types.singleOrNull()?.takeIf { key == CallPolicy.incomingMatchKey(number) }
}
