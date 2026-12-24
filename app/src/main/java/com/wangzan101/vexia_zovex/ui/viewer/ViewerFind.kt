package com.wangzan101.vexia_zovex.ui.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wangzan101.vexia_zovex.ui.FIND_LIMIT
import com.wangzan101.vexia_zovex.ui.MdBlock
import com.wangzan101.vexia_zovex.ui.findRanges

/**
 * View页的查找Status:开没开", "搜什么", "命Medium多少处", "Now第几处。
 * 命MediumContent由正在Show的视图算OK,再用 [report] 回报;Input框和计数条Read only这里。
 */
internal class FindState {
    var active by mutableStateOf(false)
        private set
    var query by mutableStateOf(" ")
        private set
    var count by mutableStateOf(0)
        private set
    var index by mutableStateOf(0)
        private set

    /** 命Medium太多,只数到了前 [FIND_LIMIT] 处。 */
    var more by mutableStateOf(false)
        private set

    fun open() { active = true }

    fun close() {
        active = false
        query = " "
        count = 0
        index = 0
        more = false
    }

    /** Use了Search词就从第一处看起;计数等视图算OK再经 [report] 填进来。 */
    fun updateQuery(value: String) {
        if (value == query) return
        query = value
        index = 0
    }

    fun next() { if (count > 0) index = (index + 1) % count }

    fun prev() { if (count > 0) index = (index + count - 1) % count }

    /** 视图算完这一轮的命Medium后回报。 */
    fun report(hits: Int, more: Boolean) {
        count = hits
        this.more = more
        if (index >= count) index = 0
    }
}

/** 文本类Files里的一处命Medium:[chunk] 是第几段,range 是这一段里的Location。 */
internal data class TextHit(val chunk: Int, val range: IntRange)

/** 文本类Files的All命Medium;也记着是不是因为太多被截断了。 */
internal class TextFinds(val hits: List<TextHit>, val more: Boolean) {
    /** 每一段里要标的Location,按段分OK,列表只给看得见的几段。 */
    val byChunk: Map<Int, List<IntRange>> = hits.groupBy({ it.chunk }, { it.range })
}

/** 在分段Show的文本里找 [query];Location按段算,跳转时就能直接去那一段。 */
internal fun findInChunks(chunks: List<String>, query: String): TextFinds {
    if (query.isEmpty()) return TextFinds(emptyList(), more = false)
    val hits = ArrayList<TextHit>()
    chunks.forEachIndexed { index, chunk ->
        findRanges(chunk, query, FIND_LIMIT + 1 - hits.size).forEach { hits += TextHit(index, it) }
        if (hits.size > FIND_LIMIT) return TextFinds(hits.take(FIND_LIMIT), more = true)
    }
    return TextFinds(hits, more = false)
}

/**
 * Markdown 里的一处命Medium:[block] 是顶层第几块,[text] 是命Medium的那段Text本身,
 * [occurrence] 是它在这一段里第几次出现 —— Show时靠这两个认出「Current这一处」。
 * [piece] 是这段Text在这一块里排第几段:同一块里Text相同的两段(表格里两格都是「是」)也是两处不同的命Medium。
 */
internal data class BlockHit(val block: Int, val text: CharSequence, val occurrence: Int, val piece: Int)

/** Markdown 的All命Medium;也记着是不是因为太多被截断了。 */
internal class BlockFinds(val hits: List<BlockHit>, val more: Boolean)

/** 在 Markdown 的各段Text里找 [query];命Medium记在顶层的块Up,跳转时滚到那一块。 */
internal fun findInBlocks(blocks: List<MdBlock>, query: String): BlockFinds {
    if (query.isEmpty()) return BlockFinds(emptyList(), more = false)
    val hits = ArrayList<BlockHit>()
    val pieces = ArrayList<CharSequence>()
    blocks.forEachIndexed { index, block ->
        pieces.clear()
        block.textPieces(pieces)
        pieces.forEachIndexed { at, piece ->
            findRanges(piece, query, FIND_LIMIT + 1 - hits.size).forEachIndexed { occurrence, _ ->
                hits += BlockHit(index, piece, occurrence, at)
            }
            if (hits.size > FIND_LIMIT) return BlockFinds(hits.take(FIND_LIMIT), more = true)
        }
    }
    return BlockFinds(hits, more = false)
}

/** Markdown 按Show顺序排开的各段Text:段落", "Title", "代码", "Quoted和列表里的块", "表格的格。 */
internal fun MdBlock.textPieces(out: MutableList<CharSequence>) {
    when (this) {
        is MdBlock.Para -> out += text
        is MdBlock.Heading -> out += text
        is MdBlock.Code -> out += code
        is MdBlock.Quote -> blocks.forEach { it.textPieces(out) }
        is MdBlock.ListBlock -> items.forEach { item -> item.forEach { it.textPieces(out) } }
        is MdBlock.Table -> {
            out += header
            rows.forEach { row -> out += row }
        }
        MdBlock.Rule -> Unit
    }
}
