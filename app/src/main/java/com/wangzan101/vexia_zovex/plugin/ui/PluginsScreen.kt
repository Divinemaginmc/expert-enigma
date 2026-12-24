package com.wangzan101.vexia_zovex.plugin.ui

import androidx.activity.compose.BackHandler
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.trPlural
import com.wangzan101.vexia_zovex.plugin.DEFAULT_PERSONA_CONF
import com.wangzan101.vexia_zovex.plugin.PluginDisclosure
import com.wangzan101.vexia_zovex.plugin.PluginErrors
import com.wangzan101.vexia_zovex.plugin.PluginInstallException
import com.wangzan101.vexia_zovex.plugin.PluginInstaller
import com.wangzan101.vexia_zovex.plugin.PluginManifest
import com.wangzan101.vexia_zovex.plugin.PluginRecord
import com.wangzan101.vexia_zovex.plugin.PluginRegistry
import com.wangzan101.vexia_zovex.plugin.disclosure
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.RowChevron
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.components.RowValue
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Settings › Plugins:安装 zip", "启停", "Uninstall,只看Details(Skills/Permissions),不提供Tools和页面入口。 */
@Composable
fun PluginsScreen(
    registry: PluginRegistry,
    onBack: () -> Unit,
    /** Environment variables只给PluginsScript和Notes词钩子用,入口放在这页;为空时不Show这一行。 */
    envVarCount: Int? = null,
    onOpenEnvVars: () -> Unit = {},
) {
    val plugins by registry.plugins.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installer = remember { PluginInstaller(context.filesDir) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var installing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    var pendingDisclosure by remember { mutableStateOf<PluginDisclosure?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        installing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                installer.install(uri, context.contentResolver)
            }
            result.onSuccess { record ->
                registry.install(record)
                registry.manifest(record.id)?.disclosure()?.let { d ->
                    if (d.tools.isNotEmpty() || d.rewritesPrompt) pendingDisclosure = d
                }
            }.onFailure { failure = it }
            installing = false
        }
    }

    val selected = selectedId?.let { id -> plugins.firstOrNull { it.id == id } }
    if (selected != null) {
        BackHandler { selectedId = null }
        PluginDetail(
            record = selected,
            registry = registry,
            onBack = { selectedId = null },
            onRemoved = { selectedId = null },
        )
    } else {
        PageScaffold(stringResource(R.string.plugins_title), onBack) {
            // 风险只留一句;带ScriptToolsor会Change写Notes词的Plugins装OK时另会弹出它What it can do
            GroupCard(note = stringResource(R.string.plugins_trust)) {
                ListRow(
                    VexiaZovexIcons.Plus,
                    if (installing) stringResource(R.string.plugins_installing) else stringResource(R.string.plugins_install),
                    if (installing) null else stringResource(R.string.plugins_install_sub),
                    first = true,
                    onClick = if (installing) null else ({ launcher.launch(arrayOf("application/zip")) }),
                ) { if (!installing) RowChevron() }
                envVarCount?.let { n ->
                    ListRow(VexiaZovexIcons.Code, stringResource(R.string.env_vars_title), stringResource(R.string.env_vars_sub), onClick = onOpenEnvVars) {
                        RowValue(n.toString()); RowChevron()
                    }
                }
            }
            if (plugins.isNotEmpty()) {
                GroupLabel(stringResource(R.string.plugins_installed))
                GroupCard {
                    plugins.forEachIndexed { i, record ->
                        ListRow(
                            VexiaZovexIcons.Spark,
                            record.name,
                            subtitle = "${stringResource(R.string.plugins_version, record.version)} · " +
                                trPlural(R.plurals.plugins_skill_count, record.skillNames.size),
                            first = i == 0,
                            onClick = { selectedId = record.id },
                        ) {
                            VexiaZovexSwitch(record.enabled, null)
                            RowChevron()
                        }
                    }
                }
            }
        }
    }

    failure?.let { e ->
        VexiaZovexDialog(
            onDismissRequest = { failure = null },
            title = { Text(stringResource(R.string.plugins_title)) },
            text = { Text(installErrorText(e)) },
            confirmButton = { TextButton({ failure = null }) { Text(stringResource(R.string.done)) } },
        )
    }

    pendingDisclosure?.let { d ->
        val promptLine = stringResource(R.string.plugins_disclosure_prompt)
        val readsLine = stringResource(R.string.plugins_disclosure_reads)
        VexiaZovexDialog(
            onDismissRequest = { pendingDisclosure = null },
            title = { Text(stringResource(R.string.plugins_disclosure_title)) },
            text = {
                Text(
                    (if (d.tools.isNotEmpty()) d.tools.joinToString("\n") { "• ${it.first} (${it.second})" } + "\n\n" else " ") +
                        (if (d.rewritesPrompt) "• $promptLine\n\n" else " ") +
                        readsLine,
                )
            },
            confirmButton = { TextButton({ pendingDisclosure = null }) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
private fun PluginDetail(record: PluginRecord, registry: PluginRegistry, onBack: () -> Unit, onRemoved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var confirmUninstall by remember { mutableStateOf(false) }
    var viewingRules by remember { mutableStateOf(false) }
    val manifest = remember(record.id) { registry.manifest(record.id) }
    val hasRules = manifest?.promptTransform != null
    PageScaffold(record.name, onBack) {
        GroupCard {
            ListRow(
                null,
                stringResource(R.string.plugins_version, record.version),
                subtitle = record.description?.takeIf { it.isNotBlank() },
                first = true,
            )
            ListRow(null, stringResource(R.string.plugins_enabled)) {
                VexiaZovexSwitch(record.enabled, { on ->
                    scope.launch(Dispatchers.IO) { registry.setEnabled(record.id, on) }
                }, Modifier.testTag("plugin-enabled"))
            }
            ListRow(
                null,
                stringResource(R.string.plugins_permissions),
                subtitle = if (record.permissions.isEmpty()) stringResource(R.string.plugins_none)
                else record.permissions.joinToString(),
            )
        }
        GroupLabel(stringResource(R.string.plugins_skills))
        GroupCard {
            if (record.skillNames.isEmpty()) {
                ListRow(null, stringResource(R.string.plugins_no_skills), first = true)
            } else {
                record.skillNames.forEachIndexed { i, name ->
                    ListRow(VexiaZovexIcons.Doc, name, first = i == 0)
                }
            }
        }
        if (hasRules) {
            GroupLabel(stringResource(R.string.plugins_rules))
            GroupCard {
                ListRow(VexiaZovexIcons.Doc, stringResource(R.string.plugins_rules_view), first = true, onClick = { viewingRules = true })
                ListRow(VexiaZovexIcons.Wrench, stringResource(R.string.plugins_rules_restore), onClick = {
                    scope.launch(Dispatchers.IO) {
                        registry.pluginDir(record.id)?.let { File(it, "persona.conf").writeText(DEFAULT_PERSONA_CONF) }
                    }
                })
            }
        }
        GroupCard {
            ListRow(
                VexiaZovexIcons.Trash,
                stringResource(R.string.plugins_uninstall),
                titleColor = VexiaZovexTheme.colors.bad,
                first = true,
                onClick = { confirmUninstall = true },
            )
        }
    }
    if (confirmUninstall) {
        VexiaZovexDialog(
            onDismissRequest = { confirmUninstall = false },
            title = { Text(stringResource(R.string.plugins_uninstall)) },
            text = { Text(stringResource(R.string.plugins_uninstall_body)) },
            confirmButton = {
                TextButton({
                    confirmUninstall = false
                    scope.launch {
                        withContext(Dispatchers.IO) { registry.uninstall(record.id) }
                        onRemoved()
                    }
                }) { Text(stringResource(R.string.plugins_uninstall)) }
            },
            dismissButton = { TextButton({ confirmUninstall = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (viewingRules) {
        val content = remember(record.id) {
            val f = registry.pluginDir(record.id)?.let { File(it, "persona.conf") }
            if (f?.isFile == true) f.readText() else DEFAULT_PERSONA_CONF
        }
        VexiaZovexDialog(
            onDismissRequest = { viewingRules = false },
            title = { Text(stringResource(R.string.plugins_rules)) },
            text = { Text(content) },
            confirmButton = { TextButton({ viewingRules = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
private fun installErrorText(e: Throwable): String {
    val code = (e as? PluginInstallException)?.code
    return when (code) {
        PluginManifest.ERR_ONLY_SKILLS -> stringResource(R.string.plugins_unsupported_in_version)
        PluginManifest.ERR_MIN_APP_TOO_HIGH -> stringResource(R.string.plugins_error_too_new)
        PluginErrors.UNSAFE_PATH -> stringResource(R.string.plugins_error_unsafe)
        PluginErrors.TOO_LARGE -> stringResource(R.string.plugins_error_too_large)
        PluginErrors.MISSING_MANIFEST -> stringResource(R.string.plugins_error_missing_manifest)
        PluginErrors.INVALID_MANIFEST -> stringResource(R.string.plugins_error_invalid)
        else -> stringResource(R.string.plugins_install_failed, e.message ?: code ?: e.javaClass.simpleName)
    }
}
