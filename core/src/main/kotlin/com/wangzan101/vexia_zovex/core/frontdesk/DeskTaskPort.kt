package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/** 前台能对Background任务做的几件事;任务编号就是这件任务的子会话编号。 */
interface DeskTaskPort {
    /**
     * 派一件New任务:[words] 是User原话,[note] 是前台补的Speak明(两者分开交给Background),挂在 [parentConversation] Down。
     * [resultOf] 是接着哪件任务的结果:那件交给User的Files一并放进New任务的Workspace。
     */
    fun dispatch(words: String, note: String, parentConversation: String, resultOf: String? = null): DispatchOutcome

    /**
     * 派一件要带Files的New任务(User在Input框带着Attachments发来的一句):先开OK子会话(挂在 [parentConversation] Down),
     * [prepare] 把Files放进子会话的Workspace,给出交给Background的原话(User的话后面接UpFiles行);它Back null(Files没放进去)
     * orError时删掉子会话", "不派。NoneSpeak明:这一句不经前台Model。Not supported带Files的Port回 Failed。
     */
    suspend fun dispatchWithFiles(parentConversation: String, prepare: suspend (child: String) -> String?): DispatchOutcome =
        DispatchOutcome.Failed("files_unsupported")

    /** Remember派单时给这件任务起的Name([DeskTaskEntry.title]),重开Conversations时按它接回;不记Name的Port什么也不做。 */
    fun named(taskId: String, title: String) {}

    /** 这件任务交给User的Files:Text文档带全文,别的只有Name。None", "Not supported时为空。要读盘,别在主线程调。 */
    fun documents(taskId: String): List<DeskDocument> = emptyList()

    /** 这件任务的Status;不认识这个编号时为 null。 */
    fun state(taskId: String): StateFlow<TaskState>?

    /** 跟着同一次运行,每次给出到目前为止实际做过的事。刚派出还没登记时也可以订阅。 */
    fun actions(taskId: String): Flow<List<DeskStep>> = emptyFlow()

    /** 这一刻在做什么。宿主可以补UpCurrent动作", "Connection器和批量进度在界面Up的Speak法。 */
    fun runningLine(state: TaskState.Running): String? =
        deskLine(state.narration) ?: deskLine(state.reason)

    /** 在等UserApprove什么。app 有时是Capabilities编号,只有宿主知道它的Show名。 */
    fun confirmationPrompt(request: ConfirmationRequest): String = with(request) {
        listOfNotNull(action.name.takeUnless { action == IrrevAction.other }, target.takeUnless { it in content }, content, amount)
            .joinToString(" ")
    }

    /**
     * 运行 [runKey] 是不是这个Port正跟着的那件任务的运行,是的话给出任务编号。一件任务的子会话里之后再开的运行
     * 不算;Port不分运行时为 null。
     */
    fun followedTaskOf(runKey: String): String? = null

    /** 还在From队列里时排第几(从 1 起);已经Fromor不认识时为 null。 */
    fun queuePosition(taskId: String): Int?

    /** 给在做的任务补一句User的话;没被接受时Back false。 */
    fun steer(taskId: String, words: String): Boolean

    /** Answer任务正在问的问题;任务没在等Answer时Back false。 */
    fun answer(taskId: String, words: String): Boolean

    /** Cancel task;已经收尾or不认识时Back false。 */
    fun cancel(taskId: String): Boolean

    /**
     * 这件任务以 [end] 收尾后,在它自己的会话里补写的交代:Stop的是Stop前做到了哪一步,Could not finish it的是Error前已确认做完的进度。
     * 交代是收尾之后才写的,这里等它写OK(or写不成)再Back;None为 null。前台靠它把交代带回所属的Chat,子会话本身不给User看。
     */
    suspend fun closingNote(taskId: String, end: TaskState.Terminal): String? = null
}

/** 任务交给User的一个Files:[text] 是Text文档的全文,不是Text的为 null。 */
data class DeskDocument(val name: String, val text: String?)

/** 派单的结果:From了", "排在后面([position] 从 1 起)", "or者没派成。 */
sealed interface DispatchOutcome {
    data class Started(val taskId: String) : DispatchOutcome
    data class Queued(val taskId: String, val position: Int) : DispatchOutcome
    data class Failed(val reason: String) : DispatchOutcome
}
