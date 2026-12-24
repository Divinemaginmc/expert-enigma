package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.memory.RunNotes

/** 界面对任务Server能做的事;真机Up由 TaskService 实现,Test里Use成RecordsCalls。 */
interface TaskActions {
    fun start(goal: String, conversationId: String)
    /** 任务Running在它的Conversations里插的话;[messageId] 用来跟这句话的去向。 */
    fun steer(conversationId: String, messageId: String, text: String) = start(text, conversationId)
    /** 任务Running在这个Conversations里排Down一件;先持久化,ErrorBack false。[startIfIdle] 为假只落盘,不抢在原话任务前From。 */
    fun enqueueFollowUp(conversationId: String, messageId: String, text: String, startIfIdle: Boolean = true): Boolean {
        start(text, conversationId)
        return true
    }
    /** Cancel一条Not started yet的Queue;已经From就Back false。 */
    fun cancelFollowUp(conversationId: String, messageId: String): Boolean = false
    /** Open这个Conversations时,把排在它Down面", "又没任务在跑的Down一件取出来From。 */
    fun drainFollowUps(conversationId: String) {}
    fun withdrawSteer(conversationId: String, messageId: String): Boolean = false
    /** 并行任务时让ServerShow这个Conversations的任务(只管Show:对外的Status流跟着它)。 */
    fun show(conversationId: String) {}

    // Apply内的按钮带着屏Up的Conversations,只作用于该Conversations的任务;它已经None任务就作废。
    fun cancelIn(conversationId: String)
    fun resumeIn(conversationId: String)
    fun takeOverIn(conversationId: String)
    fun handBackIn(conversationId: String)
    fun finishedMyselfIn(conversationId: String)
    fun skipIn(conversationId: String)
    fun answerIn(conversationId: String, text: String)
    /** [key] 是卡片所属的那次申报。 */
    fun approveIn(conversationId: String, key: Int)
    fun declineIn(conversationId: String, key: Int)
    /** Approve,并且这次任务内同类的不再问;Default同 [approveIn]。 */
    fun approveForTaskIn(conversationId: String, key: Int) = approveIn(conversationId, key)
    /** 切Use这个Conversations任务Current App 的Sound(Restore/再静Up);None任务就不动。 */
    fun togglePipSoundIn(conversationId: String) {}
}

/** 结果卡片UpMemory与SkillsNotes的按钮;真机Up由Memory存储与个人Skills实现(读写在Background线程),Test里Use成RecordsCalls。 */
interface LearningActions {
    suspend fun undo(token: String): Boolean
    fun viewSkill(draftId: String)
    suspend fun restoreSkill(name: String)
    suspend fun deleteSkill(name: String)
    /** NotesChange了(Undo", "批准后去掉那一行):存进Conversations并Notifications界面。 */
    suspend fun save(notes: RunNotes)
}
