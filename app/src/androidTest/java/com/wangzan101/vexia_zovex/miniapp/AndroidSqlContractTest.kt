package com.wangzan101.vexia_zovex.miniapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.core.miniapp.SqlDb
import com.wangzan101.vexia_zovex.core.miniapp.SqlDbContract
import org.junit.runner.RunWith
import java.io.File

/** 库契约在真机的系统 SQLite Up（[AndroidSqlOpener]）：和 JVM Up的 JdbcSqlDb 跑同一份。 */
@RunWith(AndroidJUnit4::class)
class AndroidSqlContractTest : SqlDbContract() {
    override fun open(file: File, readOnly: Boolean): SqlDb = AndroidSqlOpener.open(file, readOnly)
}
