package com.wangzan101.vexia_zovex.voice.ondevice

import com.wangzan101.vexia_zovex.voice.model.SttBinding
import com.wangzan101.vexia_zovex.voice.model.SttProtocol
import com.wangzan101.vexia_zovex.voice.model.VoiceAccount
import com.wangzan101.vexia_zovex.voice.model.VoiceCapability
import com.wangzan101.vexia_zovex.voice.model.VoiceModel
import com.wangzan101.vexia_zovex.voice.model.VoiceModelOrigin
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import com.wangzan101.vexia_zovex.voice.model.VoiceService

/**
 * Installed的Voice packs在VoiceDirectory里的Look:固定Server [SERVICE] Down,每个Package一个Model(Model id 就是Package id)。
 * 和OtherModel一样存进DirectoryFast照(不像 android-system 那样每次临时Generate),备援链", "Edit规则都None特殊处理;
 * Files不在时Model和Choose照留,用到时报 [com.wangzan101.vexia_zovex.voice.model.VoiceModelError.PackMissing]。
 */
object OnDeviceCatalog {
    const val SERVICE_ID = "on-device"
    val SERVICE = VoiceService(SERVICE_ID, "On-device", VoiceAccount.None)

    fun model(entry: VoicePackEntry): VoiceModel = VoiceModel(
        serviceId = SERVICE_ID,
        id = entry.id,
        displayName = entry.displayName,
        stt = SttBinding(SttProtocol.OnDevice, endpoint = entry.id),
        origin = VoiceModelOrigin.Builtin,
    )

    fun ref(packId: String): VoiceModelRef = VoiceModelRef(SERVICE_ID, packId, VoiceCapability.STT)

    fun isOnDevice(ref: VoiceModelRef): Boolean = ref.serviceId == SERVICE_ID

    /**
     * AI calls能用的Model族:一次把整句解码出来的非自回归Model(SenseVoice", "CTC),Phone频宽的一句话在PhoneUp解码只要
     * 零点几秒。Whisper 这类逐字Generate的太慢(5 秒Voice要 4 秒LeftRight),通话None。
     */
    val CALL_FAMILIES = setOf("sense_voice", "dolphin")

    /** Package id → Model族;Voice环境建OK时接Up随 APK 带的Voice packs清单([VoiceModelEnvironment])。认不出为 null。 */
    @Volatile var familyOf: (packId: String) -> String? = { null }

    /** 这个Voice packs能不能给 AI callsListen写(见 [CALL_FAMILIES])。 */
    fun callCapable(ref: VoiceModelRef): Boolean = isOnDevice(ref) && familyOf(ref.modelId) in CALL_FAMILIES
}
