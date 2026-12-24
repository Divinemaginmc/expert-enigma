package com.wangzan101.vexia_zovex.proactive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.PageBackground
import com.wangzan101.vexia_zovex.ui.components.TopBar
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexRadius
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSpace
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme

// ---- 页面的骨架:长列表一行一项按需渲染 ----

/** 带Back的顶栏Down面一个按需渲染的列表(和 [PageScaffold] 一样的留白,只是不一次把所有行都画出来)。 */
@Composable
internal fun LazyPage(title: String, onBack: () -> Unit, state: LazyListState, content: LazyListScope.() -> Unit) {
    PageBackground {
        Column(Modifier.fillMaxSize()) {
            TopBar(title, VexiaZovexIcons.Back, onBack, stringResource(R.string.back))
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
                state = state,
                contentPadding = PaddingValues(start = VexiaZovexSpace.Page, end = VexiaZovexSpace.Page, top = VexiaZovexSpace.S4, bottom = VexiaZovexSpace.S24),
                content = content,
            )
        }
    }
}

/** 一张卡片里的各项:行([row],有分隔线)和Speak明([note],None)。 */
internal class CardRows {
    class Entry(val key: String?, val isRow: Boolean, val content: @Composable (first: Boolean) -> Unit)

    val entries = ArrayList<Entry>()

    /** [key]:这一行指的东西(句子的 id 之类),列表变了它也认得出是同一行;None就按Location。[first]:它前面这张卡里None yet别的行。 */
    fun row(key: String? = null, content: @Composable (first: Boolean) -> Unit) {
        entries += Entry(key, true, content)
    }

    fun note(content: @Composable () -> Unit) {
        entries += Entry(null, false) { content() }
    }
}

/** 一张卡拆成懒加载的行时,每行的圆角:首行Up圆", "末行Down圆。 */
private fun cardRowShape(i: Int, n: Int): RoundedCornerShape {
    val r = VexiaZovexRadius.Card
    return RoundedCornerShape(
        topStart = if (i == 0) r else 0.dp, topEnd = if (i == 0) r else 0.dp,
        bottomStart = if (i == n - 1) r else 0.dp, bottomEnd = if (i == n - 1) r else 0.dp,
    )
}

/**
 * 懒加载列表里的一张分组卡片([GroupCard] 的Look,拆成一行一项)。[id] 在这一页里不能重复。
 * 列表里的 key 重了会崩,所以行自己带的 key 万一重了(存着的Data里有两个一样的 id)就退回按Location。
 */
internal fun LazyListScope.card(id: String, build: CardRows.() -> Unit) {
    val entries = CardRows().apply(build).entries
    if (entries.isEmpty()) return
    val firstRow = entries.indexOfFirst { it.isRow }
    val seen = HashSet<String>()
    val keys = entries.mapIndexed { i, e -> e.key?.let { "$id/k:$it" }?.takeIf(seen::add) ?: "$id/#$i" }
    itemsIndexed(entries, key = { i, _ -> keys[i] }, contentType = { _, e -> if (e.isRow) 1 else 0 }) { i, e ->
        Box(
            Modifier.fillMaxWidth().padding(bottom = if (i == entries.lastIndex) 12.dp else 0.dp)
                .clip(cardRowShape(i, entries.size)).background(VexiaZovexTheme.colors.surface),
        ) { e.content(i == firstRow) }
    }
}

internal fun LazyListScope.label(id: String, text: @Composable () -> String) {
    item(key = "label:$id", contentType = 2) { GroupLabel(text()) }
}
