package com.wangzan101.vexia_zovex.cap.phone.shell

import com.wangzan101.vexia_zovex.core.tool.LinkPolicy

/** 外壳ServerOpen link前的两项判断,不依赖安卓类,单元Test直接调。 */
internal object ShellLinks {
    /** 链接不AllowOpen时Back [ShellService.START_INVALID_LINK],Allow为 null。分发器已查过,这里Run again。 */
    fun refuse(action: String?, uri: String?, pkg: String?): Int? =
        if (LinkPolicy.check(action, uri, pkg) != null) ShellService.START_INVALID_LINK else null

    /** 能Open link的 App 里有一个在主屏有任务就算In use;一个都解析不出时看不清,也按In use处理。 */
    fun inUse(candidates: List<String>, onMainScreen: Set<String>): Boolean =
        candidates.isEmpty() || candidates.any { it in onMainScreen }
}
