package com.wangzan101.vexia_zovex.ui.components

import com.wangzan101.vexia_zovex.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexShapes
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType

/**
 * 二级页的骨架:页面底 + 顶栏(LeftUp角Back)+ Down面可Scroll的Content(LeftRight各 16)。
 * Content很长", "要懒加载的页面None它,自己在 [TopBar] Down面放 LazyColumn。
 */
@Composable
fun SubPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    right: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    PageBackground {
        Column(Modifier.fillMaxSize()) {
            TopBar(title, VexiaZovexIcons.Back, onBack, stringResource(R.string.back), right = right)
            Column(
                modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                content = content,
            )
        }
    }
}

/** 行Down面的一排Actions按钮(Small号胶囊),和行的Text对齐。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RowActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/**
 * Search框:浅填充底", "圆角 14", "High 40,Left边放Large镜。给了 [onSubmit] 时键盘Up是「前往」,按Down交给它。
 * 给了 [onClear] 时,有字就在Right边放一个Clear按钮([clearTag] 是它的Test标签)。
 */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    clearTag: String? = null,
) {
    val c = VexiaZovexTheme.colors
    Row(
        Modifier.fillMaxWidth().height(40.dp).keepsKeyboard().background(if (LocalPlainList.current) c.surface else c.fill, VexiaZovexShapes.Button).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(VexiaZovexIcons.Search, null, Modifier.size(18.dp), tint = c.ink3)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = VexiaZovexType.Body, color = c.ink3)
            BasicTextField(
                value, onValueChange, modifier.fillMaxWidth(), singleLine = true,
                textStyle = VexiaZovexType.Body.copy(color = c.ink, textDirection = androidx.compose.ui.text.style.TextDirection.Content), cursorBrush = SolidColor(c.accent),
                keyboardOptions = if (onSubmit != null) KeyboardOptions(imeAction = ImeAction.Go) else KeyboardOptions.Default,
                keyboardActions = KeyboardActions(onGo = { onSubmit?.invoke() }),
            )
        }
        if (onClear != null && value.isNotEmpty()) {
            // IconButton keeps the 48dp touch target even though the field itself is only 40dp tall.
            IconButton(onClick = onClear, modifier = if (clearTag != null) Modifier.testTag(clearTag) else Modifier) {
                Icon(VexiaZovexIcons.Close, stringResource(R.string.clear), Modifier.size(18.dp), tint = c.ink3)
            }
        }
    }
}

/**
 * 空Status:一两句居Medium的Speak明(列表里None东西", "搜不到)。
 * 还在读的时候用 [LoadingNote],读Error用 [ErrorNote];三者Location", "边距一致,Use来Use去页面不跳。
 */
@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.noteBox(), style = VexiaZovexType.Body, color = VexiaZovexTheme.colors.ink3, textAlign = TextAlign.Center)
}

/** 加载Medium:转圈加一句Speak明(Default「正在加载…」),和 [EmptyNote] 同一Location,读完Use成空StatusorContent不跳动。 */
@Composable
fun LoadingNote(text: String = stringResource(R.string.loading), modifier: Modifier = Modifier) {
    val c = VexiaZovexTheme.colors
    // 合并语义:Reading the screen和Test把转圈和Speak明当成一个节点
    Column(
        modifier.noteBox().semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(Modifier.size(22.dp), color = c.accent, trackColor = c.hair, strokeWidth = 2.dp)
        Text(text, style = VexiaZovexType.Body, color = c.ink3, textAlign = TextAlign.Center)
    }
}

/**
 * 读Error:Error图标加一句Speak明,给了 [onRetry] 时Down面一个「Retry」Small按钮。和 [EmptyNote] 同一Location。
 * 整页", "整块Content读不出来时用它;页面里某个Something went wrong的Notes用 [NoticeBanner]。
 */
@Composable
fun ErrorNote(
    text: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = stringResource(R.string.retry),
) {
    val c = VexiaZovexTheme.colors
    Column(
        modifier.noteBox(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(VexiaZovexIcons.Exclaim, null, Modifier.size(16.dp), tint = c.bad)
            Text(text, Modifier.weight(1f, fill = false), style = VexiaZovexType.Body, color = c.ink2, textAlign = TextAlign.Center)
        }
        if (onRetry != null) VexiaZovexButton(retryLabel, onRetry, size = ButtonSize.Small, kind = ButtonKind.Tonal)
    }
}

private fun Modifier.noteBox(): Modifier = fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp)
