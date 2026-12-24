package com.wangzan101.vexia_zovex.core.safety.gate

import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenSnapshot
import com.wangzan101.vexia_zovex.core.screen.uistate.UiElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun el(
    ref: String, name: String, bounds: List<Int>, res: String? = null, clickable: Boolean = true,
    editable: Boolean = false, focused: Boolean = false, scrollable: Boolean = false, hint: Boolean = false,
) = UiElement(ref, if (editable) "edit" else "button", name, 0, 0, bounds, res, clickable, editable, scrollable, hint = hint, focused = focused)

private fun snap(vararg e: UiElement, id: String = "s1") = ScreenSnapshot(id, "com.chat", e.toList(), 1080, 2400)
private fun args(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

class IrreversibleDetectorTest {
    private val d = IrreversibleDetector

    @Test fun chineseSendButton() {
        val s = snap(el("@e1", "Send", listOf(800, 900, 990, 990)), el("@e2", "Send(1)", listOf(0, 0, 100, 100)), el("@e3", "确认支付", listOf(0, 200, 100, 300)))
        assertEquals(Irreversible(IrrevAction.send, "Send"), d.classify("phone_tap", args(" ""{"ref":"@e1","snapshotId":"s1"}" ""), s))
        assertEquals(IrrevAction.send, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), s)?.action)
        assertEquals(IrrevAction.pay, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), s)?.action)
        assertNull(d.matchName("Send给朋友的那张Photo在哪里"))
        for ((w, a) in listOf("Delete" to IrrevAction.delete, "退出群聊" to IrrevAction.delete, "Submit订单" to IrrevAction.order,
            "立即购买" to IrrevAction.order, "转账" to IrrevAction.pay, "确认捐赠" to IrrevAction.pay, "立即捐款" to IrrevAction.pay,
            "发 布" to IrrevAction.send, "报名" to IrrevAction.submit)) {
            assertEquals(w, a, d.matchName(w))
        }
    }

    @Test fun englishAndCoordinateTaps() {
        val s = snap(
            el("@e1", " ", listOf(0, 0, 999, 999), clickable = false),
            el("@e2", "Place order", listOf(100, 800, 900, 900)),
            el("@e3", "Buy Now", listOf(100, 600, 900, 700)),
        )
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"x":500,"y":850}" ""), s)?.action)
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"x":[400,600],"y":650}" ""), s)?.action)
        assertNull(d.classify("phone_tap", args(" ""{"x":500,"y":300}" ""), s))
        for ((w, a) in listOf("Send" to IrrevAction.send, "post" to IrrevAction.send, "Pay now" to IrrevAction.pay,
            "Donate now" to IrrevAction.pay, "Delete" to IrrevAction.delete, "Clear all" to IrrevAction.delete, "Checkout" to IrrevAction.order)) {
            assertEquals(w, a, d.matchName(w))
        }
        val r = snap(el("@e1", " ", listOf(0, 0, 100, 100), res = "com.chat:id/btnSend"))
        assertEquals(IrrevAction.send, d.classify("phone_tap", args(" ""{"ref":"@e1","snapshotId":"s1"}" ""), r)?.action)
    }

    @Test fun iconOnlyButtonFallsBackToTargetLabel() {
        val icon = snap(el("@e1", " ", listOf(800, 900, 990, 990), res = "com.chat:id/iv_icon"))
        assertNull(d.classify("phone_tap", args(" ""{"x":900,"y":950}" ""), icon))
        assertEquals(Irreversible(IrrevAction.send, "Send"), d.classify("phone_tap", args(" ""{"x":900,"y":950,"target":"Send"}" ""), icon))
        val box = snap(el("@e1", " ", listOf(800, 900, 990, 990)), el("@e2", "Delete", listOf(820, 920, 980, 980), clickable = false))
        assertEquals(IrrevAction.delete, d.classify("phone_tap", args(" ""{"ref":"@e1","snapshotId":"s1"}" ""), box)?.action)
        assertEquals(IrrevAction.delete, d.classify("phone_tap", args(" ""{"x":1,"y":1,"target":"Delete"}" ""), null)?.action)
        assertEquals(IrrevAction.send, d.classify("phone_tap", args(" ""{"ref":"@e9","snapshotId":"old","target":"Send"}" ""), icon)?.action)
        assertTrue(d.unresolved("phone_tap", args(" ""{"ref":"@e1","snapshotId":"old"}" ""), icon))
        assertTrue(d.unresolved("phone_tap", args(" ""{"x":1,"y":1}" ""), null))
        assertFalse(d.unresolved("phone_tap", args(" ""{"x":900,"y":950}" ""), icon))
    }

    // M6:View image点的LocationUpNone带Name的元素(自绘界面", "没Name的图标)时,按同一行的Text判
    @Test fun unnamedSpotJudgedByRowText() {
        val s = snap(
            el("@e1", " ", listOf(0, 0, 999, 999), clickable = false),
            el("@e2", "Delete", listOf(800, 400, 990, 460), clickable = false),
            el("@e3", " ", listOf(50, 400, 150, 460)),
            el("@e4", "张三", listOf(0, 600, 999, 660), clickable = false),
            el("@e5", "Delete recordSpeak明", listOf(0, 0, 999, 300), clickable = false),
        )
        assertEquals(Irreversible(IrrevAction.delete, "Delete"), d.classify("phone_tap", args(" ""{"x":100,"y":430}" ""), s))
        assertEquals(IrrevAction.delete, d.classify("phone_tap", args(" ""{"x":400,"y":430}" ""), s)?.action)
        assertNull(d.classify("phone_tap", args(" ""{"x":400,"y":630}" ""), s))
        // 太High的元素(容器", "Large段Text)不算「同一行」
        assertNull(d.classify("phone_tap", args(" ""{"x":400,"y":200}" ""), s))
        // 点Medium带Name的元素时只按它判
        assertNull(d.classify("phone_tap", args(" ""{"x":500,"y":640}" ""), s))
    }

    // 一点就替User联系别人", "投申请的按钮按Submit算;已有的Conversations", "Records", "客服页", "只Open写Messages的地方不算
    @Test fun contactAndApplyButtonsAreSubmissions() {
        for (w in listOf("立即Communication", "Communication", "打招呼", "立即打招呼", "一键投递", "投递简历", "投简历", "立即申请", "申请职位", "应聘",
            "联系TA", "发起Chat", "立即Communication >", "Say hi", "say  hello!", "Easy Apply", "Apply now", "Contact recruiter")) {
            assertEquals(w, IrrevAction.submit, d.matchName(w))
        }
        for (w in listOf("ResumeCommunication", "已Communication", "CommunicationRecords", "已投递", "投递Records", "联系客服", "联系我们", "Messages", "私信", "申请", "申请Permissions",
            "Apply", "Contact", "Contact us", "Message", "Messages", "Communication技巧有哪些")) {
            assertNull(w, d.matchName(w))
        }
        // 按钮在职位Details里(列表Right侧):按编号点它要确认
        val s = snap(el("@e1", "AI Agent 工程师", listOf(300, 100, 999, 160), clickable = false), el("@e2", "立即Communication", listOf(800, 180, 990, 230)),
            el("@e3", "感兴趣", listOf(600, 180, 780, 230)))
        assertEquals(Irreversible(IrrevAction.submit, "立即Communication"), d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), s))
        assertNull(d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), s))
    }

    @Test fun submitOnlyExactMatch() {
        assertEquals(IrrevAction.submit, d.matchName("Submit"))
        assertEquals(IrrevAction.submit, d.matchName("确认Submit"))
        assertEquals(IrrevAction.submit, d.matchName(" Submit "))
        assertNull(d.matchName("SubmitSearch"))
        assertNull(d.matchName("Submitted"))
        val s = snap(el("@e1", " ", listOf(0, 0, 100, 100), res = "com.x:id/search_submit"))
        assertNull(d.classify("phone_tap", args(" ""{"ref":"@e1","snapshotId":"s1"}" ""), s))
    }

    @Test fun searchEnterIsNotSend() {
        val s = snap(el("@e1", "Search商品", listOf(0, 0, 999, 100), res = "com.shop:id/search_input", editable = true))
        assertNull(d.classify("phone_type_text", args(" ""{"text":"耳机","pressEnter":true}" ""), s))
        assertNull(d.classify("phone_type_text", args(" ""{"text":"耳机","pressEnter":true,"ref":"@e1","snapshotId":"s1"}" ""), s))
        assertNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), s))
        val focusedSearch = snap(el("@e1", "Search", listOf(0, 0, 999, 100), editable = true, focused = true, hint = true), el("@e2", "备注", listOf(0, 200, 999, 300), editable = true))
        assertNull(d.classify("phone_press_key", args(" ""{"key":"66"}" ""), focusedSearch))
    }

    @Test fun chatEnterIsSend() {
        val s = snap(el("@e1", "Speak点什么...", listOf(0, 900, 800, 999), editable = true))
        assertEquals(IrrevAction.send, d.classify("phone_type_text", args(" ""{"text":"YouOK","pressEnter":true}" ""), s)?.action)
        assertNull(d.classify("phone_type_text", args(" ""{"text":"YouOK"}" ""), s))
        val r = snap(el("@e1", " ", listOf(0, 900, 800, 999), res = "com.chat:id/chat_input", editable = true))
        assertEquals(IrrevAction.send, d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), r)?.action)
        assertEquals(IrrevAction.send, d.classify("phone_type_text", args(" ""{"text":"hi","pressEnter":true,"ref":"@e1","snapshotId":"s1"}" ""), r)?.action)
        assertNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_DEL"}" ""), r))
    }

    @Test fun readOnlyToolsNeverMatch() {
        val s = snap(el("@e1", "Send", listOf(0, 0, 999, 999)))
        for (t in listOf("phone_observe", "phone_list_elements", "phone_screenshot", "phone_list_apps", "phone_diagnose", "wait", "knowledge_search", "knowledge_read", "skill_search", "skill_read",
            "phone_back", "phone_clear_text", "phone_launch_app", "ask_user", "request_confirmation", "finish", "end_not_done")) {
            assertNull(t, d.classify(t, args(" ""{"ref":"@e1","snapshotId":"s1","x":500,"y":500,"target":"Send"}" ""), s))
        }
    }

    // C1:坐标Tap按此刻重New读的一屏判,不By modelUp次看到的
    @Test fun coordinateTapUsesFreshRead() {
        val old = snap(el("@e1", "+", listOf(800, 900, 990, 990)))
        val now = snap(el("@e1", "Send", listOf(800, 900, 990, 990)), id = "fresh")
        assertNull(d.classify("phone_tap", args(" ""{"x":900,"y":950}" ""), old))
        assertEquals(IrrevAction.send, d.classify("phone_tap", args(" ""{"x":900,"y":950}" ""), old, now)?.action)
        // ref:原Reading the screenor此刻同Location的元素,任一命Medium就算
        assertEquals(IrrevAction.send, d.classify("phone_tap", args(" ""{"ref":"@e1","snapshotId":"s1"}" ""), old, now)?.action)
    }

    // C2:Press key码判(数字写法", "空格),Input框Default按Send,只放过Search框;焦点按钮按词表
    @Test fun activatingKeysAndFocus() {
        val plain = snap(el("@e1", "备注", listOf(0, 0, 999, 100), editable = true, focused = true))
        for (k in listOf("066", "KEYCODE_NUMPAD_ENTER", "23")) assertEquals(k, IrrevAction.send, d.classify("phone_press_key", args(" ""{"key":"$k"}" ""), plain)?.action)
        assertNull("空格在Input框里只是Type", d.classify("phone_press_key", args(" ""{"key":"KEYCODE_SPACE"}" ""), plain))
        assertEquals(IrrevAction.send, d.classify("phone_type_text", args(" ""{"text":"x","pressEnter":true}" ""), plain)?.action)
        val button = snap(el("@e1", "Send", listOf(0, 0, 999, 100), focused = true))
        assertEquals(IrrevAction.send, d.classify("phone_press_key", args(" ""{"key":"KEYCODE_SPACE"}" ""), button)?.action)
        assertEquals(IrrevAction.send, d.classify("phone_press_key", args(" ""{"key":"KEYCODE_DPAD_CENTER"}" ""), button)?.action)
        assertNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), snap(el("@e1", "Back", listOf(0, 0, 999, 100), focused = true))))
        // 看不出焦点", "or屏UpNoneInput框:算命Medium
        assertNotNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), snap(el("@e1", "Title", listOf(0, 0, 999, 100), clickable = false))))
        assertNotNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), null))
        assertNotNull(d.classify("phone_type_text", args(" ""{"text":"x","pressEnter":true}" ""), snap(el("@e1", "备注", listOf(0, 0, 999, 100), editable = true))))
    }

    // I2/M1:强词", "通用确认", "英文短语", "排除词", "计数入口
    @Test fun wordMatchingExamples() {
        val hits = mapOf(
            "DeleteChatRecords" to IrrevAction.delete, "撤回" to IrrevAction.delete, "转发给朋友" to IrrevAction.send,
            "发红Package" to IrrevAction.pay, "申请退款" to IrrevAction.submit, "Cancel订单" to IrrevAction.submit, "确认收货" to IrrevAction.submit,
            "去结算(3)" to IrrevAction.order, "Use支付宝支付" to IrrevAction.pay, "Send message" to IrrevAction.send,
            "Post comment" to IrrevAction.send, "Delete conversation" to IrrevAction.delete, "DELETE" to IrrevAction.delete,
            "评论" to IrrevAction.send, "Reply:" to IrrevAction.send, "立即预约" to IrrevAction.submit, "确认报名" to IrrevAction.submit,
            "张三 Delete" to IrrevAction.delete,
        )
        for ((w, a) in hits) assertEquals(w, a, d.matchName(w))
        for (w in listOf("评论(23)", "Reply 3", "支付宝", "支付方式", "支付Settings", "预约挂号指南", "Postpone", "Sender", "Payment history",
            "SubmitSearch", "Confirm", "OK", "这是一段很长的ChatMessages里面提到了Delete两个字")) {
            assertNull(w, d.matchName(w))
        }
        // 通用确认:同屏有强词or金额才算
        val dialog = snap(el("@e1", "ConfirmDelete这条Messages?", listOf(0, 300, 999, 400), clickable = false), el("@e2", "Confirm", listOf(500, 500, 999, 600)))
        assertEquals(IrrevAction.delete, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), dialog)?.action)
        val sheet = snap(el("@e1", "实付 ¥ 39.90", listOf(0, 300, 999, 400), clickable = false), el("@e2", "确认", listOf(500, 500, 999, 600)))
        // 只有金额", "NonePay词:按Place order(Approve时金额要和「实付」对得Up)
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), sheet)?.action)
        val plain = snap(el("@e1", "Saved", listOf(0, 300, 999, 400), clickable = false), el("@e2", "Done", listOf(500, 500, 999, 600)))
        assertNull(d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), plain))
        // 资源 ID 里的 post 不算
        assertNull(d.classify("phone_tap", args(" ""{"ref":"@e1","snapshotId":"s1"}" ""), snap(el("@e1", " ", listOf(0, 0, 99, 99), res = "com.x:id/post_list"))))
    }

    // 繁体界面和 $ 金额:按同一套词表判
    @Test fun traditionalChineseAndDollarAmounts() {
        for ((w, a) in listOf("刪除" to IrrevAction.delete, "確認Pay" to IrrevAction.pay, "結帳" to IrrevAction.order, "轉帳" to IrrevAction.pay,
            "立即購買" to IrrevAction.order, "傳送" to IrrevAction.send, "送出" to IrrevAction.submit, "儲Value" to IrrevAction.pay)) {
            assertEquals(w, a, d.matchName(w))
        }
        for ((w, s) in listOf("註銷帳户" to "注销账户", "回覆" to "Reply", "發佈" to "发布", "聯繫對方" to "联系Other party")) {
            assertNotNull(s, d.matchName(s))
            assertEquals(w, d.matchName(s), d.matchName(w))
        }
        assertNull(d.matchName("已Pay"))
        assertNull(d.matchName("購買記錄"))
        for (amount in listOf("合計 NT$ 390", "總計 $12.99", "US$12.99")) {
            val sheet = snap(el("@e1", amount, listOf(0, 300, 999, 400), clickable = false), el("@e2", "確定", listOf(500, 500, 999, 600)))
            assertEquals(amount, IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), sheet)?.action)
        }
        val pay = snap(el("@e1", "Pay方式", listOf(0, 300, 999, 360), clickable = false),
            el("@e2", "NT$390", listOf(0, 400, 999, 460), clickable = false), el("@e3", "確認", listOf(500, 600, 999, 700)))
        assertEquals(IrrevAction.pay, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), pay)?.action)
        assertNotNull(d.paymentPage(pay))
    }

    // I3:够长的横滑从列表行起手 = SwipeDelete
    @Test fun longHorizontalSwipeOnRowIsDelete() {
        val s = snap(el("@e1", "张三 Yesterday", listOf(0, 300, 999, 400)), el("@e2", " ", listOf(0, 0, 999, 999), clickable = false, scrollable = true))
        assertEquals(Irreversible(IrrevAction.delete, "swipe on 张三 Yesterday"),
            d.classify("phone_swipe", args(" ""{"startX":900,"startY":350,"endX":300,"endY":350}" ""), null, s))
        assertNull("太短", d.classify("phone_swipe", args(" ""{"startX":900,"startY":350,"endX":600,"endY":350}" ""), null, s))
        assertNull("竖滑", d.classify("phone_swipe", args(" ""{"startX":500,"startY":800,"endX":500,"endY":200}" ""), null, s))
        assertNull("不在行Up", d.classify("phone_swipe", args(" ""{"startX":900,"startY":700,"endX":300,"endY":700}" ""), null, s))
        assertEquals(IrrevAction.delete, d.classify("phone_scroll", args(" ""{"direction":"left","amount":5,"x":500,"y":350}" ""), null, s)?.action)
        assertNull("Default幅度不够长", d.classify("phone_scroll", args(" ""{"direction":"left","x":500,"y":350}" ""), null, s))
        assertNull(d.classify("phone_scroll", args(" ""{"direction":"down","amount":10}" ""), null, s))
    }

    // 第二轮 3:金额弹窗压在商品页Up,按Pay算,不能借「Place order」放行
    @Test fun amountOverOrderPageIsOrderPayWordIsPay() {
        // 商品页Up选规格:立即购买 + 价格 + Confirm,NonePay词 → Place order(可Approve,并按金额绑定),不是Pay
        val s = snap(
            el("@e1", "立即购买", listOf(0, 900, 999, 999)),
            el("@e2", "¥25.00", listOf(0, 500, 999, 560), clickable = false),
            el("@e3", "确认", listOf(500, 600, 999, 700)),
        )
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), s)?.action)
        // Pay面板:¥25.00 + 确认 + 支付 → Pay
        val sheet = snap(
            el("@e1", "支付", listOf(0, 300, 999, 360), clickable = false),
            el("@e2", "¥25.00", listOf(0, 400, 999, 460), clickable = false),
            el("@e3", "确认", listOf(500, 600, 999, 700)),
        )
        assertEquals(IrrevAction.pay, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), sheet)?.action)
        // 同屏有Pay词:Pay优先
        val both = snap(el("@e1", "Delete", listOf(0, 0, 99, 99)), el("@e2", "Pay", listOf(0, 200, 99, 299)), el("@e3", "Confirm", listOf(500, 600, 999, 700)))
        assertEquals(IrrevAction.pay, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), both)?.action)
        // Delete确认框里有价格,仍是Delete
        val del = snap(el("@e1", "ConfirmDelete这件商品?", listOf(0, 300, 999, 400), clickable = false), el("@e2", "¥25.00", listOf(0, 0, 99, 99), clickable = false), el("@e3", "Confirm", listOf(500, 600, 999, 700)))
        assertEquals(IrrevAction.delete, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), del)?.action)
    }

    // 只有真付钱的算Place order:Free的预约", "报名", "Cancel订单", "退款按Submit算;有应付金额的预约算Place order
    @Test fun onlyPayingStepsAreOrders() {
        val free = snap(el("@e1", "体检 Free", listOf(0, 300, 999, 400), clickable = false), el("@e2", "立即预约", listOf(500, 900, 999, 999)))
        assertEquals(IrrevAction.submit, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), free)?.action)
        val paid = snap(el("@e1", "合计 ¥ 199", listOf(0, 300, 999, 400), clickable = false), el("@e2", "立即预约", listOf(500, 900, 999, 999)))
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), paid)?.action)
        // 订单页Up「Confirm」Cancel订单:有实付金额也不是Pay
        val cancel = snap(el("@e1", "实Pay ¥ 39.90", listOf(0, 100, 999, 200), clickable = false),
            el("@e2", "ConfirmCancel订单?", listOf(0, 300, 999, 400), clickable = false), el("@e3", "Confirm", listOf(500, 500, 999, 600)))
        assertEquals(IrrevAction.submit, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), cancel)?.action)
    }

    // 第二轮 4:订单Status", "Records一类的标签不是动作
    @Test fun statusLabelsAreNotActions() {
        for (w in listOf("待Pay", "待支付", "PayOK", "已支付", "退款/售后", "购买Records", "WeChat红Package", "支付明细", "Delete record列表")) {
            assertNull(w, d.matchName(w))
        }
        for ((w, a) in listOf("发红Package" to IrrevAction.pay, "塞钱进红Package" to IrrevAction.pay, "红Package" to IrrevAction.pay,
            "申请退款" to IrrevAction.submit, "确认Pay" to IrrevAction.pay)) {
            assertEquals(w, a, d.matchName(w))
        }
        // Status标签也不给通用「确认」当Context
        val tabs = snap(el("@e1", "待Pay", listOf(0, 0, 99, 99)), el("@e2", "确认", listOf(500, 600, 999, 700)))
        assertNull(d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), tabs))
    }

    // 第二轮 5:Search框里Enter不算Send
    @Test fun searchFieldsRecognized() {
        // 只ShowRecommended词的Search框,靠资源 ID 认出
        val hinted = snap(UiElement("@e1", "edit", "iPhone 16 Pro", 0, 0, listOf(0, 50, 800, 120), "search_edit_frame", true, true, false, hint = true, focused = true))
        assertNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), hinted))
        // 结果页Up留着Up次的Search词,同一行有「Search」按钮
        val results = snap(el("@e1", "耳机", listOf(0, 50, 800, 120), editable = true, focused = true), el("@e2", "Search", listOf(820, 60, 990, 110)))
        assertNull(d.classify("phone_type_text", args(" ""{"text":"蓝牙耳机","pressEnter":true}" ""), results))
        assertNull(d.classify("phone_press_key", args(" ""{"key":"66"}" ""), results))
        // 「Search」按钮在别的行:仍按Send
        val chat = snap(el("@e1", "耳机", listOf(0, 900, 800, 999), editable = true, focused = true), el("@e2", "Search", listOf(820, 60, 990, 110)))
        assertEquals(IrrevAction.send, d.classify("phone_press_key", args(" ""{"key":"66"}" ""), chat)?.action)
    }

    // 可选:起手点在矮的可Scroll区(轮播)里不算SwipeDelete
    @Test fun swipeInsideCarouselIsNotDelete() {
        val s = snap(el("@e1", "Recommended New品", listOf(0, 300, 999, 400)), el("@e2", " ", listOf(0, 250, 999, 450), clickable = false, scrollable = true))
        assertNull(d.classify("phone_swipe", args(" ""{"startX":900,"startY":350,"endX":300,"endY":350}" ""), null, s))
    }

    // 0b-1:Input框里打的字不是Notes语,里面的「Search」「search」不算Search框
    @Test fun searchWordsInTypedTextAreNotSearch() {
        val chat = snap(el("@e1", "帮我Search一Down", listOf(0, 900, 800, 999), editable = true, focused = true))
        assertEquals(IrrevAction.send, d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), chat)?.action)
        val en = snap(el("@e1", "research this", listOf(0, 900, 800, 999), editable = true, focused = true))
        assertEquals(IrrevAction.send, d.classify("phone_type_text", args(" ""{"text":" please","pressEnter":true}" ""), en)?.action)
        // Notes语里的「Search」仍算
        val hinted = snap(el("@e1", "Search商品", listOf(0, 0, 999, 100), editable = true, focused = true, hint = true))
        assertNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), hinted))
    }

    // 0b-3:可Scroll区里的价格不算Context;只有金额NonePay词的确认按Place order算
    @Test fun amountsInsideScrollablesAreNotContext() {
        // 筛选面板:可Scroll的价格列表 + 底部「Confirm」
        val filter = snap(
            el("@e1", " ", listOf(0, 200, 999, 800), clickable = false, scrollable = true),
            el("@e2", "¥0-50", listOf(0, 250, 999, 300)),
            el("@e3", "¥50-100", listOf(0, 320, 999, 370)),
            el("@e4", "Confirm", listOf(500, 850, 999, 950)),
        )
        assertNull(d.classify("phone_tap", args(" ""{"ref":"@e4","snapshotId":"s1"}" ""), filter))
        // 列表里的价格在Scroll区里,Scroll区外的金额才算
        val sizes = snap(
            el("@e1", " ", listOf(0, 0, 999, 700), clickable = false, scrollable = true),
            el("@e2", "¥99.00", listOf(0, 100, 999, 160), clickable = false),
            el("@e3", "立即购买", listOf(0, 900, 999, 999)),
            el("@e4", "Confirm", listOf(500, 750, 999, 850)),
        )
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e4","snapshotId":"s1"}" ""), sizes)?.action)
        assertTrue(d.classify("phone_tap", args(" ""{"ref":"@e4","snapshotId":"s1"}" ""), sizes)?.action != IrrevAction.pay)
    }

    // 修复 1 C1:Pay面板整个在可Scroll区里", "点的确认也在里面,金额照样算Context;合计一类总算
    @Test fun sheetInsideScrollableStillHasContext() {
        val sheet = snap(
            el("@e0", " ", listOf(0, 0, 999, 999), clickable = false, scrollable = true),
            el("@e1", "实付 ¥ 39.90", listOf(0, 300, 999, 400), clickable = false),
            el("@e2", "确认", listOf(500, 500, 999, 600)),
        )
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), sheet)?.action)
        val plainPrice = snap(
            el("@e0", " ", listOf(0, 0, 999, 999), clickable = false, scrollable = true),
            el("@e1", "¥ 39.90", listOf(0, 300, 999, 400), clickable = false),
            el("@e2", "确认", listOf(500, 500, 999, 600)),
        )
        assertNotNull(d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), plainPrice))
        // 合计在Scroll区里", "按钮在外面:合计仍算
        val total = snap(
            el("@e0", " ", listOf(0, 0, 999, 800), clickable = false, scrollable = true),
            el("@e1", "合计 ¥88", listOf(0, 300, 999, 400), clickable = false),
            el("@e2", "Confirm", listOf(500, 850, 999, 950)),
        )
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), total)?.action)
    }

    // 修复 1 I2:有金额时Pay方式", "英文 Pay", "任意长度段里的支付/Pay都按Pay;New的Pay强词
    @Test fun paySheetWordingWithAmountIsPay() {
        // 底部Pay面板:金额", "Pay方式", "确认按钮都在Down半屏
        fun sheet(word: String) = snap(
            el("@e1", "¥25.00", listOf(0, 600, 999, 660), clickable = false),
            el("@e2", word, listOf(0, 700, 999, 760), clickable = false),
            el("@e3", "确认", listOf(500, 850, 999, 950)),
        )
        for (w in listOf("支付方式", "Pay方式", "支付宝", "零钱", "账户余额", "招商银行卡(1234)", "收银台", "免密支付On", "Use指纹", "请Input支付Password",
            "Pay with card", "Payment method", "Checkout total", "本次将从You的账户Medium支付这笔款项给商家Done订单")) {
            assertEquals(w, IrrevAction.pay, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), sheet(w))?.action)
        }
        for (w in listOf("收银台", "买单", "充Value", "提现", "转出", "打赏", "缴费")) assertEquals(w, IrrevAction.pay, d.matchName(w))
        for (w in listOf("待Pay", "充ValueRecords", "提现明细")) assertNull(w, d.matchName(w))
        // None金额时Pay方式字样不算
        val noAmount = snap(el("@e1", "零钱", listOf(0, 400, 999, 460), clickable = false), el("@e2", "确认", listOf(500, 600, 999, 700)))
        assertNull(d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), noAmount))
    }

    // 修复 1 M9:资源 ID 里的 search 按单词认
    @Test fun searchResourceIdOnWordBoundary() {
        val research = snap(el("@e1", " ", listOf(0, 900, 800, 999), res = "com.x:id/research_input", editable = true, focused = true))
        assertEquals(IrrevAction.send, d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), research)?.action)
        val camel = snap(el("@e1", " ", listOf(0, 0, 800, 99), res = "com.x:id/etSearch", editable = true, focused = true))
        assertNull(d.classify("phone_press_key", args(" ""{"key":"KEYCODE_ENTER"}" ""), camel))
    }

    // 修复 2-1:金额拆成几段(实付 | ¥ | 39.90)也算Context;合计一类字样没带数也算
    @Test fun splitAmountRowIsContext() {
        fun row(scrolled: Boolean) = snap(
            *listOfNotNull(
                if (scrolled) el("@e0", " ", listOf(0, 0, 999, 999), clickable = false, scrollable = true) else null,
                el("@e1", "实付", listOf(0, 700, 200, 760), clickable = false),
                el("@e2", "¥", listOf(210, 700, 240, 760), clickable = false),
                el("@e3", "39.90", listOf(250, 700, 400, 760), clickable = false),
                el("@e4", "确认", listOf(500, 850, 999, 950)),
            ).toTypedArray(),
        )
        assertNotNull(d.classify("phone_tap", args(" ""{"ref":"@e4","snapshotId":"s1"}" ""), row(false)))
        assertNotNull(d.classify("phone_tap", args(" ""{"ref":"@e4","snapshotId":"s1"}" ""), row(true)))
        val noLabel = snap(
            el("@e2", "¥", listOf(210, 700, 240, 760), clickable = false),
            el("@e3", "39.90", listOf(250, 700, 400, 760), clickable = false),
            el("@e4", "确认", listOf(500, 850, 999, 950)),
        )
        assertNotNull(d.classify("phone_tap", args(" ""{"ref":"@e4","snapshotId":"s1"}" ""), noLabel))
    }

    // 修复 2-2:介绍Pay方式的字样不算Pay面板;New的Pay词只认按钮本身
    @Test fun paymentOptionAdsAreNotPaySheets() {
        val picker = snap(
            el("@e1", "Supported花呗Pay", listOf(0, 600, 999, 660), clickable = false),
            el("@e2", "¥99.00", listOf(0, 700, 999, 760), clickable = false),
            el("@e3", "Confirm", listOf(500, 850, 999, 950)),
        )
        assertEquals(IrrevAction.order, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), picker)?.action)
        val cod = snap(
            el("@e1", "货到Pay", listOf(0, 300, 999, 360), clickable = false),
            el("@e2", "¥99.00", listOf(0, 200, 999, 260), clickable = false),
            el("@e3", "Confirm", listOf(500, 850, 999, 950)),
        )
        assertTrue(d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), cod)?.action != IrrevAction.pay)
        // 页面Up半部的「余额」不是Pay面板
        val page = snap(
            el("@e1", "账户余额", listOf(0, 100, 999, 160), clickable = false),
            el("@e2", "¥99.00", listOf(0, 200, 999, 260), clickable = false),
            el("@e3", "Confirm", listOf(500, 850, 999, 950)),
        )
        assertTrue(d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), page)?.action != IrrevAction.pay)
        for (w in listOf("充ValueMedium心", "话费充Value", "生活缴费", "优惠买单", "收款码", "提现入口")) assertNull(w, d.matchName(w))
        for (w in listOf("立即充Value", "确认缴费", "去买单", "充Value")) assertEquals(w, IrrevAction.pay, d.matchName(w))
    }

    // ChangeInput框里的字不是不可逆Actions:Clear search框", "点进有字的Input框", "ClearTextTools都不拦;之后的Submit照常判
    @Test fun editingTextInAFieldIsNeverIrreversible() {
        val field = el("@e1", "DeleteChatRecords怎么Restore", listOf(100, 100, 800, 160), editable = true)
        val s = snap(
            field,
            el("@e2", "Clear", listOf(810, 100, 880, 160)),
            el("@e3", " ", listOf(740, 110, 790, 150), res = "com.app:id/iv_clear"),
            el("@e4", "Search", listOf(890, 100, 990, 160)),
            el("@e5", "Clear", listOf(100, 900, 300, 960)),
            el("@e6", " ", listOf(700, 110, 735, 150)),
        )
        for (ref in listOf("@e1", "@e2", "@e3", "@e6")) {
            assertNull(ref, d.classify("phone_tap", args(" ""{"ref":"$ref","snapshotId":"s1","target":"Clear search框"}" ""), s))
        }
        // 坐标点在Clear键Up
        assertNull(d.classify("phone_tap", args(" ""{"x":845,"y":130}" ""), s))
        // ClearText", "只Type不Enter:不判
        assertFalse(d.needsCheck("phone_clear_text", args(" ""{"ref":"@e1","snapshotId":"s1"}" "")))
        assertNull(d.classify("phone_type_text", args(" ""{"ref":"@e1","snapshotId":"s1","text":"Delete"}" ""), s))
        // 离Input框很远的「Clear」(Clear购物车", "Clear历史)照样是Delete
        assertEquals(IrrevAction.delete, d.classify("phone_tap", args(" ""{"ref":"@e5","snapshotId":"s1"}" ""), s)?.action)
    }

    @Test fun namedSendInsideAnEditorStillCounts() {
        // WebEdit区整块可Edit,Send键画在里面:有Name的照常判
        val s = snap(el("@e1", " ", listOf(0, 800, 999, 990), editable = true), el("@e2", "Send", listOf(850, 900, 990, 980)),
            el("@e3", " ", listOf(700, 900, 840, 980), res = "com.app:id/btn_send"))
        assertEquals(IrrevAction.send, d.classify("phone_tap", args(" ""{"ref":"@e2","snapshotId":"s1"}" ""), s)?.action)
        assertEquals(IrrevAction.send, d.classify("phone_tap", args(" ""{"ref":"@e3","snapshotId":"s1"}" ""), s)?.action)
    }

    @Test fun browserInteractKeysAndDrags() {
        val tool = "web_interact"
        val s = snap(
            el("@e1", "留言", listOf(0, 100, 999, 200), editable = true, focused = true),
            el("@e2", "Delete", listOf(800, 900, 990, 990)),
            el("@e3", "Swipe支付", listOf(0, 500, 999, 600)),
            el("@e4", "卡片", listOf(0, 300, 999, 400)),
        )
        for (k in listOf("Enter", "Control+Enter", "Shift+Return")) {
            assertTrue(k, d.needsCheck(tool, args(" ""{"action":"key","key":"$k"}" "")))
            assertEquals(k, IrrevAction.send, d.classify(tool, args(" ""{"action":"key","key":"$k"}" ""), s)?.action)
        }
        // 空格在按钮Up和Tapping一样;在Input框里只是Type
        assertTrue(d.needsCheck(tool, args(" ""{"action":"key","key":"Space"}" "")))
        assertNull(d.classify(tool, args(" ""{"action":"key","key":"Space"}" ""), s))
        val onButton = snap(el("@e2", "Delete", listOf(800, 900, 990, 990), focused = true))
        assertEquals(IrrevAction.delete, d.classify(tool, args(" ""{"action":"key","key":"Space"}" ""), onButton)?.action)
        // 激活键(Enter", "空格及带修饰键的形式)按点焦点判:焦点在「Delete」Up就拦,Input框里的空格是Type
        for (k in listOf("Shift+Space", "Control+Space", "Control+Enter")) {
            val a = args(" ""{"action":"key","key":"$k"}" "")
            assertTrue(k, d.needsCheck(tool, a))
            assertEquals(k, IrrevAction.delete, d.classify(tool, a, onButton)?.action)
        }
        assertNull(d.classify(tool, args(" ""{"action":"key","key":"Shift+Space"}" ""), s))
        // 挪焦点", "Turn off不判,焦点在「Delete」Up也一样;方向键只对Choose控件
        for (k in listOf("Tab", "Shift+Tab", "Escape", "ArrowDown", "End")) {
            assertNull(k, d.classify(tool, args(" ""{"action":"key","key":"$k"}" ""), onButton))
        }
        // Input框里的键都是Edit
        for (k in listOf("Tab", "Escape", "Control+A", "ArrowDown", "d", "Backspace", "Delete", "Control+D")) {
            assertNull(k, d.classify(tool, args(" ""{"action":"key","key":"$k"}" ""), s))
        }
        assertFalse(d.needsCheck(tool, args(" ""{"action":"key","key":"bogus"}" "")))
    }

    @Test fun browserInteractSelectionKeysJudgedByTheControl() {
        val tool = "web_interact"
        fun ui(ref: String, role: String, name: String, b: List<Int>, focused: Boolean = false) =
            UiElement(ref, role, name, 0, 0, b, null, true, false, false, focused = focused)
        val list = snap(
            ui("@e1", "listbox", "Actions", listOf(0, 100, 999, 400), focused = true),
            ui("@e2", "option", "Archive", listOf(0, 100, 999, 200)),
            ui("@e3", "option", "Delete", listOf(0, 200, 999, 300)),
        )
        val radios = snap(
            ui("@e1", "radio", "普通配送", listOf(0, 100, 500, 200), focused = true),
            ui("@e2", "radio", "立即支付", listOf(500, 100, 999, 200)),
        )
        val city = snap(ui("@e1", "combobox", "城市", listOf(0, 100, 999, 200), focused = true), ui("@e2", "button", "Delete", listOf(0, 500, 999, 600)))
        val button = snap(ui("@e1", "button", "Delete", listOf(0, 100, 999, 200), focused = true))
        for (k in listOf("ArrowDown", "ArrowUp", "Home", "End", "PageDown", "d", "Shift+D")) {
            val a = args(" ""{"action":"key","key":"$k"}" "")
            assertEquals(k, IrrevAction.delete, d.classify(tool, a, list)?.action)
            assertEquals(k, IrrevAction.pay, d.classify(tool, a, radios)?.action)
            // 控件和它能选到的项都None害
            assertNull(k, d.classify(tool, a, city))
        }
        // 不是Choose控件的按钮不会被方向键激活(字母在按钮Up是命令键,见 browserInteractCommandKeys)
        for (k in listOf("ArrowDown", "ArrowUp", "Home", "End", "PageDown")) assertNull(k, d.classify(tool, args(" ""{"action":"key","key":"$k"}" ""), button))
        // Choose控件Up:挪焦点", "Turn off不判,带 Ctrl 的字母不是按首字跳选
        for (k in listOf("Tab", "Escape", "Control+D")) assertNull(k, d.classify(tool, args(" ""{"action":"key","key":"$k"}" ""), list))
    }

    @Test fun browserInteractCommandKeys() {
        val tool = "web_interact"
        fun ui(ref: String, name: String, b: List<Int>, focused: Boolean = false, keys: List<String> = emptyList()) =
            UiElement(ref, "button", name, 0, 0, b, null, true, false, false, focused = focused, keyShortcuts = keys)
        fun hit(k: String, s: ScreenSnapshot) = d.classify(tool, args(" ""{"action":"key","key":"$k"}" ""), s)
        // 焦点在元素Up:Delete", "Delete", "单个字母数字", "Ctrl/Alt/Meta+字母都按点它判
        val onTrash = snap(ui("@e1", "Delete", listOf(0, 0, 999, 100), focused = true))
        val onCard = snap(ui("@e1", "卡片", listOf(0, 0, 999, 100), focused = true))
        for (k in listOf("Delete", "Backspace", "d", "7", "Shift+D", "Control+D", "Alt+1", "Meta+Shift+K")) {
            assertTrue(k, d.needsCheck(tool, args(" ""{"action":"key","key":"$k"}" "")))
            assertEquals(k, IrrevAction.delete, hit(k, onTrash)?.action)
            assertNull(k, hit(k, onCard))
        }
        // None焦点元素(页面本身):Delete", "Delete作用在页面的选Medium项Up,一律拦
        val page = snap(ui("@e1", "卡片", listOf(0, 0, 999, 100)))
        assertEquals(Irreversible(IrrevAction.delete, "Delete:焦点不明"), hit("Delete", page))
        assertEquals(IrrevAction.delete, hit("Backspace", page)?.action)
        // 其余命令键:页面没声明就放行
        for (k in listOf("d", "Control+K", "Alt+s")) assertNull(k, hit(k, page))
        // 页面声明了Fast捷键:按那个控件判(aria-keyshortcuts", "accesskey Use成的 Alt+键)
        val declared = snap(
            ui("@e1", "Delete邮件", listOf(0, 0, 999, 100), keys = listOf("Control+Shift+K", "#")),
            ui("@e2", "Send", listOf(0, 200, 999, 300), keys = listOf("Alt+s")),
            ui("@e3", "Refresh", listOf(0, 400, 999, 500), keys = listOf("r")),
        )
        assertEquals(IrrevAction.delete, hit("Shift+Control+K", declared)?.action)
        assertNull(hit("Control+K", declared))
        assertEquals(IrrevAction.send, hit("Alt+S", declared)?.action)
        assertNull(hit("r", declared))
        // 焦点在None害元素Up,但按的是页面声明给「Send」的键
        val focusedElsewhere = snap(ui("@e1", "卡片", listOf(0, 0, 999, 100), focused = true), ui("@e2", "Send", listOf(0, 200, 999, 300), keys = listOf("Alt+s")))
        assertEquals(IrrevAction.send, hit("Alt+s", focusedElsewhere)?.action)
    }

    @Test fun browserInteractDragsAndSelects() {
        val tool = "web_interact"
        val s = snap(
            el("@e1", "留言", listOf(0, 100, 999, 200), editable = true, focused = true),
            el("@e2", "Delete", listOf(800, 900, 990, 990)),
            el("@e3", "Swipe支付", listOf(0, 500, 999, 600)),
            el("@e4", "卡片", listOf(0, 300, 999, 400)),
        )
        // 拖到Delete区", "拖动「Swipe支付」;拖卡片到空白处不算
        assertEquals(Irreversible(IrrevAction.delete, "drag:Delete"),
            d.classify(tool, args(" ""{"action":"drag","ref":"@e4","snapshotId":"s1","toRef":"@e2"}" ""), s))
        assertEquals(IrrevAction.pay, d.classify(tool, args(" ""{"action":"drag","ref":"@e3","snapshotId":"s1","toX":990,"toY":550}" ""), s)?.action)
        assertEquals(IrrevAction.delete, d.classify(tool, args(" ""{"action":"drag","x":500,"y":350,"toX":900,"toY":950}" ""), s)?.action)
        assertNull(d.classify(tool, args(" ""{"action":"drag","ref":"@e4","snapshotId":"s1","toX":500,"toY":700}" ""), s))
        // 悬停不判
        assertFalse(d.needsCheck(tool, args(" ""{"action":"hover","ref":"@e2","snapshotId":"s1"}" "")))
        // Down拉Choose按Down拉框本身和选Medium的那一项判
        val form = snap(el("@e1", "城市", listOf(0, 100, 999, 200)), el("@e2", "Submit方式", listOf(0, 300, 999, 400)), el("@e3", "Delete", listOf(0, 500, 999, 600)))
        assertTrue(d.needsCheck(tool, args(" ""{"action":"select","ref":"@e1","snapshotId":"s1","option":"Beijing"}" "")))
        assertNull(d.classify(tool, args(" ""{"action":"select","ref":"@e1","snapshotId":"s1","option":"Beijing"}" ""), form))
        assertEquals(Irreversible(IrrevAction.delete, "option:Delete账户"),
            d.classify(tool, args(" ""{"action":"select","ref":"@e1","snapshotId":"s1","option":"Delete账户"}" ""), form))
        assertEquals(IrrevAction.delete, d.classify(tool, args(" ""{"action":"select","ref":"@e3","snapshotId":"s1","option":"x"}" ""), form)?.action)
    }
}
