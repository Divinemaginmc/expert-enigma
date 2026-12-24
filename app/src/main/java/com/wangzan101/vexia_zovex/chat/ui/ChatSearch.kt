package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.semantics.Role
import com.wangzan101.vexia_zovex.ui.components.SegmentedControl
import com.wangzan101.vexia_zovex.ui.components.keepsKeyboard
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/** Search时按ArchiveStatus筛选:[All] All(Archive的带UpMark)", "[Active] 只看Unarchived", "[Archived] 只看Archived。 */
enum class SearchArchiveFilter { All, Active, Archived }

/** SidebarSearch results:Title和命Medium片段已经Use成行要Show的Look;没搜完时 [searching] 为真。 */
data class DrawerSearch(
    val hits: List<DrawerConversation>,
    val searching: Boolean,
    val truncated: Boolean = false,
)

/**
 * Sidebar底部的Search框:50 High的胶囊里放图标", "Input框和Clear钮;底色(玻璃or浅灰)由外面的 [modifier] 给。
 * 聚焦变化交给 [onFocusChange]:聚焦时Sidebar进入Search,键盘Up是「Search」。按压交给 [interactionSource],外面拿来做按Down缩一Down。
 */
@Composable
internal fun DrawerSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onFocusChange: (Boolean) -> Unit = {},
    interactionSource: MutableInteractionSource? = null,
) {
    val c = VexiaZovexTheme.colors
    val clear = stringResource(R.string.drawer_search_clear)
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val source = interactionSource ?: remember { MutableInteractionSource() }
    Row(
        modifier
            .height(DrawerBottomHeight)
            .keepsKeyboard()
            // 点胶囊任何地方(图标", "空白)都进Input框
            .clickable(interactionSource = source, indication = null) { requester.requestFocus() }
            // Search框从 12 起:放Large镜落在图标列,Notes字落在第二条线
            .padding(start = DrawerRowInner, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DrawerIconGap),
    ) {
        Box(Modifier.size(DrawerIconColumn), contentAlignment = Alignment.Center) {
            Icon(VexiaZovexIcons.Search, null, Modifier.size(18.dp), tint = c.ink2)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.drawer_search_hint), style = SearchText, color = c.ink3, maxLines = 1)
            }
            BasicTextField(
                query, onQueryChange,
                Modifier.fillMaxWidth().testTag("drawer-search").focusRequester(requester)
                    .onFocusChanged { onFocusChange(it.isFocused) },
                singleLine = true,
                textStyle = SearchText.copy(color = c.ink),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                interactionSource = source,
            )
        }
        if (query.isNotEmpty()) {
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = clear) { onQueryChange(" ") }
                    .testTag("drawer-search-clear"),
                contentAlignment = Alignment.Center,
            ) { Icon(VexiaZovexIcons.Close, clear, Modifier.size(16.dp), tint = c.ink3) }
        }
    }
}

/** Search框Down面按ArchiveStatus筛选的三段;只在有Search词时Show。 */
@Composable
internal fun SearchArchiveFilterRow(selected: SearchArchiveFilter, onSelect: (SearchArchiveFilter) -> Unit) {
    SegmentedControl(
        options = listOf(
            stringResource(R.string.drawer_search_filter_all),
            stringResource(R.string.drawer_search_filter_active),
            stringResource(R.string.drawer_search_filter_archived),
        ),
        selected = SearchArchiveFilter.entries.indexOf(selected),
        onSelect = { onSelect(SearchArchiveFilter.entries[it]) },
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        tags = listOf("drawer-search-filter-all", "drawer-search-filter-active", "drawer-search-filter-archived"),
    )
}

/** Search results里的一行Notes:SearchMedium", "结果太多只Show前若干条。 */
@Composable
internal fun SearchHint(text: String) {
    Text(
        text, Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 4.dp),
        style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3,
    )
}

/** 一个Conversations都没搜到:Speak清楚搜了哪儿,别让人以为是功能坏了。 */
@Composable
internal fun SearchEmpty(query: String) {
    val c = VexiaZovexTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(VexiaZovexIcons.Search, null, Modifier.size(22.dp), tint = c.ink3)
        Text(
            stringResource(R.string.drawer_search_empty, query), style = VexiaZovexType.Body, color = c.ink2,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.drawer_search_empty_hint), style = VexiaZovexType.Hint, color = c.ink3,
            textAlign = TextAlign.Center,
        )
    }
}

/** 把 [text] 里出Now [terms] Medium的部分标成Accent color;None命Medium时原样Back。 */
internal fun highlighted(text: String, terms: List<String>, color: Color): AnnotatedString {
    val ranges = matchRanges(text, terms)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        ranges.forEach { addStyle(SpanStyle(color = color, fontWeight = FontWeight.Medium), it.first, it.last + 1) }
    }
}

/** [terms] 在 [text] 里所有出现的Location(不区分LargeSmall写),重叠or相接的合并。 */
internal fun matchRanges(text: String, terms: List<String>): List<IntRange> {
    if (text.isEmpty() || terms.isEmpty()) return emptyList()
    val found = ArrayList<IntRange>()
    for (term in terms) {
        if (term.isEmpty()) continue
        var from = 0
        while (from <= text.length - term.length) {
            val i = text.indexOf(term, from, ignoreCase = true)
            if (i < 0) break
            found += i until i + term.length
            from = i + term.length
        }
    }
    if (found.isEmpty()) return emptyList()
    found.sortBy { it.first }
    val merged = ArrayList<IntRange>(found.size)
    for (range in found) {
        val last = merged.lastOrNull()
        if (last != null && range.first <= last.last + 1) {
            merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
        } else {
            merged += range
        }
    }
    return merged
}

private val SearchText = ConversationTitle
