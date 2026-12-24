package com.wangzan101.vexia_zovex.settings.ui.models

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.settings.Ability
import com.wangzan101.vexia_zovex.settings.ModelOption
import com.wangzan101.vexia_zovex.settings.ModelOptions
import com.wangzan101.vexia_zovex.settings.ProviderKeySites
import com.wangzan101.vexia_zovex.settings.ProviderPresets
import com.wangzan101.vexia_zovex.settings.Vendor
import com.wangzan101.vexia_zovex.ui.components.ButtonKind
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.InputRow
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.SelectChip
import com.wangzan101.vexia_zovex.ui.openInBrowser
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/** 填 Key 页另外要的几个动作(和 [ModelSetupActions] 分开:只有这一页用)。 */
internal class VendorFormActions(
    val useCustomUrl: () -> Unit,
    /** Test and save,存OK留在这一页看结果。 */
    val testAndSave: () -> Unit,
    /** 看完结果点「Done」。 */
    val done: () -> Unit,
)

/**
 * 填 Key 页,Add provider都走这一页。从Directory点一家进来时 [presets] 是这家的几个Address(预设),再加「Custom URL」;
 * Local models是 Ollama", "LM Studio 两个,Custom endpoint", "Cloudflare 各一个(只有一个时不Show capsule)。
 * Down面一句Speak这个Address的 Key 能用来做什么;一张卡片里是Endpoint(Custom时先选API type类型,Cloudflare 填 Account ID)→ API key → Account nickname;
 * 然后「Test and save」。存OK后同一页Use成结果:拿到哪些Model", "Main model设成谁。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VendorKeyForm(ui: ModelSetupUi, actions: ModelSetupActions, presets: List<String>, vendor: Vendor?, more: VendorFormActions) {
    ui.saved?.let { saved -> return VendorSaved(ui, saved, more.done) }
    val c = VexiaZovexTheme.colors
    val f = ui.form
    var confirmUntested by remember { mutableStateOf(false) }
    // Address固定的Providers才给「Custom URL」(Medium转", "代理);本地", "Custom", "Cloudflare 本来就自己填
    val customUrlChip = vendor != null && presets.none { AddForm.presetFor(it).let { p -> p.selfHosted || p.urlEditable } }
    if (presets.size > 1 || customUrlChip) FlowRow(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        presets.forEach { label ->
            SelectChip(label, f.preset == label && !f.customUrl, { actions.selectPreset(label) }, Modifier.testTag("preset-$label"))
        }
        if (customUrlChip) SelectChip(stringResource(R.string.vendor_custom_url), f.customUrl, more.useCustomUrl, Modifier.testTag("preset-custom-url"))
    }
    // 这个Address的 Key 能用来做什么:第一个是这家的正式Address,能做的都算;后面的是套餐Address,只能Chat
    val hint = when {
        f.customUrl -> stringResource(R.string.vendor_custom_url_hint)
        f.isCustom -> stringResource(R.string.vendor_custom_sub)
        vendor == null || f.isSelfHosted -> null
        f.preset == vendor.presets.first() -> abilityLine(vendor.abilities.filter(vendor::sharesKey))
        else -> abilityLine(listOf(Ability.Chat))
    }
    hint?.let { Text(it, Modifier.padding(start = 16.dp, end = 16.dp, top = if (presets.size > 1 || customUrlChip) 0.dp else 4.dp, bottom = 10.dp).testTag("vendor-hint"), style = VexiaZovexType.Caption, color = c.ink2) }
    GroupCard {
        if (f.isCustom) KindRow(f, actions.setKind)
        when {
            f.isCloudflare -> AccountIdField(f, actions.setAccountId)
            f.urlEditable -> InputRow(
                ModelSetupCopy.BASE_URL, f.baseUrl, actions.setBaseUrl, "https://…", first = !f.isCustom,
                keyboard = KeyboardType.Uri, modifier = Modifier.testTag("setup-base-url"),
            )
            else -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(ModelSetupCopy.BASE_URL, style = VexiaZovexType.Body, color = c.ink)
                Text(
                    f.baseUrl, Modifier.padding(top = 4.dp).testTag("vendor-base-url"),
                    style = VexiaZovexType.Caption, fontFamily = FontFamily.Monospace, color = c.ink2,
                )
            }
        }
        ApiKeyField(f, actions.setApiKey, topHairline = true, keySite = false)
        if (f.isCustom) {
            // Optional:Notes里直接写出不填时用的Name(Address的主机名)
            InputRow(
                ModelSetupCopy.NAME, f.name, actions.setName,
                if (f.urlProblem == null) f.defaultName else ModelSetupCopy.NAME_HINT,
                modifier = Modifier.testTag("setup-name"),
            )
        } else {
            InputRow(
                stringResource(R.string.provider_nickname_label), f.nickname, actions.setNickname,
                stringResource(R.string.provider_nickname_hint), modifier = Modifier.testTag("setup-nickname"),
            )
        }
        if (f.showModel) {
            InputRow(
                ModelSetupCopy.MODEL_NAME, f.model, actions.setModel, ModelSetupCopy.modelExample(f.exampleKind),
                keyboard = KeyboardType.Uri, modifier = Modifier.testTag("setup-model"),
            )
        }
    }
    val context = LocalContext.current
    (vendor?.keyUrl ?: ProviderKeySites.forBaseUrl(if (f.urlEditable) f.baseUrl else AddForm.presetFor(f.preset).baseUrl))?.let { url ->
        Text(
            ModelSetupCopy.KEY_WEBSITE + " ↗",
            Modifier.padding(start = 16.dp, top = 2.dp, bottom = 12.dp).clickable { openInBrowser(context, url) }.testTag("setup-key-website"),
            style = VexiaZovexType.Caption, color = c.ink,
        )
    }
    f.urlProblem?.takeIf { f.urlEditable && f.baseUrl.isNotBlank() }?.let { FooterNote(it, color = c.bad) }
    f.suggestedPreset?.let { preset -> PresetSuggestion(f, preset.label) { actions.selectPreset(preset.label) } }
    if (f.isSelfHosted) FooterNote(ModelSetupCopy.SELF_HOSTED_NOTE, Modifier.testTag("setup-self-hosted"))
    f.unencryptedWarning?.let { FooterNote(it, Modifier.testTag("setup-url-unencrypted"), color = c.warn) }
    if (f.noList) FooterNote(stringResource(R.string.model_no_catalog_note), Modifier.testTag("setup-no-list"))
    if (f.manual && !f.noList) FooterNote(stringResource(R.string.model_manual_catalog_note), Modifier.testTag("setup-manual-note"))
    val running = f.test == ListState.Running
    VexiaZovexButton(
        if (running) ModelSetupCopy.TESTING else ModelSetupCopy.TEST_AND_SAVE,
        more.testAndSave, Modifier.fillMaxWidth().testTag("setup-test"),
        kind = ButtonKind.Primary, size = ButtonSize.Medium, enabled = f.canTest,
    )
    if (running) TestSteps(f.progress) else if (f.test !is ListState.Failed) {
        Text(
            stringResource(R.string.vendor_test_reads_all), Modifier.fillMaxWidth().padding(top = 8.dp, start = 16.dp, end = 16.dp),
            style = VexiaZovexType.Caption, color = c.ink3,
        )
    }
    (f.test as? ListState.Failed)?.let { failed ->
        Text(
            ModelSetupCopy.failed(failed.message), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).testTag("setup-test-failed"),
            style = VexiaZovexType.Caption, color = c.bad,
        )
        // Test没Pass才给「不Test,直接Save」
        VexiaZovexButton(
            ModelSetupCopy.SAVE_UNTESTED, { confirmUntested = true },
            Modifier.fillMaxWidth().padding(top = 8.dp).testTag("setup-save-untested"),
            kind = ButtonKind.Tonal, size = ButtonSize.Small, enabled = f.canSaveUntested,
        )
    }
    if (!f.noList && !running) {
        Text(
            if (f.manual) ModelSetupCopy.MANUAL_OFF else ModelSetupCopy.MANUAL_ON,
            Modifier.padding(start = 16.dp, top = 10.dp).clickable { actions.setManual(!f.manual) }.padding(vertical = 4.dp).testTag("setup-manual-model"),
            style = VexiaZovexType.Caption, color = c.ink,
        )
    }
    if (confirmUntested) VexiaZovexDialog(
        onDismissRequest = { confirmUntested = false },
        title = { Text(ModelSetupCopy.SAVE_UNTESTED_TITLE) },
        text = { Text(ModelSetupCopy.SAVE_UNTESTED_BODY) },
        confirmButton = { TextButton({ confirmUntested = false; actions.saveUntested() }) { Text(ModelSetupCopy.SAVE_UNTESTED_CONFIRM) } },
        dismissButton = { TextButton({ confirmUntested = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Test进行到哪,一行一步:读Model list,再(没Main model时)试一个能不能调Tools。 */
@Composable
private fun TestSteps(p: TestProgress?) {
    val c = VexiaZovexTheme.colors
    val lines = buildList {
        add(
            when {
                p?.listed == null -> "…  " + stringResource(R.string.vendor_step_listing)
                p.fromCatalog -> "✓  " + stringResource(R.string.vendor_step_catalog, p.listed)
                else -> "✓  " + stringResource(R.string.vendor_step_listed, p.listed)
            }
        )
        p?.trying?.let { add("…  " + stringResource(R.string.vendor_step_trying, it)) }
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp).testTag("vendor-steps")) {
        lines.forEach { Text(it, Modifier.padding(vertical = 3.dp), style = VexiaZovexType.Caption, color = c.ink2) }
    }
}

/** 存OK之后:拿到几个Model", "Main model设成谁;能Chat的和别的Roles的分开列,各先露几个。 */
@Composable
private fun VendorSaved(ui: ModelSetupUi, saved: SavedProvider, done: () -> Unit) {
    val c = VexiaZovexTheme.colors
    val p = ui.providers.firstOrNull { it.id == saved.id } ?: return
    val all = remember(p, ui.configs) { ModelOptions.ofProvider(p, ui.configs) }
    val (other, chat) = all.partition { ModelOptions.looksNonChat(it) }
    GroupCard(Modifier.testTag("vendor-saved")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(stringResource(R.string.vendor_saved_title, all.size), style = VexiaZovexType.Body, fontWeight = FontWeight.SemiBold, color = c.ink)
            if (saved.fromCatalog) {
                Text(stringResource(R.string.vendor_saved_catalog), Modifier.padding(top = 4.dp), style = VexiaZovexType.Caption, color = c.ink2)
            }
            val main = ui.configFor(ModelRole.Main)?.takeIf { it.providerId == p.id }?.model
            val line = main?.let { stringResource(R.string.vendor_saved_main, it) } ?: ui.probeNote
            line?.let { Text(it, Modifier.padding(top = 4.dp).testTag("vendor-saved-main"), style = VexiaZovexType.Caption, color = c.ink2) }
        }
    }
    SavedGroup(stringResource(R.string.vendor_group_chat, chat.size), chat, ui, p.id, "vendor-chat")
    SavedGroup(stringResource(R.string.vendor_group_other, other.size), other, ui, p.id, "vendor-other")
    VexiaZovexButton(
        stringResource(R.string.done), done, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("vendor-done"),
        kind = ButtonKind.Primary, size = ButtonSize.Medium,
    )
}

@Composable
private fun SavedGroup(title: String, list: List<ModelOption>, ui: ModelSetupUi, providerId: String, tag: String) {
    if (list.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    GroupLabel(title, Modifier.padding(top = 8.dp))
    GroupCard(Modifier.testTag(tag)) {
        val shown = if (open) list else list.take(SAVED_PREVIEW)
        shown.forEachIndexed { i, o -> ModelListRow(o, ui, providerId, first = i == 0) {} }
        if (!open && list.size > SAVED_PREVIEW) {
            ListRow(null, ModelsCopy.viewAll(list.size), onClick = { open = true }, modifier = Modifier.testTag("$tag-all"))
        }
    }
}

private const val SAVED_PREVIEW = 5
