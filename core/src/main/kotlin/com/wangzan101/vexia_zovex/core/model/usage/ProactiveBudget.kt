package com.wangzan101.vexia_zovex.core.model.usage

import com.wangzan101.vexia_zovex.core.model.ModelError

/**
 * 主动Capabilities(Background自己发的便宜Calls,如给Notifications分拣)的每日 Token 预算:各Providers合计,按本地日历日算,
 * 和Providers的每日预算互不相干——主动Capabilities的用量不算进Providers的,Providers的也不挡主动Capabilities。
 * None「不限制」:没设", "设得不对都按 [DEFAULT_DAILY_LIMIT]。用完后Calls方应安静Stop,不打扰User。
 *
 * 另有一道按请求次数算的Up限([callLimit],跟着 Token Up限走):有的Providers不报用量,Error的请求也None用量,
 * 那时 Token 数一直是 0,只按 Token 算等于NoneUp限;BackgroundCalls没人盯着,不能NoneUp限。
 *
 * 判定(给Notifications分拣)只用每项Up限的 [TRIAGE_SHARE_PERCENT]%,自己先Stop([triageExhausted]),余Down的留给主动Capabilities里
 * 别的Low频Roles;各Roles都不能越过的硬Up限是 [check](整份)。
 */
object ProactiveBudget {
    // 真机Up(Don’t send思考的Local models)一批判定连Notes词在内实测 470–700 Token;带思考的Model会多出几倍。
    // 2 万的话只够三四十批。
    const val DEFAULT_DAILY_LIMIT = 200_000L

    /** Daily请求数Up限的Down限:Token Up限设得再Small也至少这么多次。 */
    const val CALL_LIMIT_FLOOR = 200L

    /**
     * Daily请求数Up限 = Token Up限 / 这个数。实测一次判定约 500 Token,按 250 算是两倍的余量:
     * 报用量的Providers总是先到 Token Up限;这道Up限只兜住不报用量(Token 数一直是 0)的情况。
     */
    const val TOKENS_PER_CALL_ALLOWANCE = 250L

    /** 判定能用的份额(百分比),Token 和请求次数各按这个比例算;余Down的留给主动Capabilities的OtherRoles。 */
    const val TRIAGE_SHARE_PERCENT = 80L

    /** 用完的是哪一项Up限。 */
    enum class Limit { Tokens, Calls }

    /** Daily最多实际Send的请求数(含Retry),各Providers合计:跟着 Token Up限 [tokenLimit] 走,不Low于 [CALL_LIMIT_FLOOR]。 */
    fun callLimit(tokenLimit: Long): Long = maxOf(CALL_LIMIT_FLOOR, tokenLimit / TOKENS_PER_CALL_ALLOWANCE)

    /** 某项Up限 [limit] 里判定能用的那份。 */
    fun triageShare(limit: Long): Long = limit * TRIAGE_SHARE_PERCENT / 100

    /**
     * Today已用 [tokensToday] Token", "发了 [callsToday] 次时,按 Token Up限 [tokenLimit] 的整份算,哪一项用完了;都没用完为 null。
     * 别的Roles按整份用这个;判定用 [triageExhausted]。
     */
    fun exhausted(tokensToday: Long, callsToday: Long, tokenLimit: Long): Limit? = when {
        !allowed(tokensToday, tokenLimit) -> Limit.Tokens
        !allowed(callsToday, callLimit(tokenLimit)) -> Limit.Calls
        else -> null
    }

    /** 同 [exhausted],但只算判定那份([TRIAGE_SHARE_PERCENT]%):判定到这里就自己Stop。 */
    fun triageExhausted(tokensToday: Long, callsToday: Long, tokenLimit: Long): Limit? = when {
        !allowed(tokensToday, triageShare(tokenLimit)) -> Limit.Tokens
        !allowed(callsToday, triageShare(callLimit(tokenLimit))) -> Limit.Calls
        else -> null
    }

    /** Settings里存的Value;不在 [TokenBudgetLimits] 范围内(含没设)的按DefaultValue。 */
    fun limitOf(stored: Long?): Long = stored?.takeIf(TokenBudgetLimits::valid) ?: DEFAULT_DAILY_LIMIT

    /** Today已用 [usedToday] 时还能不能再发一次;用到Up限即停,和Providers的每日预算同一个口径。 */
    fun allowed(usedToday: Long, limit: Long): Boolean = usedToday < limit

    /**
     * 不能再发时抛 [ModelError.ProactiveBudgetExceeded];每次实际请求前调——一次Calls开头调一次,适配器在同一次Calls里
     * 再发请求(兼容Retry", "Refresh令牌后Resend)之前也调(见 [metered] 的 beforeRetry)。
     * [callsToday] 是Today已经Send的请求数(连同这次Calls里已经Send", "还没记进账本的),到 [callLimit] 也停(这时错误里的 [ModelError.ProactiveBudgetExceeded.byCalls] 为真)。
     * 这是整份的硬Up限,各Roles共用。
     */
    fun check(usedToday: Long, limit: Long, callsToday: Long = 0) {
        if (!allowed(usedToday, limit)) throw ModelError.ProactiveBudgetExceeded(limit, usedToday)
        val calls = callLimit(limit)
        if (!allowed(callsToday, calls)) throw ModelError.ProactiveBudgetExceeded(calls, callsToday, byCalls = true)
    }
}
