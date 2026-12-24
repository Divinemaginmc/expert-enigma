package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.ListedModel

/** ImagesorVideo modelChoose页区分的媒体类型。 */
enum class MediaKind { Image, Video }

/**
 * 一家Providers在Images / Video页的候选Model：
 * - [primary]：直接展示的可点选Model（Built in预设 + Directory里匹配该Capabilities的Model + Current已选Model）；
 * - [others]：ProvidersDirectory里其余未明确排除的Model，可PassSearch框or「ViewAll」Expand点选，不把有效但命名特殊的Model误藏。
 */
data class MediaModelCandidates(
    val primary: List<String>,
    val others: List<String>,
) {
    val allCount: Int get() = primary.size + others.size
    val isEmpty: Boolean get() = primary.isEmpty() && others.isEmpty()
}

/** 结合Search词与ExpandStatus后，页面实际渲染的Model片段。 */
data class MediaVisibleModels(
    val shown: List<String>,
    val hiddenCount: Int,
    val canShowAll: Boolean,
)

/**
 * 从Built in预设与ProvidersModelDirectory里EditImages / Video候选Model；纯函数，不碰存储or界面。
 * 规则与ConversationsModelChoose（[ModelOptions]）保持一致：优先信API type明确给出的Capabilities字段，其次按Model name分词匹配，
 * 排除明显None关的向量/重排/Voice/审核及另一媒体类型，但把未明确排除的其余DirectoryModel保留在 [MediaModelCandidates.others]，
 * 保证Custom命名Modelor接入点 ID 仍能搜到", "Expand并直接点选。
 */
object MediaModelOptions {
    const val FILTER_FROM = 8
    const val MAX_VISIBLE = 80

    /** 候选总数超过门槛orCurrent已有筛选Content时ShowSearch框，避免候选数回落后残留筛选None法Clear。 */
    fun showFilter(totalSearchable: Int, filter: String): Boolean =
        totalSearchable > FILTER_FROM || filter.isNotEmpty()

    private val TOKEN_SPLIT = Regex("[^a-z0-9]+")

    private val NON_MEDIA_PREFIXES = listOf(
        "embed", "rerank", "tts", "whisper", "transcribe", "speech", "audio", "realtime", "moderation", "ocr", "asr",
    )

    private val IMAGE_EXACT = setOf(
        "image", "images", "imagen", "dall", "flux", "kolors", "cogview", "seedream", "wanx",
        "t2i", "i2i", "sdxl", "sd3", "diffusion", "midjourney", "ideogram", "recraft",
        "kandinsky", "hidream", "jimeng", "irag", "banana",
    )
    private val IMAGE_PREFIXES = listOf("cogview", "seedream", "imagen", "kolors", "dall")

    private val VIDEO_EXACT = setOf(
        "video", "videos", "t2v", "i2v", "v2v", "sora", "veo", "seedance", "hailuo",
        "kling", "ltx", "vidu", "pixverse", "pika", "runway", "skyreels", "mochi",
    )
    private val VIDEO_PREFIXES = listOf("cogvideo", "video")

    private fun tokensOf(id: String): List<String> =
        id.lowercase().split(TOKEN_SPLIT).filter { it.isNotEmpty() }

    private fun looksNonMedia(tokens: List<String>): Boolean =
        tokens.any { part -> NON_MEDIA_PREFIXES.any { part.startsWith(it) } }

    private fun looksImageByName(tokens: List<String>): Boolean =
        tokens.any { it in IMAGE_EXACT || IMAGE_PREFIXES.any { prefix -> it.startsWith(prefix) } }

    private fun looksVideoByName(tokens: List<String>): Boolean =
        tokens.any { it in VIDEO_EXACT || VIDEO_PREFIXES.any { prefix -> it.startsWith(prefix) } }

    /** Model是否明确or从命名看属于ImagesGenerateModel。 */
    fun isImageCandidate(model: ListedModel): Boolean {
        if (model.imageOutput == true) return true
        if (model.videoOutput == true) return false
        val tokens = tokensOf(model.id)
        if (looksNonMedia(tokens) || looksVideoByName(tokens)) return false
        return looksImageByName(tokens)
    }

    /** Model是否明确or从命名看属于VideoGenerateModel。 */
    fun isVideoCandidate(model: ListedModel): Boolean {
        if (model.videoOutput == true) return true
        if (model.imageOutput == true) return false
        val tokens = tokensOf(model.id)
        if (looksNonMedia(tokens)) return false
        if (looksVideoByName(tokens)) return true
        return false
    }

    /** 明显不属于 [kind] 的Model（向量/Voice/审核/另一媒体类型，orAPI type标为非Conversations且None匹配媒体信号）。 */
    fun isExcluded(kind: MediaKind, model: ListedModel): Boolean {
        if (kind == MediaKind.Image && model.imageOutput == true) return false
        if (kind == MediaKind.Video && model.videoOutput == true) return false
        if (kind == MediaKind.Image && model.videoOutput == true) return true
        if (kind == MediaKind.Video && model.imageOutput == true) return true
        val tokens = tokensOf(model.id)
        if (looksNonMedia(tokens)) return true
        val looksImage = looksImageByName(tokens)
        val looksVideo = looksVideoByName(tokens)
        return when (kind) {
            MediaKind.Image -> looksVideo || (model.chat == false && !looksImage)
            MediaKind.Video -> (looksImage && !looksVideo) || (model.chat == false && !looksVideo)
        }
    }

    /**
     * 合并 [recommended] 与Providers列出的 [listed]，保留次序并去重；
     * 若Current已选 [selected] 不在主候选里，会提进 [MediaModelCandidates.primary] 并从 [MediaModelCandidates.others] Remove。
     */
    fun resolve(
        kind: MediaKind,
        recommended: List<String>,
        listed: List<ListedModel>,
        selected: String? = null,
    ): MediaModelCandidates {
        val primary = LinkedHashSet<String>()
        recommended.forEach { raw ->
            val id = raw.trim()
            if (id.isNotEmpty()) primary.add(id)
        }
        listed.forEach { model ->
            val id = model.id.trim()
            if (id.isEmpty() || id in primary) return@forEach
            val matched = if (kind == MediaKind.Image) isImageCandidate(model) else isVideoCandidate(model)
            if (matched) primary.add(id)
        }
        val others = LinkedHashSet<String>()
        listed.forEach { model ->
            val id = model.id.trim()
            if (id.isEmpty() || id in primary || isExcluded(kind, model)) return@forEach
            others.add(id)
        }
        val selectedClean = selected?.trim()?.takeIf { it.isNotEmpty() }
        if (selectedClean != null && selectedClean !in primary) {
            primary.add(selectedClean)
            others.remove(selectedClean)
        }
        return MediaModelCandidates(primary.toList(), others.toList())
    }

    /** 按Search词", "ExpandStatus和条数Up限计算实际展示的Model list；Current已选Model在截断时仍保持可见。 */
    fun visible(
        candidates: MediaModelCandidates,
        query: String,
        showAll: Boolean,
        selected: String? = null,
        maxItems: Int = MAX_VISIBLE,
    ): MediaVisibleModels {
        val q = query.trim()
        val selectedClean = selected?.trim()?.takeIf { it.isNotEmpty() }
        if (q.isNotEmpty()) {
            val matched = (candidates.primary + candidates.others).filter { it.contains(q, ignoreCase = true) }
            val shown = takeKeepingSelected(matched, selectedClean, maxItems)
            return MediaVisibleModels(
                shown = shown,
                hiddenCount = (matched.size - shown.size).coerceAtLeast(0),
                canShowAll = false,
            )
        }
        val pool = if (showAll) candidates.primary + candidates.others else candidates.primary
        val shown = takeKeepingSelected(pool, selectedClean, maxItems)
        return MediaVisibleModels(
            shown = shown,
            hiddenCount = (pool.size - shown.size).coerceAtLeast(0),
            canShowAll = !showAll && candidates.others.isNotEmpty(),
        )
    }

    /** 历史独立ImagesServer对应的Built inRecommendedModel：匹配官方Addressor专用协议方言时给出，UnknownMedium转Address留空。 */
    fun presetImageModels(protocol: ImageProtocol, baseUrl: String): List<String> =
        Vendors.byPreset(ProviderPresets.forBaseUrl(baseUrl)?.label)
            ?.image?.takeIf { it.protocol == protocol }?.models
            ?: Vendors.all.firstOrNull { it.image?.protocol == protocol && protocol.dialect != null }?.image?.models
            ?: emptyList()

    private fun takeKeepingSelected(list: List<String>, selected: String?, maxItems: Int): List<String> {
        if (maxItems <= 0) return emptyList()
        if (list.size <= maxItems) return list
        val head = list.take(maxItems)
        if (selected != null && selected !in head && selected in list) {
            return listOf(selected) + head.dropLast(1)
        }
        return head
    }
}
