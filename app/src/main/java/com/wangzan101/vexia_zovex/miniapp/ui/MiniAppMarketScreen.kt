package com.wangzan101.vexia_zovex.miniapp.ui

import android.text.format.Formatter
import com.wangzan101.vexia_zovex.ui.components.ErrorNote
import com.wangzan101.vexia_zovex.ui.components.LoadingNote
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.miniapp.AppOrigin
import com.wangzan101.vexia_zovex.miniapp.MarketApp
import com.wangzan101.vexia_zovex.miniapp.MiniAppImportActivity
import com.wangzan101.vexia_zovex.miniapp.MiniAppMarket
import com.wangzan101.vexia_zovex.miniapp.MiniAppTransfer
import com.wangzan101.vexia_zovex.ui.components.ButtonSize
import com.wangzan101.vexia_zovex.ui.components.EmptyNote
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexButton
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexTextField
import com.wangzan101.vexia_zovex.ui.components.RowActions
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.components.SubPage
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主界面里的Mini apps页：列表页（[MiniAppsScreen]）加Up「Import」（Choose .vexia_zovexapp Files）和「Directory」（[MiniAppMarketScreen]），
 * 两条路都先进Import页给人看。
 */
@Composable
fun MiniAppsPage(onBack: () -> Unit, onNew: () -> Unit) {
    val context = LocalContext.current
    var market by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { MiniAppImportActivity.openUri(context, it) }
    }
    if (market) {
        BackHandler { market = false }
        MiniAppMarketScreen(onBack = { market = false })
        return
    }
    MiniAppsScreen(
        onBack = onBack,
        onNew = onNew,
        extraActions = listOf(
            // Files管理器给 .vexia_zovexapp 的类型五花八门（zip", "octet-stream", "空），所以不按类型筛
            MiniAppsAction(stringResource(R.string.miniapp_import), VexiaZovexIcons.Download, "miniapps-import") { pick.launch("*/*") },
            MiniAppsAction(stringResource(R.string.miniapp_directory), VexiaZovexIcons.Lines, "miniapps-directory") { market = true },
        ),
    )
}

/**
 * Mini app directory（设计稿 §12.3）：Settings里填的公开 GitHub 仓库Down miniapps/index.json 列出的Mini apps。
 * 「Get」只Download并核对LargeSmall和摘要，然后交给Import页，从不直接装。仓库没填时先请人填。
 */
@Composable
internal fun MiniAppMarketScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val market = remember { MiniAppMarket() }
    // null：还没读到Settings
    var repo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { repo = withContext(Dispatchers.IO) { MiniAppMarket.repo(context) } }
    var editing by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var fetching by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    SubPage(stringResource(R.string.miniapp_market_title), onBack) {
        val current = repo
        GroupLabel(stringResource(R.string.miniapp_market_repo))
        GroupCard {
            ListRow(null, current?.ifEmpty { stringResource(R.string.miniapp_market_repo_none) } ?: " ", first = true, onClick = { editing = true }) {
                RowChevron()
            }
        }
        when {
            current == null -> LoadingNote()
            current.isEmpty() -> {
                EmptyNote(stringResource(R.string.miniapp_market_no_repo))
                RowActions { VexiaZovexButton(stringResource(R.string.miniapp_market_set_repo), { editing = true }, size = ButtonSize.Small) }
            }
            else -> {
                val index = key(current, refresh) { load { market.list(current) } }
                GroupLabel(stringResource(R.string.miniapp_market_apps))
                GroupCard {
                    when {
                        index.error != null -> ErrorNote(stringResource(R.string.miniapp_market_failed), onRetry = { refresh++ })
                        index.value == null -> LoadingNote()
                        index.value.isEmpty() -> EmptyNote(stringResource(R.string.miniapp_market_empty))
                        else -> index.value.forEachIndexed { i, app ->
                            ListRow(
                                null, app.title, app.description.ifBlank { null }, first = i == 0,
                                detail = Formatter.formatShortFileSize(context, app.bytes),
                            ) {
                                VexiaZovexButton(
                                    stringResource(R.string.miniapp_market_get),
                                    {
                                        fetching = app.name
                                        problem = null
                                        scope.launch {
                                            get(context, market, current, app)?.let { problem = it }
                                            fetching = null
                                        }
                                    },
                                    Modifier.testTag("miniapp-market-get-${app.name}"),
                                    size = ButtonSize.Small,
                                    enabled = fetching == null,
                                )
                            }
                        }
                    }
                }
                problem?.let { FooterNote(it, color = VexiaZovexTheme.colors.bad) }
                FooterNote(stringResource(R.string.miniapp_market_note))
            }
        }
    }
    if (editing) {
        MiniAppRepoDialog(repo.orEmpty(), onDismiss = { editing = false }) { value ->
            editing = false
            repo = value
            scope.launch(Dispatchers.IO) { MiniAppMarket.setRepo(context, value) }
        }
    }
}

/** Download", "核对后交给Import页；不成时Back给人看的原因。 */
private suspend fun get(context: android.content.Context, market: MiniAppMarket, repo: String, app: MarketApp): String? = try {
    val bytes = withContext(Dispatchers.IO) { market.download(repo, app) }
    MiniAppImportActivity.openHanded(context, MiniAppTransfer.handoff(bytes, AppOrigin.Directory))
    null
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    context.getString(R.string.miniapp_market_download_failed)
}

private class Load<T>(val value: T? = null, val error: Exception? = null)

@Composable
private fun <T> load(fetch: () -> T): Load<T> = produceState(Load<T>()) {
    value = try {
        Load(value = withContext(Dispatchers.IO) { fetch() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // 别人的仓库给什么都有可能（OkHttp", "解码抛的各种异常），一律当没读到，不能让它冲出 produceState 闪退
        Load(error = e)
    }
}.value

/** 填Directory仓库：owner/repository，不合规时存不了；Clear就是NoneDirectory。 */
@Composable
private fun MiniAppRepoDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    val trimmed = value.trim()
    VexiaZovexDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.miniapp_market_repo)) },
        text = {
            VexiaZovexTextField(
                value, { value = it }, Modifier.fillMaxWidth().testTag("miniapp-repo-field"), singleLine = true,
                label = { Text("GitHub") }, placeholder = { Text("owner/repository") },
                supportingText = { Text(stringResource(R.string.miniapp_market_repo_hint)) },
            )
        },
        confirmButton = {
            TextButton({ onSave(trimmed) }, enabled = trimmed.isEmpty() || MiniAppMarket.validRepo(trimmed)) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
