package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.settings.ModelContextSettings
import com.wangzan101.vexia_zovex.settings.RoleChoice
import com.wangzan101.vexia_zovex.settings.VoiceChoice
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.Hairline
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/**
 * Up手时的Providers一组。No providers yet:「Add provider」Directory直接摊在这里,点一家进它的填 Key 页;
 * 接OK以后:每家一行(写明在给哪些Roles干活),加「Add provider」(OpenDirectory)。
 */
@Composable
internal fun ProvidersSection(ui: ModelSetupUi, actions: ModelSetupActions) {
    val c = VexiaZovexTheme.colors
    if (ui.providers.isEmpty()) {
        actions.directory?.let { VendorDirectoryContent(AddedVendors(ui.providers, null, null), VendorFilter.All, it) }
        return
    }
    GroupCard {
        ui.providers.forEachIndexed { i, p ->
            val line = if (ui.signedOut(p)) ModelsCopy.CHATGPT_SIGNED_OUT else ModelsCopy.providerLine(p, ui)
            // 有用着却没试Pass的Model", "orSkippedTest存Down且已经In use:这一行就提醒「没TestPass」
            val warning = ModelsCopy.UNVERIFIED.takeIf {
                ui.unverified(p).isNotEmpty() || (ui.untested(p) && ui.rolesOf(p).isNotEmpty())
            }
            ProviderRow(p, line, first = i == 0, warning = warning) { actions.openProvider(p.id) }
        }
        ListRow(
            VexiaZovexIcons.Plus, ModelsCopy.ADD_PROVIDER, titleColor = c.ink, tone = TileTone.Accent,
            onClick = { actions.openDirectory(VendorFilter.Chat) }, modifier = Modifier.testTag("vendor-add"),
        )
    }
    ProbeNote(ui, actions)
    FooterNote(ModelsCopy.KEY_NOTE)
}

/** 存DownProviders时的Speak明;Recommended的Model没试Pass", "None yetMain model时,给「Choose main model」(选的时候先试Calls)。 */
@Composable
internal fun ProbeNote(ui: ModelSetupUi, actions: ModelSetupActions) {
    val c = VexiaZovexTheme.colors
    // 首次Up手:Providers一存Down,摊开的表单就Collapse了,Recommended的Model还在试Calls,这里接着Speak一声
    if (ui.form.test == ListState.Running && !ui.formOpen && ui.providers.isNotEmpty()) {
        FooterNote(ModelSetupCopy.TESTING, Modifier.testTag("setup-probe-running"))
    }
    ui.probeNote?.let { FooterNote(it, Modifier.testTag("setup-probe-note"), color = c.warn) }
    // 刚存Down的那家一个Model都没试Pass:直接去Choose main model(选的时候先试Calls)
    if (ui.pickToProbe != null && !ui.roles.hasMain) {
        Text(
            ModelSetupCopy.PICK_MAIN,
            Modifier.padding(start = 16.dp, bottom = 12.dp).clickable { actions.pickRole(ModelRole.Main) }.testTag("setup-pick-main").padding(vertical = 4.dp),
            style = VexiaZovexType.Label, color = c.ink,
        )
    }
}

/** Model页Up列出来的Roles:Main model", "Vision model。Light model不设也照常工作(跟Main model),收在「Advanced settings」里。 */
internal val PAGE_ROLES = listOf(ModelRole.Main, ModelRole.Vision)

/** Conversations和Voice model共用一组Roles卡。Thinking effort", "Context这些调法在「Advanced settings」([AdvancedModelsContent])。 */
@Composable
internal fun RolesSection(ui: ModelSetupUi, onPick: (ModelRole) -> Unit,
    onVoice: (() -> Unit)? = null, voiceChoice: VoiceChoice? = null,
) {
    GroupCard {
        PAGE_ROLES.forEachIndexed { i, role ->
            RoleCard(ModelsCopy.roleIcon(role), ModelsCopy.roleLabel(role), ModelsCopy.roleLine(ui, role), first = i == 0, tag = "role-${role.name.lowercase()}") {
                onPick(role)
            }
        }
        if (onVoice != null) {
            RoleCard(
                ModelsCopy.VOICE_ICON, stringResource(R.string.role_voice), ModelsCopy.voiceLine(ui.providers, voiceChoice),
                tag = "role-voice", onClick = onVoice,
            )
        }
    }
}

/**
 * Model › Advanced settings:不设也能Works用的调法都在这里——Light model", "各Roles的Thinking effort和Context", "When a model fails", "Decision model。
 * 每一项点进去还是原来那个页面orConversations框。
 */
@Composable
internal fun AdvancedModelsContent(ui: ModelSetupUi, actions: ModelSetupActions) {
    GroupLabel(stringResource(R.string.models_advanced_run))
    GroupCard {
        val light = ModelRole.Light
        RoleCard(ModelsCopy.roleIcon(light), ModelsCopy.roleLabel(light), ModelsCopy.roleLine(ui, light), first = true, tag = "role-light") {
            actions.pickRole(light)
        }
        for (role in ModelRole.entries) ReasoningRow(ui, role, first = false) { actions.setReasoningEffort(role, it) }
        for (role in ModelRole.entries) ModelContextRow(ui, role, first = false, actions.setModelContext)
    }
    GroupLabel(stringResource(R.string.models_advanced_failover))
    GroupCard {
        val anyFallback = ModelRole.entries.any { ui.roles.fallbacks(it).isNotEmpty() }
        ListRow(ModelsCopy.FALLBACK_ICON, stringResource(R.string.models_fallbacks), first = true, onClick = actions.openFallbacks,
            modifier = Modifier.testTag("models-fallbacks")) {
            RowValue(if (anyFallback) stringResource(R.string.state_on) else ModelsCopy.UNSET)
            RowChevron()
        }
        ListRow(VexiaZovexIcons.Copy, ModelsCopy.GROUPS, onClick = actions.openGroups) { RowChevron() }
    }
    actions.openDecision?.let { openDecision ->
        GroupLabel(stringResource(R.string.settings_advanced_other))
        GroupCard {
            val context = androidx.compose.ui.platform.LocalContext.current
            val decision by remember { com.wangzan101.vexia_zovex.settings.DecisionSettings.get(context) }.state.collectAsState()
            ListRow(VexiaZovexIcons.Route, stringResource(R.string.models_decision), first = true, onClick = openDecision,
                modifier = Modifier.testTag("models-decision")) {
                RowValue(stringResource(if (decision.enabled) R.string.state_on else R.string.state_turned_off))
                RowChevron()
            }
        }
    }
    FooterNote(stringResource(R.string.models_advanced_note))
}

/** Model页Up的「Web search」一行:Right边写开没开", "用的哪家;页面本身在Settings里([com.wangzan101.vexia_zovex.settings.ui.SettingsPage.WebSearch])。 */
@Composable
internal fun WebSearchSection(onOpen: (() -> Unit)?) {
    if (onOpen == null) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val config by androidx.compose.runtime.produceState<com.wangzan101.vexia_zovex.settings.WebSearchConfig?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.wangzan101.vexia_zovex.settings.WebSearchSettings.get(context).get()
        }
    }
    GroupLabel(stringResource(R.string.models_group_web))
    GroupCard {
        ListRow(VexiaZovexIcons.Search, stringResource(R.string.web_search_title), first = true, onClick = onOpen,
            modifier = Modifier.testTag("models-web-search")) {
            config?.let { RowValue(com.wangzan101.vexia_zovex.settings.ui.WebSearchCopy.value(it)) }
            RowChevron()
        }
    }
}

/** Speech to text独立Settings。 */
@Composable
internal fun SpeechSection(ui: ModelSetupUi, onSpeech: (() -> Unit)?) {
    if (onSpeech == null) return
    GroupCard {
        ListRow(ModelsCopy.SPEECH_ICON, stringResource(R.string.role_speech), first = true, onClick = onSpeech) {
            RowValue(ModelsCopy.speechLine(ui).title)
            RowChevron()
        }
    }
}

/** 「Generate」一组:Image model", "Video model各一行,Right边写用的哪个Model;没选是「Not set」,选了但关着是「Off」。 */
@Composable
internal fun GenerateSection(onImage: (() -> Unit)?, onVideo: (() -> Unit)?) {
    if (onImage == null && onVideo == null) return
    val context = androidx.compose.ui.platform.LocalContext.current
    GroupLabel(stringResource(R.string.models_group_generate))
    GroupCard {
        if (onImage != null) {
            val state by remember { com.wangzan101.vexia_zovex.settings.ImageModelSettings.get(context) }.state.collectAsState()
            ListRow(ModelsCopy.IMAGE_ICON, stringResource(R.string.role_image), first = true, onClick = onImage) {
                RowValue(ModelsCopy.mediaModelValue(state.choice?.model))
                RowChevron()
            }
        }
        if (onVideo != null) {
            val state by remember { com.wangzan101.vexia_zovex.settings.VideoSettings.get(context) }.state.collectAsState()
            ListRow(ModelsCopy.VIDEO_ICON, stringResource(R.string.role_video), first = onImage == null, onClick = onVideo) {
                RowValue(ModelsCopy.mediaModelValue(state.choice?.model))
                RowChevron()
            }
        }
    }
}

/** 统一Speech modelsDirectory入口:Capabilities与协议在此声明;Voice input", "Read aloud和通话页只负责Choose与UsePreferences。 */
@Composable
internal fun VoiceCatalogSection(onOpenVoiceCatalog: (() -> Unit)?) {
    if (onOpenVoiceCatalog == null) return
    GroupCard {
        ListRow(
            ModelsCopy.VOICE_ICON, stringResource(R.string.models_voice_catalog),
            first = true, onClick = onOpenVoiceCatalog,
        ) { RowChevron() }
    }
}
