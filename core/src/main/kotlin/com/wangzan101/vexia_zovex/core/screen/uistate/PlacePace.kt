package com.wangzan101.vexia_zovex.core.screen.uistate

/** 站点知识", "App 知识里 `pace` Speak的这个网站or App 对浏览Fast慢的要求(App 里的节奏见 [com.wangzan101.vexia_zovex.core.cap.phone.AppPacing])。 */
enum class PlacePace {
    /** None特别Speak法。 */
    NORMAL,
    /** 这个网站or App 限制浏览Fast慢(看得太Fast", "太多会被拦):每页停得更久", "一个任务里看的页", "屏更少。 */
    CAREFUL;

    companion object {
        /** 站点知识头部的Value(`careful`;不写为 null)。 */
        fun of(value: String?): PlacePace = if (value == "careful") CAREFUL else NORMAL
    }
}
