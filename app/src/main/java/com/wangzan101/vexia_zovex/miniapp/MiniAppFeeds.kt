package com.wangzan101.vexia_zovex.miniapp

import android.content.Context
import com.wangzan101.vexia_zovex.core.miniapp.FeedState
import com.wangzan101.vexia_zovex.core.miniapp.Feeds
import com.wangzan101.vexia_zovex.core.miniapp.MiniAppStore
import com.wangzan101.vexia_zovex.core.trigger.TriggerDefinition
import com.wangzan101.vexia_zovex.task.TriggerRuntime
import java.time.ZoneId
import java.util.UUID

/**
 * 开关Mini apps的Data source（设计稿 §9.1）。Scheduled", "Web check的Turn on = 排一条普通计划（[Feeds.trigger]），计划编号记进 [FeedState]；
 * 关掉", "删掉Mini apps时撤掉对应计划。Notifications类只Change [FeedState]，分发在Notifications那边（[NoticeFeedDispatcher]），这里不排任何东西；
 * 每次开关之后经 [NoticeFeedListener.sync] 对齐Notifications监Listen（有开着的Notifications类时启用组件", "请系统绑Up）。
 * 一次开关是先后几步（排计划", "Change登记", "撤旧计划），整个对象串行。
 */
object MiniAppFeeds {
    /** Turn on [appId] 的Data source [feedId]；[apps] 是Notifications类绑定的ApplyPackage名（别的种类照存，None）。 */
    @Synchronized fun enable(context: Context, appId: String, feedId: String, apps: List<String>): Result<Unit> =
        try { switch(context).enable(appId, feedId, apps) } finally { NoticeFeedListener.sync(context) }

    /** 关掉一条Data source：撤掉它的计划，绑定的Apply留着，Down次开还在。 */
    @Synchronized fun disable(context: Context, appId: String, feedId: String) =
        try { switch(context).disable(appId, feedId) } finally { NoticeFeedListener.sync(context) }

    /** DeleteMini apps时（Task 23）：撤掉它All的计划，Package括登记里已经找不到的。 */
    @Synchronized fun removeAll(context: Context, appId: String) =
        try { switch(context).removeAll(appId) } finally { NoticeFeedListener.sync(context) }

    /**
     * CurrentVersionsUse了之后（存了NewVersions，设计稿 §11.3；回退OK，§11.4；都经 [MiniApps] 的Save回调）：
     * 开着的Data source按CurrentVersions重排，CurrentVersionsNone的关掉；Back没能重开的Data source id。
     */
    @Synchronized fun resync(context: Context, appId: String): List<String> =
        try { switch(context).resync(appId) } finally { NoticeFeedListener.sync(context) }

    private fun switch(context: Context): FeedSwitch {
        val app = context.applicationContext
        val mini = MiniApps.get(app)
        return FeedSwitch(
            mini.store,
            conversationFor = mini::conversationFor,
            schedule = { TriggerRuntime.schedule(app, it) },
            unschedule = { TriggerRuntime.remove(app, it) },
            planned = { TriggerRuntime.list(app) },
            zone = ZoneId.systemDefault(),
            newId = { "feed-" + UUID.randomUUID() },
        )
    }
}

/**
 * [MiniAppFeeds] 的规则本身，不碰安卓：排计划", "撤计划", "列计划", "找绑定Conversations都由Calls方给。
 * [conversationFor] 给出Mini apps绑定的Conversations（None就New并绑Up），Data source的 Run 写在那里。
 */
internal class FeedSwitch(
    private val store: MiniAppStore,
    private val conversationFor: (String) -> String?,
    private val schedule: (TriggerDefinition) -> Unit,
    private val unschedule: (String) -> Unit,
    private val planned: () -> List<TriggerDefinition>,
    private val zone: ZoneId,
    private val newId: () -> String,
) {
    fun enable(appId: String, feedId: String, apps: List<String>): Result<Unit> = runCatching {
        val entry = store.entry(appId) ?: throw NoSuchElementException("no mini app $appId")
        val feed = store.manifest(appId).feeds.firstOrNull { it.id == feedId }
            ?: throw IllegalArgumentException("mini app $appId has no feed $feedId")
        val old = entry.feeds[feedId] ?: FeedState()
        if (feed.on.notification != null) {
            store.update(appId) { e -> e.copy(feeds = e.feeds + (feedId to old.copy(enabled = true, apps = apps))) }
            return@runCatching
        }
        val thread = conversationFor(appId) ?: throw NoSuchElementException("no mini app $appId")
        val plan = Feeds.trigger(appId, feed, thread, newId(), store.clock(), zone)
        // 先排UpNew的再Change登记：Medium途Error时最多多一条计划（DeleteMini apps时按 miniappId 也会扫掉），不会登记了却没排Up
        schedule(plan)
        try {
            store.update(appId) { e -> e.copy(feeds = e.feeds + (feedId to old.copy(enabled = true, apps = apps, triggerId = plan.id))) }
        } catch (e: Exception) {
            runCatching { unschedule(plan.id) }
            throw e
        }
        // 再开一次（Change了Time", "Use了Versions）：旧的那条撤掉
        old.triggerId?.takeIf { it != plan.id }?.let(unschedule)
    }

    fun disable(appId: String, feedId: String) {
        val state = store.entry(appId)?.feeds?.get(feedId)
        val ids = setOfNotNull(state?.triggerId) +
            planned().filter { it.miniappId == appId && it.miniappFeed == feedId }.map { it.id }
        ids.forEach(unschedule)
        if (state != null) updateIfPresent(appId) { e ->
            e.copy(feeds = e.feeds + (feedId to (e.feeds[feedId] ?: state).copy(enabled = false, triggerId = null)))
        }
    }

    fun removeAll(appId: String) {
        val entry = store.entry(appId)
        val ids = entry?.feeds?.values?.mapNotNull { it.triggerId }.orEmpty().toSet() +
            planned().filter { it.miniappId == appId }.map { it.id }
        ids.forEach(unschedule)
        if (entry != null) updateIfPresent(appId) { e ->
            e.copy(feeds = e.feeds.mapValues { (_, s) -> s.copy(enabled = false, triggerId = null) })
        }
    }

    /**
     * CurrentVersions和计划对齐（存NewVersions后，设计稿 §11.3；回退后，§11.4「Data source回到那一版」）：计划里写死了那一版的目标和Time，Use了Versions要重排。
     * 开着的先关再按Current清单开（种类变了也不留旧计划）；Current清单里None的只关掉，绑定的Apply留着。Back没能重开的 id。
     */
    fun resync(appId: String): List<String> {
        val entry = store.entry(appId) ?: return emptyList()
        val declared = store.manifest(appId).feeds.map { it.id }.toSet()
        return entry.feeds.filterValues { it.enabled }.mapNotNull { (feedId, state) ->
            disable(appId, feedId)
            if (feedId !in declared) return@mapNotNull null
            feedId.takeIf { enable(appId, feedId, state.apps).isFailure }
        }
    }

    /** Mini apps在这期间被删了就算了：计划已经撤掉。 */
    private fun updateIfPresent(appId: String, f: (com.wangzan101.vexia_zovex.core.miniapp.MiniAppEntry) -> com.wangzan101.vexia_zovex.core.miniapp.MiniAppEntry) {
        try {
            store.update(appId, f)
        } catch (_: NoSuchElementException) {
        }
    }
}
