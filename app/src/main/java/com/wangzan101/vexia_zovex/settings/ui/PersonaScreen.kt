package com.wangzan101.vexia_zovex.settings.ui

import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wangzan101.vexia_zovex.ui.components.SegmentedControl
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.prompt.PersonaPrompt
import com.wangzan101.vexia_zovex.core.prompt.PersonaStyle
import com.wangzan101.vexia_zovex.settings.PersonaStore
import com.wangzan101.vexia_zovex.settings.changesNothing
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.GroupLabel
import com.wangzan101.vexia_zovex.ui.components.InputRow
import com.wangzan101.vexia_zovex.ui.components.ListRow
import com.wangzan101.vexia_zovex.ui.components.PageScaffold
import com.wangzan101.vexia_zovex.ui.components.RadioRow
import com.wangzan101.vexia_zovex.ui.components.keepsKeyboard
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexType
import com.wangzan101.vexia_zovex.settings.ui.models.pick

/**
 * Settings › Persona。一页到底,就是NowIn use的那一套:选项点了就存,Nickname和InstructionsLeave页面(or App 退到Background)时存,
 * 从Down一条Messages起对所有ConversationsWorked。None yetIn use的时页面Show全Default,第一次Change才建一套(Name「My style」)并设为In use。
 * 只有一套:以前存过多套的,其余的留在存储里", "不Show。
 */
@Composable
fun PersonaScreen(store: PersonaStore, onBack: () -> Unit) {
    val c = VexiaZovexTheme.colors
    val active = remember { store.personas.value.firstOrNull { it.id == store.activeId.value } }
    val context = LocalContext.current
    val myStyle = stringResource(R.string.persona_my_style)
    val saveFailed = stringResource(R.string.persona_save_failed)

    // 页面Up的Value:进页面时取一次,之后只由这一页Change。不跟着存储重取:第一次Change会New一套", "In use的 id 随之变化,
    // 重取会Use掉这几个Status,Leave时存的就成了Use掉之前的旧Value
    var style by remember { mutableStateOf(active?.style ?: PersonaStyle.DEFAULT) }
    var prompt by remember { mutableStateOf(active?.prompt.orEmpty()) }
    var nickname by remember { mutableStateOf(active?.nickname.orEmpty()) }

    val tooLong = prompt.length > PersonaPrompt.MAX_PROMPT_CHARS
    val nicknameOk = PersonaPrompt.nicknameAccepted(nickname)
    // 存Down页面Up的Value:Instructions太长orNickname不合规时,那一项先不存(照旧用存着的),页面UpNotes着
    fun persist() {
        val cur = store.personas.value.firstOrNull { it.id == store.activeId.value }
        val p = if (tooLong) cur?.prompt.orEmpty() else prompt.trim()
        val n = if (nicknameOk) nickname.trim() else cur?.nickname.orEmpty()
        if (cur != null && cur.style == style && cur.prompt == p && cur.nickname == n) return
        if (cur == null && style == PersonaStyle.DEFAULT && p.isEmpty() && n.isEmpty()) return
        if (store.editActive(myStyle) { it.copy(style = style, prompt = p, nickname = n) }.isFailure) {
            Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
        }
    }
    val latestPersist by rememberUpdatedState(::persist)
    // Leave页面or退到Background时存Nickname和Instructions
    LifecycleResumeEffect(Unit) { onPauseOrDispose { latestPersist() } }

    PageScaffold(stringResource(R.string.persona_title), onBack) {
        // Nickname:Vexia Zovex 的自称,空着就是 Vexia Zovex;只接受Name里该有的字符,别的当场Notes,不悄悄删
        GroupCard(
            note = if (nicknameOk) stringResource(R.string.persona_nickname_about)
            else stringResource(R.string.persona_nickname_invalid, PersonaPrompt.MAX_NICKNAME),
            noteColor = if (nicknameOk) Color.Unspecified else c.bad,
        ) {
            InputRow(
                stringResource(R.string.persona_nickname), nickname, { nickname = it.replace('\n', ' ') },
                placeholder = PersonaPrompt.DEFAULT_NICKNAME, first = true, modifier = Modifier.testTag("persona-nickname"),
            )
        }

        GroupLabel(stringResource(R.string.persona_style_base))
        GroupCard {
            PersonaStyle.Base.entries.forEachIndexed { i, base ->
                RadioRow(
                    title = stringResource(baseLabel(base)), selected = style.base == base,
                    onClick = { style = style.copy(base = base); persist() },
                    note = stringResource(baseAbout(base)), first = i == 0,
                )
            }
        }

        // 三个程度:就地三档,点了就存
        GroupCard {
            levelOptions(style).forEachIndexed { i, o ->
                ListRow(null, stringResource(o.title), first = i == 0)
                SegmentedControl(
                    o.choices.map { stringResource(it) }, selected = o.selected,
                    onSelect = { style = o.pick(style, it); persist() },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).testTag("persona-opt-${o.tag}"),
                )
            }
        }

        GroupLabel(stringResource(R.string.persona_prompt))
        // 卡片本身就是Input框的外形:里面是Don’t send描边的Input区(同卡片里的Input行),不再套一层直角的框
        val nearLimit = prompt.length > PersonaPrompt.MAX_PROMPT_CHARS * 9 / 10
        val promptNote = listOfNotNull(
            if (tooLong) stringResource(R.string.persona_prompt_too_long, PersonaPrompt.MAX_PROMPT_CHARS)
            else if (nearLimit) stringResource(R.string.persona_counter, prompt.length) else null,
            stringResource(R.string.persona_applies_note),
        ).joinToString("\n")
        GroupCard(note = promptNote, noteColor = if (tooLong) c.bad else Color.Unspecified) {
            Box(Modifier.fillMaxWidth().heightIn(min = 132.dp).padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (prompt.isEmpty()) Text(stringResource(R.string.persona_prompt_hint), style = VexiaZovexType.Body, color = c.ink3)
                BasicTextField(
                    prompt, { prompt = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp).keepsKeyboard().testTag("persona-prompt"),
                    textStyle = VexiaZovexType.Body.copy(color = c.ink, textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(c.accent),
                )
            }
        }
    }
}

/** Settings首页「Persona」一行Line end的Value:Default / 存了多套时In use那一套的Name / 基础风格的叫法 / Adjusted。 */
@Composable
internal fun personaSummaryValue(store: PersonaStore): String {
    val personas by store.personas.collectAsState()
    val activeId by store.activeId.collectAsState()
    val active = personas.firstOrNull { it.id == activeId }
    return when {
        active == null || active.changesNothing -> stringResource(R.string.persona_default)
        active.style.base != PersonaStyle.Base.Default -> stringResource(baseLabel(active.style.base))
        else -> stringResource(R.string.persona_adjusted)
    }
}

/** 一个三档选项在界面Up的Look:Title", "(可选)一句Speak明", "三档的叫法", "Now选的是第几档,以及选了第 i 档之后的 [PersonaStyle]。 */
private class StyleOption(
    val tag: String,
    val title: Int,
    val about: Int?,
    val choices: List<Int>,
    val selected: Int,
    val pick: (PersonaStyle, Int) -> PersonaStyle,
)

/** 三个三档选项:Emoji", "Answer length", "Progress notes,放在一张卡片里。 */
private fun levelOptions(style: PersonaStyle): List<StyleOption> {
    val levels = PersonaStyle.Level.entries
    val scale = listOf(R.string.persona_level_less, R.string.persona_level_default, R.string.persona_level_more)
    fun level(
        tag: String, title: Int, about: Int?, value: PersonaStyle.Level, labels: List<Int> = scale,
        set: (PersonaStyle, PersonaStyle.Level) -> PersonaStyle,
    ) = StyleOption(tag, title, about, labels, levels.indexOf(value)) { s, i -> set(s, levels[i]) }
    return listOf(
        level("emoji", R.string.persona_opt_emoji, null, style.emoji) { s, v -> s.copy(emoji = v) },
        level(
            "length", R.string.persona_opt_length, R.string.persona_opt_length_about, style.length,
            listOf(R.string.persona_length_less, R.string.persona_level_default, R.string.persona_length_more),
        ) { s, v -> s.copy(length = v) },
        level(
            "progress", R.string.persona_opt_progress, R.string.persona_opt_progress_about, style.progress,
            listOf(R.string.persona_progress_less, R.string.persona_level_default, R.string.persona_progress_more),
        ) { s, v -> s.copy(progress = v) },
    )
}

private fun baseLabel(base: PersonaStyle.Base): Int = when (base) {
    PersonaStyle.Base.Default -> R.string.persona_level_default
    PersonaStyle.Base.Crisp -> R.string.persona_base_crisp
    PersonaStyle.Base.Warm -> R.string.persona_base_warm
    PersonaStyle.Base.Playful -> R.string.persona_base_playful
}

/** 基础风格每一项Down面那句Speak明,照 style.md 里Model实际收到的那句写的。 */
private fun baseAbout(base: PersonaStyle.Base): Int = when (base) {
    PersonaStyle.Base.Default -> R.string.persona_default_sub
    PersonaStyle.Base.Crisp -> R.string.persona_base_crisp_sub
    PersonaStyle.Base.Warm -> R.string.persona_base_warm_sub
    PersonaStyle.Base.Playful -> R.string.persona_base_playful_sub
}
