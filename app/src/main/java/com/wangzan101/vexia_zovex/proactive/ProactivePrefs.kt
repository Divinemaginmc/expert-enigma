package com.wangzan101.vexia_zovex.proactive

import android.content.SharedPreferences

/**
 * 主动Capabilities的几项SmallStatus:Open功能的Time", "Up次锁屏的Time", "去重表(只有Notifications键的哈希和Time,不含NotificationsContent,也None原始的键)", "
 * UserApprove过的Providers id 与Model name;几个子开关和 App 名单是不是Automatic选的;归纳里还没落盘的Delete([LearnPurges]:
 * Package名", "「敏感类」这个记号,和单删的那些——话题", "句子的随机编号,某天某周某月的日子,联系人的身份 id。
 * 联系人的身份 id 是从 App 和会话名算出来的哈希,和去重表里Notifications键的哈希是一类东西:NoneName本身,但不是随机的);
 * Today的提醒Conversations是哪一个(Conversations id 和日子)。收件箱", "判定结果都不落盘;
 * NotificationsText只在User点开提醒时写进那个Conversations(见 [NoticeTalks]),不在这里。
 */
class ProactivePrefs(private val prefs: SharedPreferences) : LearnPurges, AllowRevokes {
    var enabledAtMs: Long
        get() = prefs.getLong(ENABLED_AT, 0L)
        set(v) { prefs.edit().putLong(ENABLED_AT, v).apply() }

    var lastLockedAtMs: Long
        get() = prefs.getLong(LAST_LOCKED_AT, 0L)
        set(v) { prefs.edit().putLong(LAST_LOCKED_AT, v).apply() }

    var dedup: String?
        get() = prefs.getString(DEDUP, null)
        set(v) { prefs.edit().putString(DEDUP, v).apply() }

    fun clearDedup() { prefs.edit().remove(DEDUP).apply() }

    /** 以前Open时要确认发给哪个Model,记在这两项里;Now开着就用选OKModel,旧Records动开关时删掉。 */
    fun clearOldConsent() { prefs.edit().remove(CONSENT_PROVIDER).remove(CONSENT_MODEL).apply() }

    /** User自己Change过「Read这些 App」None;Change过就不再Automatic选。 */
    var appsEdited: Boolean
        get() = prefs.getBoolean(APPS_EDITED, false)
        set(v) { prefs.edit().putBoolean(APPS_EDITED, v).apply() }

    /** 名单是Open时Automatic选的", "User还没Change过:这时收到Messages类Notifications的 App Automatic加进名单。 */
    var appsAuto: Boolean
        get() = prefs.getBoolean(APPS_AUTO, false)
        set(v) { prefs.edit().putBoolean(APPS_AUTO, v).apply() }

    /** Today的提醒Conversations(见 [NoticeTalks]):Conversations id,和它是哪一天开的(本地Date的纪元日)。没开过为 null。 */
    var hintTalk: Pair<String, Long>?
        get() {
            val id = prefs.getString(HINT_TALK_ID, null) ?: return null
            return id to prefs.getLong(HINT_TALK_DAY, Long.MIN_VALUE)
        }
        set(v) {
            val e = prefs.edit()
            if (v == null) e.remove(HINT_TALK_ID).remove(HINT_TALK_DAY) else e.putString(HINT_TALK_ID, v.first).putLong(HINT_TALK_DAY, v.second)
            e.apply()
        }

    /** 话题池Up还没做成的Delete", "合并(见 [LearnPurges]),按Remember的先后。 */
    override var topicPurges: Set<String>
        get() = ordered(LEARN_PURGE_TOPICS)
        set(v) { prefs.edit().putOrdered(LEARN_PURGE_TOPICS, v).commit() }

    /** 联系人Up还没做成的,按Remember的先后。 */
    override var contactPurges: Set<String>
        get() = ordered(LEARN_PURGE_CONTACTS)
        set(v) { prefs.edit().putOrdered(LEARN_PURGE_CONTACTS, v).commit() }

    /** 两份一次落盘:Medium间进程没了也不会只记Up一半。 */
    override fun addToTopicsAndContacts(mark: String) {
        prefs.edit()
            .putOrdered(LEARN_PURGE_TOPICS, topicPurges - mark + mark)
            .putOrdered(LEARN_PURGE_CONTACTS, contactPurges - mark + mark)
            .commit()
    }

    /**
     * 按Remember的先后读出来。Preferences里的字符串集合不保先后,所以先后另存成一行一个的字符串([key] 加 [ORDER]),和集合一起写。
     * 两样对不Up时(只认集合的旧Versions后来又Change过)只认集合,先后就None了。
     */
    private fun ordered(key: String): Set<String> {
        val set = prefs.getStringSet(key, null)?.toSet().orEmpty()
        val order = prefs.getString(key + ORDER, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        return if (order.size == set.size && order.toSet() == set) LinkedHashSet(order) else set
    }

    private fun SharedPreferences.Editor.putOrdered(key: String, v: Set<String>): SharedPreferences.Editor =
        putStringSet(key, HashSet(v)).putString(key + ORDER, v.joinToString("\n"))

    /** 句子和各级归纳Up还没落盘的Delete(Package名,和单删的记号:句子的编号", "某天某周某月的日子)。 */
    override var digestPurges: Set<String>
        get() = prefs.getStringSet(LEARN_PURGE_DIGEST, null)?.toSet().orEmpty()
        set(v) { prefs.edit().putStringSet(LEARN_PURGE_DIGEST, HashSet(v)).commit() }

    /** Notifications原文Up还没落盘的按 App Delete(Package名)。 */
    override var journalPurges: Set<String>
        get() = prefs.getStringSet(LEARN_PURGE_JOURNAL, null)?.toSet().orEmpty()
        set(v) { prefs.edit().putStringSet(LEARN_PURGE_JOURNAL, HashSet(v)).commit() }

    /** User选了「不读」", "名单Files没写成的 App(只有Package名);启动时补做([AllowEdits.replay])。 */
    override var allowRevoked: Set<String>
        get() = prefs.getStringSet(ALLOW_REVOKED, null)?.toSet().orEmpty()
        set(v) { prefs.edit().putStringSet(ALLOW_REVOKED, HashSet(v)).commit() }

    companion object {
        const val FILE = "proactive"
        private const val ENABLED_AT = "enabled_at_ms"
        private const val LAST_LOCKED_AT = "last_locked_at_ms"
        private const val DEDUP = "dedup_v2"
        // 键名里只写着判定,存的是判定和归纳共用的那一份Approve
        private const val CONSENT_PROVIDER = "triage_consent_provider"
        private const val CONSENT_MODEL = "triage_consent_model"
        private const val APPS_EDITED = "apps_edited"
        private const val APPS_AUTO = "apps_auto"
        private const val LEARN_PURGE_TOPICS = "learn_purge_topics"
        /** 记着的那些的先后(见 [ordered]):键名是集合的键加Up它。 */
        private const val ORDER = "_order"
        private const val HINT_TALK_ID = "hint_talk_id"
        private const val HINT_TALK_DAY = "hint_talk_day"
        private const val LEARN_PURGE_CONTACTS = "learn_purge_contacts"
        private const val LEARN_PURGE_DIGEST = "learn_purge_digest"
        private const val LEARN_PURGE_JOURNAL = "learn_purge_journal"
        private const val ALLOW_REVOKED = "allow_revoked"
    }
}
