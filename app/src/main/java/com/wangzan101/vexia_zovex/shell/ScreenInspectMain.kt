package com.wangzan101.vexia_zovex.shell

import androidx.annotation.Keep
import com.wangzan101.vexia_zovex.cap.phone.shell.ScreenInspect

/**
 * Read onlyReading the screen的入口:Computer端 CLI(`vexia_zovex screen`)的命令里写的是这个全名,不随内部重构Rename chat;实NowPhoneCapabilities里。
 * `CLASSPATH=<base.apk> app_process /system/bin com.wangzan101.vexia_zovex.shell.ScreenInspectMain`
 */
@Keep
object ScreenInspectMain {
    @JvmStatic
    fun main(args: Array<String>) = ScreenInspect.main(args)
}
