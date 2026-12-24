package com.wangzan101.vexia_zovex.chat.ui


import androidx.compose.foundation.layout.Spacer
import com.wangzan101.vexia_zovex.ui.components.SquircleShape
import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import com.wangzan101.vexia_zovex.chat.DeleteBatch
import com.wangzan101.vexia_zovex.chat.Project
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape

import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.chat.ConversationSearch
import com.wangzan101.vexia_zovex.settings.Prerequisites
import androidx.compose.ui.geometry.Rect
import com.wangzan101.vexia_zovex.ui.components.VexiaZovexLogo
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.WordmarkWeight

/**
 * Sidebar:从起始边随Chat卡片一起滑出。顶部Left边是标志,Right边是Settings(要处理的问题or有New版时带Small红点);
 * Down面是功能列表(Long-press to reorder,「More」那一行是分界线),再Down面是Running", "Project", "Pin和Recent的Conversations;
 * 最底Down悬着Search框和New chat两块玻璃,Conversations从它们Down面滚过。点Search框进入Search:功能列表Collapse,只列结果,Search栏跟着键盘Move up。
 * Open和关Up由外面的抽屉管,这里只摆Content,点了什么交给回调。
 */
@Composable
fun ChatDrawer(
    check: Prerequisites.Check,
    sections: DrawerSections,
    /** Search框里的字;非空时Sidebar进入Search results,入口区让位给结果。 */
    query: String = " ",
    onQueryChange: (String) -> Unit = {},
    /** Current查询的结果;还没搜完时 [DrawerSearch.searching] 为真。 */
    search: DrawerSearch? = null,
    /** 有Search索引就ShowSearch框;NoneConversations也Always。 */
    canSearch: Boolean = false,
    /** Search results的Archive筛选:All / 只看Unarchived / 只看Archived。 */
    searchFilter: SearchArchiveFilter = SearchArchiveFilter.All,
    onSearchFilterChange: (SearchArchiveFilter) -> Unit = {},
    onNew: () -> Unit,
    /** 功能列表里各功能点了做什么。 */
    onPlans: () -> Unit = {},
    onMiniApps: () -> Unit = {},
    onFiles: () -> Unit = {},
    onSavedTasks: () -> Unit = {},
    onBrowser: () -> Unit = {},
    onTeach: () -> Unit = {},
    onCalls: () -> Unit = {},
    /** 让 AI 用 Vexia Zovex", "Messaging channels:和Settings里进去的是同一页。 */
    onConnectAi: () -> Unit = {},
    onChannels: () -> Unit = {},
    onSettings: () -> Unit,
    onOpen: (DrawerConversation) -> Unit,
    onAbout: () -> Unit = {},
    /** 有New版:SettingsLeft边出「Update」按钮,点开New版Speak明。 */
    onUpdate: (() -> Unit)? = null,
    /** Long-pressing一条存过的Conversations:在它原地弹出ActionsMenu(Pin", "Rename chat", "Delete);带Up那一行在窗口里的Location和LargeSmall。 */
    onActions: (DrawerConversation, Rect) -> Unit = { _, _ -> },
    /** Select模式:每行Left边出现勾选框,点一行是勾选;底部Use成「已选 N 条 / Select all / Delete」。 */
    selecting: Boolean = false,
    selected: Set<String> = emptySet(),
    onExitSelect: () -> Unit = {},
    onToggleSelect: (DrawerConversation) -> Unit = {},
    onSelectAll: () -> Unit = {},
    onDeleteSelected: () -> Unit = {},
    /** 批量Unarchive。 */
    onUnarchiveSelected: () -> Unit = {},
    /** 批量Archive。 */
    onArchiveSelected: () -> Unit = {},
    /** 批量Delete的进度和结果;在底部Show,删完过几秒由外面清掉。 */
    deleteBatch: DeleteBatch? = null,
    /** 批量Archive的结果;在底部Show,过几秒由外面清掉。 */
    archiveBatch: ArchiveBatch? = null,
    /** 刚Archive的那一条;底部Show「Undo」,过几秒由外面清掉。 */
    archiveUndo: ArchiveUndo? = null,
    onUndoArchive: () -> Unit = {},
    /** Archive视图里列出的Conversations;按ArchiveTime倒序。 */
    archived: List<DrawerConversation> = emptyList(),
    /** 正在看Archive视图:列表Use成ArchiveConversations,Search框和导航入口Collapse。 */
    archivedView: Boolean = false,
    onOpenArchive: () -> Unit = {},
    onExitArchive: () -> Unit = {},
    showProjectsSection: Boolean = false,
    collapsedProjects: Set<String> = emptySet(),
    onToggleProject: (String) -> Unit = {},
    onNewProject: () -> Unit = {},
    onNewInProject: (String) -> Unit = {},
    onProjectActions: (Project, Rect) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    containerColor: Color = VexiaZovexTheme.colors.bg,
    permanent: Boolean = false,
    open: Boolean = true,
    onShowScreen: (() -> Unit)? = null,
) {
    val c = VexiaZovexTheme.colors
    val searchActive = canSearch && !archivedView && query.isNotBlank()
    val searchResults = search.takeIf { searchActive }
    val selectableIds = remember(sections, archived, archivedView, searchResults) {
        drawerSelectableIds(sections, archived, archivedView, searchResults)
    }
    val selectedCount = selected.count { it in selectableIds }
    val allSelected = selectableIds.isNotEmpty() && selectedCount == selectableIds.size
    // 点进Search框就进入Search:功能列表Collapse,底栏Use成浅灰Search框加「Cancel」;有字时列表Use成结果(从Search进Select时结果留着)
    var searchFocused by remember { mutableStateOf(false) }
    val searchMode = canSearch && !selecting && !archivedView && (searchFocused || query.isNotBlank())
    val focusManager = LocalFocusManager.current
    val haze = remember { HazeState() }
    val barShown = !selecting && !archivedView
    Column(
        modifier.fillMaxHeight().then(if (permanent) Modifier else Modifier.widthIn(max = DrawerWidth)).fillMaxWidth()
            .background(containerColor)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars))
            .testTag("drawer"),
    ) {
        // 刊头:logo 和「Vexia Zovex」是要看的,不加底,Down面留空和功能列表分开;Settings是要按的,做成玻璃圆,在底部「New chat」正Up方
        Row(
            Modifier.fillMaxWidth().height(68.dp).padding(start = DrawerEdge, end = DrawerRowOuter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VexiaZovexLogo(28.dp, shape = SquircleShape)
            Spacer(Modifier.width(10.dp))
            // 系统字", "Medium等字重:「Vexia Zovex」只是署名,不抢Down面的功能
            Text("Vexia Zovex", style = VexiaZovexType.Title.copy(fontSize = 20.sp, fontWeight = WordmarkWeight), color = c.ink)
            Spacer(Modifier.weight(1f))
            // Select从Long-pressingMenu进;进去以后这里Use成「Cancel」,Back键同样能退出
            if (selecting) HeaderAction(stringResource(R.string.cancel), "drawer-select-cancel", c.ink2, onExitSelect)
            else {
                onUpdate?.let { UpdateButton(haze, it); Spacer(Modifier.width(10.dp)) }
                NewChatButton(haze, onClick = onNew)
            }
        }
        Spacer(Modifier.height(10.dp))
        // User自己的东西和常用功能;Settings里只放Configuring
        val entries = listOf(
            // 在Phone外面找 Vexia Zovex:别的 AI 来用它", "从Chat软件发任务;地球留给Browser,这里用链接和Conversations气泡
            DrawerEntry("connect", VexiaZovexIcons.Link, stringResource(R.string.mcp_title), "drawer-connect-ai", onConnectAi),
            DrawerEntry("channels", VexiaZovexIcons.Chats, stringResource(R.string.messaging_channels_title), "drawer-channels", onChannels),
            DrawerEntry("saved", VexiaZovexIcons.Star, stringResource(R.string.recommendations_title), "drawer-saved-tasks", onSavedTasks),
            DrawerEntry("plans", VexiaZovexIcons.Clock, stringResource(R.string.drawer_plans), "drawer-plans", onPlans),
            // Device folders留给Project,Files库用文档图标
            DrawerEntry("files", VexiaZovexIcons.Doc, stringResource(R.string.file_library_title), "drawer-files", onFiles),
            DrawerEntry("browser", VexiaZovexIcons.Globe, stringResource(R.string.drawer_browser), "drawer-browser", onBrowser),
            DrawerEntry("mini", VexiaZovexIcons.Cube, stringResource(R.string.miniapp_flag_title), "drawer-miniapps", onMiniApps),
            DrawerEntry("calls", VexiaZovexIcons.Handset, stringResource(R.string.drawer_calls), "drawer-calls", onCalls),
            DrawerEntry("teach", VexiaZovexIcons.Hand, stringResource(R.string.teach_title), "drawer-teach", onTeach),
            // Project是进阶用法:None yetProject时New入口排在这里(Default收在「More」里);建了Project以后Down面有「Project」段,Title旁的「+」就是入口,这里不再重复
            DrawerEntry("project", VexiaZovexIcons.FolderPlus, stringResource(R.string.drawer_new_project), "drawer-new-project", onNewProject),
        ).filter { it.key != "project" || !showProjectsSection }
        // Search时Search框Down面按ArchiveStatus筛;Archive视图里NoneSearch,自然也None这一行
        if (searchActive && !selecting) SearchArchiveFilterRow(searchFilter, onSearchFilterChange)
        // 普通列表的ScrollLocation在抽屉Collapse和切入Search/Archive期间保留;Collapse时不挂载 LazyColumn,避免空列表把Location夹回顶部
        val normalList = rememberLazyListState()
        val normalFirst = drawerNormalFirstKey(sections, showProjectsSection, hasArchiveEntry = !selecting && archived.isNotEmpty())
        var lastNormalFirst by remember { mutableStateOf<String?>(null) }
        val mode = when {
            searchActive -> DrawerListMode.Search
            archivedView -> DrawerListMode.Archive
            else -> DrawerListMode.Normal
        }
        val terms = remember(query) { ConversationSearch.termsOf(query) }
        // Archive视图按This week / This month / Earlier分组;分组也跟着列表走
        val archiveGrouping = remember(archived) { archiveGroups(archived, System.currentTimeMillis()) }
        Box(Modifier.fillMaxWidth().weight(1f).imePadding()) {
        if (open) {
            key(mode) {
                val list = when (mode) {
                    DrawerListMode.Normal -> normalList
                    DrawerListMode.Search, DrawerListMode.Archive -> rememberLazyListState()
                }
                if (mode == DrawerListMode.Normal) {
                    LaunchedEffect(normalFirst) {
                        val firstVisibleKey = normalList.layoutInfo.visibleItemsInfo.firstOrNull()?.key
                        if (shouldResetDrawerScrollToTop(lastNormalFirst, normalFirst, firstVisibleKey, normalList.firstVisibleItemScrollOffset)) {
                            normalList.requestScrollToItem(0)
                        }
                        lastNormalFirst = normalFirst
                    }
                } else if (mode == DrawerListMode.Search) {
                    LaunchedEffect(query, searchFilter) {
                        list.requestScrollToItem(0)
                    }
                }
                LazyColumn(
                    Modifier.fillMaxSize().hazeSource(haze), state = list,
                    // 底Down留出玻璃底栏的High度,Last一条也能滚Up来露出
                    contentPadding = PaddingValues(bottom = if (barShown) 84.dp else 12.dp),
                ) {
                    if (searchActive) {
                        item("h-search") { SectionLabel(stringResource(R.string.drawer_search_results)) }
                        // 扫正文期间一直Notes;Title命Medium已经列出来时也Notes,表示结果还会补全
                        if (search?.searching != false) item("searching") { SearchHint(stringResource(R.string.drawer_searching)) }
                        items(search?.hits.orEmpty(), key = { "s-${it.id}" }) {
                            // 「只看Archived」时每一行都是Archive的,None再标;其余筛选用ArchiveSmall图标把Collapse来的Conversations标出来
                            ConversationEntry(
                                it, onOpen, onActions, terms,
                                selecting = selecting, selected = it.id in selected, onToggleSelect = onToggleSelect,
                                showArchivedMark = searchFilter != SearchArchiveFilter.Archived, showProjectMark = true,
                            )
                        }
                        if (search != null && !search.searching && search.hits.isEmpty()) {
                            item("search-empty") { SearchEmpty(query) }
                        }
                        if (search?.truncated == true) {
                            item("search-more") { SearchHint(stringResource(R.string.drawer_search_truncated, ConversationSearch.MAX_HITS)) }
                        }
                    } else if (archivedView) {
                        item("h-archive") { ArchiveHeader(archived.size, onExitArchive) }
                        if (archived.isEmpty()) item("archive-empty") { ArchiveEmpty() }
                        archiveGrouping.forEach { group ->
                            item("h-archive-${group.period.name}") { SectionLabel(archivePeriodLabel(group.period)) }
                            items(group.rows, key = { "a-${it.id}" }) {
                                ConversationEntry(
                                    it, onOpen, onActions, showArchivedMark = false, showProjectMark = true,
                                    selecting = selecting, selected = it.id in selected, onToggleSelect = onToggleSelect,
                                )
                            }
                        }
                    } else {
                        // 功能列表一直占着第一项,Search", "Select时只是不画:整项拿掉再放回会让列表按Down一项定位,回来时功能列表被滚到Up面看不见
                        item("nav") {
                            if (!searchMode && !selecting) {
                                Column {
                                    DrawerNavList(entries, Modifier.padding(top = 2.dp, bottom = 4.dp))
                                    if (permanent) onShowScreen?.let {
                                        Column(Modifier.padding(horizontal = 12.dp)) { NavEntry(VexiaZovexIcons.Screens, stringResource(R.string.screens_preview), onClick = it) }
                                    }
                                }
                            }
                        }
                        if (sections.running.isNotEmpty()) {
                            item("h-running") { SectionLabel(stringResource(R.string.drawer_running)) }
                            items(sections.running, key = { "r-${it.id}" }) {
                                ConversationEntry(it, onOpen, onActions, selecting = selecting, selected = it.id in selected, onToggleSelect = onToggleSelect, showProjectMark = true)
                            }
                        }
                        if (showProjectsSection) {
                            item("h-projects") { ProjectsHeader(onNewProject = onNewProject) }
                            sections.projects.forEach { group ->
                                val collapsed = group.project.id in collapsedProjects
                                item("proj-h-${group.project.id}") {
                                    ProjectGroupHeader(
                                        project = group.project,
                                        count = group.rows.size,
                                        collapsed = collapsed,
                                        onToggle = { onToggleProject(group.project.id) },
                                        onNewChat = { onNewInProject(group.project.id) },
                                        onActions = { bounds -> onProjectActions(group.project, bounds) },
                                    )
                                }
                                if (!collapsed) {
                                    if (group.rows.isEmpty()) {
                                        item("proj-empty-${group.project.id}") {
                                            Text(
                                                stringResource(R.string.drawer_project_empty),
                                                Modifier.padding(start = ProjectContentStart, end = 20.dp, top = 2.dp, bottom = 6.dp),
                                                style = VexiaZovexType.Hint, color = c.ink3,
                                            )
                                        }
                                    } else {
                                        items(group.rows, key = { "proj-${group.project.id}-${it.id}" }) {
                                            ConversationEntry(
                                                it, onOpen, onActions, selecting = selecting, selected = it.id in selected,
                                                onToggleSelect = onToggleSelect, indent = ProjectRowIndent,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (sections.pinned.isNotEmpty()) {
                            item("h-pinned") { SectionLabel(stringResource(R.string.drawer_pinned)) }
                            items(sections.pinned, key = { "p-${it.id}" }) {
                                ConversationEntry(
                                    it, onOpen, onActions, selecting = selecting, selected = it.id in selected,
                                    onToggleSelect = onToggleSelect,
                                )
                            }
                        }
                        if (sections.recent.isNotEmpty()) {
                            item("h-recent") { SectionLabel(stringResource(R.string.drawer_recent)) }
                            items(sections.recent, key = { "c-${it.id}" }) {
                                ConversationEntry(
                                    it, onOpen, onActions, selecting = selecting, selected = it.id in selected,
                                    onToggleSelect = onToggleSelect,
                                )
                            }
                        }
                    }
                    if (!searchActive && !selecting && !archivedView && archived.isNotEmpty()) {
                        item("archive-entry") { ArchiveEntry(archived.size, onOpenArchive) }
                    }
                    item(DRAWER_END_KEY) { Box(Modifier.height(1.dp)) }
                }
            }
        }
        if (barShown) {
            // 屏幕最底Down一层淡淡的渐变,Conversations滑到玻璃附近慢慢变淡,不是一刀切断
            if (!searchMode) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(72.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, c.bg.copy(alpha = 0.75f)))),
                )
            }
            DrawerBottomBar(
                haze, searching = searchMode, canSearch = canSearch,
                query = query, onQueryChange = onQueryChange,
                onFocusChange = { searchFocused = it },
                onCancel = {
                    onQueryChange(" ")
                    focusManager.clearFocus()
                },
                settingsDot = !readiness(check).second,
                onSettings = onSettings,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        }
        // 批量Delete的进度 / 结果在底部停留几秒
        deleteBatch?.let { DeleteStatusBar(it) }
        archiveBatch?.let { ArchiveStatusBar(it) }
        if (!selecting) archiveUndo?.let { ArchiveUndoBar(it, onUndoArchive) }
        if (selecting) {
            val archivedSelection = if (searchResults == null) archivedView else searchResults.selectedArchiveState(selected, searchFilter)
            SelectBar(selectedCount, allSelected, onSelectAll, archivedSelection, onArchiveSelected, onUnarchiveSelected, onDeleteSelected)
        }
    }
}

private enum class DrawerListMode { Normal, Search, Archive }
