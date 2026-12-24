package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.core.miniapp.JdbcOpener
import com.wangzan101.vexia_zovex.core.miniapp.JdbcSqlDb
import com.wangzan101.vexia_zovex.core.miniapp.SqlDb
import com.wangzan101.vexia_zovex.core.miniapp.SqlDbChecks
import com.wangzan101.vexia_zovex.core.miniapp.SqlDbContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * 库契约在 app 的单测里也能编译", "跑通（JdbcSqlDb）。AndroidSqlDb 要真机的系统 SQLite：
 * androidTest 的 AndroidSqlContractTest 跑同一份契约，开发者Menu的「Mini app self-test」跑同一份 [SqlDbChecks]。
 */
class SqlContractTest : SqlDbContract() {
    override fun open(file: File, readOnly: Boolean): SqlDb = JdbcSqlDb(file, readOnly)

    /** 自检用的 [SqlDbChecks.run]：全过时Back空，跑完把Directory删掉。 */
    @Test fun selfTestRunPassesOnJdbcAndCleansUp() {
        val dir = tmp.root.resolve("selftest")
        assertEquals(emptyList<String>(), SqlDbChecks.run(JdbcOpener, dir))
        assertFalse(dir.exists())
    }
}
