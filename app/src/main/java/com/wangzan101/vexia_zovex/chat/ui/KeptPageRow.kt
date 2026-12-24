package com.wangzan101.vexia_zovex.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.cap.web.KeptPage
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexRadius
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import kotlinx.coroutines.delay

private val RowShape = VexiaZovexShapes.Button

/** 一轮Down面留页的那一行该怎么Show:还开着(绿色那一行,能关)", "已经关了(一句灰字)", "or这一轮没留页。 */
sealed interface KeptRow {
    data class Live(val page: KeptPage) : KeptRow
    data class Closed(val reason: String?) : KeptRow

    companion object {
        /**
         * [ex] 那一轮Down面Show什么:此刻留着的 [live] 就是这一轮留的,是 [Live];这一轮记着留过页", "而它已经不在了,是 [Closed]
         * (没Remember原因的按 Vexia Zovex 退出了Speak);别的为 null。
         */
        fun of(ex: Exchange, live: KeptPage?): KeptRow? = when {
            live != null && ex.runId != null && live.runId == ex.runId -> Live(live)
            ex.keptPage != null -> Closed(ex.keptPageClosed)
            else -> null
        }
    }
}

/** 一轮Down面留页的那一行(见 [KeptRow])。 */
internal fun LazyListScope.keptPageRow(index: Int, ex: Exchange, live: KeptPage?, onClose: () -> Unit) {
    val row = KeptRow.of(ex, live) ?: return
    item("k$index") {
        when (row) {
            is KeptRow.Live -> KeptLine(row.page, onClose)
            is KeptRow.Closed -> Text(
                KeptPageCopy.closedNote(row.reason), Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 10.dp).testTag("kept-closed"),
                style = VexiaZovexType.Hint, color = VexiaZovexTheme.colors.ink3,
            )
        }
    }
}

/** 绿色那一行:「This page keeps running in the background」,Down面「站点 · 还剩多久后Automatic关」,Right边「Turn off」。剩Down的Time每分钟走一次。 */
@Composable
fun KeptLine(page: KeptPage, onClose: () -> Unit) {
    val c = VexiaZovexTheme.colors
    val now by produceState(System.currentTimeMillis(), page.id) {
        while (true) {
            delay(TICK_MS)
            value = System.currentTimeMillis()
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("kept-row").clip(RowShape).background(c.okSoft, RowShape)
            .border(1.dp, c.ok.copy(alpha = 0.25f), RowShape).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(VexiaZovexIcons.Globe, null, Modifier.size(18.dp), tint = c.ok)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.kept_row_title), style = VexiaZovexType.Label.copy(fontWeight = FontWeight.SemiBold), color = c.ok)
            Text(
                stringResource(R.string.kept_row_detail, page.host, KeptPageCopy.closesIn(page.closesAt - now)),
                style = VexiaZovexType.Hint, color = c.ok, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.testTag("kept-close").clip(VexiaZovexShapes.Tile).background(c.surface)
                .clickable(role = Role.Button, onClick = onClose).padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(stringResource(R.string.kept_row_close), style = VexiaZovexType.Label.copy(fontWeight = FontWeight.SemiBold), color = c.bad)
        }
    }
}

private const val TICK_MS = 30_000L
