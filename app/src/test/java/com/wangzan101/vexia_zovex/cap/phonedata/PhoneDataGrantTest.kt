package com.wangzan101.vexia_zovex.cap.phonedata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Phone data补Grant的通用规则:看不见别的Apply不算读到;厂商另加的Permissions按系统里有None算;碰到 SecurityException 时不信「设过了」的Records。 */
class PhoneDataGrantTest {
    private val own = "com.wangzan101.vexia_zovex"

    @Test fun appListWithOnlyVexiaZovexIsNotASuccessfulRead() {
        for (list in listOf(listOf(own), emptyList())) {
            try {
                requireOtherApps(list, own) { it }
                fail("a list with no app but Vexia Zovex must not count as read: $list")
            } catch (_: SecurityException) {
            }
        }
    }

    @Test fun appListWithOtherAppsPassesThrough() {
        val list = listOf(own, "android", "com.android.systemui")
        assertEquals(list, requireOtherApps(list, own) { it })
    }

    @Test fun vendorPermissionsCountOnlyWhereTheSystemDefinesThem() {
        assertEquals(emptyList<String>(), Access.Apps.applicablePermissions { false })
        assertEquals(listOf(GET_INSTALLED_APPS), Access.Apps.applicablePermissions { it == GET_INSTALLED_APPS })
        // 读Storage", "Use时长也要看得见别的Apply
        assertEquals(listOf(GET_INSTALLED_APPS), Access.Usage.applicablePermissions { true })
        // 原版Permissions不受影响
        assertEquals(Access.Contacts.permissions, Access.Contacts.applicablePermissions { false })
    }

    @Test fun appOpsAreSetOnceThenSkipped() {
        val first = grantCommands(own, 0, emptyList(), listOf("GET_USAGE_STATS"), opsApplied = false, recheck = false)
        assertEquals(listOf("appops set --user 0 $own GET_USAGE_STATS allow"), first)
        assertTrue(grantCommands(own, 0, emptyList(), listOf("GET_USAGE_STATS"), opsApplied = true, recheck = false).isEmpty())
    }

    /** 设过之后又被关掉:碰到 SecurityException Retry时(recheck)每一组的PermissionsActions都要再设。 */
    @Test fun recheckReappliesEveryAppOpEvenIfRecordedAsApplied() {
        for (access in Access.entries.filter { it.appOps.isNotEmpty() }) {
            val cmds = grantCommands(own, 10, emptyList(), access.appOps, opsApplied = true, recheck = true)
            assertEquals(access.appOps.map { "appops set --user 10 $own $it allow" }, cmds)
        }
    }

    @Test fun missingRuntimePermissionsAreGrantedEveryTime() {
        val cmds = grantCommands(own, 0, listOf(GET_INSTALLED_APPS), emptyList(), opsApplied = true, recheck = false)
        assertEquals(listOf("pm grant --user 0 $own $GET_INSTALLED_APPS"), cmds)
        assertTrue(grantCommands(own, 0, emptyList(), emptyList(), opsApplied = false, recheck = true).isEmpty())
    }
}
