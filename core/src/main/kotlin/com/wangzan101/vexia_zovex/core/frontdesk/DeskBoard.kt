package com.wangzan101.vexia_zovex.core.frontdesk

/** 前台的任务板:把这次Conversations派过的任务列成几行字,每轮放进前台的Context,前台看着Speak,None自己去查。 */
object DeskBoard {
    /** 每件任务一行:编号", "Title", "Status(Queue时带排第几)", "进展;None任务时为 null。 */
    fun render(views: List<DeskTaskView>): String? = views.takeIf { it.isNotEmpty() }?.joinToString("\n") { view ->
        val state = when (view.state) {
            DeskTaskPhase.Queued -> view.position?.let { "queued (position $it)" } ?: "queued"
            else -> word(view.state)
        }
        listOfNotNull("- task_id ${view.taskId}", view.title, state, progress(view), need(view.need)).joinToString(" · ")
    }

    /** 等User的那件事原文照列(问题", "要接手做的", "要先办的前提;带选项时连选项)。 */
    private fun need(need: DeskNeed?): String? {
        val prompt = need?.prompt ?: return null
        val options = need.options?.takeIf { it.isNotEmpty() }?.joinToString(" | ", " (options: ", ")").orEmpty()
        return "waiting on the user for: $prompt$options"
    }

    /**
     * 在做", "Needs you的列出走过的每一步(旧的在前,一步不丢);其余Status只列Current一句。
     * 任务板是每次请求末尾的附注", "不进Conversation history,所以每次都给全程,不按「Up次看到哪」只给New的。
     */
    private fun progress(view: DeskTaskView): String? = when (view.state) {
        DeskTaskPhase.Running, DeskTaskPhase.NeedsYou -> view.steps.takeIf { it.isNotEmpty() }?.joinToString(" → ") { it.text } ?: view.line
        else -> view.line
    }

    private fun word(phase: DeskTaskPhase): String = when (phase) {
        DeskTaskPhase.Running -> "running"
        DeskTaskPhase.Queued -> "queued"
        DeskTaskPhase.NeedsYou -> "needs_you"
        DeskTaskPhase.Done -> "done"
        DeskTaskPhase.Failed -> "failed"
        DeskTaskPhase.Cancelled -> "cancelled"
    }
}
