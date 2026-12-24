package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.foundation.clickable
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexSheet
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTaskView
import dev.chrisbanes.haze.HazeState
import com.wangzan101.vexia_zovex.ui.components.GlassSurface
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSize
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/** Chat页RightUp角 ⋯:Skydive live control", "通话Records", "这个Conversations里的事", "AutomaticRead aloud", "通话Settings", "Export conversation(Conversations里有Messages时才有)。New chat在顶栏的笔和Sidebar里,这里不重复。 */
@Composable
internal fun ChatMoreMenu(
    haze: HazeState?,
    onRecords: () -> Unit,
    onTasks: () -> Unit,
    onCallSettings: () -> Unit,
    onExport: (() -> Unit)? = null,
    /** 「Skydive live control」:放在最Up面;为 null 时不Show。 */
    onSkydive: (() -> Unit)? = null,
    /** 放在顶栏共用的玻璃块里:只画图标,不自带底。 */
    bare: Boolean = false,
    onAutoRead: (() -> Unit)? = null,
) {
    val c = VexiaZovexTheme.colors
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.more)
    Box {
        if (bare) {
            TopBarIcon(VexiaZovexIcons.More, label, "chat-more") { open = true }
        } else GlassSurface(modifier = Modifier.size(VexiaZovexSize.IconButton), haze = haze, shape = CircleShape) {
            Box(
                Modifier.fillMaxSize().clip(CircleShape).clickable(onClickLabel = label) { open = true }.testTag("chat-more"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(VexiaZovexIcons.More, label, Modifier.size(VexiaZovexSize.Icon), tint = c.ink)
            }
        }
        // 圆角跟着顶栏那几块按钮走(TopBarShape,14dp),不再用卡片那档 16dp
        DropdownMenu(open, { open = false }, shape = TopBarShape) {
            onSkydive?.let { go -> MenuRow(R.string.skydive_title, VexiaZovexIcons.TouchControl, "chat-menu-skydive") { open = false; go() } }
            MenuRow(R.string.voicecall_records, VexiaZovexIcons.Clock, "chat-menu-records") { open = false; onRecords() }
            MenuRow(R.string.chat_menu_tasks, VexiaZovexIcons.ListChecks, "chat-menu-tasks") { open = false; onTasks() }
            onAutoRead?.let { select ->
                MenuRow(R.string.chat_auto_read, VexiaZovexIcons.Sound, "chat-menu-auto-read") { open = false; select() }
            }
            MenuRow(R.string.voicecall_settings, VexiaZovexIcons.Wave, "chat-menu-call-settings") { open = false; onCallSettings() }
            onExport?.let { export -> MenuRow(R.string.export_conversation, VexiaZovexIcons.Share, "chat-menu-export") { open = false; export() } }
        }
    }
}

/** 顶栏三块玻璃的形状:圆角收一点,不做成胶囊。 */
internal val TopBarShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)

/** 顶栏玻璃块里的一个图标:None自己的底,按Down只有水波。 */
@Composable
internal fun TopBarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tag: String,
    badge: Boolean = false,
    onClick: () -> Unit,
) {
    val c = VexiaZovexTheme.colors
    Box(
        Modifier.size(width = 44.dp, height = VexiaZovexSize.IconButton + 4.dp).clip(TopBarShape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = label, onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(VexiaZovexSize.Icon), tint = c.ink)
        if (badge) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 9.dp).size(8.dp)
                    .background(c.bg, CircleShape).padding(1.dp).background(c.accent, CircleShape),
            )
        }
    }
}

@Composable
private fun MenuRow(text: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(text)) },
        leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) },
        onClick = onClick,
        modifier = Modifier.testTag(tag),
    )
}

/** 前台在这个Conversations里派过的一件事:[goal] 是交给Background的原话,[view] 是它此刻还在前台名单Up时的Look。 */
internal data class DeskTaskItem(val taskId: String, val goal: String, val view: DeskTaskView?)

/**
 * 这个Conversations里前台派过的每件事,New派的在Up。派单记在每一轮的 [Exchange.deskTasks] 里
 * (汇报那一轮的第一件是被汇报的那件,不算New派);还在前台名单Up的补Up它此刻的Look。
 */
internal fun deskTaskItems(exchanges: List<Exchange>, active: List<DeskTaskView>): List<DeskTaskItem> {
    val goals = LinkedHashMap<String, String>()
    exchanges.forEach { ex -> ex.deskCards.forEach { goals.putIfAbsent(it, ex.goal) } }
    active.forEach { goals.putIfAbsent(it.taskId, it.goal.orEmpty()) }
    val views = active.associateBy { it.taskId }
    return goals.map { (id, goal) ->
        val view = views[id]
        DeskTaskItem(id, view?.goal?.takeIf(String::isNotBlank) ?: goal, view)
    }.asReversed()
}

/** 「这个Conversations里的事」:每件一行(Name", "原话", "还On it的标阶段);点一行进它的Run records。[titles] 是各件会话起OKTitle。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeskTasksSheet(items: List<DeskTaskItem>, titles: Map<String, String>, onPick: (DeskTaskItem) -> Unit, onDismiss: () -> Unit) {
    val c = VexiaZovexTheme.colors
    VexiaZovexSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp).testTag("desk-tasks-sheet")) {
            Text(stringResource(R.string.chat_menu_tasks), Modifier.padding(horizontal = 16.dp), style = VexiaZovexType.BodyStrong, color = c.ink)
            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.desk_tasks_empty),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = VexiaZovexType.Caption, color = c.ink3,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                itemsIndexed(items, key = { _, it -> it.taskId }) { i, item ->
                    val title = item.view?.title?.takeIf(String::isNotBlank) ?: titles[item.taskId] ?: item.goal
                    val phase = item.view?.let { deskPhaseStyle(it) }
                    ListRow(
                        VexiaZovexIcons.ListChecks, title,
                        subtitle = item.goal.takeIf { it.isNotBlank() && it != title },
                        first = i == 0,
                        detail = phase?.label,
                        detailColor = phase?.fg ?: c.ink3,
                        onClick = { onPick(item) },
                        modifier = Modifier.testTag("desk-task-item"),
                    )
                }
            }
        }
    }
}
