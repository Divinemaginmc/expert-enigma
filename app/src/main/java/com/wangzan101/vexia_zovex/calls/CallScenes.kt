package com.wangzan101.vexia_zovex.calls

import androidx.annotation.StringRes
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.calls.PhoneCallScene

/**
 * 各类外拨Phone里Other party常问的事。拨号任务带着类别时(套用了带类别的Template)在通话Notes词里加一行,
 * Vexia Zovex 先ThinkOK怎么答;机主没给的信息照实Speak不Confirmor回头确认,不编。Notes词只分Chinese和英文两份(和 [CallPolicy.prompt] 一样),
 * 界面Up的类别名走字符串资源。
 */
internal object CallScenes {
    private val zh = mapOf(
        PhoneCallScene.Restaurant to "几位", "哪天几点到", "Package间还是Large厅", "有None忌口", "是否要定金or最Low消费",
        PhoneCallScene.Salon to "做什么Project", "指定哪位", "几点到", "以前来过None",
        PhoneCallScene.Hotel to "订单号or预订人姓名", "入住和离店Date", "房型", "Change期orCancel是否收费",
        PhoneCallScene.Delivery to "单号", "收件Address", "收件人和Phone", "什么时候有人", "能否放Delivery柜or驿站",
        PhoneCallScene.Clinic to "看什么", "初诊还是复诊", "哪天方便", "要不要直接约Up",
        PhoneCallScene.Cancellation to "Accountor注册Phone号", "为什么Cancel", "会提出挽留优惠", "退款方式",
        PhoneCallScene.Repair to "具体Address和房号", "什么问题", "什么时候方便Up门", "Up门费和材料费",
        PhoneCallScene.CarService to "车牌", "车型", "里程", "做哪些Project", "几点到店", "要不要取送车",
    )
    private val en = mapOf(
        PhoneCallScene.Restaurant to "party size, date and arrival time, private room or main hall, dietary needs, deposit or minimum spend",
        PhoneCallScene.Salon to "which service, a preferred stylist, arrival time, whether you have been there before",
        PhoneCallScene.Hotel to "booking number or guest name, check-in and check-out dates, room type, fees for changing or cancelling",
        PhoneCallScene.Delivery to "tracking number, delivery address, recipient name and phone, when someone is home, whether a locker or pickup point is fine",
        PhoneCallScene.Clinic to "what the visit is for, first or follow-up visit, which day suits, whether to book right away",
        PhoneCallScene.Cancellation to "account or registered phone number, the reason for cancelling, a retention offer, how a refund is paid",
        PhoneCallScene.Repair to "exact address and unit, what the problem is, when someone can be home, call-out and parts fees",
        PhoneCallScene.CarService to "plate number, car model, mileage, which services, arrival time, whether pick-up and drop-off is needed",
    )

    fun commonAsksZh(scene: PhoneCallScene): String =
        "这类PhoneOther party常会问：${zh.getValue(scene)}。先ThinkOK怎么答；目标", "背景里None的信息不要编，照实Speak不Confirmor回头确认。"

    fun commonAsksEn(scene: PhoneCallScene): String =
        "On this kind of call the other party often asks about: ${en.getValue(scene)}. Have answers ready; never invent details " +
            "that are not in the goal or background, and say you are not sure or will confirm later instead."

    @StringRes fun label(scene: PhoneCallScene): Int = when (scene) {
        PhoneCallScene.Restaurant -> R.string.call_scene_restaurant
        PhoneCallScene.Salon -> R.string.call_scene_salon
        PhoneCallScene.Hotel -> R.string.call_scene_hotel
        PhoneCallScene.Delivery -> R.string.call_scene_delivery
        PhoneCallScene.Clinic -> R.string.call_scene_clinic
        PhoneCallScene.Cancellation -> R.string.call_scene_cancellation
        PhoneCallScene.Repair -> R.string.call_scene_repair
        PhoneCallScene.CarService -> R.string.call_scene_car_service
    }
}
