package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.screen.observation.PlaceKind
import com.wangzan101.vexia_zovex.core.prompt.Feedback
import com.wangzan101.vexia_zovex.core.run.RunOrigin
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.learn.knowledge.AppCandidates
import com.wangzan101.vexia_zovex.core.learn.knowledge.ChannelAdvisor
import com.wangzan101.vexia_zovex.core.learn.knowledge.KnowledgeEntry
import com.wangzan101.vexia_zovex.core.learn.memory.MemoryContext
import com.wangzan101.vexia_zovex.core.learn.memory.ProfileContext
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.core.learn.knowledge.toolsNote
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.proactive.ObservedContext
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.RunInbox
import com.wangzan101.vexia_zovex.core.learn.replay.RouteAnchors
import com.wangzan101.vexia_zovex.core.screen.map.ScreenMapRender
import com.wangzan101.vexia_zovex.core.screen.uistate.interfaces
import kotlinx.coroutines.CancellationException
import com.wangzan101.vexia_zovex.core.general.HISTORY_READ
import com.wangzan101.vexia_zovex.core.general.VIEW_USER_SCREEN
import com.wangzan101.vexia_zovex.core.agent.AgentLoop.LoopHistory
import com.wangzan101.vexia_zovex.core.agent.AgentLoop.LoopOpening
import com.wangzan101.vexia_zovex.core.agent.AgentLoop.Companion.APP_CANDIDATES_STATE
import com.wangzan101.vexia_zovex.core.agent.AgentLoop.Companion.STEER_MARKER

// Agent 循环:开场与历史准备", "知识注入", "运行Status与插话拼接
internal suspend fun AgentLoop.prepareOpening(raw: String, rawPrior: List<Turn>): LoopOpening {
    // User发来的屏幕:这一句给全(那句话", "Screenshot", "Details),之前几轮里的收成一行;Down面都用UseOK这句
    val shots = UserScreenTurns(userScreens, zone, tools.seesImages, canAskVision = !tools.seesImages && tools.vision != null && tools.definitions().any { it.name == VIEW_USER_SCREEN },
        image = { tools.modelImage(it, null) }, seen = tools::noteUserScreen).also { screens = it }
    user.answerText = shots::asText
    val opening = shots.render(raw)
    val task = opening?.said ?: raw
    taskText = task
    latestWords = ownWords(raw, opening)
    val priorTurns = shots.collapse(rawPrior)
    // Notifications提醒那一轮NoneUser的话,不算进「之前几轮UserSpeak的话」
    earlierGoals = priorTurns.filterNot(NoticeTurn::isNotice).map { it.userText }
    // 之前几轮User自己的话也算UserSpeak过的:「记住刚才的Address」能引Up一轮Speak的Address
    earlierGoals.forEach { utterances?.addEarlier(UserWords.said(it, tools)) }
    // 前台派来的任务:User是在前台Conversations里Speak的,那边的话同样算
    deskWords.forEach { utterances?.addEarlier(UserWords.said(it, tools)) }
    val context = Conversation.context(priorTurns)
    // 仅「Up一轮User明确确认 + 再Up一轮助手建议/提问」可供 memory_save 跨轮Quoted;Earlier轮次与助手原文不收。
    val confirmation = rawPrior.lastOrNull()
    val proposal = rawPrior.dropLast(1).lastOrNull()
    // Conversations里有Notifications提醒(第三方Text)时不开这个例外:提醒那一轮就是以问句收尾的,User回一句「OK」不能成为QuotedNotificationsContent的依据。
    // 看的是存着的All轮次:提醒隔了几轮之后,助手的Answer里照样可能转述着Notifications。
    // 这次任务带着「从Notifications里得来的」那一段时也不开:Up一轮的建议可能就是照着那一段Speak的,User回一句「OK」
    // 不能让里面的事变成「UserSpeak的」Memory。User明Speak的(本轮原话里有的)照常能记。
    if (confirmation != null && proposal != null && !NoticeTurn.tainted(rawPrior) && observed == null) {
        utterances?.addPreviousConfirmation(UserWords.said(confirmation.userText, tools), proposal.outcome, proposal.status)
    }
    utterances?.add(UserWords.said(opening?.words ?: raw, tools))
    // Memory块:ConversationsUp文之后", "任务原文之前;用到的条目由代码Remember
    usedMemory = emptyList()
    // Up次没读出MemoryFiles(密钥库一时Unavailable)就再读一次;还读不出就这次Don’t sendMemory
    // 产品路径用 Auto:Memory总量装得Down就全量注入(不漏检索),装不Down才退回检索
    val block = memory?.takeIf { it.reloadIfNeeded() }?.let {
        MemoryContext.build(it.items.value, PageValues.plain(task), priorTurns.lastOrNull()?.userText?.let(PageValues::plain), tools.legacy::rewrite,
            mode = MemoryContext.Mode.Auto, contextTokens = model.capabilities.contextTokens)
    }
    if (block?.message != null) {
        usedMemory = block.usedIds
        memory?.markUsed(block.usedIds)
        emit(RunEvent.MemoryUsed(now(), block.usedIds))
    }
    return LoopOpening(task, priorTurns, opening, context, block?.message)
}

internal suspend fun AgentLoop.prepareHistory(opening: LoopOpening): LoopHistory {
    val installed = try { installedApps() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    val labels = installed.toMap()
    openingMark("apps")
    // 按字找 App", "知识", "Skills用原字(Mini apps页面Value的Mark去掉,见 PageValues);交给Model的照旧是 opening.task
    val words = PageValues.plain(opening.task)
    val matched = knowledge?.matchTask(words, Int.MAX_VALUE, installed).orEmpty()
    openingMark("knowledge")
    stages?.prepare(latestWords, installed, matched)
    openingMark("stages")
    // 话里可能指的已装 App:知识条目已给过Package名的不重复给
    val candidates = AppCandidates.resolve(words, installed, appKinds,
        covered = matched.flatMap { it.packages }.toSet(),
        otherNames = matched.flatMap { listOf(it.display, it.name) + it.aliases }).also { c ->
        if (c.isNotEmpty()) emit(RunEvent.State(now(), APP_CANDIDATES_STATE, c.joinToString(",") { it.pkg }))
    }
    openingMark("candidates")
    val index = if (skills != null && recommendSkills) GuideRecommender.index(skills, words, model.capabilities.contextTokens) else null
    val start = ctx.start(
        opening.task, priorTurns = opening.context?.let { (it.parts.single() as Part.Text).text }?.let { prior ->
            // 之前几轮读到的东西查得到时Speak一句(只在有记过运行的轮次", "提供了 history_read 时)
            if (tools.definitions().any { it.name == HISTORY_READ }) Feedback.format("history_hint", "turns" to prior) else prior
        },
        memory = listOfNotNull(ProfileContext.render(profileSnapshot), opening.memoryMessage).takeIf { it.isNotEmpty() }?.joinToString("\n\n"),
        observed = observed,
        deskNote = deskNote,
        taskSource = taskSourceNote(provenance.origin),
        channel = listOfNotNull(if (knowledge != null) channelLine(matched) else null, AppCandidates.line(candidates)).joinToString("\n").ifEmpty { null },
        knowledge = matched, knowledgeNote = toolsNote(tools.scriptsOffered()), withLinks = flags.deepLinks,
        miniapps = miniapps,
        skillsIndex = index,
        taskImages = opening.screen?.images.orEmpty(), screens = opening.screen?.details.orEmpty(),
    )
    val history = start.messages.toMutableList()
    openingMark("context")
    // 带了「从Notifications里得来的」那一段:记一笔(只记长度)。给了就算,不看Last放没放得Down
    observed?.let { emit(RunEvent.State(now(), ObservedContext.RUN_STATE, it.length.toString())) }
    start.knowledge.filter { it.trial }.forEach { emit(RunEvent.State(now(), "knowledge_trial_used", it.name)) }
    // 链接只在 open_link Ready时给,且只放行真的给了Model的那几份
    if (flags.deepLinks) start.knowledge.forEach { tools.allowLinks(it) }
    return LoopHistory(history, labels)
}

/** 任务不是User在Conversations里当场Speak的:Computer经 MCP 派来", "Automatic化orScheduled触发的,Speak明一句;其余(Conversations里", "Chat渠道里User发的", "子任务)Don’t send。 */
internal fun taskSourceNote(origin: RunOrigin): String? = when (origin) {
    RunOrigin.Mcp -> Feedback["task_source.mcp"]
    RunOrigin.Trigger -> Feedback["task_source.trigger"]
    RunOrigin.Ui, RunOrigin.Channel, RunOrigin.Child -> null
}

/** 前台 App/站点的参考资料补进历史(Confirm性,不靠关键词猜);Skills开局已All列出,这里不再补。有屏图的 App 再随 APP.md 接一段页面结构。 */
internal suspend fun AgentLoop.injectKnowledge(history: MutableList<Message>, e: KnowledgeEntry?, pkg: String?) {
    ctx.knowledge(e, toolsNote(tools.scriptsOffered()), flags.deepLinks)?.let { m ->
        if (flags.deepLinks) tools.allowLinks(e!!)
        history += m
        if (e?.trial == true) emit(RunEvent.State(now(), "knowledge_trial_used", e.name))
    }
    // 屏图只试一次:去重在前,没接线", "试过or没图都不再Reading the screen读盘
    if (pkg == null || screenMaps == null || !ctx.firstScreenMapAttempt(pkg)) return
    val graph = screenMaps.load(pkg)
    if (graph == null || graph.nodes.isEmpty()) return
    val skeleton = tools.interfaces.peek()?.let { s -> RouteAnchors.texts(s).toSet() }
    ScreenMapRender.renderMapFor(graph, skeleton)?.let { map ->
        history += ctx.screenMap(pkg, map)
    }
}

/**
 * 这一步的运行时Status接在本步Last一条Messages的末尾(还没发过的那条),和这一步一起被裁剪", "折叠;
 * 发过的Messages一概不Change,请求前缀逐步只增不变。Last一条是助手Messages时(不会发生在Works流程里)单独追加一条。
 * WebUp的Versions从BrowserCurrent标签实际用的Versions读。
 */
internal suspend fun AgentLoop.appendRuntimeState(history: MutableList<Message>, place: Place?, labels: Map<String, String>, step: Int, pending: String?) {
    val mode = if (place?.kind == PlaceKind.Site) tools.placeMode() else null
    val state = ctx.runtimeState(place, place?.name?.let(labels::get), mode, step, maxSteps, now(), latestWords,
        listOfNotNull(pending, stages?.hint()).takeIf { it.isNotEmpty() }?.joinToString("\n"))
    val last = history.lastOrNull()
    if (last == null || last.role == Role.Assistant) history += Message(Role.User, listOf(state), Author.Vexia Zovex)
    else history[history.lastIndex] = last.copy(parts = last.parts + state)
}

/**
 * User这句话里他这次打的字:屏幕的Speak明", "Browser页的页面Speak明", "引的那一段和Attachments行先后去掉(见 [UserWords.typed];几样都带着时都去掉),
 * 都None时是原话;只发了屏幕", "只引了一段", "只选了字", "只带了Attachments时为空。
 * 给Model的那句带着固定的英文Speak明", "插话Mark,后面还可能接着运行时Status,不能拿来判断User用的Language。
 */
internal fun AgentLoop.ownWords(raw: String, shown: UserScreenTurns.Rendered?): String = UserWords.typed(shown?.words ?: raw, tools)

internal suspend fun AgentLoop.channelLine(matched: List<KnowledgeEntry>): String? {
    val facts = channelFacts ?: return null
    val f = try { facts() } catch (e: CancellationException) { throw e } catch (e: Exception) { return null }
    return ChannelAdvisor.line(matched, tools.skillCatalog, f)
}

/**
 * 插话是独立的真实User行;只在两步之间追加,绝不Change写已经发给Model的Messages。
 * 插话带着User此刻的屏幕时和开局原话一样UseOK:那句话连同Screenshot,后面跟着屏幕的Details。
 */
internal suspend fun AgentLoop.appendSteers(history: MutableList<Message>, inbox: RunInbox?): Boolean =
    appendSteers(history, inbox?.takeSteers().orEmpty())

internal suspend fun AgentLoop.appendSteers(history: MutableList<Message>, updates: List<RunInbox.UserSteer>): Boolean {
    updates.forEach { update ->
        val shown = screens?.render(update.text)
        val words = ownWords(update.text, shown)
        if (words.isNotBlank()) latestWords = words
        history += Message(Role.User, listOf(Part.Text("$STEER_MARKER\n${shown?.said ?: update.text}")) + shown?.images.orEmpty(), Author.User)
        shown?.details?.forEach { (source, body) -> history += ctx.userScreen(source, body) }
        utterances?.add(UserWords.said(shown?.words ?: update.text, tools))
        emit(RunEvent.State(now(), RunEvent.State.STEER_RECEIVED, RunEvent.clip(Redactor.text(update.messageId))))
    }
    return updates.isNotEmpty()
}
