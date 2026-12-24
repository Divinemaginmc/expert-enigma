package com.wangzan101.vexia_zovex.cap.phone.shell

/**
 * ClipboardUse出与还原的判断,不碰系统Clipboard,方便单测。
 * 读Clipboard可能被系统悄悄拦Down:取到的Content为空,但「有NoneContent」「Content描述」Show有。这时分不清「原来是空的」
 * 和「有Content但看不到」,一律当读不到,不能把它当成空的去Clearor覆盖。
 */
internal object ShellClip {
    enum class Read {
        /** 确实是空的(Content", "有None", "描述都SpeakNone)。 */
        Empty,
        /** 读到了Content。 */
        Has,
        /** 有Content但读不到。 */
        Unreadable,
    }

    fun read(clipPresent: Boolean, hasPrimaryClip: Boolean, descriptionPresent: Boolean): Read = when {
        clipPresent -> Read.Has
        hasPrimaryClip || descriptionPresent -> Read.Unreadable
        else -> Read.Empty
    }

    /** 还原前Clipboard此刻的Look。 */
    enum class Now { Ours, Empty, Other, Unreadable }

    enum class Restore {
        /** 把User原来的放回去。 */
        PutBack,
        /** 原来就是空的,把 Vexia Zovex 的清掉。 */
        Clear,
        /** 不动:UserMedium途Copy了别的", "or此刻读不到。 */
        Leave,
    }

    /**
     * [priorEmpty] 为 true 表示Use出前读到的确实是空的(读不到的情况根本不会Use出)。
     * Clipboard被别人Clear了(比如系统ScheduledAutomaticClear)而原来有Content时也放回去:空的Clipboard不是UserNewCopy的东西,
     * 放回去不会盖掉User的Content;不放回去User原来的就丢了。
     */
    fun restore(priorEmpty: Boolean, now: Now): Restore = when (now) {
        Now.Ours -> if (priorEmpty) Restore.Clear else Restore.PutBack
        Now.Empty -> if (priorEmpty) Restore.Leave else Restore.PutBack
        Now.Other, Now.Unreadable -> Restore.Leave
    }
}
