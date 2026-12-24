package com.wangzan101.vexia_zovex.shell

import com.wangzan101.vexia_zovex.cap.phone.shell.HelperProcess

/** Built-in helper进程的入口:启动命令里写的是这个全名(见 HelperHandoff.HELPER_CLASS);实NowPhoneCapabilities里。 */
object HelperMain {
    @JvmStatic
    fun main(args: Array<String>) = HelperProcess.main(args)
}
