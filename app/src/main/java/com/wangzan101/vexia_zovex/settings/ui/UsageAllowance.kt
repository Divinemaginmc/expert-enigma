package com.wangzan101.vexia_zovex.settings.ui

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.usage.AllowanceMoney
import com.wangzan101.vexia_zovex.core.model.usage.AllowanceSource
import com.wangzan101.vexia_zovex.core.model.usage.ProviderAllowance
import com.wangzan101.vexia_zovex.core.model.usage.ProviderAllowanceClient
import com.wangzan101.vexia_zovex.core.model.usage.ResetPeriod
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.uiLocale
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.allowanceKey
import com.wangzan101.vexia_zovex.settings.matchesAllowanceConnection
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val allowanceClient by lazy { ProviderAllowanceClient(ProviderStore.modelHttp) }

/** 一家Providers一次余额查询的Status:从加载Medium到有Value(or查不到为 null)。 */
internal class AllowanceQuery internal constructor(source: AllowanceSource?) {
    var value: ProviderAllowance? by mutableStateOf(null)
    var loading: Boolean by mutableStateOf(source != null)
}

/**
 * 挂在组合Up查一遍这家Providers的额度:Open所在界面才跑,Key Versions([revision])变了作废重来;列表和密钥可能已Update", "界面还没来得及重组时,结果经 [ProviderStore.matchesAllowanceConnection]
 * 核对后才落地。None查询源([source] 为 null)不跑,loading 保持 false。
 */
@Composable
internal fun rememberAllowanceQuery(
    provider: Provider, source: AllowanceSource?, store: ProviderStore, revision: Long,
): AllowanceQuery {
    val query = remember(provider.baseUrl, source, revision) { AllowanceQuery(source) }
    if (source != null) {
        LaunchedEffect(provider.baseUrl, source, revision) {
            val result = try {
                withContext(Dispatchers.IO) {
                    store.allowanceKey(provider, revision)?.takeIf { it.isNotBlank() }?.let { allowanceClient.query(source, it) }
                }
            } catch (error: ModelError) {
                VexiaZovexLog.w("VexiaZovexAllowance", "查询Providers额度Error（${source.name}，${error.javaClass.simpleName}）")
                null
            } catch (_: IllegalArgumentException) {
                VexiaZovexLog.w("VexiaZovexAllowance", "Providers额度请求None效（${source.name}）")
                null
            }
            // 列表和密钥Versions可能已Update，但界面还没来得及重组。
            if (store.matchesAllowanceConnection(provider, revision)) {
                query.value = result
                query.loading = false
            }
        }
    }
    return query
}

internal fun allowanceText(value: ProviderAllowance): String = when (value) {
    is ProviderAllowance.Balance -> tr(R.string.usage_allowance_balance, value.amounts.joinToString(" · ", transform = ::formatAmount))
    is ProviderAllowance.KeyLimit -> {
        val remaining = value.remaining
        if (remaining == null) tr(R.string.usage_allowance_no_key_limit) else {
            val reset = when (value.reset) {
                ResetPeriod.Daily -> tr(R.string.usage_allowance_reset_daily)
                ResetPeriod.Weekly -> tr(R.string.usage_allowance_reset_weekly)
                ResetPeriod.Monthly -> tr(R.string.usage_allowance_reset_monthly)
                null -> null
            }
            listOfNotNull(tr(R.string.usage_allowance_key_limit, formatAmount(remaining)), reset).joinToString(" · ")
        }
    }
}

private fun formatAmount(money: AllowanceMoney): String {
    val number = NumberFormat.getNumberInstance(uiLocale()).apply {
        maximumFractionDigits = money.amount.stripTrailingZeros().scale().coerceIn(2, 12)
        minimumFractionDigits = 2
    }
    return "${number.format(money.amount)} ${money.currency}"
}
