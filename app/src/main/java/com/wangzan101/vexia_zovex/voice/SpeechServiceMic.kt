package com.wangzan101.vexia_zovex.voice

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.provider.Settings

/** 一个Speech inputServer所在的Apply有None录音Permissions。它和 Vexia Zovex 是两个Apply,各有各的Permissions。 */
enum class ServiceMic {
    /** 申请了,也给了。 */
    Granted,
    /** 申请了,没给:它录不了音。 */
    Missing,
    /** 没申请录音Permissions(可能靠别的办法拿Audio):不DownConclusion。 */
    NotRequested,
    /** 查不到(这个Apply看不见", "查询Error)。 */
    Unknown,
}

/** 缺录音Permissions的那个Speech inputServer:[packageName] 给「Set up」用,[label] 是系统里它的Name,给人看。 */
data class SpeechServiceTarget(val packageName: String, val label: String)

/**
 * Speech inputServerSpeak「NonePermissions」时,分清缺Permissions的是谁。Vexia Zovex 的录音Permissions给了,Speech inputServer(另一个Apply)自己的没给,它照样录不了音——
 * 这时让User去 Vexia Zovex 的Permissions页是指错了地方。
 *
 * 只在三样都确Scheduled才Speak是Speech inputServer缺Permissions:Vexia Zovex 自己有录音Permissions;这次用的是哪个Server认得出来;那个Apply申请了录音Permissions却没拿到。
 * 有一样不Confirm就不Down这个Conclusion,照原来的Speak法。只查询,不替别的Apply申请or授予Permissions。
 */
object SpeechServiceMic {
    /** 系统Settings里「Default的Speech inputServer」的键:None公开的常量,系统AllowApply读它。 */
    private const val DEFAULT_SERVICE = "voice_recognition_service"
    private const val LABEL_MAX = 40

    /** 从一个Apply申请的Permissions和各自的Mark里读出录音Permissions的情况。 */
    fun of(requested: Array<String>?, flags: IntArray?): ServiceMic {
        val i = requested?.indexOf(Manifest.permission.RECORD_AUDIO) ?: -1
        if (i < 0) return ServiceMic.NotRequested
        val flag = flags?.getOrNull(i) ?: return ServiceMic.Unknown
        return if (flag and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) ServiceMic.Granted else ServiceMic.Missing
    }

    /**
     * 这次Speech input用的是哪个Apply的Server。点名的就是它([namedPackage]);没点名的是系统设的DefaultSpeech inputServer([defaultPackage],
     * 没设", "读不出来为 null);本机Speech input([onDevice])用的是系统内部指定的Server,从外面看不出是哪个。认不出来为 null,不拿登记的第一个去猜。
     */
    fun used(namedPackage: String?, onDevice: Boolean, defaultPackage: () -> String?): String? =
        if (onDevice) null else namedPackage ?: defaultPackage()

    /** 认定是Speech inputServer缺录音Permissions时给出它;有一样不Confirm为 null(见类注释)。 */
    fun missing(selfGranted: Boolean, servicePackage: String?, state: (String) -> ServiceMic, label: (String) -> String): SpeechServiceTarget? {
        if (!selfGranted || servicePackage.isNullOrBlank()) return null
        if (state(servicePackage) != ServiceMic.Missing) return null
        return SpeechServiceTarget(servicePackage, label(servicePackage))
    }

    /** [missing] 接Up系统:[namedPackage]", "[onDevice] 是这一次Speech input实际用的入口。 */
    fun missing(context: Context, namedPackage: String?, onDevice: Boolean): SpeechServiceTarget? = missing(
        selfGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        servicePackage = used(namedPackage, onDevice) { defaultService(context)?.packageName },
        state = { state(context, it) },
        label = { label(context, it) },
    )

    /** 系统设的DefaultSpeech inputServer;没设", "读不出来为 null。 */
    fun defaultService(context: Context): ComponentName? = try {
        Settings.Secure.getString(context.contentResolver, DEFAULT_SERVICE)?.takeIf { it.isNotBlank() }?.let(ComponentName::unflattenFromString)
            // Vexia Zovex 是Default数字助理时Default的是它自己的占位Server:这次实际用的是点名的别家,认不出来就不DownConclusion
            ?.takeIf { it.packageName != context.packageName }
    } catch (_: Exception) {
        null
    }

    fun state(context: Context, packageName: String): ServiceMic = try {
        val info = context.packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
        of(info.requestedPermissions, info.requestedPermissionsFlags)
    } catch (_: Exception) {
        ServiceMic.Unknown
    }

    /** 系统里这个Apply的Name(别的Apply自己起的,只当普通TextShow,截短);取不到用Package名。 */
    fun label(context: Context, packageName: String): String = try {
        val pm = context.packageManager
        clean(pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()).ifEmpty { packageName }
    } catch (_: Exception) {
        packageName
    }

    internal fun clean(label: String): String = label.replace(Regex("\\s+"), " ").trim().take(LABEL_MAX)
}
