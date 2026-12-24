package com.wangzan101.vexia_zovex.capsule.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.capsule.CapsuleLauncher
import com.wangzan101.vexia_zovex.capsule.LaunchEntry
import com.wangzan101.vexia_zovex.capsule.LaunchSlot
import com.wangzan101.vexia_zovex.capsule.launchIcon
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.miniapp.MiniApps
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.settings.ui.SettingsFocusKey
import com.wangzan101.vexia_zovex.ui.components.ActionSheet
import com.wangzan101.vexia_zovex.ui.components.FooterNote
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSwitch
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.ReorderableRow
import com.wangzan101.vexia_zovex.ui.components.SheetAction
import com.wangzan101.vexia_zovex.ui.components.focusHighlightTarget
import com.wangzan101.vexia_zovex.ui.components.rememberReorderableRowsState
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/**
 * Settings › Floating capsule › Capsule shortcuts:
 * Up面是「Shows up on its own」的Status入口和Hide(灰字,不能点);Medium间是固定四格,点一行从候选里New code,按住把手拖动排序
 * (Reading the screenDown每行有「Move up」「Move down」);Down面是「Hold capsule to talk」。Change了当场存Down,胶囊那边跟着变。
 */
@Composable
fun CapsuleEntriesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val flags = remember { FeatureFlags.get(context) }
    // Saved tasks和Conversations页同一份;还没读过时先读一次(和Settings › Saved tasks一样)
    val store = remember {
        (context.applicationContext as? VexiaZovexApp)?.recommendedTasks?.apply {
            ensureLoaded(seed = { ChatCopy.recommendationSeeds() }, retired = { ChatCopy.retiredRecommendationSeeds(context.applicationContext) })
        }
    }
    val saved by remember(store) { store?.tasks ?: MutableStateFlow(emptyList()) }.collectAsState()
    val slots by remember(flags) { flags.capsuleSlotsChanges() }.collectAsState(flags.capsuleSlots())
    val holdToTalk by remember(flags) { flags.capsuleHoldToTalkChanges() }.collectAsState(flags.capsuleHoldToTalk())
    // 没开Voice时扇形里None「Talk」,删了的那格也不Use成它(和扇形同一套,见 CapsuleLauncher.resolve)
    val speech by remember { (context.applicationContext as? VexiaZovexApp)?.speech?.choice ?: MutableStateFlow(SpeechChoice.Off) }.collectAsState()
    // 钉在四格里的Mini apps的Name:有这样的格子时才在Background读一次登记;没读到(null)时那格用「Mini apps」兜底,不当成删了
    val hasMiniApp = slots.any { it.entry == LaunchEntry.MiniApp }
    val miniApps by produceState<Map<String, String>?>(null, hasMiniApp) {
        value = if (!hasMiniApp) null else withContext(Dispatchers.IO) {
            runCatching { MiniApps.get(context).store.list().associate { it.id to it.name } }.getOrNull()
        }
    }
    val shown = CapsuleLauncher.resolve(slots, saved, canTalk = speech != SpeechChoice.Off, miniApps = miniApps)
    var swapping by remember { mutableStateOf<Int?>(null) }
    val scroll = rememberScrollState()
    val reorder = rememberReorderableRowsState(
        ids = slots.map(CapsuleLauncher::key), scroll = scroll,
        onStart = {},
        onSave = { order ->
            // 拖完的顺序Use回四格;不是这四格的一种排法时 reorder 原样Back,不会存成重复or缺格
            flags.setCapsuleSlots(CapsuleLauncher.reorder(slots, order))
            true
        },
    )
    val c = VexiaZovexTheme.colors

    PageScaffold(stringResource(R.string.capsule_entries_title), onBack, scrollState = scroll,
        viewportModifier = Modifier.onGloballyPositioned { reorder.viewport = it.boundsInWindow() }) {
        GroupLabel(stringResource(R.string.capsule_entries_auto))
        GroupCard(note = stringResource(R.string.capsule_entries_auto_foot)) {
            ListRow(
                VexiaZovexIcons.Spark, stringResource(R.string.capsule_entries_status), stringResource(R.string.capsule_entries_status_detail),
                first = true, titleColor = c.ink3,
            )
            ListRow(VexiaZovexIcons.EyeOff, stringResource(R.string.capsule_arc_hide), stringResource(R.string.capsule_entries_hide_detail), titleColor = c.ink3)
        }

        GroupLabel(stringResource(R.string.capsule_entries_fixed))
        GroupCard(note = stringResource(R.string.capsule_entries_fixed_foot)) {
            slots.forEachIndexed { index, slot ->
                val id = CapsuleLauncher.key(slot)
                key(id) {
                    ReorderableRow(reorder, id, index, "capsule-entry-drag-$index") { first, dragHandle ->
                        val task = savedTask(slot, saved)
                        ListRow(
                            launchIcon(slot.entry), slotLabel(slot, task, miniApps),
                            // 删了的那条(Saved tasks", "Mini apps):写明扇形里此刻用哪个入口代替
                            subtitle = shown.getOrNull(index)?.takeIf { slot.entry.hasId && it != slot }
                                ?.let { stringResource(R.string.capsule_entries_deleted_detail, slotLabel(it, savedTask(it, saved), miniApps)) },
                            first = first, titleMaxLines = 1,
                            onClick = { if (!reorder.busy) swapping = index },
                            modifier = Modifier.testTag("capsule-entry-$index"),
                        ) { dragHandle() }
                    }
                }
            }
        }

        GroupCard(note = stringResource(R.string.capsule_entries_hold_to_talk_foot)) {
            ListRow(
                VexiaZovexIcons.Mic, stringResource(R.string.capsule_entries_hold_to_talk), first = true,
                onClick = { flags.setCapsuleHoldToTalk(!holdToTalk) },
                modifier = Modifier.focusHighlightTarget(SettingsFocusKey.CAPSULE_HOLD_TO_TALK),
            ) {
                VexiaZovexSwitch(holdToTalk, flags::setCapsuleHoldToTalk, Modifier.testTag("capsule-hold-to-talk"))
            }
        }
    }

    val index = swapping
    val current = index?.let(slots::getOrNull)
    if (index != null && current != null) {
        val title = stringResource(R.string.capsule_entries_swap, slotLabel(current, savedTask(current, saved), miniApps))
        val actions = CapsuleLauncher.candidates(slots, saved).map { candidate ->
            SheetAction(slotLabel(candidate, savedTask(candidate, saved)), launchIcon(candidate.entry)) {
                // 候选里None已在四格里的,UseUp去总是四个不重复的(replace 另外再守一道)
                flags.setCapsuleSlots(CapsuleLauncher.replace(slots, index, candidate))
            }
        }
        ActionSheet(title, actions, onDismiss = { swapping = null })
    }
}

/** 这一格Use进来的那条Saved tasks;不是Saved tasks那格,or那条已经删了时为 null。 */
private fun savedTask(slot: LaunchSlot, saved: List<RecommendedTask>): RecommendedTask? =
    if (slot.entry == LaunchEntry.Saved) saved.firstOrNull { it.id == slot.taskId } else null

/**
 * 一格的Name:Saved tasks用它的Title,已经删了的写明「Deleted saved task」;Mini apps用它的Name([miniApps] 还没读到时用「Mini apps」),
 * 读到了却None它时写明「Deleted mini app」。
 */
@Composable
private fun slotLabel(slot: LaunchSlot, task: RecommendedTask?, miniApps: Map<String, String>? = null): String = when (slot.entry) {
    LaunchEntry.MiniApp -> when (val name = miniAppSlotName(slot.taskId, miniApps)) {
        MiniAppSlotName.Loading -> CapsuleLauncher.label(slot.entry)
        is MiniAppSlotName.Named -> name.name
        MiniAppSlotName.Deleted -> stringResource(R.string.miniapp_capsule_deleted)
    }
    LaunchEntry.Saved -> task?.title ?: stringResource(R.string.capsule_entries_deleted)
    else -> CapsuleLauncher.label(slot.entry)
}

/** 钉着Mini apps的那格叫什么：登记还没读到", "读到了它的Name", "读到了却None它" (deleted)"。 */
internal sealed interface MiniAppSlotName {
    data object Loading : MiniAppSlotName
    data class Named(val name: String) : MiniAppSlotName
    data object Deleted : MiniAppSlotName
}

/** [miniApps] 是登记里的 id → Name，还没读到时为 null。 */
internal fun miniAppSlotName(appId: String?, miniApps: Map<String, String>?): MiniAppSlotName = when {
    miniApps == null -> MiniAppSlotName.Loading
    else -> miniApps[appId]?.let(MiniAppSlotName::Named) ?: MiniAppSlotName.Deleted
}
