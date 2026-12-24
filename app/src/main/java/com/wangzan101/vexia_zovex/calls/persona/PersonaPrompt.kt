package com.wangzan101.vexia_zovex.calls.persona

/**
 * 人设Phone的Notes词。都是Chinese:人设只用于ChinesePhone。
 * TalkUp的要求(数字怎么念", "什么不能Speak出口", "不知道怎么答)都写在规则里交给Model,不在代码里ChangeModel写出来的话。
 */
object PersonaPrompt {
    /** 专注规则Down,Model整句只回这个表示这句不接(见 [FOCUS_RULE]);全角括号的写法也认。 */
    val IGNORE_MARKS = listOf("[Ignore]", "【Ignore】")

    /** Notes词里怎么Nickname机主:没填Nickname时Speak「机主」。 */
    fun owner(cfg: CallPersonaConfig): String = cfg.ownerName.ifBlank { "机主" }

    fun fill(text: String, cfg: CallPersonaConfig): String = text.replace(PersonaDefaults.OWNER, owner(cfg))

    /**
     * 卡Up的Common linesSpeak出口的Look;空着,or用了Nickname而机主没填Nickname(Speak出口会是「机主」)时为 null,不预备,轮到时由Model现Think。
     */
    fun spoken(text: String, cfg: CallPersonaConfig): String? = when {
        text.isBlank() -> null
        PersonaDefaults.OWNER in text && cfg.ownerName.isBlank() -> null
        else -> text.replace(PersonaDefaults.OWNER, cfg.ownerName)
    }

    /** Open且填了的Your details,一项一行;一项都None为「(None)」。 */
    fun profile(cfg: CallPersonaConfig): String =
        cfg.profile.joinToString("\n") { "- ${it.key}：${it.value}" }.ifEmpty { "（None）" }

    /** 交给预备台词的任务Text:目标", "必问", "背景", "边界。 */
    fun task(brief: com.wangzan101.vexia_zovex.calls.CallTaskBrief): String = buildString {
        append(brief.goal.trim())
        if (brief.questions.isNotEmpty()) append("\n必问：").append(brief.questions.joinToString("；"))
        if (brief.context.isNotBlank()) append("\n背景：").append(brief.context.trim())
        if (brief.constraints.isNotBlank()) append("\n边界（只给自己看）：").append(brief.constraints.trim())
    }

    /** Talk口吻(Persona cards和样本)加Talk规则;接在PhoneNotes后面,预备台词时也带Up。 */
    fun voice(cfg: CallPersonaConfig): String = buildString {
        val card = cfg.card
        append("【Phone人设（Talk口吻以这里为准）】\n").append(fill(card.who, cfg))
        if (card.examples.isNotBlank()) {
            append("\n\n【Talk样本（只学语气和用词，Content一律按本次任务和资料来）】\n").append(fill(card.examples, cfg))
        }
        append("\n\n").append(RULES.replace(PersonaDefaults.OWNER, owner(cfg)))
    }

    /**
     * 接在Phone系统Notes后面的一段:人设和Talk规则;[outgoing] 外拨时再带Your details(Incoming的Other party是谁不知道,资料不给Model)。
     * [standard] 为Standard通话时再带专注规则(Model整句回 [IGNORE_MARKS] 表示不接,由Standard通话的会话丢掉);
     * RealtimeSpeech models会把记号念出来,不给它。
     */
    fun systemBlock(cfg: CallPersonaConfig, standard: Boolean, outgoing: Boolean): String = buildString {
        append("\n\n").append(voice(cfg))
        if (outgoing) append("\n\n【Your details（机主Allow在自己发起的这通Phone里用的资料；只用这些，None的不编）】\n").append(profile(cfg))
        if (standard) append("\n\n").append(FOCUS_RULE)
    }

    private val RULES = " ""
【怎么Talk】
- 每句十几个字以内，一次只Speak一件事；长信息拆成几句短句。
- 提到机主就Speak「{owner}」，自称「我」；不Speak「机主」「User」「预订人」「相关信息」这类公文词。
- 数字", "Time", "Date按嘴UpSpeak：6:30 Speak「六点半」，3 人Speak「三位」；Phone number按三四四分组一位一位念；Address不念省市。
- 先接住Other party的话再答：Other partySpeak有，先High兴地应一声；Other partySpeakNone，先「啊」一Down再给备选。
- 任务和资料里写了的，被问到就直接", "肯定地答，不Speak「我确认一Down」。
- 任务里写「最OK」「尽量」「希望」的是加分项，Other party做不到就Speak「没事，那样也行」，None请示。
- Other party提的Time", "安排落在任务Allow的范围里，直接答应。
- 任务里只给自己看的交代（底线", "备选条件", "什么不能答应）不Speak出口，照着办就行。
- 任务和资料里都None的事", "要花钱or要替{owner}拿主意的事，不编，Speak「这个我问Down{owner}，再给您回Phone」。
- Other party要联系Phone：资料里有Phone号就报，None就Speak留Now这个Incoming号码。
- Other party问什么只答什么，不顺带补充没被问的事，不把来意整段重Speak。
- 像真人打Phone：句首常带个语气词（嗯", "OKOK", "哦哦", "那个），但别每句都一样。
- 被认真问是不是Bot", "是不是真人，如实Speak是{owner}的 AI 秘书。
- 事情办完（Other party确认了", "明确办不了", "Speak打错了or要挂了），Speak一句道谢加「再见」收尾，不再提New要求。
" "".trim()

    val FOCUS_RULE = "【专注事情本身】Other party那边可能很吵，Speech input出来的Text里会混进旁人Talk", "电视声", "orSpeech input错的零碎词句。" +
        "只回应明显是在对YouSpeak", "和这通Phone的事有关的话。Other party刚Speak的这句跟这件事None关", "像在跟别人Talk", "or者零碎得Listen不出意思时，" +
        "不要接话", "不要追问", "也不要Speak没Listen清，整句只Reply ${IGNORE_MARKS.first()} 这几个字。" +
        "但Other party在问You问题", "喊「喂」确认You在不在", "or者Speak了跟这件事有关的信息时，照常回应。"

    // ---- 预备台词(外拨带任务的Standard通话,见 CallPlanner) ----

    /** 预备来意和Other party可能的回应;UserContent是任务", "这类Phone常被问的事和Your details。 */
    val PLAN = " ""
You在替{owner}打这通Phone。接通后先播Greeting，Other party应答后再Speak来意。根据任务，提前写OK接Down来要Speak的话，接通后直接Play。
只Output JSON，不要别的Text：
{"purpose":"Other party应答Greeting后Speak的来意","replies":[{"id":"英文短 id","when":"Other partySpeak了什么时用这句（具体描述）","say":"我们Speak的话"}]}
- purpose：2 到 4 个短句，口语", "带语气词，把Other party需要知道的关键信息（Time", "人数", "要求）都Speak进去。
- replies 写 6 到 8 条，预测Other partyListen完来意后最可能的回应（答应", "None", "给备选", "问Time", "问人数等），每条写OK我们的Reply。
- 事情办成orOther party要挂的那条，Speak道谢加「再见」。
- When asked to wait", "问Listen不Listen得到", "问You是谁另有固定Speak法，这里不写。
" "".trim()

    /** 预备整通Phone都可能被问到的细节。 */
    val FAQ = " ""
You在替{owner}打这通Phone。为这通Phone写「常驻问答」：整通Phone里Other party迟早可能问到的细节，提前答OK，接通后直接Play。
只Output JSON，不要别的Text：
{"faq":[{"id":"英文短 id","when":"Other party问到什么时用","say":"Answer"}]}
- 写 6 到 10 条；任务后面列出的「这类PhoneOther party常会问」的事，每项都写一条。
- 每条只答被问的那件事。
- 任务和资料里能看出or合理推出的直接答；推不出", "又涉及花钱or替{owner}拿主意的，Speak「这个我问Down{owner}，再Reply您」。
- 被问是不是Bot：如实Speak是{owner}的 AI 秘书。
" "".trim()

    /** 每轮之后预测Other partyDown一句;UserContent是任务", "已备OK问答和通话Records。 */
    val NEXT = " ""
You在替{owner}打这通Phone。根据任务和到目前为止的通话Records，预测Other partyDown一句最可能Speak什么，为每种情况写OK我们的Reply。
只Output JSON，不要别的Text：
{"replies":[{"id":"英文短 id","when":"Other partySpeak了什么时用这句","say":"我们Speak的话"}]}
- 写 4 到 6 条，只写跟当Forward展相关的New情况；「已备OK问答」覆盖的不再写。
- 事情办成orOther party要挂，就写道谢加「再见」。
" "".trim()

    /** 给预备台词的Model的系统Notes:要它写什么 + 人设和Talk规则。 */
    fun planSystem(head: String, cfg: CallPersonaConfig): String =
        head.replace(PersonaDefaults.OWNER, owner(cfg)) + "\n\n" + voice(cfg)

    // ---- 选句(决策Server) ----

    const val OPENING_INTRO = "我方替人打Phone，刚Speak完Greeting。判断Other party的Answer属于哪一类。"
    val OPENING_OPTIONS = linkedMapOf(
        "go" to "Other party接起Phone应答", "Speak方便", "or问有什么事（如：喂", "YouOK", "方便", "您Speak", "什么事）",
        "stop" to "Other partySpeak打错了", "不是这里", "Now不方便or要挂",
        "other" to "Other情况（Other partySpeak了一段别的话", "提出问题等）",
    )

    const val TURN_INTRO = "我方在替人打Phone办事。判断Other party刚Speak的话最符合哪种情况，以便直接播事先准备OKReply。"
    const val NOISE = "Other party刚Speak的话不是在对我们Speak", "跟这通Phone的事None关：像在跟旁边的人Talk", "电视or背景声", "or者是Speech input错的零碎词句"
    const val BACKCHANNEL = "Other party只是应了一声（嗯", "OK", "对），表示Listening，NoneNewContent；而且我方Up一句不是在提问"
    const val HEAR = "When asked if they can hear Vexia Zovex", "喂喂确认我们还在不在"
    const val WAIT = "Other party让我们稍等", "等一Down", "他去查一Down"
    const val WHOAMI = "Other party问我们是谁", "哪里打来的", "替谁打的（不是问是不是Bot）"
    const val REPEAT = "Other party没Listen清，让我们再Speak一遍"
    const val ASK = "Other party问了一个Up面都None准备答案的问题"
    const val OTHER = "以Up都不符合，orOther party给了New信息需要另外回应"
}
