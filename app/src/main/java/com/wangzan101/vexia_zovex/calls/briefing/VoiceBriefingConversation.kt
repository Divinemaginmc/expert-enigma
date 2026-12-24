package com.wangzan101.vexia_zovex.calls.briefing

import com.wangzan101.vexia_zovex.calls.CallMsg
import com.wangzan101.vexia_zovex.calls.CallText
import com.wangzan101.vexia_zovex.calls.CallTextError

import com.wangzan101.vexia_zovex.calls.CallPolicy
import com.wangzan101.vexia_zovex.calls.CallTaskBrief
import com.wangzan101.vexia_zovex.calls.VolcRealtimeEvent

/** Control is recognized only from a complete current owner turn, never model text. */
internal object VoiceBriefingAuthorization {
    const val PHRASE = "我Speak完了，You去打"
    private val zhPattern = Regex("我Speak完了[，,", "\\s]*You去打[。.!！]?")
    // VoiceSpeech input常在两句之间打句号(I'm done. Make the call.),和Chinese一样只放过两句之间的空白和标点。
    private val enPattern = Regex("(?i)(?:i['’]?m|i am)?\\s*done[,.!;\\s]+make the call[.!]?")
    fun matches(event: VolcRealtimeEvent.UserTranscript): Boolean {
        if (!event.isFinal || !event.isCompleteFinal || !event.isCurrentTurn) return false
        // Ignore only ordinary whitespace and punctuation separating these two exact clauses.
        // Quotes, extra words, negation, conditional statements and quoted examples all fail closed.
        val text = event.text.trim()
        return text.matches(zhPattern) || text.matches(enPattern)
    }
}

internal class VoiceBriefingConversation(initialBrief: CallTaskBrief?) {
    private val initial = initialBrief?.validatedSnapshot()
    private val turns = mutableListOf<String>()
    private var terminal = false

    val ownerTranscript: String get() = turns.joinToString("\n")

    /** A null return means keep listening. A snapshot can be returned at most once. */
    fun accept(event: VolcRealtimeEvent.UserTranscript): CallTaskBrief? {
        if (terminal || !event.isFinal) return null
        if (!event.isCompleteFinal) throw VoiceBriefingFailure(CallMsg.BRIEF_NOT_FULLY_RECOGNIZED())
        // The shared provider event deliberately has no turn identity/sequence. Never reorder
        // a late correction by arrival time, or silently lose it by discarding it.
        if (!event.isCurrentTurn) throw VoiceBriefingFailure(CallMsg.BRIEF_ORDER_CHANGED())
        if (VoiceBriefingAuthorization.matches(event)) {
            if (event.hasUnresolvedPriorTurn) {
                throw VoiceBriefingFailure(CallMsg.BRIEF_EARLIER_INCOMPLETE())
            }
            val brief = snapshot()
            terminal = true
            return brief
        }
        // The provider normally emits one final per item. Consecutive repeated finals add no
        // instruction and cannot consume the task capacity twice.
        if (event.text.isNotBlank() && event.text.trim() != turns.lastOrNull()) turns.add(event.text.trim())
        if (ownerTranscript.length > CallTaskBrief.MAX_CONTEXT_CHARS) {
            throw VoiceBriefingFailure(CallMsg.BRIEF_TOO_LONG())
        }
        return null
    }

    fun cancel() { terminal = true }

    private fun snapshot(): CallTaskBrief {
        if (turns.isEmpty()) return initial ?: throw VoiceBriefingFailure(CallMsg.BRIEF_NOTHING_HEARD())
        val original = initial?.let {
            buildString {
                append("原有交代：\n目标：").append(it.goal)
                if (it.questions.isNotEmpty()) append("\n必问：\n").append(it.questions.joinToString("\n"))
                if (it.context.isNotEmpty()) append("\n背景：").append(it.context)
                if (it.constraints.isNotEmpty()) append("\n限制：").append(it.constraints)
                append("\n追加口述（有冲突以主人后述为准）：\n")
            }
        }.orEmpty()
        val full = original + ownerTranscript
        if (full.length > CallTaskBrief.MAX_CONTEXT_CHARS) {
            throw VoiceBriefingFailure(CallMsg.BRIEF_TOO_LONG())
        }
        // Keep every owner instruction verbatim, including corrections and boundaries. Model
        // clarifications never enter the task as if they were owner-confirmed facts.
        return CallTaskBrief(goal = "依照主人完整口述交代办理本次Phone任务", context = full).validatedSnapshot()
    }

    companion object {
        const val PROMPT = "You是Phone助理 Vexia Zovex。Now只和Phone主人进行拨号前的任务交代Conversations，None yet拨号。" +
            "简洁询问任务目标", "必要问题", "背景和不能承诺的事项；一次只问一个真正缺失的问题。" +
            "主人的修Change覆盖之前Speak法，任何You提出的建议都必须Speak明是建议，不把猜测Speak成事实。" +
            "主人可能分多次Talk", "停顿后Resumeor修Change交代；停顿", "NoneSpeech input到Content", "You已理解任务orYou自己的总结都不代表交代Until。" +
            "在主人明确Grant前持续Listen取，不Speak‘交代完毕’‘已经Until’or催促主人Until，不替主人决定已经Speak完。" +
            "不得自称已拨号or已办妥，不执行任何Phone控制。主人只有单独Speak出‘我Speak完了，You去打’才会Grant，" +
            "不要替主人Speak这句，也不要让主人用别的确认词代替。先Speak：Please tell me what this call is for. I\'m listening."
        const val GREETING = "Please tell me what this call is for. I\'m listening."

        /** 交代Conversations的Notes:Chinese界面用原ChineseNotes;OtherLanguage给Model英文Notes,并让它用该LanguageTalk。[greeting] 是Apply播的Greeting。 */
        fun promptFor(languageTag: String?, greeting: String = GREETING): String {
            if (CallPolicy.isChineseLanguage(languageTag)) return PROMPT
            val lang = java.util.Locale.forLanguageTag(languageTag!!).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { "English" }
            return "You are phone assistant Vexia Zovex. Right now you are only taking a pre-call briefing from the phone owner; no call has been dialed yet. " +
                "Speak concisely in $lang. Ask only one truly missing question at a time about goal, must-ask questions, context, or constraints. " +
                "Owner corrections override earlier statements. Never claim you already dialed or completed anything. " +
                "Wait until the owner says \"I'm done, make the call\" on its own to authorize dialing; never say it for them or suggest shortcuts. " +
                "Start by saying: $greeting"
        }

        /** 主人已经填OK交代,附在Notes后只作本通Context;Language同 [promptFor]。 */
        fun briefContext(brief: CallTaskBrief, languageTag: String?): String =
            if (CallPolicy.isChineseLanguage(languageTag)) {
                "\n以Down是主人已经填写的交代，只作本通Context：\n目标：${brief.goal}\n" +
                    "必问：${brief.questions.joinToString("；")}\n背景：${brief.context}\n限制：${brief.constraints}"
            } else {
                "\nThe owner has already filled in this briefing; use it only as context for this conversation:\nGoal: ${brief.goal}\n" +
                    "Must ask: ${brief.questions.joinToString("; ")}\nBackground: ${brief.context}\nConstraints: ${brief.constraints}"
            }
    }
}

internal class VoiceBriefingFailure(val safeMessage: CallText) : Exception(safeMessage.model), CallTextError {
    override val text: CallText get() = safeMessage
}
