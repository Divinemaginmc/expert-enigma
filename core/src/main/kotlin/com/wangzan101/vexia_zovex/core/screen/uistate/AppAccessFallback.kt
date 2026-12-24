package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.device.access.AppAccessDenied

/** Reading the screen的尽力而为兜底不能把PermissionsRefuse降级成NoneContent。 */
internal fun Exception.rethrowAppAccess() {
    if (this is AppAccessDenied) throw this
}

/** 普通采集Error可降级;PermissionsRefuse和Cancel必须回到Calls方。 */
internal suspend inline fun <T> screenAttempt(body: () -> T): T? = try {
    body()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    e.rethrowAppAccess()
    null
}
