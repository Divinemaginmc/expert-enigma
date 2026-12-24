package com.wangzan101.vexia_zovex.voice.ui

import androidx.compose.foundation.clickable
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.InputRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.PageIntro
import com.wangzan101.vexia_zovex.ui.components.PillTone
import com.wangzan101.vexia_zovex.ui.components.RadioRow
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.SegmentedControl
import com.wangzan101.vexia_zovex.ui.components.SelectChip
import com.wangzan101.vexia_zovex.ui.components.StatusPill
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.voice.AsrLanguage
import com.wangzan101.vexia_zovex.voice.BailianProtocol
import com.wangzan101.vexia_zovex.voice.BailianRegion
import com.wangzan101.vexia_zovex.voice.FunAsrProtocol
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.settings.ui.models.ModelIdStyle
import com.wangzan101.vexia_zovex.settings.ui.models.Page
import com.wangzan101.vexia_zovex.settings.ui.models.listed

/** Settings页试连的Status:[testing] 时按钮转圈不可点,[error] 是没通的原因。 */
data class LiveProbeUi(val testing: Boolean = false, val error: String? = null)

/**
 * 「Live speech services」里的一行:没Settings过时点它进Settings页;Settings过以后点Circle就用它,Right边「Settings」进去Change。
 * 豆Package", "Self-hosted Fun-ASR", "百炼都长这样。
 */
@Composable
internal fun LiveServiceRow(
    title: String, subtitle: String, selected: Boolean, configured: Boolean, first: Boolean, tag: String,
    onPick: () -> Unit, onOpen: () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    RadioRow(
        title, selected = selected, first = first,
        onClick = { if (configured) onPick() else onOpen() },
        subtitle = subtitle,
        trailing = {
            if (configured) {
                Row(
                    Modifier.clip(VexiaZovexShapes.Pill).clickable(onClick = onOpen).padding(start = 8.dp, top = 6.dp, bottom = 6.dp).testTag(tag),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr(R.string.speech_doubao_edit), style = VexiaZovexType.Value, color = c.ink2)
                    RowChevron()
                }
            } else {
                StatusPill(tr(R.string.settings_not_set), PillTone.Neutral)
                RowChevron()
            }
        },
    )
}

/** 「Qwen real-time speech recognition」Settings页Up的三个分页:Self-hostedServer,百炼Beijing,百炼Singapore。 */
enum class FunAsrTab { Local, Beijing, Singapore;
    val region: BailianRegion? get() = when (this) { Local -> null; Beijing -> BailianRegion.Beijing; Singapore -> BailianRegion.Singapore }

    companion object {
        /** Open时先停在正In use(orUp次用)的那种。 */
        fun of(choice: SpeechChoice?): FunAsrTab = when (choice) {
            is SpeechChoice.Bailian -> if (choice.region == BailianRegion.Singapore) Singapore else Beijing
            else -> Local
        }
    }
}

/** 分页标签和行Up的Speak法:「Self-hosted」「百炼·Beijing」「百炼·Singapore」。 */
internal fun funAsrTabName(tab: FunAsrTab): String = when (tab) {
    FunAsrTab.Local -> tr(R.string.speech_funasr_tab_local)
    FunAsrTab.Beijing -> tr(R.string.speech_bailian_tab, tr(R.string.speech_bailian_beijing))
    FunAsrTab.Singapore -> tr(R.string.speech_bailian_tab, tr(R.string.speech_bailian_singapore))
}

/** Settings页每个分页的已存Content:Self-hostedServer的Address,各Region有None存 Key", "Up次的Model和Workspace ID。 */
data class FunAsrSaved(
    val url: String? = null,
    val keys: Set<BailianRegion> = emptySet(),
    val models: Map<BailianRegion, String> = emptyMap(),
    val workspaces: Map<BailianRegion, String> = emptyMap(),
    val localLanguage: AsrLanguage = AsrLanguage.Auto,
    val languages: Map<BailianRegion, AsrLanguage> = emptyMap(),
)

/** 百炼分页「Connect and use」交Up来的:Key 为空表示沿用已存的;[workspace] 已规范,空串用通用接入点。 */
data class BailianInput(val key: String, val model: String, val region: BailianRegion, val workspace: String, val language: AsrLanguage = AsrLanguage.Auto)

/** Recognition language的Speak法。 */
internal fun asrLanguageName(language: AsrLanguage): String = tr(
    when (language) {
        AsrLanguage.Auto -> R.string.speech_asr_language_auto
        AsrLanguage.Chinese -> R.string.speech_asr_language_zh
        AsrLanguage.English -> R.string.speech_asr_language_en
        AsrLanguage.Japanese -> R.string.speech_asr_language_ja
        AsrLanguage.Cantonese -> R.string.speech_asr_language_yue
        AsrLanguage.Korean -> R.string.speech_asr_language_ko
    },
)

/** 「Recognition language」一组:一排可选的胶囊,DefaultAutomatic。 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LanguagePicker(selected: AsrLanguage, onSelect: (AsrLanguage) -> Unit) {
    GroupLabel(tr(R.string.speech_asr_language))
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().testTag("speech-asr-language"),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        AsrLanguage.entries.forEach { l -> SelectChip(asrLanguageName(l), l == selected, { onSelect(l) }) }
    }
}

/** 「Recognition language」一行:点开单选,和Settings里别的「只认几档」的项同一种How-tos。 */
@Composable
internal fun AsrLanguageRow(selected: AsrLanguage, onSelect: (AsrLanguage) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val title = tr(R.string.speech_asr_language)
    ListRow(null, title, onClick = { picking = true }, modifier = Modifier.testTag("asr-language-row")) {
        RowValue(asrLanguageName(selected))
        RowChevron()
    }
    if (picking) {
        ActionSheet(
            title = title,
            actions = AsrLanguage.entries.map { l ->
                SheetAction(asrLanguageName(l), icon = if (l == selected) VexiaZovexIcons.Check else null) { onSelect(l) }
            },
            onDismiss = { picking = false },
        )
    }
}

/**
 * 「Qwen real-time speech recognition」的Settings页:顶Up三个分页并排——Self-hosted", "百炼·Beijing", "百炼·Singapore,各管各的Settings。
 * Self-hosted:填ServerAddress(只写「主机:Port」时按 ws", "DefaultPort补全)。百炼:API key(各Region一份,已存的不回填,留空沿用)和Model。
 * 「Connect and use」先连一次走一遍开场(不送Audio),通了才存Down并选用。
 */
@Composable
fun FunAsrSetupPage(
    start: FunAsrTab, saved: FunAsrSaved, probe: LiveProbeUi,
    onTab: () -> Unit,
    onSaveLocal: (url: String, language: AsrLanguage) -> Unit,
    onSaveBailian: (BailianInput) -> Unit,
    onClearBailian: (BailianRegion) -> Unit,
    onBack: () -> Unit,
) {
    var tab by remember { mutableStateOf(start) }
    Page(tr(R.string.speech_funasr_service), onBack) {
        SegmentedControl(
            FunAsrTab.entries.map(::funAsrTabName), tab.ordinal,
            onSelect = { tab = FunAsrTab.entries[it]; onTab() },
            Modifier.padding(top = 4.dp, bottom = 8.dp).testTag("speech-funasr-tabs"),
        )
        when (val region = tab.region) {
            null -> LocalFunAsr(saved.url, saved.localLanguage, probe, onSaveLocal)
            // UseRegion时整块重建,Input框不把一个Region的字带到另一个
            else -> androidx.compose.runtime.key(region) {
                BailianFunAsr(
                    region, region in saved.keys, saved.models[region] ?: BailianProtocol.DEFAULT_MODEL, saved.workspaces[region].orEmpty(),
                    saved.languages[region] ?: AsrLanguage.Auto,
                    probe, onSaveBailian, onClearBailian,
                )
            }
        }
    }
}

@Composable
private fun LocalFunAsr(savedUrl: String?, savedLanguage: AsrLanguage, probe: LiveProbeUi, onSave: (String, AsrLanguage) -> Unit) {
    val c = VexiaZovexTheme.colors
    var address by remember { mutableStateOf(savedUrl.orEmpty()) }
    var language by remember { mutableStateOf(savedLanguage) }
    val url = FunAsrProtocol.normalize(address)
    PageIntro(tr(R.string.speech_funasr_setup_hint))
    // 两种Model各怎么部署写在仓库文档里;None能Open web page的Apply时 openUri 会抛错,这时什么都不做
    val context = androidx.compose.ui.platform.LocalContext.current
    Text(
        tr(R.string.speech_funasr_deploy_guide),
        Modifier.clip(VexiaZovexShapes.Pill).clickable { runCatching { com.wangzan101.vexia_zovex.ui.openInBrowser(context, FunAsrProtocol.DEPLOY_GUIDE) } }
            .padding(vertical = 6.dp).testTag("speech-funasr-guide"),
        style = VexiaZovexType.Body, color = c.ink,
    )
    GroupLabel(tr(R.string.speech_funasr_server))
    val serverNote = when {
        address.isNotBlank() && url == null -> tr(R.string.speech_funasr_invalid)
        url != null && url != address.trim() -> url
        else -> null
    }
    GroupCard(
        note = serverNote,
        noteColor = if (address.isNotBlank() && url == null) c.bad else Color.Unspecified,
    ) {
        InputRow(
            tr(R.string.speech_funasr_address), address, { address = it }, tr(R.string.speech_funasr_enter_address),
            first = true, keyboard = KeyboardType.Uri, labelWidth = 84.dp, modifier = Modifier.testTag("speech-funasr-address"),
        )
    }
    LanguagePicker(language) { language = it }
    FooterNote(tr(R.string.speech_funasr_privacy), Modifier.padding(top = 8.dp))
    VexiaZovexButton(
        tr(if (probe.testing) R.string.speech_live_testing else R.string.speech_live_save),
        onClick = { url?.let { onSave(it, language) } },
        Modifier.fillMaxWidth().padding(top = 8.dp).testTag("speech-funasr-save"),
        enabled = url != null && !probe.testing,
    )
    probe.error?.let { FooterNote(it, Modifier.padding(top = 8.dp).testTag("speech-live-failed"), color = c.bad) }
}

@Composable
private fun BailianFunAsr(
    region: BailianRegion, configured: Boolean, savedModel: String, savedWorkspace: String, savedLanguage: AsrLanguage, probe: LiveProbeUi,
    onSave: (BailianInput) -> Unit, onClear: (BailianRegion) -> Unit,
) {
    val c = VexiaZovexTheme.colors
    var key by remember { mutableStateOf(" ") }
    var model by remember { mutableStateOf(savedModel) }
    var workspaceText by remember { mutableStateOf(savedWorkspace) }
    var language by remember { mutableStateOf(savedLanguage) }
    val workspace = BailianProtocol.workspace(workspaceText)
    val modelOk = BailianProtocol.validModel(model)
    PageIntro(tr(R.string.speech_bailian_setup_hint))
    GroupLabel(tr(R.string.speech_doubao_credentials))
    val bailianNote = when {
        workspace == null -> tr(R.string.speech_bailian_workspace_invalid)
        workspace.isEmpty() -> tr(R.string.speech_bailian_workspace_note)
        else -> region.endpoint(workspace).removeSuffix("/api-ws/v1/inference")
    }
    GroupCard(note = bailianNote, noteColor = if (workspace == null) c.bad else Color.Unspecified) {
        InputRow(
            "API key", key, { key = it },
            tr(if (configured) R.string.speech_bailian_keep_key else R.string.speech_bailian_enter_key),
            first = true, secret = true, labelWidth = 116.dp, modifier = Modifier.testTag("speech-bailian-key"),
        )
        InputRow(
            tr(R.string.speech_bailian_workspace), workspaceText, { workspaceText = it }, tr(R.string.speech_bailian_workspace_hint),
            labelWidth = 116.dp, modifier = Modifier.testTag("speech-bailian-workspace"),
        )
    }
    GroupLabel(tr(R.string.speech_bailian_model_label))
    GroupCard {
        val listed = BailianProtocol.MODELS
        listed.forEachIndexed { i, id ->
            RadioRow(id, selected = model == id, first = i == 0, onClick = { model = id }, titleStyle = ModelIdStyle)
        }
        InputRow(
            tr(R.string.speech_bailian_other_model), if (model in listed) " " else model,
            { model = it.trim().ifEmpty { BailianProtocol.DEFAULT_MODEL } }, BailianProtocol.DEFAULT_MODEL, labelWidth = 116.dp,
        )
    }
    LanguagePicker(language) { language = it }
    FooterNote(tr(R.string.speech_bailian_privacy), Modifier.padding(top = 8.dp))
    VexiaZovexButton(
        tr(if (probe.testing) R.string.speech_live_testing else R.string.speech_live_save),
        onClick = { workspace?.let { onSave(BailianInput(key.trim(), model.trim(), region, it, language)) }; key = " " },
        Modifier.fillMaxWidth().padding(top = 8.dp).testTag("speech-bailian-save"),
        enabled = !probe.testing && modelOk && workspace != null && (key.isNotBlank() || configured),
    )
    probe.error?.let { FooterNote(it, Modifier.padding(top = 8.dp).testTag("speech-live-failed"), color = c.bad) }
    if (configured) {
        Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                tr(R.string.speech_bailian_remove),
                Modifier.clip(VexiaZovexShapes.Pill).clickable(onClick = { onClear(region) }).padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("speech-bailian-remove"),
                style = VexiaZovexType.Body, color = c.bad,
            )
        }
    }
}
