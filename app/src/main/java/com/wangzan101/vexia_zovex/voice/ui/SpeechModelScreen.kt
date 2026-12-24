package com.wangzan101.vexia_zovex.voice.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.components.SegmentedControl
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.ui.components.CapabilityTag
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.PageIntro
import com.wangzan101.vexia_zovex.ui.components.PillTone
import com.wangzan101.vexia_zovex.ui.components.RadioRow
import com.wangzan101.vexia_zovex.ui.components.StatusPill
import com.wangzan101.vexia_zovex.ui.components.InputRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.voice.SpeechOptions
import com.wangzan101.vexia_zovex.voice.SystemSpeech
import com.wangzan101.vexia_zovex.voice.DoubaoCredentials
import com.wangzan101.vexia_zovex.voice.DoubaoProtocol
import com.wangzan101.vexia_zovex.voice.BailianProtocol
import com.wangzan101.vexia_zovex.voice.BailianRegion
import com.wangzan101.vexia_zovex.voice.FunAsrProtocol
import com.wangzan101.vexia_zovex.voice.LiveAsrTransport
import com.wangzan101.vexia_zovex.voice.probeLiveAsr
import com.wangzan101.vexia_zovex.voice.model.SttSelection
import com.wangzan101.vexia_zovex.voice.model.SttSelectionController
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import com.wangzan101.vexia_zovex.voice.model.VoiceCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.settings.ui.models.ListState
import com.wangzan101.vexia_zovex.settings.ui.models.ManualModel
import com.wangzan101.vexia_zovex.settings.ui.models.ModelIdStyle
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupCopy
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupUi
import com.wangzan101.vexia_zovex.settings.ui.models.ModelSetupViewModel
import com.wangzan101.vexia_zovex.settings.ui.models.ModelsCopy
import com.wangzan101.vexia_zovex.settings.ui.models.Page
import com.wangzan101.vexia_zovex.settings.ui.models.clearSpeechProbe
import com.wangzan101.vexia_zovex.settings.ui.models.edit
import com.wangzan101.vexia_zovex.settings.ui.models.ensureListed
import com.wangzan101.vexia_zovex.settings.ui.models.pick
import com.wangzan101.vexia_zovex.settings.ui.models.pickSpeech
import com.wangzan101.vexia_zovex.settings.ui.models.pickSpeechModel
import com.wangzan101.vexia_zovex.settings.ui.models.pickSttModel

/** Choose页Up的动作。 */
class SpeechPickActions(
    /** 「Phone」or「None」:当场Worked并Back。 */
    val pick: (SpeechChoice) -> Unit = {},
    /** 迁移后的DirectoryModel:只SaveQuoted,Offline。 */
    val pickRef: (VoiceModelRef) -> Unit = {},
    /** (Providers id, Model name):先试转,通了才选Up并Back;列表里点的和Typed in的都走这里。 */
    val pickModel: (String, String) -> Unit = { _, _ -> },
    /** 进Doubao streamingSpeech input的Settings页。 */
    val openDoubao: () -> Unit = {},
    /** (API key, App ID, Access token, Billing):加密存DownCredentials并选用;Offline。 */
    val saveDoubao: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    /** 沿用已存的Credentials,Use成这种Billing并选用。 */
    val useDoubao: (String) -> Unit = {},
    val clearDoubao: () -> Unit = {},
    /** 进Self-hosted Fun-ASR", "百炼的Settings页。 */
    /** 进「Qwen real-time speech recognition」的Settings页(Self-hosted", "百炼Beijing", "百炼Singapore三个分页)。 */
    val openFunAsr: () -> Unit = {},
    /** 沿用Up次那种(Self-hosted的Address,or百炼某个Region的Model),当场选用。 */
    val useFunAsr: () -> Unit = {},
)

/**
 * Settings › Model › Speech to text:自己带一个ModelStatus,可以从别处(例如Input框的「Voice input isn’t ready」)直接进入。
 * 选OK(Phone", "None", "试转Pass的ProvidersModel)后回到进来的那一页。
 */
@Composable
fun SpeechModelScreen(
    store: ProviderStore, onBack: () -> Unit, onOpenVoicePacks: (() -> Unit)? = null,
    onAsk: (com.wangzan101.vexia_zovex.settings.ui.models.VendorDirectoryRequest.Ask) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settings = (context.applicationContext as? VexiaZovexApp)?.speech
    val voiceModels = remember { VoiceModelEnvironment.get(context) }
    var doubaoConfigured by remember { mutableStateOf(settings?.hasDoubaoCredentials == true) }
    // 豆Package的Settings页叠在这一页Up面;Back键先关它
    var doubaoOpen by remember { mutableStateOf(false) }
    // 「Qwen real-time speech recognition」三个分页的已存Content;存", "删之后重读
    fun funAsrSaved() = settings?.let { s ->
        FunAsrSaved(
            s.funAsrUrl, BailianRegion.entries.filter(s::hasBailianKey).toSet(),
            BailianRegion.entries.associateWith(s::bailianModel), BailianRegion.entries.associateWith(s::bailianWorkspace),
            s.funAsrLanguage, BailianRegion.entries.associateWith(s::bailianLanguage),
        )
    } ?: FunAsrSaved()
    var funAsrSaved by remember { mutableStateOf(funAsrSaved()) }
    var funAsrLast by remember { mutableStateOf(settings?.lastLive) }
    var funAsrOpen by remember { mutableStateOf(false) }
    var liveProbe by remember { mutableStateOf(LiveProbeUi()) }
    // 先连一次走一遍开场和收尾,通了才存;Error留在Settings页UpSpeak原因
    fun probeThen(protocol: com.wangzan101.vexia_zovex.voice.LiveAsrProtocol, url: String, headers: Map<String, String>, save: () -> Unit) {
        if (liveProbe.testing) return
        liveProbe = LiveProbeUi(testing = true)
        scope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching { probeLiveAsr(protocol, { LiveAsrTransport().connect(url, headers) }) }.exceptionOrNull()
            }
            liveProbe = if (error == null) {
                runCatching(save).exceptionOrNull()?.let { LiveProbeUi(error = tr(R.string.speech_doubao_save_failed)) } ?: LiveProbeUi()
            } else LiveProbeUi(error = SpeechOptions.probeFailure(error))
        }
    }
    val vm = remember {
        ModelSetupViewModel(
            store, scope,
            speech = settings,
            systemSpeech = {
                val silent = settings?.systemSilent?.value ?: false
                SystemSpeech.capability(context.applicationContext, silent)
            },
            stt = voiceModels.stt,
        )
    }
    val ui by vm.state.collectAsState()
    val probe by vm.speechProbe.collectAsState()
    LaunchedEffect(ui.sttCatalog != null) {
        if (ui.sttCatalog == null) vm.ensureListed()
        vm.clearSpeechProbe()
    }
    val actions = SpeechPickActions(
        pick = { vm.pickSpeech(it); onBack() },
        pickRef = { vm.pickSttModel(it) },
        pickModel = { pid, model -> vm.pickSpeechModel(pid, model, onPicked = onBack) },
        openDoubao = { doubaoOpen = true },
        // 存OK后回到Speech to text页,看得到它已选Up
        saveDoubao = { key, appId, token, resource ->
            checkNotNull(settings).saveDoubao(DoubaoCredentials(key, appId, token), resource)
            doubaoConfigured = true
            vm.pickSpeech(SpeechChoice.Doubao(resource))
            doubaoOpen = false
        },
        useDoubao = { resource -> vm.pickSpeech(SpeechChoice.Doubao(resource)); doubaoOpen = false },
        clearDoubao = {
            settings?.clearDoubao()
            doubaoConfigured = false
            settings?.let { vm.pickSpeech(it.choice.value) }
            doubaoOpen = false
        },
        openFunAsr = { liveProbe = LiveProbeUi(); funAsrOpen = true },
        // 沿用Up次那种(Self-hostedor百炼的某个Region);用不了时进Settings页
        useFunAsr = {
            when (val last = settings?.lastLive) {
                is SpeechChoice.FunAsr -> { settings.saveFunAsr(last.url, last.language); vm.pickSpeech(settings.choice.value) }
                is SpeechChoice.Bailian -> { settings.saveBailian(" ", last); vm.pickSpeech(settings.choice.value) }
                else -> { liveProbe = LiveProbeUi(); funAsrOpen = true }
            }
        },
    )
    fun funAsrDone() {
        funAsrSaved = funAsrSaved(); funAsrLast = settings?.lastLive
        settings?.let { vm.pickSpeech(it.choice.value) }
    }
    when {
        doubaoOpen -> {
            BackHandler { doubaoOpen = false }
            DoubaoSetupPage(ui.speech, doubaoConfigured, actions) { doubaoOpen = false }
        }
        funAsrOpen -> {
            BackHandler { funAsrOpen = false }
            FunAsrSetupPage(
                FunAsrTab.of(ui.speech.takeIf { it is SpeechChoice.FunAsr || it is SpeechChoice.Bailian } ?: funAsrLast), funAsrSaved, liveProbe,
                onTab = { if (!liveProbe.testing) liveProbe = LiveProbeUi() },
                onSaveLocal = { url, language ->
                    probeThen(FunAsrProtocol(language), url, emptyMap()) {
                        checkNotNull(settings).saveFunAsr(url, language)
                        funAsrDone(); funAsrOpen = false
                    }
                },
                onSaveBailian = { input ->
                    val usable = input.key.ifBlank { settings?.bailianKey(input.region).orEmpty() }
                    if (usable.isBlank()) liveProbe = LiveProbeUi(error = tr(R.string.speech_live_auth))
                    else probeThen(BailianProtocol(input.model, input.language), input.region.endpoint(input.workspace), mapOf("Authorization" to "Bearer $usable")) {
                        checkNotNull(settings).saveBailian(input.key, SpeechChoice.Bailian(input.model, input.region, input.workspace, input.language))
                        funAsrDone(); funAsrOpen = false
                    }
                },
                onClearBailian = { region -> settings?.clearBailian(region); funAsrDone() },
            ) { funAsrOpen = false }
        }
        ui.sttCatalog != null -> SpeechInputPage(ui, actions, onBack, onOpenVoicePacks, onAsk)
        else -> SpeechModelContent(ui, probe, actions, onBack, doubaoConfigured, funAsrLast != null)
    }
}

/** Don’t sendStatus的Choose页,便于Test:顶Up一段Speak明,「Phone」「None」,Down面By provider分组单选。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpeechModelContent(
    ui: ModelSetupUi, probe: Map<String, String>, actions: SpeechPickActions, onBack: () -> Unit, doubaoConfigured: Boolean = false,
    funAsrConfigured: Boolean = false,
) {
    val c = VexiaZovexTheme.colors
    val system = ui.systemSpeech
    val choice = ui.speech
    // 没选过时有Phone就是In use它,所以「没选过」也把它标成选Medium
    // 记成不响应时不标选Medium;行仍可点,重New选它就清掉记号再试
    val systemSelected = system.usable && (choice == SpeechChoice.System || choice == SpeechChoice.Auto)
    Page(tr(R.string.role_speech), onBack) {
        PageIntro(tr(R.string.speech_hint))
        GroupCard {
            RadioRow(
                tr(R.string.speech_system), selected = systemSelected, enabled = system.available,
                onClick = { actions.pick(SpeechChoice.System) }, first = true,
                subtitle = tr(
                    when {
                        !system.available -> R.string.speech_system_none_note
                        !system.responsive -> R.string.speech_system_silent_note
                        system.onDevice -> R.string.speech_system_note
                        else -> R.string.speech_system_note_online
                    },
                ),
                trailing = {
                    when {
                        system.usable -> StatusPill(tr(R.string.speech_tag_ok), PillTone.Ok)
                        system.available -> StatusPill(tr(R.string.speech_tag_silent), PillTone.Neutral)
                        else -> StatusPill(tr(R.string.speech_tag_none), PillTone.Neutral)
                    }
                },
            )
            RadioRow(
                tr(R.string.models_off), selected = choice == SpeechChoice.Off, onClick = { actions.pick(SpeechChoice.Off) },
                note = tr(R.string.speech_off_note),
            )
        }
        LiveRows(choice, doubaoConfigured, funAsrConfigured, actions)
        SpeechOptions.groups(ui.providers).forEach { g ->
            val p = g.provider
            val testing = ui.speechTesting == p.id
            GroupLabel(ModelsCopy.providerName(p))
            // Typed in选Up的Model不在列表里,也补一行标成选Medium,让人看得出现In use的是哪个
            val picked = (choice as? SpeechChoice.Provider)
                ?.takeIf { it.providerId == p.id }?.model
            val rows = if (picked != null && picked !in g.models) g.models + picked else g.models
            GroupCard {
                rows.forEachIndexed { i, id ->
                    RadioRow(
                        id, selected = id == picked, onClick = { actions.pickModel(p.id, id) }, first = i == 0,
                        titleStyle = ModelIdStyle, enabled = ui.speechTesting == null,
                        trailing = { CapabilityTag(tr(R.string.speech_tag_speech)) },
                    )
                }
                // 列表里None的(列表不全", "or这家不给列表)Typed in
                Box(Modifier.testTag("speech-manual-${p.name}")) {
                    ManualModel(p, if (testing) ListState.Running else null, first = rows.isEmpty()) { actions.pickModel(p.id, it) }
                }
            }
            when {
                probe[p.id] != null -> {
                    // 列表长时原因落在屏幕外,点了像没反应:出来时滚到看得见
                    val why = probe.getValue(p.id)
                    val into = remember { BringIntoViewRequester() }
                    LaunchedEffect(why) { into.bringIntoView() }
                    FooterNote(why, Modifier.bringIntoViewRequester(into).testTag("speech-pick-failed"), color = c.bad)
                }
                testing && rows.isNotEmpty() -> FooterNote(ModelSetupCopy.TESTING, Modifier.testTag("speech-pick-running"))
            }
        }
        FooterNote(tr(R.string.speech_footer))
    }
}

/**
 * 「Live speech services」一组:豆Package和「Qwen real-time speech recognition」(Self-hostedServer", "百炼Beijing", "百炼Singapore三选一,在它的Settings页里分页)各一行。
 * 没Settings过时点行进Settings页;Settings过以后点Circle就用它(Fun-ASR 沿用Up次那种),Right边「Settings」进去Changeor删掉。
 * Credentials和ChatProviders分开存,不列Model", "不试转。
 */
@Composable
private fun LiveRows(choice: SpeechChoice, doubao: Boolean, funAsr: Boolean, actions: SpeechPickActions) {
    GroupLabel(tr(R.string.speech_doubao_group))
    GroupCard {
        val plan = (choice as? SpeechChoice.Doubao)?.resourceId ?: DoubaoProtocol.DURATION
        val doubaoSelected = doubao && choice is SpeechChoice.Doubao
        LiveServiceRow(
            tr(R.string.speech_doubao_model),
            if (doubaoSelected) tr(R.string.speech_doubao_configured, tr(planName(plan))) else tr(R.string.speech_doubao_note),
            selected = doubaoSelected, configured = doubao, first = true, tag = "speech-doubao-edit",
            onPick = { actions.pick(SpeechChoice.Doubao(plan)) }, onOpen = actions.openDoubao,
        )
        val using = when (choice) {
            is SpeechChoice.FunAsr -> funAsrTabName(FunAsrTab.Local) + " · " + FunAsrProtocol.hostOf(choice.url)
            is SpeechChoice.Bailian -> funAsrTabName(FunAsrTab.of(choice)) + " · " + choice.model
            else -> null
        }
        LiveServiceRow(
            tr(R.string.speech_funasr_service), using ?: tr(R.string.speech_funasr_choose_note),
            selected = using != null, configured = funAsr, first = false, tag = "speech-funasr-edit",
            onPick = actions.useFunAsr, onOpen = actions.openFunAsr,
        )
    }
}

private fun planName(resource: String): Int =
    if (resource == DoubaoProtocol.CONCURRENT) R.string.speech_doubao_concurrent else R.string.speech_doubao_duration

/**
 * Doubao streamingSpeech input的Settings页:填Credentials(New console的 API key,or旧版的 App ID + Access token)", "选Billing。
 * SaveOffline;已存的Credentials不回填,Input框也不进可Restore的Status。只ChangeBilling", "不重填Credentials时沿用已存的Credentials。
 */
@Composable
fun DoubaoSetupPage(choice: SpeechChoice, configured: Boolean, actions: SpeechPickActions, onBack: () -> Unit) {
    val c = VexiaZovexTheme.colors
    var legacy by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf(" ") }
    var appId by remember { mutableStateOf(" ") }
    var token by remember { mutableStateOf(" ") }
    var resource by remember { mutableStateOf((choice as? SpeechChoice.Doubao)?.resourceId ?: DoubaoProtocol.DURATION) }
    var failed by remember { mutableStateOf(false) }
    val credentials = DoubaoCredentials(if (legacy) " " else key.trim(), if (legacy) appId.trim() else " ", if (legacy) token.trim() else " ")
    val unchanged = key.isBlank() && appId.isBlank() && token.isBlank()
    Page(tr(R.string.speech_doubao_model), onBack) {
        PageIntro(tr(R.string.speech_doubao_setup_hint))
        GroupLabel(tr(R.string.speech_doubao_credentials))
        SegmentedControl(
            listOf(tr(R.string.speech_doubao_new), tr(R.string.speech_doubao_legacy)), if (legacy) 1 else 0,
            onSelect = { legacy = it == 1; key = " "; appId = " "; token = " " },
            Modifier.padding(bottom = 8.dp),
        )
        GroupCard {
            if (legacy) {
                InputRow("App ID", appId, { appId = it }, tr(R.string.speech_doubao_enter_app), first = true, labelWidth = 110.dp)
                InputRow("Access token", token, { token = it }, tr(R.string.speech_doubao_enter_key), secret = true, labelWidth = 110.dp)
            } else {
                InputRow("API key", key, { key = it }, tr(R.string.speech_doubao_enter_key), first = true, secret = true, labelWidth = 110.dp)
            }
        }
        GroupLabel(tr(R.string.speech_doubao_plan))
        GroupCard(note = tr(R.string.speech_doubao_privacy)) {
            RadioRow(
                tr(R.string.speech_doubao_duration), selected = resource == DoubaoProtocol.DURATION, first = true,
                onClick = { resource = DoubaoProtocol.DURATION }, note = tr(R.string.speech_doubao_duration_note),
            )
            RadioRow(
                tr(R.string.speech_doubao_concurrent), selected = resource == DoubaoProtocol.CONCURRENT,
                onClick = { resource = DoubaoProtocol.CONCURRENT }, note = tr(R.string.speech_doubao_concurrent_note),
            )
        }
        VexiaZovexButton(
            tr(R.string.speech_doubao_save),
            onClick = {
                failed = runCatching {
                    if (configured && unchanged) actions.useDoubao(resource)
                    else actions.saveDoubao(credentials.apiKey, credentials.appId, credentials.accessKey, resource)
                }.isFailure
                key = " "; appId = " "; token = " "
            },
            Modifier.fillMaxWidth().padding(top = 8.dp).testTag("speech-doubao-save"),
            enabled = credentials.valid || configured && unchanged,
        )
        if (failed) FooterNote(tr(R.string.speech_doubao_save_failed), Modifier.padding(top = 8.dp), color = c.bad)
        if (configured) {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                Text(
                    tr(R.string.speech_doubao_remove),
                    Modifier.clip(VexiaZovexShapes.Pill).clickable(onClick = actions.clearDoubao).padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("speech-doubao-remove"),
                    style = VexiaZovexType.Body, color = c.bad,
                )
            }
        }
    }
}
