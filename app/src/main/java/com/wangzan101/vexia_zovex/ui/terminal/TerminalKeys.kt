package com.wangzan101.vexia_zovex.ui.terminal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 修饰键（Ctrl / Alt）的保持Status：Turn off", "单次Worked", "Hold to lock。 */
internal enum class ModifierState {
    Off,
    OneShot,
    Locked;

    val active: Boolean get() = this != Off

    fun onTap(): ModifierState = when (this) {
        Off -> OneShot
        OneShot, Locked -> Off
    }

    fun onLongPress(): ModifierState = when (this) {
        Locked -> Off
        Off, OneShot -> Locked
    }

    fun consumeOneShot(): ModifierState = if (this == OneShot) Off else this
}

internal data class TerminalModifiers(
    val ctrl: ModifierState = ModifierState.Off,
    val alt: ModifierState = ModifierState.Off,
) {
    val ctrlActive: Boolean get() = ctrl.active
    val altActive: Boolean get() = alt.active
    val anyActive: Boolean get() = ctrlActive || altActive

    fun tapCtrl(): TerminalModifiers = copy(ctrl = ctrl.onTap())
    fun longPressCtrl(): TerminalModifiers = copy(ctrl = ctrl.onLongPress())
    fun tapAlt(): TerminalModifiers = copy(alt = alt.onTap())
    fun longPressAlt(): TerminalModifiers = copy(alt = alt.onLongPress())
    fun consumeOneShot(): TerminalModifiers = copy(ctrl = ctrl.consumeOneShot(), alt = alt.consumeOneShot())
}

/** Fast捷栏与Extensions面板里的功能键与Navigation。 */
internal enum class TerminalKey {
    Esc, Tab, Home, End, Up, Down, Left, Right, PgUp, PgDn, Ins, Del, Backspace, Enter
}

/** 「More」面板里的Shortcuts。 */
internal enum class TerminalCombo(val badge: String, val byte: Byte, val tag: String) {
    CtrlC("^C", 0x03, "ctrl-c"),
    CtrlD("^D", 0x04, "ctrl-d"),
    CtrlZ("^Z", 0x1A, "ctrl-z"),
    CtrlL("^L", 0x0C, "ctrl-l"),
    CtrlR("^R", 0x12, "ctrl-r"),
    CtrlU("^U", 0x15, "ctrl-u"),
    CtrlW("^W", 0x17, "ctrl-w"),
    CtrlA("^A", 0x01, "ctrl-a"),
    CtrlE("^E", 0x05, "ctrl-e"),
}

internal data class TerminalSymbol(val text: String, val tag: String)

/** 常用 Shell 符号（3×8 排列，覆盖管道", "重定向", "引号", "括号等常用字符）。 */
internal val TerminalShellSymbols: List<TerminalSymbol> = listOf(
    TerminalSymbol("~", "tilde"),
    TerminalSymbol("`", "backtick"),
    TerminalSymbol("|", "pipe"),
    TerminalSymbol("$", "dollar"),
    TerminalSymbol("&", "amp"),
    TerminalSymbol(";", "semicolon"),
    TerminalSymbol(">", "gt"),
    TerminalSymbol("<", "lt"),
    TerminalSymbol("_", "underscore"),
    TerminalSymbol("\\", "backslash"),
    TerminalSymbol("'", "squote"),
    TerminalSymbol("\" ", "dquote"),
    TerminalSymbol("=", "eq"),
    TerminalSymbol(":", "colon"),
    TerminalSymbol("*", "star"),
    TerminalSymbol("?", "question"),
    TerminalSymbol("(", "lparen"),
    TerminalSymbol(")", "rparen"),
    TerminalSymbol("[", "lbracket"),
    TerminalSymbol("]", "rbracket"),
    TerminalSymbol("{", "lbrace"),
    TerminalSymbol("}", "rbrace"),
    TerminalSymbol("#", "hash"),
    TerminalSymbol("!", "bang"),
)

internal data class TerminalKeyResult(
    val bytes: ByteArray,
    val modifiers: TerminalModifiers,
) {
    override fun equals(other: Any?): Boolean =
        other is TerminalKeyResult && bytes.contentEquals(other.bytes) && modifiers == other.modifiers

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + modifiers.hashCode()
}

internal object TerminalKeyMapper {
    private const val ESC: Byte = 0x1B
    private const val TAB: Byte = 0x09
    private const val CR: Byte = 0x0D
    private const val BS: Byte = 0x08
    private const val DEL: Byte = 0x7F

    private val ESC_UP = byteArrayOf(ESC, '['.code.toByte(), 'A'.code.toByte())
    private val ESC_DOWN = byteArrayOf(ESC, '['.code.toByte(), 'B'.code.toByte())
    private val ESC_RIGHT = byteArrayOf(ESC, '['.code.toByte(), 'C'.code.toByte())
    private val ESC_LEFT = byteArrayOf(ESC, '['.code.toByte(), 'D'.code.toByte())
    private val ESC_HOME = byteArrayOf(ESC, '['.code.toByte(), 'H'.code.toByte())
    private val ESC_END = byteArrayOf(ESC, '['.code.toByte(), 'F'.code.toByte())

    /** 若Input恰OK是单个可打印 ASCII 字符则Back该字符，否则Back null（多字符词组", "汉字", "控制字符等均Back null）。 */
    fun singlePrintableAsciiOrNull(text: CharSequence?): Char? {
        if (text == null || text.length != 1) return null
        val ch = text[0]
        return if (ch.code in 0x20..0x7E) ch else null
    }

    /** 字符在 Ctrl Down的控制字节；NoneStandard映射时Back null。 */
    fun ctrlByteFor(ch: Char): Byte? = when (ch) {
        in 'a'..'z' -> (ch.code - 'a'.code + 1).toByte()
        in 'A'..'Z' -> (ch.code - 'A'.code + 1).toByte()
        '@', ' ', '2' -> 0x00
        '[', '3' -> 0x1B
        '\\', '4' -> 0x1C
        ']', '5' -> 0x1D
        '^', '6' -> 0x1E
        '_', '/', '7' -> 0x1F
        '?', '8' -> 0x7F
        else -> null
    }

    /** CSI 修饰参数（xterm 规范：Alt=3, Ctrl=5, Ctrl+Alt=7，None修饰为 0）。 */
    private fun csiModifierParam(ctrl: Boolean, alt: Boolean): Int {
        val bits = (if (alt) 2 else 0) or (if (ctrl) 4 else 0)
        return if (bits == 0) 0 else bits + 1
    }

    private fun csiCursor(finalChar: Char, ctrl: Boolean, alt: Boolean): ByteArray {
        val mod = csiModifierParam(ctrl, alt)
        val seq = if (mod == 0) "\u001b[$finalChar" else "\u001b[1;${mod}$finalChar"
        return seq.toByteArray(Charsets.US_ASCII)
    }

    private fun csiTilde(code: Int, ctrl: Boolean, alt: Boolean): ByteArray {
        val mod = csiModifierParam(ctrl, alt)
        val seq = if (mod == 0) "\u001b[${code}~" else "\u001b[${code};${mod}~"
        return seq.toByteArray(Charsets.US_ASCII)
    }

    /** 按Current修饰键编码功能/Navigation，并在Send后消耗单次修饰Status。 */
    fun encodeKey(key: TerminalKey, modifiers: TerminalModifiers = TerminalModifiers()): TerminalKeyResult {
        val ctrl = modifiers.ctrlActive
        val alt = modifiers.altActive
        val bytes = when (key) {
            TerminalKey.Esc -> if (alt) byteArrayOf(ESC, ESC) else byteArrayOf(ESC)
            TerminalKey.Tab -> if (alt) byteArrayOf(ESC, TAB) else byteArrayOf(TAB)
            TerminalKey.Enter -> if (alt) byteArrayOf(ESC, CR) else byteArrayOf(CR)
            TerminalKey.Backspace -> {
                val base = if (ctrl) BS else DEL
                if (alt) byteArrayOf(ESC, base) else byteArrayOf(base)
            }
            TerminalKey.Up -> csiCursor('A', ctrl, alt)
            TerminalKey.Down -> csiCursor('B', ctrl, alt)
            TerminalKey.Right -> csiCursor('C', ctrl, alt)
            TerminalKey.Left -> csiCursor('D', ctrl, alt)
            TerminalKey.Home -> csiCursor('H', ctrl, alt)
            TerminalKey.End -> csiCursor('F', ctrl, alt)
            TerminalKey.Ins -> csiTilde(2, ctrl, alt)
            TerminalKey.Del -> csiTilde(3, ctrl, alt)
            TerminalKey.PgUp -> csiTilde(5, ctrl, alt)
            TerminalKey.PgDn -> csiTilde(6, ctrl, alt)
        }
        return TerminalKeyResult(bytes, modifiers.consumeOneShot())
    }

    /** 编码Fast捷键/符号键Send的单字符（如 /", "-", "~ 等）；ASCII 字符与Current Ctrl/Alt 组合并消耗单次Status。 */
    fun encodeChar(ch: Char, modifiers: TerminalModifiers = TerminalModifiers()): TerminalKeyResult {
        if (!modifiers.anyActive || ch.code !in 0x20..0x7E) {
            return TerminalKeyResult(ch.toString().toByteArray(Charsets.UTF_8), modifiers)
        }
        val base: Byte = if (modifiers.ctrlActive) {
            ctrlByteFor(ch) ?: ch.code.toByte()
        } else {
            ch.code.toByte()
        }
        val bytes = if (modifiers.altActive) byteArrayOf(ESC, base) else byteArrayOf(base)
        return TerminalKeyResult(bytes, modifiers.consumeOneShot())
    }

    /** ShortcutsSend now固定控制字节，同时清掉残留的单次修饰Status。 */
    fun encodeCombo(combo: TerminalCombo, modifiers: TerminalModifiers = TerminalModifiers()): TerminalKeyResult =
        TerminalKeyResult(byteArrayOf(combo.byte), modifiers.consumeOneShot())

    /**
     * 处理From WebView / 系统Input法的Input字节。
     * 只有非Paste", "非组字", "非替Use词的单个 ASCII Press keyorStandard控制序列才会与 Ctrl/Alt 组合；
     * Chinese", "拼音组字", "联Think词和Paste文本原样透传，不被误转成控制字符。
     */
    fun applyWebInput(
        bytes: ByteArray,
        allowModifiers: Boolean,
        modifiers: TerminalModifiers,
    ): TerminalKeyResult {
        if (!allowModifiers || !modifiers.anyActive || bytes.isEmpty()) {
            return TerminalKeyResult(bytes, modifiers)
        }
        if (bytes.size == 1) {
            val code = bytes[0].toInt() and 0xFF
            return when (code) {
                0x7F -> encodeKey(TerminalKey.Backspace, modifiers)
                0x0D -> encodeKey(TerminalKey.Enter, modifiers)
                0x09 -> encodeKey(TerminalKey.Tab, modifiers)
                0x1B -> encodeKey(TerminalKey.Esc, modifiers)
                in 0x20..0x7E -> encodeChar(code.toChar(), modifiers)
                else -> TerminalKeyResult(bytes, modifiers)
            }
        }
        val special = when {
            bytes.contentEquals(ESC_UP) -> TerminalKey.Up
            bytes.contentEquals(ESC_DOWN) -> TerminalKey.Down
            bytes.contentEquals(ESC_RIGHT) -> TerminalKey.Right
            bytes.contentEquals(ESC_LEFT) -> TerminalKey.Left
            bytes.contentEquals(ESC_HOME) -> TerminalKey.Home
            bytes.contentEquals(ESC_END) -> TerminalKey.End
            else -> null
        }
        if (special != null) return encodeKey(special, modifiers)
        return TerminalKeyResult(bytes, modifiers)
    }
}

/**
 * 管理单个Terminal会话的 Ctrl/Alt Status，供 Compose Fast捷栏与 WebView Input桥共用。
 * WebView 的 @JavascriptInterface 回调在Background桥线程执行，所有Status读写经同步锁保持顺序一致。
 */
internal class TerminalModifierController {
    private val lock = Any()
    private val _state = MutableStateFlow(TerminalModifiers())
    val state: StateFlow<TerminalModifiers> = _state.asStateFlow()

    fun tapCtrl() = synchronized(lock) { _state.value = _state.value.tapCtrl() }
    fun longPressCtrl() = synchronized(lock) { _state.value = _state.value.longPressCtrl() }
    fun tapAlt() = synchronized(lock) { _state.value = _state.value.tapAlt() }
    fun longPressAlt() = synchronized(lock) { _state.value = _state.value.longPressAlt() }
    fun reset() = synchronized(lock) { _state.value = TerminalModifiers() }

    fun encodeKey(key: TerminalKey): ByteArray = synchronized(lock) {
        val result = TerminalKeyMapper.encodeKey(key, _state.value)
        _state.value = result.modifiers
        result.bytes
    }

    fun encodeChar(ch: Char): ByteArray = synchronized(lock) {
        val result = TerminalKeyMapper.encodeChar(ch, _state.value)
        _state.value = result.modifiers
        result.bytes
    }

    fun encodeCombo(combo: TerminalCombo): ByteArray = synchronized(lock) {
        val result = TerminalKeyMapper.encodeCombo(combo, _state.value)
        _state.value = result.modifiers
        result.bytes
    }

    fun applyWebInput(bytes: ByteArray, allowModifiers: Boolean): ByteArray = synchronized(lock) {
        val result = TerminalKeyMapper.applyWebInput(bytes, allowModifiers, _state.value)
        _state.value = result.modifiers
        result.bytes
    }

    /** 若Current存在激活的 Ctrl/Alt，则原子地编码单个可打印 ASCII 字符并消耗单次Status；否则Back null。 */
    fun applyDirectAsciiIfActive(ch: Char): TerminalKeyResult? = synchronized(lock) {
        val current = _state.value
        if (!current.anyActive || ch.code !in 0x20..0x7E) return null
        val result = TerminalKeyMapper.encodeChar(ch, current)
        _state.value = result.modifiers
        result
    }
}

/** 修饰键激活期间对 Android InputConnection 文本回调的拦截决策。 */
internal sealed interface TerminalImeInterceptDecision {
    /** 交给底层 WebView InputConnection 照常处理（Chinese", "词组", "Paste", "修饰键未激活等）。 */
    data object PassThrough : TerminalImeInterceptDecision

    /**
     * 直接按修饰键编码并写入Terminal。
     * [resetImeComposition] 为 true 表示Input法Ignore了 TYPE_NULL 仍Pass setComposingText Send单字符，
     * 且修饰键仍保持激活（锁定Status），需重启InputConnection清掉Input法内部的组字缓冲，避免Down一键拼成多字符。
     */
    data class SendDirect(
        val bytes: ByteArray,
        val resetImeComposition: Boolean,
    ) : TerminalImeInterceptDecision {
        override fun equals(other: Any?): Boolean =
            other is SendDirect &&
                bytes.contentEquals(other.bytes) &&
                resetImeComposition == other.resetImeComposition

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + resetImeComposition.hashCode()
    }
}

/**
 * 修饰键激活期间的 IME 拦截Status机（纯逻辑，供 ModifierInputConnection Calls）。
 * 在Input法None视 TYPE_NULL 仍走 setComposingText / commitText 时，把单次按Down的 ASCII 字符直接与 Ctrl/Alt 组合；
 * 同时放行非 ASCII", "多字符词组，以及已经进入多字符透传组字的LaterUpdate与Submit，不误伤Chinese和联Think词。
 */
internal class TerminalImeModifierInterceptor(
    private val modifiers: TerminalModifierController,
) {
    private var inPassThroughComposition = false

    val shouldHideSurroundingContext: Boolean
        get() = synchronized(this) { modifiers.state.value.anyActive && !inPassThroughComposition }

    fun onSetComposingText(text: CharSequence?): TerminalImeInterceptDecision = synchronized(this) {
        if (text.isNullOrEmpty()) {
            inPassThroughComposition = false
            return TerminalImeInterceptDecision.PassThrough
        }
        if (inPassThroughComposition) {
            return TerminalImeInterceptDecision.PassThrough
        }
        val ch = TerminalKeyMapper.singlePrintableAsciiOrNull(text)
        if (ch != null) {
            val applied = modifiers.applyDirectAsciiIfActive(ch)
            if (applied != null) {
                return TerminalImeInterceptDecision.SendDirect(
                    bytes = applied.bytes,
                    resetImeComposition = applied.modifiers.anyActive,
                )
            }
            return TerminalImeInterceptDecision.PassThrough
        }
        inPassThroughComposition = true
        return TerminalImeInterceptDecision.PassThrough
    }

    fun onCommitText(text: CharSequence?): TerminalImeInterceptDecision = synchronized(this) {
        if (inPassThroughComposition) {
            inPassThroughComposition = false
            return TerminalImeInterceptDecision.PassThrough
        }
        val ch = TerminalKeyMapper.singlePrintableAsciiOrNull(text)
        if (ch != null) {
            val applied = modifiers.applyDirectAsciiIfActive(ch)
            if (applied != null) {
                return TerminalImeInterceptDecision.SendDirect(
                    bytes = applied.bytes,
                    resetImeComposition = false,
                )
            }
        }
        return TerminalImeInterceptDecision.PassThrough
    }

    fun onFinishComposingText() = synchronized(this) {
        inPassThroughComposition = false
    }
}
