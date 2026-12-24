package com.wangzan101.vexia_zovex.task

/**
 * Web界面时画Medium画Small窗Show什么(纯逻辑,[TaskRun] 每半秒按它Update)。
 *
 * Small窗的画面From pageShowUp挂着的Current标签。只在Background临时标签里Read web page时(`web_read_page` 带Address),
 * WebShowUpNone标签,画出来只是一块白底:这时不算在WebUp,Small窗不出来,Floating capsule也按Conversations卡片Show;
 * 一Open看得见的页面就照常Show。页面在User手Up(接管Medium)时仍算在WebUp,只是不放画面。
 */
enum class WebPreview(val open: Boolean) {
    /** 不在WebUp:不算在WebUp,画面不动(Use界面时已清掉)。 */
    Off(false),

    /** 在WebUp", "却None看得见的标签(只在Background临时标签里读):不算在WebUp,清掉画面。 */
    NoPage(false),

    /** 在WebUp", "页面在User手Up:算在WebUp,不放画面。 */
    Hidden(true),

    /** 在WebUp", "有看得见的页面:放最New一帧。 */
    Frames(true);

    companion object {
        fun of(onWeb: Boolean, hasTab: Boolean, handedOver: Boolean): WebPreview = when {
            !onWeb -> Off
            !hasTab -> NoPage
            handedOver -> Hidden
            else -> Frames
        }
    }
}
