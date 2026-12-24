package com.wangzan101.vexia_zovex.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Line end的Value占多宽:Title要得少时,Value要多宽给多宽(「关于 Vexia Zovex」旁边的「0.1.62 可Update」一个字都不省);
 * Title和Value都长", "一行放不Down时,Value退到比例Up限,Title拿剩Down的。
 */
@RunWith(AndroidJUnit4::class)
class RowTrailingWidthTest {
    @get:Rule val compose = createComposeRule()

    private val value = "0.1.62 可Update"

    private fun row(title: String) {
        compose.setContent {
            VexiaZovexTheme {
                Column(Modifier.width(360.dp)) {
                    ListRow(null, title, modifier = Modifier.testTag("row")) {
                        RowValue(value, modifier = Modifier.testTag("value"))
                        RowChevron()
                    }
                    // 同样字号单独量一次:放得Down时行里的Value应当和它一样宽
                    Text(value, Modifier.testTag("ruler"), style = VexiaZovexType.Value, maxLines = 1)
                }
            }
        }
    }

    private fun width(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { (it.right - it.left).value }

    @Test
    fun shortTitleLeavesTheValueAllTheRoomItNeeds() {
        row("关于 Vexia Zovex")
        assertEquals("「$value」应该一个字都不省", width("ruler"), width("value"), 1f)
    }

    @Test
    fun longTitleAndLongValueEachGiveWay() {
        val title = "这是一个很长很长的Settings项Title,长到一行放不Down"
        row(title)
        val rowWidth = width("row")
        val titleWidth = compose.onNodeWithText(title).getUnclippedBoundsInRoot().let { (it.right - it.left).value }
        assertTrue("Value不该占到半行以Up:${width("value")} / $rowWidth", width("value") <= rowWidth * 0.52f)
        assertTrue("Title不该被挤没:$titleWidth / $rowWidth", titleWidth >= rowWidth * 0.4f)
    }
}
