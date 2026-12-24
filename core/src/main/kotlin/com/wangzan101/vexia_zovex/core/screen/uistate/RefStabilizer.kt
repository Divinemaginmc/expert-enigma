package com.wangzan101.vexia_zovex.core.screen.uistate

import kotlin.math.hypot
import kotlin.math.min

/**
 * 给Model看的一屏:[elements] 的 ref 已Use成Model编号,[snapshotId] 是这块屏的前缀加序号("p1"", ""w2"…);
 * [port] 是Port原样的Fast照,[toPort] 是Model编号 → Port编号。
 */
data class ModelSnapshot(
    val snapshotId: String,
    val port: ScreenSnapshot,
    val elements: List<UiElement>,
    val toPort: Map<String, String>,
) {
    /** Use成Model编号的Fast照;不可逆判定", "坐标Use算都用它。 */
    val screen: ScreenSnapshot by lazy {
        val refs = toPort.entries.associate { (model, original) -> original to model }
        port.copy(
            snapshotId = snapshotId,
            elements = elements,
            windows = port.windows.map { window -> window.copy(nodes = window.nodes.map { it.withRefs(refs) }) },
        )
    }
}

/** 编号解析不出来的原因;[wire] 写进Tools结果的 `cause`。 */
enum class StaleCause(val wire: String) {
    /** snapshotId 不是这块屏发过的,or太旧已经不记得。 */
    SnapshotUnknown("snapshot_unknown"),
    /** 编号是给的那一屏之后才有的:New编号配了旧 snapshotId。 */
    RefNotInSnapshot("ref_not_in_snapshot"),
    /** 编号不在最New一屏里:元素没了,or编号写错。 */
    RefRetired("ref_retired"),
    /** 编号还在,但从Model看到的那一屏算起元素挪远了。 */
    ElementMoved("element_moved"),
}

sealed interface Resolved {
    /** [relocated]:Model给的是旧一屏的 snapshotId,编号在最New一屏里仍指同一元素。 */
    data class Current(val portRef: String, val portSnapshotId: String, val relocated: Boolean) : Resolved
    data class Stale(val cause: StaleCause) : Resolved
}

/** 沿用旧编号Allow的最LargeMedium心位移:屏幕短边的这个比例(与Port找回的Up限一致)。 */
const val STABLE_REF_MAX_SHIFT = RELOCATE_MAX_SHIFT

/** 旧 snapshotId 能翻译的最多几屏之前;Earlier的按过期处理。 */
private const val KEEP_CENTERS = 20

/**
 * 跨Reading the screen的稳定元素编号。Port编号只在一次Reading the screen内有效;这里让相邻两屏里没变的元素保持同一个Model编号,
 * 动作时再翻译回Port编号,Port照旧负责过期判断与找回。
 *
 * 沿用旧编号的条件不比Port的找回([relocate])宽:键(角色 + Name + 资源 ID)在New旧两屏里都唯一", "
 * 前台 App 没Use", "遍历顺序里前一个有Name的元素(Context)相同or页面整体没动且它还在原地", "
 * Medium心位移不超过短边的 [STABLE_REF_MAX_SHIFT];列表里的元素(落在可Scroll容器里)还要页面没Scroll", "它没挪窝。
 * 列表里重复的同名元素(一排「关注」)永远拿New编号:Scroll后同一Location已经是另一行。
 * 没Name也没资源 ID 的元素认不出是不是同一个,也拿New编号。编号任务内单调递增,退役的不再复用。
 *
 * snapshotId 是 [prefix] 加序号:每块屏一个前缀,看编号就知道是哪块屏的。
 */
class RefStabilizer(private val prefix: String = "s") {
    private var nextRef = 1
    private var count = 0
    var latest: ModelSnapshot? = null
        private set
    /** 最New一屏里每个编号首次出Now第几屏;编号一旦从某屏消失就不会再出现,所以它在 [born, 最New一屏] 里连续存在。 */
    private var born = mapOf<String, Int>()
    /** Recent [KEEP_CENTERS] 屏里每个Model编号的Medium心;旧 snapshotId 翻译时限制累计位移。 */
    private val centers = LinkedHashMap<Int, Map<String, Pair<Int, Int>>>()

    fun next(port: ScreenSnapshot): ModelSnapshot {
        val n = ++count
        val prev = latest?.takeIf { it.port.packageName == port.packageName }
        val shortSide = min(port.width, port.height)
        val before = prev?.let { locators(it.screen) }.orEmpty()
        val after = locators(port)
        val still by lazy { stationary(before, after, shortSide * SAME_SPOT_SHIFT) }
        val prevByKey = prev?.elements?.withIndex()?.groupBy { key(it.value) }.orEmpty()
        val newCount = port.elements.groupingBy(::key).eachCount()
        val toPort = LinkedHashMap<String, String>()
        val bornNow = HashMap<String, Int>()
        val elements = port.elements.mapIndexed { i, e ->
            val k = key(e)
            val old = prevByKey[k]?.singleOrNull()?.takeIf { (j, _) ->
                identifiable(e) && newCount[k] == 1 && relocate(before[j], before, after, shortSide) == Relocation.Found(i) &&
                    // 列表项会复用:只有页面没滚", "它还在原地才算同一个
                    (!(before[j].inList || after[i].inList) || (still && shift(before[j], after[i]) <= shortSide * SAME_SPOT_SHIFT))
            }?.value
            val ref = old?.ref ?: "@e${nextRef++}"
            bornNow[ref] = born[ref] ?: n
            toPort[ref] = e.ref
            e.copy(ref = ref)
        }
        born = bornNow
        centers[n] = elements.associate { it.ref to (it.centerX to it.centerY) }
        while (centers.size > KEEP_CENTERS) centers.remove(centers.keys.first())
        return ModelSnapshot("$prefix$n", port, elements, toPort).also { latest = it }
    }

    fun resolve(ref: String, snapshotId: String): Resolved {
        val cur = latest ?: return Resolved.Stale(StaleCause.SnapshotUnknown)
        val n = snapshotId.removePrefix(prefix).takeIf { snapshotId.startsWith(prefix) }?.toIntOrNull()
            ?: return Resolved.Stale(StaleCause.SnapshotUnknown)
        if (n < 1 || n > count) return Resolved.Stale(StaleCause.SnapshotUnknown)
        // 太旧的一屏连当时有哪些编号都没留着:先报 snapshot_unknown,不能把Unknown/退役编号误报成 ref_retired。
        if (n != count && n !in centers) return Resolved.Stale(StaleCause.SnapshotUnknown)
        // 编号得真是那一屏里的,Model拼错的组合不放过
        val from = born[ref] ?: return Resolved.Stale(StaleCause.RefRetired)
        if (from > n) return Resolved.Stale(StaleCause.RefNotInSnapshot)
        val portRef = cur.toPort[ref] ?: return Resolved.Stale(StaleCause.RefRetired)
        if (n != count) {
            // 每屏之间都没挪远,累计起来也可能挪远了:从Model看到的那一屏算起
            val then = centers[n]?.get(ref) ?: return Resolved.Stale(StaleCause.SnapshotUnknown)
            val now = centers[count]?.get(ref) ?: return Resolved.Stale(StaleCause.SnapshotUnknown)
            val limit = min(cur.port.width, cur.port.height) * STABLE_REF_MAX_SHIFT
            if (hypot((then.first - now.first).toDouble(), (then.second - now.second).toDouble()) > limit) return Resolved.Stale(StaleCause.ElementMoved)
        }
        return Resolved.Current(portRef, cur.port.snapshotId, relocated = n != count)
    }

    private fun identifiable(e: UiElement) = e.name.isNotBlank() || !e.resourceId.isNullOrBlank()

    private fun key(e: UiElement) = e.role + "\u0000" + e.name + "\u0000" + (e.resourceId ?: " ")

    private fun shift(a: ElementLocator, b: ElementLocator) =
        hypot((a.centerX - b.centerX).toDouble(), (a.centerY - b.centerY).toDouble())

    /**
     * 和PortReading the screen时一样的特征:Context是遍历顺序里前一个有Name的元素;
     * Medium心落在别的可Scroll元素范围里的算在列表里(PortFast照里None父子关系,按范围推断)。
     */
    private fun locators(s: ScreenSnapshot): List<ElementLocator> {
        val panes = s.elements.filter { it.scrollable && it.bounds.size == 4 }
        var last: String? = null
        return s.elements.map { e ->
            val x = normalize(e.centerX, s.width); val y = normalize(e.centerY, s.height)
            val inList = panes.any { p -> p !== e && x in p.bounds[0]..p.bounds[2] && y in p.bounds[1]..p.bounds[3] }
            ElementLocator(e.role, e.name, e.resourceId, e.centerX, e.centerY, last, e.hint, inList)
                .also { if (e.name.isNotBlank()) last = e.name }
        }
    }
}
