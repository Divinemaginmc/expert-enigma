package com.wangzan101.vexia_zovex.skydive

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.wangzan101.vexia_zovex.cap.phone.skydive.SkydiveRecents
import com.wangzan101.vexia_zovex.cap.phone.skydive.SkydiveStage
import com.wangzan101.vexia_zovex.skydive.ui.HomeApp
import com.wangzan101.vexia_zovex.skydive.ui.HomeSearchRequest
import com.wangzan101.vexia_zovex.skydive.ui.SkydiveHome
import com.wangzan101.vexia_zovex.skydive.ui.loadLaunchableApps
import com.wangzan101.vexia_zovex.skydive.ui.nextHomeSearchRequest
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Realtime操控页那块Virtual displayUp的「桌面」:顶Previous matchSearch框", "一行Last used,Down面是PhoneUp能Open的All apps;点哪个就在这块屏UpOpen哪个。
 * 只由Built-in helper放到 Vexia Zovex 的Virtual displayUp(exported 是为了让 shell 身份的 am start 能启动它),不出NowRecent任务里。
 * 带 [SkydiveStage.EXTRA_SEARCH] Open时(Skydive 按了 Cmd+空格)直接把光标放进Search框。
 */
class SkydiveHomeActivity : ComponentActivity() {
    /** 每次要求进Search递增序号,界面据此Clear并重New聚焦Search框。 */
    private val searchRequest = mutableStateOf(HomeSearchRequest())
    private val apps = mutableStateOf<List<HomeApp>>(emptyList())
    private val recents = mutableStateOf<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 桌面页是这块屏的底:Back键不把它关掉,不然屏Up什么都None,Skydive 还以为停在桌面
        onBackPressedDispatcher.addCallback(this) {}
        if (savedInstanceState == null) noteSearch(intent)
        setContent {
            VexiaZovexTheme(dark = false) {
                SkydiveHome(
                    apps = apps.value,
                    recents = recents.value,
                    searchRequest = searchRequest.value,
                    onSearchReady = { token -> SkydiveStage.current?.onSearchReady(token) },
                    onOpen = ::open,
                )
            }
        }
        lifecycleScope.launch {
            loadLaunchableApps(applicationContext) { loaded -> apps.value = loaded }
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            recents.value = withContext(Dispatchers.IO) { SkydiveRecents.list(applicationContext) }
        }
    }

    /** 启动 App 要等一会儿,不能占着主线程:Press key注入在等这一Down处理完,等久了会被当成没按成。 */
    private fun open(pkg: String) {
        lifecycleScope.launch {
            val opened = withContext(Dispatchers.IO) { SkydiveStage.current?.openAppNow(pkg) == true }
            if (!opened) packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        noteSearch(intent)
    }

    private fun noteSearch(intent: Intent?) {
        val search = intent?.getBooleanExtra(SkydiveStage.EXTRA_SEARCH, false) == true
        val token = intent?.getIntExtra(SkydiveStage.EXTRA_SEARCH_ID, 0) ?: 0
        searchRequest.value = nextHomeSearchRequest(searchRequest.value, search, token)
    }
}
