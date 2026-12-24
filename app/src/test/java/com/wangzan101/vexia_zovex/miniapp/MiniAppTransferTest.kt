package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.core.miniapp.AppOrigin
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppPackage
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppSamples
import com.wangzan101.vexia_zovex.core.miniapp.PackageContent
import com.wangzan101.vexia_zovex.core.miniapp.PackageMeta
import com.wangzan101.vexia_zovex.core.miniapp.parseManifest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Export前按读Package同样的Up限核对（设计稿 §12.1", "§12.2），收Package时只认别的 App 给的ContentAddress。 */
class MiniAppTransferTest {
    private val ledger = parseManifest(MiniAppSamples.LEDGER_JSON).getOrThrow()
    private val meta = PackageMeta(vexia_zovexVersion = "1", lib = 1, note = " ", withData = false)
    private val ui = "ui/index.html" to MiniAppSamples.LEDGER_HTML.toByteArray()

    private fun content(files: Map<String, ByteArray>, data: ByteArray? = null) =
        PackageContent(ledger, files, meta.copy(withData = data != null), data)

    private fun fits(c: PackageContent) = MiniAppTransfer.fits(c, MiniAppPackage.export(c))

    @Test fun packagesWithinTheLimitsFitAndCanBeRead() {
        val c = content(mapOf(ui))
        assertTrue(fits(c))
        assertTrue(MiniAppPackage.read(MiniAppPackage.export(c)).isSuccess)
    }

    @Test fun tooManyFilesDoesNotFit() {
        // app.json 和 meta.json 也算：198 个Files正OK 200 个条目
        val ok = content((1..197).associate { "ui/f$it.js" to "1".toByteArray() } + ui)
        assertTrue(fits(ok))
        assertTrue(MiniAppPackage.read(MiniAppPackage.export(ok)).isSuccess)
        val over = content((1..198).associate { "ui/f$it.js" to "1".toByteArray() } + ui)
        assertFalse(fits(over))
        assertTrue(MiniAppPackage.read(MiniAppPackage.export(over)).isFailure)
    }

    @Test fun tooManyBytesDoesNotFit() {
        // 压得很Small的Data也按解开后的LargeSmall算，和读Package一样
        val zeros = content(mapOf(ui), data = ByteArray(MiniAppPackage.MAX_BYTES.toInt()))
        assertFalse(fits(zeros))
        assertTrue(MiniAppPackage.read(MiniAppPackage.export(zeros)).isFailure)
        // 压不Small的Content：压出来的Package本身超过Up限
        val noise = content(mapOf(ui, "ui/noise.bin" to Random(1).nextBytes(MiniAppPackage.MAX_BYTES.toInt() - 50_000)))
        assertTrue(fits(noise))
        val bigger = content(mapOf(ui, "ui/noise.bin" to Random(1).nextBytes(MiniAppPackage.MAX_BYTES.toInt() + 10)))
        assertFalse(fits(bigger))
    }

    @Test fun onlyOtherAppsContentUrisAreAccepted() {
        val own = "com.wangzan101.vexia_zovex"
        assertTrue(MiniAppTransfer.acceptsUri("content", "com.android.externalstorage.documents", own))
        assertTrue(MiniAppTransfer.acceptsUri("CONTENT", "com.example.files", own))
        // 自己的Content提供方（Attachments", "Mini appsFiles）和 file:// 都不收：外面的 App 借它读不到 Vexia Zovex 自己的Files
        assertFalse(MiniAppTransfer.acceptsUri("content", "com.wangzan101.vexia_zovex.attachfiles", own))
        assertFalse(MiniAppTransfer.acceptsUri("content", own, own))
        assertFalse(MiniAppTransfer.acceptsUri("content", "com.wangzan101.vexia_zovex.debug.miniappfiles", "com.wangzan101.vexia_zovex.debug"))
        assertFalse(MiniAppTransfer.acceptsUri("file", null, own))
        assertFalse(MiniAppTransfer.acceptsUri("content", null, own))
        assertFalse(MiniAppTransfer.acceptsUri(null, null, own))
    }

    @Test fun handoffKeepsBytesForTheImportScreen() {
        val bytes = byteArrayOf(1, 2, 3)
        val key = MiniAppTransfer.handoff(bytes, AppOrigin.Directory)
        val got = MiniAppTransfer.handed(key)!!
        assertArrayEquals(bytes, got.bytes)
        assertEquals(AppOrigin.Directory, got.origin)
        // 转屏", "回来再看还在；放掉之后没了
        assertArrayEquals(bytes, MiniAppTransfer.handed(key)!!.bytes)
        MiniAppTransfer.release(key)
        assertNull(MiniAppTransfer.handed(key))
        assertNull(MiniAppTransfer.handed("nope"))
    }

    @Test fun onlyAFewHandoffsAreKept() {
        val keys = (1..10).map { MiniAppTransfer.handoff(byteArrayOf(it.toByte()), AppOrigin.Imported) }
        assertNull(MiniAppTransfer.handed(keys.first()))
        assertArrayEquals(byteArrayOf(10), MiniAppTransfer.handed(keys.last())!!.bytes)
        keys.forEach(MiniAppTransfer::release)
    }
}
