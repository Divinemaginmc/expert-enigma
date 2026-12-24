package com.wangzan101.vexia_zovex.proactive

/**
 * 请系统重绑之后,监Listen还是没连Up时再做什么。纯逻辑,[ProactiveRuntime] 照着做。
 *
 * 「请系统重绑」只对系统记着「Pause」的监Listen有效,也就是 Vexia Zovex 自己请它解绑过的(锁屏", "Import backup后Turn off Vexia Zovex)。
 * 系统自己没绑Up的,这个请求None任何效果:有的系统在 App 没在运行", "又不Allow它自启动时Refuse绑定监Listen,而且不再Retry
 * (开机", "进程被强行Stop之后都是这样);之后UserOpen Vexia Zovex,监Listen已Grant", "没连着,也不在「Pause」里,怎么请都连不Up。
 * 这时先按组件名请系统解绑一次——它就进了「Pause」——再请重绑,系统才会真的去绑;Vexia Zovex 此刻在运行,绑得Up。
 *
 * 只在这几样都成立时做:在看守", "没锁屏(锁着本来就不该连着)", "没连Up", "Notification access还在;
 * 并且系统有按组件名解绑的API type([SDK_BY_NAME] 起)。Earlier的系统UpNone办法,照旧等系统自己绑。
 * 系统只是绑得慢时多做这一次也None妨:它正在绑的那一次照常Done;已经绑Up", "只是连Up的回调来得晚的,
 * 会多断开再连Up一次,补收时重复的由去重挡掉。
 */
object ListenerReconnect {
    /** 请重绑之后等这么久再看;Works连Up用不了一秒。 */
    const val WAIT_MS = 3_000L
    /** 按组件名解绑的API type从这个系统VersionsFrom有。 */
    const val SDK_BY_NAME = 34

    enum class Step {
        /** 什么都不做。 */
        None,
        /** 按组件名请系统解绑,再请重绑。 */
        Reregister,
    }

    fun next(watching: Boolean, locked: Boolean, connected: Boolean, authorized: Boolean, sdk: Int): Step =
        if (watching && !locked && !connected && authorized && sdk >= SDK_BY_NAME) Step.Reregister else Step.None
}
