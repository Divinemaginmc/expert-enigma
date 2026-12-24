package com.wangzan101.vexia_zovex.core.miniapp

import java.io.File

/** JVM Up的库实现跑 [SqlDbContract]。 */
class JdbcSqlDbTest : SqlDbContract() {
    override fun open(file: File, readOnly: Boolean): SqlDb = JdbcOpener.open(file, readOnly)
}
