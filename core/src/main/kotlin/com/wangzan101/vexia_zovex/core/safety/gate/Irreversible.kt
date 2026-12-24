package com.wangzan101.vexia_zovex.core.safety.gate

/** 不可逆Actions的种类(确认卡片", "判定结果", "申报共用)。 */
@Suppress("EnumEntryName")
enum class IrrevAction { send, pay, delete, order, submit, other }

/**
 * Tools声明的「按什么判不可逆」:Tap Tap的元素or坐标;FileControl 点的Files控件(和Tap一样判,但不会是View image得来的点);
 * Enter Type后的Enter;Key Press key;Swipe 横滑(SwipeDelete);Interact WebUp的组合键", "拖动", "Down拉Choose。
 */
enum class GateTarget { Tap, FileControl, Enter, Key, Swipe, Interact }
