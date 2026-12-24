package com.wangzan101.vexia_zovex.voice.ondevice

import java.io.File

/** 一个本机Reasoning后端,比如 sherpa-onnx。按清单里Package的 [VoicePackEntry.backend] 找到它。 */
interface OnDeviceSttBackend {
    /** 和清单的 `backend` 字段对应,如 `sherpa-onnx`。 */
    val id: String

    /** 这个后端认不认这种Model([VoicePackEntry.family])。 */
    fun supports(family: String): Boolean

    /** 这台Device能不能跑(处理器架构)。 */
    fun abiSupported(): Boolean

    /** 加载一个Installed", "已校验的Package;Error抛 [OnDeviceSttException]。可能很慢,在Background线程调。 */
    fun load(pack: InstalledVoicePack, options: EngineOptions): OnDeviceSttEngine
}

/** 加载OK一个Model,常驻内存,直到 [close]。 */
interface OnDeviceSttEngine : AutoCloseable {
    /** 16 kHz 单声道 PCM 进", "Text出。[language] 是 ISO 639 Language部分,null 是Automatic检测。 */
    suspend fun transcribe(pcm: ShortArray, language: String?): String
}

data class EngineOptions(val threads: Int) {
    companion object {
        /** 线程数取 CPU 核数和 4 Medium较Small的那个。 */
        fun default() = EngineOptions(minOf(Runtime.getRuntime().availableProcessors(), 4))
    }
}

/** 清单里一个Package,加Up安装Location;Files按 role 取路径,不按Files名。 */
data class InstalledVoicePack(val entry: VoicePackEntry, val dir: File) {
    /** [role] 对应的Files;清单里这个PackageNone这个 role 时抛 [OnDeviceSttException.Kind.Missing]。 */
    fun file(role: String): File {
        val f = entry.files.firstOrNull { it.role == role }
            ?: throw OnDeviceSttException(OnDeviceSttException.Kind.Missing, "voice pack ${entry.id} has no '$role' file")
        return File(dir, f.name)
    }
}

/** 本机Speech input的Error,按 [kind] 分类,接入VoiceDirectory时再Use成 `VoiceModelError`。 */
class OnDeviceSttException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    /**
     * [Corrupt] 只用于Couldn\'t load(Files读不出", "Model建不起来),界面会让UserDownload again;
     * [Failed] 是Model已经加载OK", "这一次解码出了意外,Download again没用,只让UserRetry。
     */
    enum class Kind { Missing, Corrupt, OutOfMemory, Timeout, Unsupported, Failed }
}

/** 后端注册表:构造时传入列表,TestUse成假的。 */
class OnDeviceBackends(private val backends: List<OnDeviceSttBackend> = listOf(SherpaOnnxBackend())) {
    fun find(id: String): OnDeviceSttBackend? = backends.firstOrNull { it.id == id }

    /** 有这个后端", "而且它认这种Model;清单解析时用它筛掉CurrentVersions跑不了的Package。 */
    fun supports(backend: String, family: String): Boolean = find(backend)?.supports(family) == true
}
