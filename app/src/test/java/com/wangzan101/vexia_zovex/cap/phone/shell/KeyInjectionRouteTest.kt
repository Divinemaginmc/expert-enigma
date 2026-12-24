package com.wangzan101.vexia_zovex.cap.phone.shell

import java.lang.reflect.InvocationTargetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Press key注入的路由：解析到Virtual display顶部任务的 uid 时走定向注入(直接投给那个窗口，不受全局Input焦点影响，
 * 否则Back键会被投到主屏焦点", "Virtual displayUp的 App 收不到)；解析不到时退回非定向注入。
 *
 * 修的是「back 在Virtual displayUp不Worked」：injectKey 之前从不解析目标 uid，一直走非定向注入。
 */
class KeyInjectionRouteTest {
    @Test fun resolvesUidOnAndroid13Plus() {
        assertEquals(10086, ShellService.resolveTargetUid(sdkInt = 33, packageName = "com.foo", userId = 0) { _, _ -> 10086 })
    }

    @Test fun belowAndroid13HasNoTargetedRoute() {
        assertNull(ShellService.resolveTargetUid(sdkInt = 32, packageName = "com.foo", userId = 0) { _, _ -> 10086 })
    }

    @Test fun nullPackageHasNoTargetedRoute() {
        assertNull(ShellService.resolveTargetUid(sdkInt = 33, packageName = null, userId = 0) { _, _ -> 10086 })
    }

    @Test fun missingPackageHasNoTargetedRoute() {
        assertNull(ShellService.resolveTargetUid(sdkInt = 33, packageName = "com.foo", userId = 0) { _, _ -> -1 })
    }

    /** 缺 INJECT_EVENTS 时系统抛 SecurityException,反射Calls会Package一层(#1107);别的Error不算被拒。 */
    @Test fun permissionDenialIsRecognisedThroughReflectionWrapping() {
        val denied = SecurityException("Injecting input events requires the caller to have the INJECT_EVENTS permission.")
        assertTrue(ShellService.deniedByPermission(InvocationTargetException(denied)))
        assertTrue(ShellService.deniedByPermission(denied))
        assertFalse(ShellService.deniedByPermission(InvocationTargetException(IllegalArgumentException())))
        assertFalse(ShellService.deniedByPermission(NoSuchMethodException("injectInputEvent")))
    }
}
