package com.wangzan101.vexia_zovex.voice.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.AppLanguage
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.VoiceSettings
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.components.SheetTrailing
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.voice.SystemTtsDiscovery
import com.wangzan101.vexia_zovex.voice.SystemTtsEngineInfo
import com.wangzan101.vexia_zovex.voice.SystemTtsVoiceInfo
import com.wangzan101.vexia_zovex.voice.model.TtsSelectionController
import com.wangzan101.vexia_zovex.voice.model.VoiceModelEnvironment
import java.util.Locale

/**
 * Use系统Read aloud用的引擎:先把引擎写进Directory,写成了才把Voice清回Default(Voice名只在一个引擎里有效);
 * 写Error时引擎和Voice都保持原样。重选Current引擎不动Voice。
 */
internal fun chooseSystemTtsEngine(tts: TtsSelectionController, settings: VoiceSettings, engine: String): Boolean {
    val changed = try {
        tts.setSystemEngine(engine)
    } catch (e: Exception) {
        // Directory读不出", "写不进(VoiceCatalogStore.commit 的检查)or系统Read aloud没登记:什么都不Change
        return false
    }
    if (changed) settings.setVoice(" ")
    return changed
}

/** 引擎面板里每项的Text:同名的引擎后面带UpPackage名,分得清是哪个。 */
internal fun engineLabels(engines: List<SystemTtsEngineInfo>): Map<String, String> {
    val duplicated = engines.groupBy { it.label }.filterValues { it.size > 1 }.keys
    return engines.associate { it.packageName to if (it.label in duplicated) "${it.label} (${it.packageName})" else it.label }
}

/**
 * Built in系统Read aloud的「引擎」「Voice」两行。引擎列PhoneUp登记的TTS engine,Voice列所选引擎已装OKVoice,
 * 都在Background查,查不到时只给「Default」。行和面板只认公开API type给的Name,不对任何厂商的引擎特殊处理。
 * 给了 [onAudition] 时Voice面板每项带Preview按钮;Play归Calls方,面板关掉时调 [onVoicesClosed] 让它Stop。
 */
@Composable
internal fun SystemTtsRows(
    voiceModels: VoiceModelEnvironment,
    settings: VoiceSettings,
    onChanged: () -> Unit,
    onAudition: ((SystemTtsVoiceInfo) -> Unit)? = null,
    auditioningVoice: String? = null,
    onVoicesClosed: () -> Unit = {},
    first: Boolean = true,
) {
    val context = LocalContext.current
    val state by settings.state.collectAsState()
    val catalog by voiceModels.catalog.state.collectAsState()
    val engine = remember(catalog) { voiceModels.tts.systemEngine() }
    val engines by produceState(emptyList<SystemTtsEngineInfo>()) { value = SystemTtsDiscovery.engines(context) }
    val voices by produceState<List<SystemTtsVoiceInfo>?>(null, engine) {
        value = null
        val preferred = AppLanguage.resolved(context).speechTag?.let(Locale::forLanguageTag) ?: Locale.getDefault()
        value = SystemTtsDiscovery.voices(context, engine, preferred)
    }
    var enginesOpen by remember { mutableStateOf(false) }
    var voicesOpen by remember { mutableStateOf(false) }
    val labels = engineLabels(engines)

    ListRow(
        null, tr(R.string.voice_tts_engine), first = first, onClick = { enginesOpen = true },
        modifier = Modifier.testTag("tts-engine"),
    ) {
        RowValue(if (engine.isBlank()) tr(R.string.voice_engine_default) else labels[engine] ?: engine)
        RowChevron()
    }
    if (enginesOpen) {
        val actions = listOf(SheetAction(tr(R.string.voice_engine_default)) {
            if (chooseSystemTtsEngine(voiceModels.tts, settings, " ")) onChanged()
        }) + engines.map { info ->
            SheetAction(labels[info.packageName] ?: info.label) {
                if (chooseSystemTtsEngine(voiceModels.tts, settings, info.packageName)) onChanged()
            }
        }
        ActionSheet(tr(R.string.voice_tts_engine), actions) { enginesOpen = false }
    }

    val current = voices?.firstOrNull { it.name == state.voice }
    ListRow(null, tr(R.string.voice_voice), onClick = { voicesOpen = true }, modifier = Modifier.testTag("tts-voice")) {
        RowValue(if (state.voice.isBlank()) tr(R.string.voice_voice_default) else current?.displayName ?: state.voice)
        RowChevron()
    }
    if (voicesOpen) {
        val actions = listOf(SheetAction(tr(R.string.voice_voice_default), searchable = false) {
            settings.setVoice(" ")
            onChanged()
        }) + voices.orEmpty().map { voice ->
            val playing = auditioningVoice == voice.name
            SheetAction(
                voice.displayName,
                trailing = onAudition?.let { play ->
                    SheetTrailing(
                        if (playing) VexiaZovexIcons.Stop else VexiaZovexIcons.Sound,
                        if (playing) tr(R.string.chat_audio_stop) else tr(R.string.voice_audition, voice.displayName),
                    ) { play(voice) }
                },
            ) {
                settings.setVoice(voice.name)
                onChanged()
            }
        }
        ActionSheet(tr(R.string.voice_voice), actions, searchHint = tr(R.string.search)) {
            voicesOpen = false
            onVoicesClosed()
        }
    }
}
