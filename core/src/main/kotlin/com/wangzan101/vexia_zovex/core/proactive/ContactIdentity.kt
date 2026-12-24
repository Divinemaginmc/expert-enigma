package com.wangzan101.vexia_zovex.core.proactive

import com.wangzan101.vexia_zovex.core.learn.memory.SensitiveFilter

/**
 * 联系人身份怎么算。用的是 [Title];[KeyAndTitle] 留着,是为了认得出以前按它算出来的 id(存着的联系人", "「不再Records」的名单)。
 *
 * 为什么NoneNotifications键:键是发Notifications的 App 自己定的,不保证一个会话一个。真机Up看到两种都有:有的 App 一个会话一个固定的键;
 * 有的 App 的Notifications id 顺着往Up加,同一个群隔一会儿就是另一个键。没测过的 App 是哪一种None从知道,所以不拿它认会话。
 */
enum class ContactIdStrategy(val prefix: String) {
    /**
     * 只看会话名(现In use的):同一个 App 里Name一样的就是同一个联系人。Name是Notifications给的", "去掉了未读条数的会话名
     * (带会话样式的群聊用系统另给的会话名,见 [NoticeShapes])。
     * 代价:同一个 App 里两个Name完全一样的会话会并成一个;陌生人把昵称Change成和某个联系人一样,也会并进去。
     * 联系人只带Name和关系进任务,Don’t sendMessagesContent,这个代价可以接受。UserChange了Other party的备注名,就当成一个New的联系人从头算。
     */
    Title("t"),
    /** 键和会话名都看(以前用的):键一变就成了另一个联系人,见Up。 */
    KeyAndTitle("b"),
}

/**
 * 联系人的身份由我们自己算,不由Model起名:只用(Package名", "Notifications键", "Title)这三样,一个纯函数。
 * id 是 SHA-256 取前几位十六进制(和 [NoticeDedup.idOf] 同一个办法),前面带UpStrategy的字母:id 里NoneName,也倒推不出键,
 * UseStrategy时旧的 id(Package括「不再Records」里的)也不会和New的撞Up。
 *
 * 已知的局限:群聊里的各个Members不单独记,一个群就是一个「群」类型的联系人。None系统会话样式", "又在Title里带着会变的东西
 * (这里认得的未读条数之外的写法)的 App,还是会把一个会话拆开:见到一种补一种([withoutUnreadCount])。
 */
object ContactIdentity {
    /** 算出来的身份;[name] 是这条Notifications能给的Show名(清洗过", "过了敏感信息关卡),给不出时为 null。 */
    data class Identity(val id: String, val name: String?)

    // 真机Up看到的:有的 App 的Title是「群名(2条NewMessages)」,条数一变Title就变。条数多了还会写成「99+」「99条以Up」
    private val UNREAD_COUNT = Regex("\\s*[(（]\\s*[0-9]+\\+?\\s*条(?:以Up)?NewMessages\\s*[)）]$")
    // 以前认的写法(None「99+」):只用来重算以前的 id,不能Change
    private val LEGACY_UNREAD_COUNT = Regex("\\s*[(（]\\s*[0-9]+\\s*条(?:以Up)?NewMessages\\s*[)）]$")

    /**
     * 去掉Title结尾的未读条数(「(2条NewMessages)」这一类写法):它不是Name的一部分。不去掉的话,同一个会话每多一条未读就成了另一个联系人,
     * 永远攒不够天数,User删掉的也会Use个条数再回来。只认带着「条NewMessages」的结尾,Name里别处的括号和数字不动。
     */
    internal fun withoutUnreadCount(cleanTitle: String): String = UNREAD_COUNT.replace(cleanTitle, " ")

    /**
     * 会话名:清洗", "去掉结尾的未读条数", "截到 [LearnTuning.CONTACT_NAME_MAX]。Show名和身份都从这一个字符串来——
     * 存着的联系人只有Show名,要能从它算出和NewNotifications一样的身份(把以前的条目并过来时靠的就是这个,见 [ContactPool.adoptIdentities])。
     */
    internal fun conversationName(title: String): String =
        NoticeFilter.cap(withoutUnreadCount(NoticeFilter.clean(title, 1_000)), LearnTuning.CONTACT_NAME_MAX).trim()

    // 真机Up看到的:有的 App 的会话名结尾带着一个括号里的数(「群名（1,234）」),同一个群隔一会儿数就变了
    private val TRAILING_COUNT = Regex("\\s*[(（]\\s*[0-9][0-9,，.]*\\+?\\s*[)）]$")

    /**
     * 认会话用的Name:和 [conversationName] 一样清洗", "去掉未读条数,再去掉结尾括号里的数,然后才截断;比较时不分LargeSmall写", "全半角", "空白。
     * 那个数留在Show名里(它可能就是Name的一部分,「Project群(2)」),只是不拿它分会话:带着它认的话,数一变同一个群就成了另一个联系人。
     * 代价:「Project群(2)」和「Project群(3)」会并成一个。
     * 先去数", "后截断:反过来的话,Name加Up那个数刚OK超过Up限时,括号被截掉一半就认不出来了,数一变还是另一个联系人。
     * 存着的Show名是先带着那个数截断的:Name连同那个数都没超过Up限时,从它算出来的和从Notifications算出来的一样;Name本身就超过Up限的也一样
     * (截出来的是同一段开头)。只有夹在Medium间的(Name没超", "加Up数才超)不一样:Show名里的括号被截掉了一半。以前存Down来的这种条目
     * Use身份时并不到NewNotifications的那一条Up,留着等它淡忘。
     */
    internal fun identityName(title: String): String {
        val full = withoutUnreadCount(NoticeFilter.clean(title, 1_000))
        return TopicPool.normalize(NoticeFilter.cap(TRAILING_COUNT.replace(full, " "), LearnTuning.CONTACT_NAME_MAX).trim())
    }

    /** 算不出身份(要看会话名的StrategyDown会话名是空的)为 null。 */
    fun of(packageName: String, key: String, title: String, strategy: ContactIdStrategy = LearnTuning.CONTACT_ID): Identity? {
        val name = displayName(title)
        val material = when (strategy) {
            ContactIdStrategy.Title -> identityName(title).ifEmpty { return null }
            // 以前的算法原样留着:按它算出来的 id 还存在「不再Records」的名单里
            ContactIdStrategy.KeyAndTitle -> key + "\n" +
                TopicPool.normalize(LEGACY_UNREAD_COUNT.replace(NoticeFilter.clean(title, LearnTuning.TITLE_MAX), " ")).ifEmpty { return null }
        }
        return Identity(strategy.prefix + NoticeDedup.idOf("contact\u0000$packageName\u0000$material"), name)
    }

    /** 存着的一个联系人按 [strategy] 该是哪个 id:只有Show名Ready,所以只对只看会话名的Strategy算得出来。 */
    internal fun ofStored(packageName: String, name: String, strategy: ContactIdStrategy = LearnTuning.CONTACT_ID): String? =
        if (strategy == ContactIdStrategy.Title) of(packageName, " ", name, strategy)?.id else null

    /**
     * Show名:按NotificationsText的办法清洗,截到 [LearnTuning.CONTACT_NAME_MAX]。空的为 null;过不了 [SensitiveFilter] 的
     * (Sign inCredentials一类)也为 null(对没截短的整段查)。只Show成Phone number的发件人照样记,号码就是它的Name。
     */
    fun displayName(title: String): String? {
        val full = withoutUnreadCount(NoticeFilter.clean(title, 1_000))
        if (full.isEmpty()) return null
        if (LearnText.sensitive(full)) return null
        return conversationName(title).ifEmpty { null }
    }
}
