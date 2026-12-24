package com.wangzan101.vexia_zovex.voice.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.ChineseUi
import com.wangzan101.vexia_zovex.about.DownloadPhase
import com.wangzan101.vexia_zovex.download.DownloadProgress
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.voice.SpeechEngineSpec
import com.wangzan101.vexia_zovex.voice.SpeechSession
import com.wangzan101.vexia_zovex.voice.model.VoiceAccountResolver
import com.wangzan101.vexia_zovex.voice.model.VoiceAdapterRegistry
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogBackend
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogStore
import com.wangzan101.vexia_zovex.voice.model.VoiceCapability
import com.wangzan101.vexia_zovex.voice.model.VoiceCredentialStore
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.ondevice.EngineOptions
import com.wangzan101.vexia_zovex.voice.ondevice.InstalledVoicePack
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceBackends
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceCatalog
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceSttBackend
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceSttEngine
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackCatalog
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackEntry
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackFile
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackInstaller
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackLicense
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackStatus
import com.wangzan101.vexia_zovex.voice.ondevice.VoicePackStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Offline voice packs页:卡片随Download走(Not downloaded → Downloading", "Reading the screen读得到进度 → Installed),按流量计费先问;
 * Choose列表里Files不在的Voice packs标「Needs download」;没引擎时的Speak明页给「Download an offline voice pack」。
 * Offline:Download由假的安装Actions驱动,Files是Test自己写进临时Directory的。
 */
@RunWith(AndroidJUnit4::class)
class VoicePacksScreenTest {
    @get:Rule(order = Int.MIN_VALUE) val chinese = ChineseUi()

    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "voice-packs-ui-test").also { it.deleteRecursively() }

    @After fun clean() {
        root.deleteRecursively()
    }

    private val pack = VoicePackEntry(
        id = "test-pack", version = 1, backend = "fake", family = "f", displayName = "TestVoice packs",
        languages = listOf("zh", "en"), recommendedFor = listOf("en"),
        files = listOf(VoicePackFile("m.onnx", "model", 100, "00".repeat(32))),
        license = VoicePackLicense("MIT", "LICENSE", "test"), upstream = "https://example.invalid/",
    )

    /** 假的安装Actions:Download只把进度置成「Downloading」,之后由Test推。 */
    private class FakeOps(override val packs: List<VoicePackEntry>) : VoicePackOps {
        var preflightResult: VoicePackInstaller.Preflight = VoicePackInstaller.Preflight.Ready
        val statuses = mutableMapOf<String, VoicePackStatus>()
        val flow = MutableStateFlow(DownloadProgress(DownloadPhase.Idle, 0, -1))
        val started = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        override fun runnable(entry: VoicePackEntry) = true
        override fun status(entry: VoicePackEntry) = statuses[entry.id] ?: VoicePackStatus.NotInstalled
        override fun preflight(entry: VoicePackEntry) = preflightResult
        override fun download(entry: VoicePackEntry): Boolean {
            started += entry.id
            flow.value = DownloadProgress(DownloadPhase.Downloading, 0, entry.totalBytes)
            return true
        }
        override fun progress(entry: VoicePackEntry): StateFlow<DownloadProgress> = flow
        override fun cancel(entry: VoicePackEntry) {
            flow.value = DownloadProgress(DownloadPhase.Idle, 0, -1)
        }
        override suspend fun delete(entry: VoicePackEntry) {
            deleted += entry.id
            statuses[entry.id] = VoicePackStatus.NotInstalled
        }
        override val mirrorEnabled = MutableStateFlow(false)
        override fun setMirrorEnabled(on: Boolean): Boolean {
            mirrorEnabled.value = on
            return true
        }
    }

    private fun showSection(ops: FakeOps) = compose.setContent {
        VexiaZovexTheme {
            val scope = rememberCoroutineScope()
            val vm = androidx.compose.runtime.remember { VoicePacksViewModel(ops, pack, scope) }
            androidx.compose.foundation.layout.Column { VoicePacksSection(vm) }
        }
    }

    private fun waitTag(tag: String) = compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun stateContains(text: String) = SemanticsMatcher("stateDescription contains $text") {
        it.config.getOrNull(SemanticsProperties.StateDescription)?.contains(text) == true
    }

    @Test fun cardFollowsDownloadToInstalledAndTalkBackReadsProgress() {
        val ops = FakeOps(listOf(pack))
        showSection(ops)
        compose.onNodeWithTag("voice-pack-recommended-test-pack").assertExists()
        compose.onNodeWithTag("voice-pack-download-test-pack").assertTextEquals("Download")

        compose.onNodeWithTag("voice-pack-download-test-pack").performClick()
        assertEquals(listOf("test-pack"), ops.started)
        ops.flow.value = DownloadProgress(DownloadPhase.Downloading, 50, 100)
        waitTag("voice-pack-progress-test-pack")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("voice-pack-progress-test-pack").fetchSemanticsNodes()
                .any { stateContains("50%").matches(it) }
        }
        compose.onNodeWithTag("voice-pack-cancel-test-pack").assertExists()

        ops.statuses["test-pack"] = VoicePackStatus.Installed
        ops.flow.value = DownloadProgress(DownloadPhase.Ready, 100, 100)
        waitTag("voice-pack-delete-test-pack")
        compose.onNodeWithTag("voice-pack-progress-test-pack").assertDoesNotExist()
        compose.onNodeWithTag("voice-pack-status-test-pack").assertTextContains("Downloaded", substring = true)
    }

    /** 装OKPackage只有一个「Delete」,点了先问,确认才删;不再有从FilesImport", "CopyDownloadAddress。 */
    @Test fun installedPackOnlyOffersDeleteAfterAsking() {
        val ops = FakeOps(listOf(pack)).apply { statuses["test-pack"] = VoicePackStatus.Installed }
        showSection(ops)
        compose.onNodeWithTag("voice-pack-download-test-pack").assertDoesNotExist()
        compose.onNodeWithTag("voice-pack-delete-test-pack").performClick()
        assertEquals(emptyList<String>(), ops.deleted)
        compose.onNodeWithTag("voice-pack-delete-confirm").performClick()
        compose.waitUntil(5_000) { ops.deleted == listOf("test-pack") }
        waitTag("voice-pack-download-test-pack")
    }

    /** Download failed", "没开镜像:Notes指向Down面的镜像开关,按钮是「Retry」;Open后回到普通的ErrorNotes。 */
    @Test fun failedDownloadPointsToTheMirrorSwitchUntilItIsOn() {
        val ops = FakeOps(listOf(pack))
        showSection(ops)
        compose.onNodeWithText("Download via mirrors").assertExists()
        ops.flow.value = DownloadProgress(DownloadPhase.Failed, 0, 100)
        waitTag("voice-pack-failed-test-pack")
        compose.onNodeWithTag("voice-pack-failed-test-pack").assertTextContains("OpenDown面的镜像开关", substring = true)
        compose.onNodeWithTag("voice-pack-download-test-pack").assertTextEquals("Retry")

        compose.onNodeWithTag("voice-pack-mirror-switch").performClick()
        assertEquals(true, ops.mirrorEnabled.value)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("DownloadFailed，Try again", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("voice-pack-download-test-pack").assertExists()
    }

    @Test fun meteredNetworkAsksBeforeDownloading() {
        val ops = FakeOps(listOf(pack)).apply { preflightResult = VoicePackInstaller.Preflight.ConfirmMetered(pack.totalBytes) }
        showSection(ops)
        compose.onNodeWithTag("voice-pack-download-test-pack").performClick()
        compose.onNodeWithText("Download over mobile data?").assertExists()
        assertEquals(emptyList<String>(), ops.started)
        compose.onNodeWithTag("voice-pack-metered-confirm").performClick()
        assertEquals(listOf("test-pack"), ops.started)
    }

    private class FakeBackend : OnDeviceSttBackend {
        override val id = "fake"
        override fun supports(family: String) = true
        override fun abiSupported() = true
        override fun load(pack: InstalledVoicePack, options: EngineOptions): OnDeviceSttEngine = error("Test不加载Model")
    }

    private fun environment(): VoiceModelEnvironment {
        val credentials = VoiceCredentialStore.create(context)
        val catalog = VoiceCatalogStore(
            object : VoiceCatalogBackend {
                override fun read(): String? = null
                override fun write(value: String): Boolean = true
            },
            migrated = true,
        )
        return VoiceModelEnvironment(
            catalog = catalog,
            accountResolver = VoiceAccountResolver(ProviderStore.get(context), credentials),
            registry = VoiceAdapterRegistry(),
            credentials = credentials,
            credentialStore = credentials,
            voicePacks = VoicePackStore(root),
            voicePackCatalog = { VoicePackCatalog("https://example.invalid/", listOf(pack)) },
            voicePackBackends = OnDeviceBackends(listOf(FakeBackend())),
        )
    }

    /** Choose里留着本机Voice packs", "Files却被删了(比如从备份Restore):回到页面后那一项标「Needs download」。 */
    @Test fun pickerMarksAMissingPackNeedsDownload() {
        val modelFile = File(root, "test-pack/1/m.onnx").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(100)) }
        val env = environment()
        env.catalog.installVoicePack(pack)
        var resumed by mutableIntStateOf(0)
        compose.setContent {
            VexiaZovexTheme {
                val snapshot by env.catalog.state.collectAsState()
                val option = voiceOptions(VoiceCapability.STT, snapshot, emptyList()).single { OnDeviceCatalog.isOnDevice(it.ref) }
                assertEquals(VoiceSource.OnDevice, option.source)
                val badge = voicePackBadge(env, snapshot, resumed)
                Text(badge(option) ?: "None", Modifier.testTag("badge"))
            }
        }
        compose.onNodeWithTag("badge").assertTextEquals("None")
        modelFile.delete()
        resumed++
        compose.onNodeWithTag("badge").assertTextEquals("Needs download")
    }

    private class UnavailableVoice(val why: SpeechEngineSpec.Why) : com.wangzan101.vexia_zovex.voice.VoiceSource {
        override fun spec(): SpeechEngineSpec = SpeechEngineSpec.Unavailable(why)
        override fun start(language: String?): SpeechSession = error("Unavailable的引擎不该起会话")
    }

    private fun showSheet(why: SpeechEngineSpec.Why, opened: MutableList<String>) = compose.setContent {
        VexiaZovexTheme {
            val scope = rememberCoroutineScope()
            val vh = androidx.compose.runtime.remember { VoiceHold(UnavailableVoice(why), scope).also { it.sheet = VoiceSheet.Unavailable(why) } }
            VoiceSheetHost(vh, onPickSpeech = { opened += "pick" }, onOpenVoicePacks = { opened += "packs" }, voicePacksAvailable = { true })
        }
    }

    @Test fun missingPackSheetLeadsToVoicePacks() {
        val opened = mutableListOf<String>()
        showSheet(SpeechEngineSpec.Why.VoicePackMissing, opened)
        waitTag("voice-sheet")
        compose.onNodeWithText("Download an offline voice pack").performClick()
        compose.waitUntil(5_000) { opened.isNotEmpty() }
        assertEquals(listOf("packs"), opened)
    }

    @Test fun noEngineSheetAlsoOffersVoicePacks() {
        val opened = mutableListOf<String>()
        showSheet(SpeechEngineSpec.Why.SystemNoResponse, opened)
        waitTag("voice-sheet-voice-packs")
        compose.onNodeWithTag("voice-sheet-voice-packs").performClick()
        compose.waitUntil(5_000) { opened.isNotEmpty() }
        assertEquals(listOf("packs"), opened)
    }
}
