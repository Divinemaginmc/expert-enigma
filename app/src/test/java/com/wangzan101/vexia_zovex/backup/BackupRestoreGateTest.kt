package com.wangzan101.vexia_zovex.backup

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 进程里的RestoreMark:ImportOK之前为空,OK之后一直留着(到进程Until)。
 * 一个Test里按先后断言:Mark是进程级的,别的Test先跑起来也会Change到它。
 */
class BackupRestoreGateTest {
    private val manifest = BackupManifest(appVersionName = "0.1.55", appVersionCode = 56, exportedAtEpochMs = 0, entries = emptyList())

    @Test fun marksTheRestoredBackupFromTheMomentAnImportSucceeds() {
        assertNull(BackupRestoreGate.restored.value)
        BackupRestoreGate.markRestored(manifest)
        assertSame(manifest, BackupRestoreGate.restored.value)
    }
}
