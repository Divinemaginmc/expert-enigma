package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import com.wangzan101.vexia_zovex.cap.phone.shell.AppsAfterTask
import com.wangzan101.vexia_zovex.core.screen.uistate.AfterTaskMarks
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell

/**
 * 任务收尾时 Vexia Zovex 屏Up的 App 怎么办:把Model标Down的去留交给Built-in helper([IVexiaZovexShell.finishDisplay]),
 * 由它按规则([AppsAfterTask])留Downor关掉", "再释放Virtual display。要在还原Mute之前调:正在出声的先关掉,留Down的不会在还原时突然响。
 * 助手没做成(Error", "不认得这块屏)时屏照旧在收尾时释放,Up面的 App 随屏关掉。
 */
internal object AppsAfterTaskEnd {
    private const val TAG = "AppsAfterTask"

    /** 这个进程里Recent一次任务Until时的结果(给Diagnostics的一行,只有个数);None yet过为 null。 */
    @Volatile var lastLine: String? = null
        private set

    data class Outcome(val kept: List<String>, val closed: List<String>, val note: String?) {
        /** Run records里的一句:留Down", "关掉的键和原因。 */
        val detail: String
            get() = listOfNotNull(
                "kept ${kept.joinToString(",").ifEmpty { "-" }}",
                "closed ${closed.joinToString(",").ifEmpty { "-" }}",
                note,
            ).joinToString("; ")

        val diagnostics: String get() = AppsAfterTask.diagnosticsLine(kept.size, closed, note)
    }

    fun finish(shell: IVexiaZovexShell, displayId: Int, marks: AfterTaskMarks?): Outcome {
        val keep = marks?.keepKeys().orEmpty().toTypedArray()
        val close = marks?.closeKeys().orEmpty().toTypedArray()
        val result = try {
            shell.finishDisplay(displayId, keep, close)
        } catch (t: Throwable) {
            VexiaZovexLog.w(TAG, "finishDisplay failed; apps close with the display", t)
            null
        }
        val outcome = if (result == null) Outcome(emptyList(), emptyList(), "closed with the display (helper did not sort them)")
        else Outcome(
            result.getStringArray(AppsAfterTask.KEY_KEPT)?.toList().orEmpty(),
            result.getStringArray(AppsAfterTask.KEY_CLOSED)?.toList().orEmpty(),
            result.getString(AppsAfterTask.KEY_NOTE),
        )
        lastLine = outcome.diagnostics
        return outcome
    }
}
