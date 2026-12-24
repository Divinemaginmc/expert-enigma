package com.wangzan101.vexia_zovex.ui.components

import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexSpace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 子页面的骨架:页面底 + 带Back的顶栏 + 一列可Scroll的Content(LeftRight留 [VexiaZovexSpace.Page],避开导航栏)。
 * Content里直接放 [GroupLabel] / [GroupCard] / [FooterNote]。
 * [scrollState] 不给时用本页自己组合里记的,本页一Leave组合就丢;在一处切页Show", "翻回来要停在原位的页面,
 * 由切页的一方经 [PageScrolls] 给进来。
 */
@Composable
fun PageScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState? = null,
    viewportModifier: Modifier = Modifier,
    /** 顶栏Right边的按钮(例如「Edit」)。 */
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = scrollState ?: rememberScrollState()
    // 带着Location重New进入组合(切页回来)时,首帧布局里晚一帧才出来的Content(读Data后才长出来的行", "卡片)还没占位,
    // 可ScrollUp限偏Small,带着的Location会被截短:等Up限长回来", "这期间没人动过,再放回原来的Location。
    // 带进来的Location要在组合里读:LaunchedEffect 的协程是派发后才跑的,那时首帧布局可能已经把它截短了
    val wanted = remember(scroll) { scroll.value }
    val placed = remember(scroll) { CompletableDeferred<Unit>() }
    if (scrollState != null) LaunchedEffect(scroll) {
        placed.await()
        val clippedTo = scroll.value
        if (wanted > clippedTo && clippedTo == scroll.maxValue) {
            withTimeoutOrNull(CLIPPED_RESTORE_MS) { snapshotFlow { scroll.maxValue }.first { it >= wanted } }
            if (scroll.value == clippedTo && scroll.maxValue >= wanted) scroll.scrollTo(wanted)
        }
    }
    PageBackground(modifier) {
        Column(Modifier.fillMaxSize()) {
            TopBar(title, VexiaZovexIcons.Back, onBack, stringResource(R.string.back), right = actions)
            Column(
                Modifier.weight(1f).fillMaxWidth().then(viewportModifier)
                    .onPlaced { placed.complete(Unit) }
                    .verticalScroll(scroll)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = VexiaZovexSpace.Page),
            ) {
                Spacer(Modifier.height(VexiaZovexSpace.S4))
                content()
                Spacer(Modifier.height(VexiaZovexSpace.S24))
            }
        }
    }
}

/** 带着的Location被首帧截短后,最多等这么久让晚一帧的Content出来;再久就当Content确实变短了。 */
private const val CLIPPED_RESTORE_MS = 500L

/**
 * 按页记着的ScrollLocation,给在一处切页Show的 [PageScaffold] 页面用:切到别的页时Current页Leave组合,
 * 它自己 [rememberScrollState] 记的Location随之丢掉,切回来就回到顶部。Location放在切页的那一位
 * (翻页期间一直在组合里),各页用 [of] 取自己的交给 [PageScaffold] 的 `scrollState`;
 * 页面重建(Use界面Language", "进程被回收后Restore)时经 [Saver] 带回来。存Down来的Location按枚举名记,一处翻页的页面要在同一个枚举里。
 */
class PageScrolls(saved: Map<String, Any?> = emptyMap()) {
    /** 重建前各页存Down来的Location,那一页第一次被取到时顶Up。 */
    private val pending = saved.mapValues { (_, position) -> (position as? Number)?.toInt() ?: 0 }.toMutableMap()
    private val states = HashMap<Enum<*>, ScrollState>()

    /** [page] 这一页的ScrollStatus,第一次取时New。 */
    fun of(page: Enum<*>): ScrollState = states.getOrPut(page) {
        ScrollState(0).also { it.dispatchRawDelta((pending.remove(page.name) ?: 0).toFloat()) }
    }

    companion object {
        val Saver: Saver<PageScrolls, Any> = mapSaver(
            save = { scrolls -> scrolls.states.mapKeys { (page, _) -> page.name }.mapValues { (_, state) -> state.value } },
            restore = { PageScrolls(it) },
        )
    }
}
