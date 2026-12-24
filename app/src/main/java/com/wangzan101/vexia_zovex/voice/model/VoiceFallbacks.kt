package com.wangzan101.vexia_zovex.voice.model

import com.wangzan101.vexia_zovex.core.agent.FailoverPolicy
import com.wangzan101.vexia_zovex.core.model.ModelError
import com.wangzan101.vexia_zovex.settings.movedFallbacks
import kotlinx.coroutines.CancellationException

/**
 * Voice的备援链([VoiceSelections.sttFallbacks] / [VoiceSelections.ttsFallbacks])怎么Change。纯函数,
 * [VoiceCatalogStore] 和界面都按它算;规则和ConversationsModel的备援链([com.wangzan101.vexia_zovex.settings.setFallback])一样。
 */
object VoiceFallbacks {
    /** 一条链最多几个备援。Voice是边Speak边等的,链太长最坏要等很久。 */
    const val MAX = 3

    /**
     * 只收整段Up传Speech input的Model:松手后把整段录音交出去转写,Error了同一段录音可以交给Next match。
     * Text as you speak的流式Speech input(和System recognition)在Talk过程Medium就连着Server,Medium途Use不了,不进链也不当链头。
     */
    val UTTERANCE_STT_PROTOCOLS: Set<SttProtocol> = setOf(
        SttProtocol.AudioTranscriptions,
        SttProtocol.ChatInputAudio,
        SttProtocol.GeminiInline,
        SttProtocol.ElevenLabsUpload,
        SttProtocol.DeepgramUpload,
        SttProtocol.AzureShortAudio,
        SttProtocol.TencentSentence,
        SttProtocol.XfyunDictation,
        SttProtocol.BailianQwenAsr,
        // 本机Voice packs也是松手后整段转写:能当链头,也能当Cloud端Model的备援
        SttProtocol.OnDevice,
    )

    /** [model] 能不能进 [capability] 的备援链(也是这条链能不能挂在它后面)。Live callNone备援链。 */
    fun eligible(model: VoiceModel, capability: VoiceCapability): Boolean = when (capability) {
        VoiceCapability.STT -> model.stt?.protocol in UTTERANCE_STT_PROTOCOLS
        VoiceCapability.TTS -> model.tts != null
        VoiceCapability.REALTIME -> false
    }

    /**
     * Change第 [slot] 位:[ref] 为 null 是撤掉这一位(后面的往前补);已在链里的是移到目标位(不重复占位);
     * New的在目标位有人时替Use", "链没满时接在末尾。越界or链满Back null。
     */
    fun set(chain: List<VoiceModelRef>, slot: Int, ref: VoiceModelRef?): List<VoiceModelRef>? {
        if (slot < 0 || slot >= MAX) return null
        return when {
            ref == null -> if (slot in chain.indices) chain.toMutableList().apply { removeAt(slot) } else chain
            ref in chain -> {
                val rest = chain.filter { it != ref }
                rest.toMutableList().apply { add(minOf(slot, rest.size), ref) }
            }
            slot in chain.indices -> chain.toMutableList().apply { this[slot] = ref }
            chain.size < MAX -> chain + ref
            else -> null
        }
    }

    /** 第 [from] 位挪到第 [to] 位;和Conversations备援链同一个算法。越界为 null。 */
    fun moved(chain: List<VoiceModelRef>, from: Int, to: Int): List<VoiceModelRef>? = movedFallbacks(chain, from, to)

    /**
     * 存之前收拾一遍:去重,去掉链头 [primary] 自己", "Capabilities不对的", "[usable] Speak已经不在Directory里or不能进链的,截到 [MAX]。
     */
    fun normalized(
        chain: List<VoiceModelRef>,
        primary: VoiceModelRef?,
        capability: VoiceCapability,
        usable: (VoiceModelRef) -> Boolean,
    ): List<VoiceModelRef> = chain
        .asSequence()
        .distinct()
        .filter { it.capability == capability && it != primary && usable(it) }
        .take(MAX)
        .toList()
}

/**
 * Voice这一步Error后要不Change链Up的Next match:判断只有这一处。ProvidersBack的错误([ModelError],可能被Voice层Package了一层)
 * 交给ConversationsModel链同一个判断 [FailoverPolicy.canFailover](限流", "5xx", "网络", "鉴权", "额度", "Model不在……Use;
 * Content被拒", "请求不对", "Reply解析不了不Use)。Voice自己的分类里:超时", "网络", "限流", "鉴权", "这个Model没配OK
 * (缺Credentials", "缺Address)", "DeviceUp的引擎不在,都是这个Model/Account的事,Use;Cancel", "Reply解析不了不Use。
 */
object VoiceFailover {
    fun canTryNext(error: Throwable): Boolean {
        if (error is CancellationException || error is VoiceModelError.Cancelled) return false
        val modelError = generateSequence(error) { it.cause }.take(8).firstOrNull { it is ModelError }
        if (modelError != null) return FailoverPolicy.canFailover(modelError)
        return when (VoiceModelError.from(error).category) {
            VoiceErrorCategory.TIMEOUT,
            VoiceErrorCategory.NETWORK,
            VoiceErrorCategory.RATE_LIMITED,
            VoiceErrorCategory.AUTH_FAILED,
            VoiceErrorCategory.MISSING_CREDENTIALS,
            VoiceErrorCategory.INCOMPLETE_CONFIG,
            VoiceErrorCategory.SYSTEM_UNAVAILABLE -> true
            VoiceErrorCategory.UNSUPPORTED,
            VoiceErrorCategory.PROTOCOL_ERROR,
            VoiceErrorCategory.CANCELLED -> false
        }
    }

    /**
     * 按 [candidates] 的顺序试:每个先 [resolve](读Account;没配OK备援直接Skipped,链头没配OK照常抛),再 [attempt]。
     * Error了 [canTryNext] SpeakUse", "且 [mayContinue] 还Allow(比如流式Read aloud还没交出Sound)才试Next match;
     * 都不行抛Last一次真正Send去的请求的错误,没Send去过才抛Configuring错误。
     */
    suspend fun <C, M, T> run(
        candidates: List<C>,
        resolve: (C) -> M,
        mayContinue: () -> Boolean = { true },
        attempt: suspend (model: M, index: Int) -> T,
    ): T {
        require(candidates.isNotEmpty())
        var lastAttemptError: Throwable? = null
        var lastConfigError: Throwable? = null
        for ((index, candidate) in candidates.withIndex()) {
            val model = try {
                resolve(candidate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (index == 0) throw e
                lastConfigError = e
                continue
            }
            try {
                return attempt(model, index)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastAttemptError = e
                if (!canTryNext(e) || !mayContinue()) throw e
            }
        }
        throw lastAttemptError ?: lastConfigError!!
    }
}
