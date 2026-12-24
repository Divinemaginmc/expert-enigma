package com.wangzan101.vexia_zovex.voice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.VoiceSettings
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.CapabilityTag
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.PageIntro
import com.wangzan101.vexia_zovex.ui.components.PillTone
import com.wangzan101.vexia_zovex.ui.components.RadioRow
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.components.SheetTrailing
import com.wangzan101.vexia_zovex.ui.components.StatusPill
import com.wangzan101.vexia_zovex.ui.components.TagTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.voice.VoicePlayer
import com.wangzan101.vexia_zovex.voice.model.ProviderVoiceOffers
import com.wangzan101.vexia_zovex.voice.model.adapters.SttHooks
import com.wangzan101.vexia_zovex.voice.model.SttSelection
import com.wangzan101.vexia_zovex.core.model.TtsCapabilities
import com.wangzan101.vexia_zovex.voice.model.VoiceAccountManager
import com.wangzan101.vexia_zovex.voice.model.CallEngine
import com.wangzan101.vexia_zovex.voice.model.VoiceCapability
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogSnapshot
import com.wangzan101.vexia_zovex.voice.model.VoiceModel
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import com.wangzan101.vexia_zovex.voice.model.VoiceModelProbe
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import com.wangzan101.vexia_zovex.voice.model.VoiceVoices
import com.wangzan101.vexia_zovex.core.model.TtsRequest
import com.wangzan101.vexia_zovex.calls.ui.callModeLine
import com.wangzan101.vexia_zovex.calls.ui.listenUnusableForCalls
import com.wangzan101.vexia_zovex.settings.ui.models.ModelIdStyle
import com.wangzan101.vexia_zovex.settings.ui.models.Page
import com.wangzan101.vexia_zovex.settings.ui.models.listed
import com.wangzan101.vexia_zovex.settings.ui.models.pick
import com.wangzan101.vexia_zovex.settings.ui.models.use

/** Catalog state, probes and account actions shared by the voice pages; one per page, players stop with it. */
@Composable
internal fun rememberVoiceCatalogViewModel(voiceModels: VoiceModelEnvironment): VoiceCatalogViewModel {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { VoicePlayer(context) }
    val viewModel = remember(voiceModels) {
        val manager = VoiceAccountManager(voiceModels.catalog, requireNotNull(voiceModels.credentialStore))
        val probe = VoiceModelProbe(
            environment = voiceModels,
            startStt = { ref -> voiceModels.stt.start(context, ref, null, SttHooks()) },
            synthesize = { ref, request ->
                voiceModels.tts.createTts(context, ref, TtsCapabilities()).synthesize(request)
            },
            connectRealtime = { ref ->
                val controller = voiceModels.realtime
                controller.provider(ref).connect(controller.profile(ref), controller.credentials(ref), " ", false).close()
            },
        )
        VoiceCatalogViewModel(
            environment = voiceModels,
            manager = manager,
            probe = probe,
            scope = scope,
            playAudio = { bytes, mime -> player.play(bytes, mime) },
            playAudioWithStatus = { bytes, mime, onStarted -> player.playAndAwait(bytes, mime, onStarted) },
            onStopAudio = { player.stop() },
        )
    }
    DisposableEffect(viewModel) { onDispose { viewModel.stopAllProbes() } }
    return viewModel
}

/**
 * New codeRead aloudModel。Voice跟着回到NewModel自己的Default:Previous matchModel的Voice名对NewModel多半不存在,带过去只会合成Error。
 * Phone里选Read aloudModel也是这样(见 [com.wangzan101.vexia_zovex.voice.model.VoiceCatalogStore.setPhoneVoice] 的Calls处)。
 * 先写Model", "写成了才清Voice(和Use系统Read aloud引擎的 [chooseSystemTtsEngine] 同一个顺序)。
 * 重选Current这个Model不动Voice。旧Settings还没迁进Directory时(迁移Failed)也不动:那时Read aloud用的还是旧Choose里记的Voice,
 * 这里的Choose对它不起作用。
 */
internal fun selectReadAloud(voiceModels: VoiceModelEnvironment, settings: VoiceSettings, ref: VoiceModelRef) {
    val switching = voiceModels.tts.migrated && voiceModels.tts.current() != ref
    // 先Change model,写成了才清Voice:Directory写Error(抛出)时Model和Voice都保持原样
    voiceModels.tts.select(ref)
    if (switching) settings.setVoice(" ")
}

/** Writes a chat-account offer into the catalog the first time it is picked or tested. */
internal fun VoiceCatalogViewModel.ensureInCatalog(choice: VoiceOption): VoiceModelRef {
    val provider = choice.provider ?: return choice.ref
    val offer = choice.offer ?: return choice.ref
    return ProviderVoiceOffers.adopt(catalog, provider, offer, choice.ref.capability)
}

/** Runs the capability's own test: a real sentence for speech input, a played sample for reading, a connection for calls. */
internal fun VoiceCatalogViewModel.tryChoice(choice: VoiceOption, sample: String, ttsRequest: TtsRequest = TtsRequest(sample)) {
    val ref = ensureInCatalog(choice)
    when (ref.capability) {
        VoiceCapability.STT -> verifyStt(ref)
        VoiceCapability.TTS -> verifyTts(ref, ttsRequest)
        VoiceCapability.REALTIME -> verifyRealtime(ref)
    }
}

@Composable
internal fun voiceSourceLabel(source: VoiceSource): String = when (source) {
    VoiceSource.Device -> stringResource(R.string.voice_source_device)
    VoiceSource.OnDevice -> stringResource(R.string.voice_engine_on_device)
    is VoiceSource.ChatAccount -> stringResource(R.string.voice_source_account, source.name)
    is VoiceSource.Service -> stringResource(R.string.voice_source_service, source.name)
}

@Composable
private fun voiceTraitLabel(trait: VoiceTrait): String = stringResource(
    when (trait) {
        VoiceTrait.Live -> R.string.voice_trait_live
        VoiceTrait.AfterSpeech -> R.string.voice_trait_after
        VoiceTrait.Free -> R.string.voice_trait_free
        VoiceTrait.StreamingRead -> R.string.voice_trait_streaming_read
        VoiceTrait.WholeRead -> R.string.voice_trait_whole_read
        VoiceTrait.Interruptible -> R.string.voice_trait_interruptible
        VoiceTrait.PhoneOnly -> R.string.voice_trait_phone_only
    },
)

/**
 * The options card every use page shares: name, where it comes from, what it is like, and a test right beside it.
 * Picking never leaves the page, so the user can test what they just chose.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoiceOptionList(
    choices: List<VoiceOption>,
    selected: VoiceModelRef?,
    testLabel: String,
    viewModel: VoiceCatalogViewModel,
    onPick: (VoiceOption) -> Unit,
    onTest: (VoiceOption) -> Unit,
    pickable: (VoiceOption) -> Boolean = { true },
    extraTop: (@Composable () -> Unit)? = null,
    /** NameDown面额外的一个提醒标签(比如本机Voice packs的「Needs download」);null 是None。 */
    badge: (VoiceOption) -> String? = { null },
) {
    val probes by viewModel.probes.collectAsState()
    val transcripts by viewModel.transcripts.collectAsState()
    val c = VexiaZovexTheme.colors
    GroupCard {
        extraTop?.invoke()
        choices.forEachIndexed { index, choice ->
            val fp = if (choice.offer == null) viewModel.probeFingerprint(choice.ref) else null
            val probe = fp?.let { probes[it] } ?: VoiceProbeUi.Idle
            val transcript = fp?.let { transcripts[it] }.orEmpty()
            RadioRow(
                voiceModelDisplayName(choice.model),
                selected = choice.ref == selected,
                enabled = pickable(choice),
                onClick = { onPick(choice) },
                subtitle = voiceSourceLabel(choice.source),
                first = index == 0 && extraTop == null,
                titleStyle = ModelIdStyle,
                modifier = Modifier.testTag("voice-choice-${choice.ref.serviceId}-${choice.ref.modelId}"),
                below = {
                    Column {
                        val note = badge(choice)
                        if (choice.traits.isNotEmpty() || note != null) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                note?.let { StatusPill(it, PillTone.Warn, Modifier.testTag("voice-badge-${choice.ref.serviceId}-${choice.ref.modelId}")) }
                                choice.traits.forEach { trait ->
                                    CapabilityTag(voiceTraitLabel(trait), if (trait == VoiceTrait.Live || trait == VoiceTrait.StreamingRead || trait == VoiceTrait.Interruptible) TagTone.Accent else TagTone.Neutral)
                                }
                            }
                        }
                        when (probe) {
                            VoiceProbeUi.Idle -> if (choice.verified) Text(stringResource(R.string.voice_catalog_verified), Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = c.ok)
                            VoiceProbeUi.Running -> Text(stringResource(R.string.voice_catalog_testing), Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = c.ink3)
                            is VoiceProbeUi.Listening -> SttListeningPanel(probe) { viewModel.finishStt(choice.ref) }
                            VoiceProbeUi.Playing -> Text(stringResource(R.string.voice_playing), Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = c.ink2)
                            is VoiceProbeUi.Failed -> Text(voiceErrorText(probe.error), Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = c.bad)
                            VoiceProbeUi.Verified -> {
                                val label = if (transcript.isNotBlank()) "${stringResource(R.string.voice_catalog_verified)} · “$transcript”"
                                else stringResource(R.string.voice_catalog_verified)
                                Text(label, Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = c.ok)
                            }
                        }
                    }
                },
                trailing = {
                    VexiaZovexButton(
                        if (probe.isActive) stringResource(R.string.chat_audio_stop) else testLabel,
                        onClick = { if (probe.isActive) viewModel.stopProbe(choice.ref) else onTest(choice) },
                        kind = if (probe.isActive) ButtonKind.Secondary else ButtonKind.Tonal,
                        size = ButtonSize.Small,
                        modifier = Modifier.testTag("voice-try-${choice.ref.serviceId}-${choice.ref.modelId}"),
                    )
                },
            )
        }
    }
}

/** Say a sentence时:正Listening的波形和Listen到的字,Text after you finish的Model带「Done」;转写Medium只写一句「正在试…」。 */
@Composable
internal fun SttListeningPanel(probe: VoiceProbeUi.Listening, onFinish: () -> Unit) {
    val c = VexiaZovexTheme.colors
    if (probe.converting) {
        Text(stringResource(R.string.voice_catalog_testing), Modifier.padding(top = 4.dp), style = VexiaZovexType.Hint, color = c.ink3)
        return
    }
    Row(
        Modifier
            .padding(top = 6.dp)
            .background(c.fill, VexiaZovexShapes.Button)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            VoiceWave(probe.level, flat = false, reduceMotion = VexiaZovexTheme.reduceMotion, color = c.accent)
            Text(probe.transcript.ifBlank { stringResource(R.string.voice_catalog_listening) }, style = VexiaZovexType.Hint, color = c.ink2)
        }
        if (probe.canFinish) {
            VexiaZovexButton(stringResource(R.string.voice_result_done), onClick = onFinish, kind = ButtonKind.Primary, size = ButtonSize.Small)
        }
    }
}

/**
 * A list of voices in a bottom sheet; the saved one is listed even when it is not a known voice. The last row takes
 * any voice id (a cloned voice, one newer than the list), so the list never limits what can be used. The first row goes
 * back to the service's default voice. With [onAudition] each voice gets a listen button; the caller owns playback and
 * stops it when the sheet goes away.
 */
@Composable
internal fun VoicePickerSheet(
    voices: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    model: VoiceModel? = null,
    onAudition: ((String) -> Unit)? = null,
    auditioningVoice: String? = null,
) {
    var typing by remember { mutableStateOf(false) }
    if (typing) {
        TextEntryDialog(
            title = stringResource(R.string.voice_enter_voice_id), label = stringResource(R.string.voice_voice_id),
            onDismiss = onDismiss, onConfirm = { onPick(it); onDismiss() }, tag = "voice-id-input",
        )
        return
    }
    val actions = listOf(SheetAction(stringResource(R.string.voice_voice_default), searchable = false) { onPick(" ") }) +
        voices.filter { it.isNotBlank() }.map { voice ->
            val label = VoiceVoices.label(model, voice)
            val playing = auditioningVoice == voice
            SheetAction(
                label,
                trailing = onAudition?.let { play ->
                    SheetTrailing(
                        if (playing) VexiaZovexIcons.Stop else VexiaZovexIcons.Sound,
                        if (playing) stringResource(R.string.chat_audio_stop) else stringResource(R.string.voice_audition, label),
                    ) { play(voice) }
                },
            ) {
                onPick(voice)
            }
        } +
        SheetAction(stringResource(R.string.voice_enter_voice_id), VexiaZovexIcons.Edit, searchable = false) { typing = true }
    // 选「手动Input」时面板会顺手关掉,这里拦Down,让Input框接着出来
    ActionSheet(stringResource(R.string.voice_voice), actions, searchHint = stringResource(R.string.search)) { if (!typing) onDismiss() }
}

/**
 * 试转Error时给User看的一句:本机Voice packs的ErrorUse成该怎么办(没装是「Needs download」,Files坏了是「已损坏,请Download again」,其余是「请Retry」),
 * 不露英文的原因;别的照旧是Providers的原话。
 */
@Composable
internal fun voiceErrorText(error: VoiceModelError): String = when (error) {
    is VoiceModelError.PackMissing -> stringResource(R.string.voice_pack_needs_download)
    is VoiceModelError.OnDeviceFailed -> stringResource(onDeviceFailureText(error))
    is VoiceModelError.NoSpeechDetected -> stringResource(R.string.voice_catalog_no_speech)
    else -> error.detail
}

/** Shown under each use page: where to connect more services. */
@Composable
internal fun VoiceMoreServices(onOpenServices: () -> Unit) {
    GroupLabel(stringResource(R.string.voice_more_label))
    GroupCard {
        ListRow(VexiaZovexIcons.Plus, stringResource(R.string.voice_more_services), first = true, onClick = onOpenServices) { RowChevron() }
    }
}

/** The model a reference points to, or null when it no longer resolves. */
internal fun VoiceCatalogSnapshot.modelOf(ref: VoiceModelRef?): VoiceModel? =
    ref?.let { r -> models.firstOrNull { it.serviceId == r.serviceId && it.id == r.modelId } }

/** The display name of a selected model, or null when the reference no longer resolves. */
@Composable
internal fun VoiceCatalogSnapshot.nameOf(ref: VoiceModelRef?): String? = modelOf(ref)?.let { voiceModelDisplayName(it) }

/**
 * The single 「Voice」 group on the models page: three uses, each saying who does it now, plus the accounts row.
 * A use that cannot work yet says so and leads to its page instead of being greyed out.
 */
@Composable
internal fun VoiceHubSection(
    snapshot: VoiceCatalogSnapshot,
    providers: List<Provider>,
    readAloudOn: Boolean,
    onStt: () -> Unit,
    onTts: () -> Unit,
    onCallMode: () -> Unit,
) {
    val selections = snapshot.selections
    val sttLine = when (val stt = selections.stt) {
        SttSelection.Off -> stringResource(R.string.voice_hub_off)
        SttSelection.Auto -> stringResource(R.string.voice_source_device)
        is SttSelection.Model -> snapshot.nameOf(stt.ref) ?: stringResource(R.string.voice_hub_none)
    }
    val ttsName = snapshot.nameOf(selections.tts)
    val realtimeName = snapshot.nameOf(selections.realtime)
    // Voice的Account(Voice services)和OtherProviders一起在「Providers」里管,这里只选Roles
    GroupLabel(stringResource(R.string.voice_hub_group))
    GroupCard(Modifier.testTag("voice-hub"), note = stringResource(R.string.voice_hub_footer)) {
        ListRow(VexiaZovexIcons.Mic, stringResource(R.string.voice_hub_stt), sttLine, first = true, onClick = onStt,
            modifier = Modifier.testTag("voice-hub-stt")) { RowChevron() }
        ListRow(VexiaZovexIcons.Sound, stringResource(R.string.voice_hub_tts),
            if (readAloudOn) ttsName ?: stringResource(R.string.voice_hub_none) else stringResource(R.string.voice_hub_off),
            onClick = onTts, modifier = Modifier.testTag("voice-hub-tts")) { RowChevron() }
        val engine = selections.resolvedEngine
        val needsSetup = when (engine) {
            CallEngine.Standard -> selections.listenUnusableForCalls() || selections.tts == null
            CallEngine.Realtime -> realtimeName == null
        }
        ListRow(VexiaZovexIcons.Handset, stringResource(R.string.voice_hub_call_mode), callModeLine(snapshot, engine),
            onClick = onCallMode, modifier = Modifier.testTag("voice-hub-call-mode")) {
            if (needsSetup) StatusPill(stringResource(R.string.voice_hub_setup), PillTone.Warn)
            RowChevron()
        }
    }
}

/**
 * 「Voice call」: the realtime model in-app voice calls use, which AI phone calls follow unless they pick their own.
 * The voice comes from the model's own list.
 */
@Composable
fun RealtimeVoiceScreen(store: ProviderStore, onBack: () -> Unit, onOpenCalls: () -> Unit, onOpenServices: () -> Unit) {
    val context = LocalContext.current
    val voiceModels = remember { VoiceModelEnvironment.get(context) }
    val viewModel = rememberVoiceCatalogViewModel(voiceModels)
    val snapshot by voiceModels.catalog.state.collectAsState()
    val providers by store.providers.collectAsState()
    val choices = voiceOptions(VoiceCapability.REALTIME, snapshot, providers)
    val selected = snapshot.selections.realtime
    val selectedModel = snapshot.modelOf(selected)
    var voicesOpen by rememberSaveable { mutableStateOf(false) }
    val c = VexiaZovexTheme.colors
    Page(stringResource(R.string.voice_hub_realtime), onBack) {
        PageIntro(stringResource(R.string.realtime_lead))
        if (selected == null) {
            GroupCard {
                ListRow(null, stringResource(R.string.realtime_empty), subtitle = stringResource(R.string.realtime_empty_note), first = true)
            }
        }
        if (choices.isEmpty()) {
            FooterNote(stringResource(R.string.realtime_none_available), Modifier.padding(top = 8.dp))
        } else {
            GroupLabel(stringResource(R.string.voice_choices_label))
            VoiceOptionList(
                choices, selected, stringResource(R.string.voice_try_realtime), viewModel,
                onPick = { choice -> voiceModels.realtime.select(viewModel.ensureInCatalog(choice)) },
                onTest = { choice -> viewModel.tryChoice(choice, " ") },
                // Apply内Voice call只接得住可打断的双向协议;只能打Phone的Model留在列表里Speak明,选它去 AI Make calls那页
                pickable = { VoiceTrait.PhoneOnly !in it.traits },
            )
        }
        val binding = selectedModel?.realtime
        if (selectedModel != null && binding != null) {
            GroupLabel(stringResource(R.string.voice_settings_of, voiceModelDisplayName(selectedModel)))
            GroupCard {
                val speaker = binding.speaker
                ListRow(null, stringResource(R.string.voice_voice), first = true, onClick = { voicesOpen = true },
                    modifier = Modifier.testTag("realtime-voice")) {
                    RowValue(if (speaker.isBlank()) stringResource(R.string.voice_voice_default) else VoiceVoices.label(speaker))
                    RowChevron()
                }
            }
            if (voicesOpen) {
                VoicePickerSheet(
                    VoiceVoices.withCurrent(VoiceVoices.realtime(binding.protocol), binding.speaker),
                    onPick = { voice -> voiceModels.catalog.upsertModel(selectedModel.copy(realtime = binding.copy(speaker = voice))) },
                    onDismiss = { voicesOpen = false },
                )
            }
        }
        GroupLabel(stringResource(R.string.realtime_also_used))
        GroupCard {
            val own = snapshot.selections.callRealtime
            ListRow(
                VexiaZovexIcons.Phone, stringResource(R.string.calls_title),
                if (own == null) stringResource(R.string.realtime_calls_follow)
                else stringResource(R.string.realtime_calls_own, snapshot.nameOf(own) ?: own.modelId),
                first = true, onClick = onOpenCalls,
            ) { RowChevron() }
        }
        VoiceMoreServices(onOpenServices)
        FooterNote(stringResource(R.string.realtime_footer))
    }
}
