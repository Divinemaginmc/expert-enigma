package com.wangzan101.vexia_zovex.skills

import com.wangzan101.vexia_zovex.core.learn.skills.SkillFetch
import com.wangzan101.vexia_zovex.core.net.NetProxy
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Import skillsDownload用的那一份 [SkillFetch]:走Settings › Network proxy(和调Model同一套)。 */
object SkillSources {
    val fetch: SkillFetch by lazy {
        SkillFetch(NetProxy.shared.client(OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)))
    }
}
