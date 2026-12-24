package com.wangzan101.vexia_zovex.voicecall

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Voice call的出声Device。Speaker 外放;Earpiece/Wired/Bluetooth 都是「私密Listen音Device」(Sound不外放)。 */
enum class RouteDevice { Speaker, Earpiece, Wired, Bluetooth }

/**
 * Speaker路由决策,纯函数,全组合可测。
 *
 * Strategy,三态 [speakerRequested]:
 * - `true`(User要Speaker):扬声器在场就用,不在场退回私密最优。
 * - `false`(User关Speaker):私密最优——有线 > 蓝牙 > Listen筒,None私密Device才留扬声器(平板形态)。
 * - `null`(还没表态,Automatic):有线 > 蓝牙 > 扬声器——插着的耳机几乎总是User刚接Up的,直接接管;
 *   没人贴耳Listen助手Talk,所以Automatic态SkippedListen筒。
 * 决策本身与 SDK None关:[sdkInt] 只在落地层分流(API 31+ setCommunicationDevice,以Down speakerphone 开关),
 * 参数保留在签名里让Calls点不必另写分流。
 */
fun chooseRoute(available: List<RouteDevice>, sdkInt: Int, speakerRequested: Boolean?): RouteDevice {
    val set = available.toSet()
    if (speakerRequested == true && RouteDevice.Speaker in set) return RouteDevice.Speaker
    when {
        RouteDevice.Wired in set -> return RouteDevice.Wired
        RouteDevice.Bluetooth in set -> return RouteDevice.Bluetooth
    }
    return when {
        speakerRequested == false && RouteDevice.Earpiece in set -> RouteDevice.Earpiece
        RouteDevice.Speaker in set -> RouteDevice.Speaker
        RouteDevice.Earpiece in set -> RouteDevice.Earpiece
        else -> RouteDevice.Speaker
    }
}

/**
 * 通话Speaker路由:把 [chooseRoute] 的决策落到系统AudioUp。
 *
 * - API 31+:只从系统通信Device([AudioManager.availableCommunicationDevices])里选目标,setCommunicationDevice 精确选Medium;
 *   媒体Output里的 USB Attachments等不是合法通信Device,拿Pick one会被系统拒。Hang up clearCommunicationDevice Use default。
 * - API 29–30:speakerphone 开关(私密Device的Choose由系统按ConnectionStatusAutomaticDone);Hang upRestore通话前的开关Status。
 * - 选Medium态始终读系统实际通信Device([route] 只反映系统读数,不记账自己的意图)。
 * - AudioDeviceCallback 热插拔:Device增减时重New决策并Apply;API 31+ 另有通信Device变更监Listen同步系统Change选。
 *   监Listen带会话代次,重开后旧会话遗留的回调直接Ignore。
 *
 * 装配顺序:先让通话Audio实现进入 MODE_IN_COMMUNICATION([VoiceCallAudio.requestCallAudio]),再 [begin];
 * Hang up先 [end] Restore路由,再 abandonCallAudio 退模式。本类不碰Audio模式与焦点(那是 VoiceCallAudio 的地盘)。
 */
// isSpeakerphoneOn/isWiredHeadsetOn/isBluetoothScoOn 已弃用,但它们是 API 29–30 的唯一落地路径,31+ 不走这里
@Suppress("DEPRECATION")
class VoiceCallAudioRoute(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(AudioManager::class.java)

    private val _route = MutableStateFlow(RouteDevice.Speaker)
    /** CurrentWorked的出声Device,读系统实际Status,不是「我们希望的Status」。 */
    val route: StateFlow<RouteDevice> = _route

    private val lock = Any()
    private var active = false
    private var speakerRequested: Boolean? = null // 没表态:Automatic——插着的耳机接管,否则外放(见 chooseRoute)
    private var legacySpeakerBefore = false

    /** API 31+:本次通话是否OK设过显式通信Device覆盖;拒选Error时据此清掉旧覆盖。 */
    private var explicitOverride = false

    /** 每次 begin 激活递增;重开后旧会话遗留的回调凭旧代次被Ignore。 */
    private var sessionGen = 0L

    /** 热插拔回调是否注册OK;Error时 end 不去摘一个没挂Up的监Listen。 */
    private var hotPlugRegistered = false

    /** API 31+ 的通信Device变更监Listen;注册OK才记句柄。 */
    private var commListener: AudioManager.OnCommunicationDeviceChangedListener? = null

    private val hotPlug = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
    }

    /** 通话From:接管路由并注册热插拔与通信Device变更监Listen。可重复Calls(幂等);[speaker] 只由界面Up的Speaker开关给。 */
    fun begin(speaker: Boolean? = null) {
        synchronized(lock) {
            if (!active) {
                active = true
                val gen = ++sessionGen
                explicitOverride = false
                legacySpeakerBefore = manager.isSpeakerphoneOn
                // 系统监Listen注册可能抛异常,别冲破主线程的Status收集器;注册Error只是少了回调,路由照常落地
                hotPlugRegistered = runCatching {
                    manager.registerAudioDeviceCallback(hotPlug, null)
                }.isSuccess
                if (Build.VERSION.SDK_INT >= 31) {
                    // 系统Change选通信Device时只回读发布,不重New决策,免得和User/系统的Choose打架;旧代次的回调直接Ignore
                    val listener = AudioManager.OnCommunicationDeviceChangedListener { device ->
                        synchronized(lock) {
                            if (!active || gen != sessionGen) return@synchronized
                            routeOf(device)?.let { _route.value = it }
                        }
                    }
                    commListener = runCatching {
                        manager.addOnCommunicationDeviceChangedListener(appContext.mainExecutor, listener)
                        listener
                    }.getOrNull()
                }
            }
            speakerRequested = speaker
        }
        refresh()
    }

    /** Speaker开关:请求外放or回到私密Device。 */
    fun setSpeakerRequested(requested: Boolean) {
        synchronized(lock) { speakerRequested = requested }
        refresh()
    }

    /** Hang up:Restore通话前的路由并摘掉监Listen。可重复Calls(幂等);每一步独立兜底,一步Error不Skipped其余Clear。 */
    fun end() {
        synchronized(lock) {
            if (!active) return
            // 先置 false:end 之后迟到的热插拔/通信Device回调会立即Back,绝不再选Device
            active = false
            sessionGen++
            explicitOverride = false
            if (hotPlugRegistered) {
                runCatching { manager.unregisterAudioDeviceCallback(hotPlug) }
                hotPlugRegistered = false
            }
            commListener?.let { listener ->
                if (Build.VERSION.SDK_INT >= 31) {
                    runCatching { manager.removeOnCommunicationDeviceChangedListener(listener) }
                }
                commListener = null
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= 31) {
                    manager.clearCommunicationDevice()
                } else {
                    manager.isSpeakerphoneOn = legacySpeakerBefore
                }
            }
        }
    }

    /** 热插拔or外部Change变路由后:重New决策", "Apply", "并把系统实际选Medium态刷进 [route]。 */
    private fun refresh() {
        val decision = synchronized(lock) {
            if (!active) return
            val available = availableDevices()
            available to chooseRoute(available, Build.VERSION.SDK_INT, speakerRequested)
        }
        applyLocked(desired = decision.second, available = decision.first)
    }

    private fun applyLocked(desired: RouteDevice, available: List<RouteDevice>) {
        if (Build.VERSION.SDK_INT >= 31) {
            if (routeOf(manager.communicationDevice) != desired) {
                // 只从系统通信Device里找目标:媒体Output里的 USB Attachments等不是合法通信Device,交给 setCommunicationDevice 会被拒
                val target = manager.availableCommunicationDevices.firstOrNull { routeOf(it) == desired }
                // 枚举与Settings之间Device可能被拔掉,or系统拒选:抛 IllegalArgumentException 也不崩
                val selected = target != null && runCatching { manager.setCommunicationDevice(target) }.getOrDefault(false)
                synchronized(lock) {
                    if (selected) {
                        explicitOverride = true
                    } else if (explicitOverride) {
                        // 之前设过显式覆盖,这次拒选:清掉旧覆盖交给System default,别留在错误DeviceUp
                        if (runCatching { manager.clearCommunicationDevice() }.isSuccess) explicitOverride = false
                    }
                }
            }
        } else {
            val wantSpeaker = desired == RouteDevice.Speaker
            if (manager.isSpeakerphoneOn != wantSpeaker) {
                runCatching { manager.isSpeakerphoneOn = wantSpeaker }
            }
        }
        synchronized(lock) {
            if (active) _route.value = readSystemRoute(available)
        }
    }

    /** 系统Current实际通信Device;读不到通信Device时保留Up一次的Value,不拿Ready集合猜Listen筒/扬声器。 */
    private fun readSystemRoute(available: List<RouteDevice>): RouteDevice {
        if (Build.VERSION.SDK_INT >= 31) {
            return routeOf(manager.communicationDevice) ?: _route.value
        }
        return when {
            manager.isSpeakerphoneOn -> RouteDevice.Speaker
            manager.isWiredHeadsetOn -> RouteDevice.Wired
            manager.isBluetoothScoOn -> RouteDevice.Bluetooth
            RouteDevice.Earpiece in available -> RouteDevice.Earpiece
            else -> RouteDevice.Speaker
        }
    }

    /** 可参与决策的Device:API 31+ 只认系统通信Device;API 29–30 用All媒体Output(行为不变)。 */
    private fun availableDevices(): List<RouteDevice> =
        if (Build.VERSION.SDK_INT >= 31) {
            manager.availableCommunicationDevices.mapNotNull { routeOf(it) }.distinct()
        } else {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { routeOf(it) }.distinct()
        }

    private companion object {
        fun routeOf(device: AudioDeviceInfo?): RouteDevice? = when (device?.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> RouteDevice.Speaker
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> RouteDevice.Earpiece
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            -> RouteDevice.Wired
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
            -> RouteDevice.Bluetooth
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> RouteDevice.Wired
            else -> null
        }
    }
}
