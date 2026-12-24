package com.wangzan101.vexia_zovex.settings.ui.models

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.ListFailure
import com.wangzan101.vexia_zovex.core.model.ListedModel
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.core.model.ModelListResult
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.settings.Ability
import com.wangzan101.vexia_zovex.settings.MediaModelCandidates
import com.wangzan101.vexia_zovex.settings.MediaModelOptions
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.accountSession
import com.wangzan101.vexia_zovex.settings.chatGptSession
import com.wangzan101.vexia_zovex.settings.hasKey
import com.wangzan101.vexia_zovex.settings.listModels
import com.wangzan101.vexia_zovex.settings.rememberModels
import com.wangzan101.vexia_zovex.ui.components.BarIconButton
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.InputRow
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.RadioRow
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.SearchField
import com.wangzan101.vexia_zovex.ui.components.TileTone
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Images", "Video model页共用的列表:AddedProviders里能做这件事的,一家一组,优先列出Built in与已拉取的可选Model直接单选,
 * Model多时SupportedSearchor按组ExpandAllDirectory;有可选Model时手动Input收成备用入口,None可选列表时直接ExpandTyped in。
 * 选Medium的那一行Right边是「Try / Try」,结果写在这个按钮Up,Error原因写在那一行Down面。
 */
internal class MediaGroup(
    val id: String,
    val name: String,
    /** Built in预设与ProvidersDirectory合并后的候选Model。 */
    val candidates: MediaModelCandidates,
    /** Typed in一行的示例。 */
    val example: String,
    /** Refresh这一家的Model list;Not supported列Model(如可灵)时为 null。 */
    val onRefresh: (() -> Unit)? = null,
    /** 正在列ModelorUp次RefreshError的Status。 */
    val listState: ListState? = null,
    /** 列表为空时的Speak明(如ProvidersNo model list", "orSkippedTest尚未拉取)。 */
    val emptyHint: String? = null,
    /** 以前在Images / Video页单独加的Server:组底Down留一行Delete。 */
    val onDelete: (() -> Unit)? = null,
)

/** 按钮Up的字:没试时的", "正在试时的。 */
internal class MediaTryCopy(val idle: String, val running: String, val deleteService: String)

/**
 * Images", "Video页共用的ProvidersModel list拉取器:
 * - AddedProviders还没列过Model([Provider.models] 为 null)时Automatic拉一次并写回 [ProviderStore.rememberModels];
 * - 点Refresh可重拉AddedProvidersor历史独立Server的Model list;并发去重,Error原因收成 [ListState.Failed]。
 */
internal class MediaCatalogLoader(
    private val store: ProviderStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val formatFailure: (ModelListResult.Failed) -> String = ModelsCopy::listFailure,
) {
    private val _listing = MutableStateFlow<Map<String, ListState>>(emptyMap())
    val listing: StateFlow<Map<String, ListState>> = _listing.asStateFlow()

    private val _serviceModels = MutableStateFlow<Map<String, List<ListedModel>>>(emptyMap())
    val serviceModels: StateFlow<Map<String, List<ListedModel>>> = _serviceModels.asStateFlow()

    private val jobs = mutableMapOf<String, Job>()

    fun canList(p: Provider): Boolean = if (p.signIn != null) store.hasKey(p.id) else when (p.kind) {
        ProviderConfig.Kind.ChatGpt -> store.chatGptSession(p.id)?.signedIn == true
        ProviderConfig.Kind.Xai -> store.accountSession(p.id)?.signedIn == true
        else -> true
    }

    fun ensureListed(providers: List<Provider>) {
        providers.filter { it.models == null && _listing.value[it.id] == null && canList(it) }
            .forEach(::refreshProvider)
    }

    fun refreshProvider(p: Provider) {
        if (jobs[p.id]?.isActive == true) return
        _listing.update { it + (p.id to ListState.Running) }
        jobs[p.id] = scope.launch {
            val result = listSafely { store.listModels(p) }
            val models: List<ListedModel>? = when (result) {
                is ModelListResult.Ok -> result.models
                is ModelListResult.Failed -> if (result.reason == ListFailure.NotSupported) emptyList() else null
            }
            if (models != null) withContext(io) { store.rememberModels(p.id, models) }
            val after = if (result is ModelListResult.Failed && models == null) {
                ListState.Failed(formatFailure(result))
            } else {
                ListState.Idle
            }
            _listing.update { it + (p.id to after) }
        }
    }

    fun refreshService(serviceId: String, kind: ProviderConfig.Kind, baseUrl: String, apiKey: String?) {
        if (jobs[serviceId]?.isActive == true) return
        _listing.update { it + (serviceId to ListState.Running) }
        jobs[serviceId] = scope.launch {
            val result = listSafely { store.listModels(kind, baseUrl, apiKey) }
            val models: List<ListedModel>? = when (result) {
                is ModelListResult.Ok -> result.models
                is ModelListResult.Failed -> if (result.reason == ListFailure.NotSupported) emptyList() else null
            }
            if (models != null) _serviceModels.update { it + (serviceId to models) }
            val after = if (result is ModelListResult.Failed && models == null) {
                ListState.Failed(formatFailure(result))
            } else {
                ListState.Idle
            }
            _listing.update { it + (serviceId to after) }
        }
    }

    private suspend fun listSafely(block: suspend () -> ModelListResult): ModelListResult = try {
        withContext(io) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        when (e) {
            is ModelError.IllegalHeader, is IllegalArgumentException -> ModelListResult.Failed(ListFailure.IllegalKey)
            else -> ModelListResult.Failed(ListFailure.of(e), e.message.orEmpty())
        }
    }
}

@Composable
internal fun MediaModelGroups(
    groups: List<MediaGroup>,
    selectedGroup: String?,
    selectedModel: String?,
    onPick: (MediaGroup, String) -> Unit,
    test: MediaTest,
    onTest: () -> Unit,
    copy: MediaTryCopy,
    /** 没试过时写在选Medium那一行Down面的一句(Video:会计费", "要几分钟)。 */
    idleNote: String? = null,
) {
    val c = VexiaZovexTheme.colors
    var filter by rememberSaveable { mutableStateOf(" ") }
    val q = filter.trim()
    val totalSearchable = groups.sumOf { it.candidates.allCount }
    if (MediaModelOptions.showFilter(totalSearchable, filter)) {
        GroupLabel(ModelsCopy.PICK_FROM, Modifier.padding(top = 8.dp))
        Box(Modifier.padding(bottom = 4.dp)) {
            SearchField(
                filter, { filter = it }, ModelsCopy.FILTER_HINT,
                Modifier.testTag("media-model-filter"),
                onClear = { filter = " " },
                clearTag = "media-model-filter-clear",
            )
        }
    }
    var anyShown = false
    groups.forEach { g ->
        key(g.id) {
            var showAll by rememberSaveable(g.id) { mutableStateOf(false) }
            var manualOpen by rememberSaveable(g.id) { mutableStateOf(false) }
            var name by rememberSaveable(g.id) { mutableStateOf(" ") }
            val activeModel = selectedModel?.takeIf { g.id == selectedGroup }
            val view = MediaModelOptions.visible(g.candidates, q, showAll, activeModel)
            if (q.isEmpty() || view.shown.isNotEmpty()) {
                anyShown = true

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    GroupLabel(g.name, Modifier.weight(1f))
                    g.onRefresh?.let { refresh ->
                        BarIconButton(
                            VexiaZovexIcons.Refresh, ModelsCopy.REFRESH, refresh,
                            enabled = g.listState != ListState.Running,
                            modifier = Modifier.testTag("media-refresh-${g.id}"),
                        )
                    }
                }
                GroupCard {
                    view.shown.forEachIndexed { i, m ->
                        val on = g.id == selectedGroup && m == selectedModel
                        val below = when {
                            !on -> null
                            test is MediaTest.Failed -> test.reason to true
                            test == MediaTest.Idle && idleNote != null -> idleNote to false
                            else -> null
                        }
                        RadioRow(
                            m, selected = on, first = i == 0, onClick = { onPick(g, m) },
                            titleStyle = ModelIdStyle,
                            below = below?.let { (text, bad) ->
                                { Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = if (bad) c.bad else c.ink3) }
                            },
                            modifier = Modifier.testTag("media-model-$m"),
                        ) { if (on) MediaTryPill(test, copy.idle, copy.running, onTest) }
                    }
                    if (q.isEmpty() && view.canShowAll) {
                        ListRow(
                            null, ModelsCopy.viewAll(g.candidates.allCount),
                            first = view.shown.isEmpty(),
                            titleColor = c.ink,
                            onClick = { showAll = true },
                            modifier = Modifier.testTag("media-show-all-${g.id}"),
                        ) { RowChevron() }
                    }
                    if (q.isEmpty()) {
                        val hasSelectable = !g.candidates.isEmpty
                        if (hasSelectable && !manualOpen) {
                            ListRow(
                                null, ModelSetupCopy.MANUAL_ON,
                                first = false,
                                titleColor = c.ink2,
                                onClick = { manualOpen = true },
                                modifier = Modifier.testTag("media-manual-toggle-${g.id}"),
                            ) { RowChevron() }
                        } else {
                            InputRow(
                                ModelsCopy.MODEL_NAME, name, { name = it }, g.example,
                                first = view.shown.isEmpty() && !view.canShowAll,
                                onClear = { name = " " },
                                clearDescription = tr(R.string.clear),
                                modifier = Modifier.testTag("media-manual-${g.id}"),
                            ) {
                                Text(
                                    ModelsCopy.USE,
                                    Modifier.clickable(enabled = name.isNotBlank()) {
                                        onPick(g, name.trim())
                                        name = " "
                                        manualOpen = false
                                    }.testTag("media-manual-use-${g.id}"),
                                    style = VexiaZovexType.Label,
                                    color = if (name.isNotBlank()) c.accent else c.ink3,
                                )
                            }
                        }
                        g.onDelete?.let { delete ->
                            ListRow(VexiaZovexIcons.Trash, copy.deleteService, titleColor = c.bad, tone = TileTone.Bad, onClick = delete)
                        }
                    }
                }
                when {
                    g.listState == ListState.Running -> FooterNote(ModelsCopy.LISTING, Modifier.testTag("media-listing-${g.id}"))
                    g.listState is ListState.Failed -> FooterNote(ModelSetupCopy.failed(g.listState.message), Modifier.testTag("media-list-failed-${g.id}"), color = c.bad)
                    view.hiddenCount > 0 -> FooterNote(ModelsCopy.more(view.hiddenCount))
                    q.isEmpty() && g.candidates.isEmpty && g.emptyHint != null -> FooterNote(g.emptyHint)
                }
            }
        }
    }
    if (q.isNotEmpty() && !anyShown) {
        FooterNote(ModelsCopy.NO_MATCH, Modifier.testTag("media-no-match"))
    }
}

/** 选Medium那一行Right边的「试一Down」:结果写在按钮Up。[stoppable] 时试着的时候还能点(Stop)。 */
@Composable
internal fun MediaTryPill(test: MediaTest, idle: String, running: String, onTest: () -> Unit, stoppable: Boolean = false, tag: String = "media-try") {
    val c = VexiaZovexTheme.colors
    val (bg, fg) = when (test) {
        MediaTest.Ok -> c.ok.copy(alpha = 0.12f) to c.ok
        is MediaTest.Failed -> c.bad.copy(alpha = 0.12f) to c.bad
        else -> c.fill to c.ink
    }
    Row(
        Modifier.clip(RoundedCornerShape(15.dp)).background(bg)
            .clickable(enabled = stoppable || test != MediaTest.Running, onClick = onTest)
            .padding(horizontal = 12.dp, vertical = 6.dp).testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (test == MediaTest.Running) CircularProgressIndicator(Modifier.size(12.dp), color = c.ink2, strokeWidth = 1.5.dp)
        Text(
            when (test) {
                MediaTest.Idle -> idle
                MediaTest.Running -> running
                MediaTest.Ok -> tr(R.string.media_test_ok)
                is MediaTest.Failed -> tr(R.string.media_test_failed)
            },
            fontSize = 13.5.sp, color = fg, maxLines = 1,
        )
    }
}

/**
 * 页面底部:一家能做的都没接时先列「Can do this, not added yet」的几家,Last总是一行「Add provider」(OpenDirectory", "按这件事筛OK)。
 */
@Composable
internal fun MediaAddProvider(
    ability: Ability, filter: VendorFilter, providers: List<Provider>, noneConnected: Boolean, onAsk: (VendorDirectoryRequest.Ask) -> Unit,
    ownKeyPage: (com.wangzan101.vexia_zovex.settings.Vendor) -> Boolean = { false },
) {
    if (noneConnected) {
        FooterNote(tr(if (ability == Ability.Image) R.string.image_none_connected else R.string.video_none_connected), Modifier.padding(top = 8.dp))
        UnconnectedVendors(ability, providers, onAsk, ownKeyPage)
    }
    GroupCard(Modifier.padding(top = 12.dp)) {
        ListRow(
            VexiaZovexIcons.Plus, tr(R.string.models_add_provider), subtitle = tr(R.string.media_add_provider_sub, filterName(filter)), first = true,
            onClick = { onAsk(VendorDirectoryRequest.Ask(ability)) }, modifier = Modifier.testTag("media-add-provider"),
        ) { RowChevron() }
    }
}
