package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.model.TokenEstimate
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenJson
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Test

/**
 * 元素列表（页面结构）的成本剖析：用一张接近真实的屏（几十个元素）测
 * Current序列化（bounds→size，None损）相对旧 bounds Format的 token 差异。
 * 只做测量，不Change生产代码。跑法：./gradlew :core:test --tests '*ElementListCostTest' --info
 */
class ElementListCostTest {

    private fun realisticScreen(): ScreenSnapshot {
        val els = mutableListOf<UiElement>()
        var n = 0
        fun el(role: String, name: String, y: Int, clickable: Boolean = false, editable: Boolean = false, scrollable: Boolean = false) {
            n++
            val top = (y - 40).coerceAtLeast(0)
            val bottom = (y + 40).coerceAtMost(2400)
            els += UiElement("@e$n", role, name, 540, y * 24 / 10, listOf(0, top, 999, bottom), null, clickable, editable, scrollable)
        }
        // 顶部栏 + Title
        el("text", "Back", 60, clickable = true)
        el("text", "商品Details", 60)
        el("text", "收藏", 60, clickable = true)
        el("image", "商品主图", 300)
        el("text", "【旗舰店】New款None线降噪耳机 主动降噪 蓝牙5.3 长续航", 460)
        el("text", "¥ 899", 560)
        el("text", "已售 1.2万+", 620)
        // Server标签一排
        el("text", "假一赔十", 700)
        el("text", "Fastest发货", 700)
        el("text", "7天None理由", 700)
        // 优惠券", "Server
        el("text", "领券", 780, clickable = true)
        el("text", "满899减100", 780)
        el("text", "Server", 860, clickable = true)
        el("text", "Supported分期 · 官方质保", 860)
        // Choose规格
        el("text", "颜色分类", 940, clickable = true)
        el("text", "曜石黑 · 象牙白 · 远峰蓝", 940)
        el("text", "数量", 1020, clickable = true)
        el("edit", "数量 1", 1020, editable = true)
        // 评价
        el("text", "商品评价(2.3万+)", 1120, clickable = true)
        el("text", "音质很OK，降噪效果明显，戴着舒服", 1200)
        el("text", "续航给力，通勤一周充一次", 1260)
        // 图文Details
        el("text", "图文Details", 1360, clickable = true)
        el("text", "店铺Recommended", 1460, clickable = true)
        el("text", "同店OK物", 1560, clickable = true)
        // 猜You喜欢（可Scroll列表）
        el("text", "猜You喜欢", 1680)
        el("text", "相似商品1 None线耳机 ￥399", 1780)
        el("text", "相似商品2 头戴耳机 ￥599", 1880)
        el("text", "相似商品3 运动耳机 ￥299", 1980)
        el("text", "相似商品4 充电盒 ￥129", 2080)
        el("text", "相似商品5 收纳Package ￥59", 2180)
        // 底部Actions栏
        el("text", "店铺", 2360, clickable = true)
        el("text", "客服", 2360, clickable = true)
        el("text", "购物车", 2360, clickable = true)
        el("button", "加入购物车", 2360, clickable = true)
        el("button", "立即购买", 2360, clickable = true)
        // 弹窗：Choose规格
        el("text", "Choose 颜色分类 / 数量", 1200)
        el("text", "曜石黑", 1300, clickable = true)
        el("text", "象牙白", 1300, clickable = true)
        el("text", "远峰蓝", 1300, clickable = true)
        el("button", "确认", 1500, clickable = true)
        return ScreenSnapshot("s1", "com.example.shop", els, 1080, 2400)
    }

    private fun resultWith(elements: JsonArray) = buildJsonObject {
        put("snapshotId", "s1")
        put("currentApp", "com.example.shop")
        put("elements", elements)
    }

    /** 把Current size Format还原成旧 bounds Format（[l,t,r,b]），模拟Change动前Send的Content。 */
    private fun toOldBounds(e: JsonElement): JsonElement {
        val o = e.jsonObject
        val c = o["center"]?.jsonObject
        val sz = o["size"] as? JsonArray
        val cx = (c?.get("x") as? JsonPrimitive)?.content?.toIntOrNull()
        val cy = (c?.get("y") as? JsonPrimitive)?.content?.toIntOrNull()
        val w = (sz?.getOrNull(0) as? JsonPrimitive)?.content?.toIntOrNull()
        val h = (sz?.getOrNull(1) as? JsonPrimitive)?.content?.toIntOrNull()
        return buildJsonObject {
            o.forEach { (k, v) ->
                if (k == "size" && cx != null && cy != null && w != null && h != null)
                    put("bounds", JsonArray(listOf(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2).map(::JsonPrimitive)))
                else put(k, v)
            }
        }
    }

    private fun dropField(elements: JsonArray, drop: String) = JsonArray(elements.map { e ->
        val o = e.jsonObject
        buildJsonObject { o.forEach { (k, v) -> if (k != drop) put(k, v) } }
    })

    @Test fun measure() {
        val s = realisticScreen()
        val (full, _) = ScreenJson.elements(s, Int.MAX_VALUE)
        val oldBounds = JsonArray(full.map(::toOldBounds))
        val noSize = dropField(full, "size")
        val noCenter = dropField(full, "center")

        val fullRaw = resultWith(full).toString()
        val oldBoundsRaw = resultWith(oldBounds).toString()
        val noSizeRaw = resultWith(noSize).toString()
        val noCenterRaw = resultWith(noCenter).toString()
        val fullTable = ScreenElementTable.text(resultWith(full), true)
        val oldBoundsTable = ScreenElementTable.text(resultWith(oldBounds), true)

        val t = { x: String -> TokenEstimate.of(x) }
        val n = s.elements.size
        val sb = StringBuilder()
        sb.append("=== 元素列表成本剖析（$n 个元素，一张真实屏） ===\n\n")
        sb.append("%-24s %8s %8s\n".format("序列化方式", "token", "相对旧Format"))
        sb.append("%-24s %8d %8s\n".format("旧Format bounds（Change动前）", t(oldBoundsRaw), "—"))
        sb.append("%-24s %8d %7.0f%%\n".format("Current size（None损，D）", t(fullRaw), t(fullRaw) * 100.0 / t(oldBoundsRaw)))
        sb.append("%-24s %8d %7.0f%%\n".format("再去掉 size", t(noSizeRaw), t(noSizeRaw) * 100.0 / t(oldBoundsRaw)))
        sb.append("%-24s %8d %7.0f%%\n".format("再去掉 center", t(noCenterRaw), t(noCenterRaw) * 100.0 / t(oldBoundsRaw)))
        sb.append("%-24s %8d %7.0f%%\n".format("旧Format + 表格压缩", t(oldBoundsTable), t(oldBoundsTable) * 100.0 / t(oldBoundsRaw)))
        sb.append("%-24s %8d %7.0f%%\n".format("Current + 表格压缩（已开）", t(fullTable), t(fullTable) * 100.0 / t(oldBoundsRaw)))
        sb.append("\n")

        fun fieldCost(drop: String): Int = t(fullRaw) - t(resultWith(dropField(full, drop)).toString())
        val perElem = t(fullRaw).toDouble() / n
        sb.append("每个元素平均 %6.1f token；字段占比（Current JSON 里去掉该字段省的 token / 全量）：\n".format(perElem))
        for (f in listOf("size", "center", "name", "role", "ref", "resourceId", "hint")) {
            val cost = fieldCost(f)
            if (cost > 0) sb.append("  %-12s %5d token  (%4.0f%%)\n".format(f, cost, cost * 100.0 / t(fullRaw)))
        }

        // Use算到一次任务：8 次看屏", "16 轮，每轮全量Resend一次（差分链每 5 次断一次 ≈ 全量占一部分，这里按全量计是Up界）
        val perScreenSave = t(oldBoundsRaw) - t(fullRaw)
        sb.append("\nD（bounds→size）每屏省 %d token；8 次看屏 ≈ 省 %d token（%d 计价单位，1.25× 首次写入）。\n".format(
            perScreenSave, perScreenSave * 8, (perScreenSave * 8 * 1.25).toInt()))
        println(sb)
    }
}
