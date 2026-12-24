package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import com.wangzan101.vexia_zovex.core.screen.uistate.AppWait
import com.wangzan101.vexia_zovex.core.screen.uistate.LaunchChooser
import com.wangzan101.vexia_zovex.cap.phone.shell.ShellService
import com.wangzan101.vexia_zovex.media.ShareableFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Open app / Share / 链接:启动到Virtual display,等它到前台,认系统问Open哪一个的Choose框。
 * 共享 [AndroidScreen] 的字段与方法经 [screen] 后向Quoted访问。
 */
internal class AppOpening(private val screen: AndroidScreen) {

    suspend fun openApp(packageName: String, cold: Boolean): ActionResult = open(packageName, null, cold)

    /**
     * Open装在另一份User [userId] 里的那份(Calls方先按 [appCopies] 核对过):Built-in helper启动前再按同一规则核一次那份User能不能用,
     * 不能用为 copy_not_found;占用", "冷启动都只看这一份。[userId] 就是 Vexia Zovex 自己的User时等于 [openApp]。
     */
    suspend fun openAppCopy(packageName: String, userId: Int, cold: Boolean): ActionResult =
        open(packageName, userId.takeIf { it != AndroidScreen.myUser }, cold)

    /**
     * 等别的任务放开 [packageName](ModelOpen它时要了等):放开指别的屏Up已经None它", "占用登记里也None别的任务占着。
     * 只在并行任务时有意义,否则None别的任务和它争。
     */
    suspend fun awaitAppFree(packageName: String, userId: Int?, timeoutMs: Long): AppWait {
        if (!screen.checkOtherTasks) return AppWait.Unsupported
        val user = userId?.takeIf { it != AndroidScreen.myUser }
        return screen.awaitApp(packageName, user, timeoutMs) {
            withContext(Dispatchers.IO) { !onOtherDisplay(packageName, user) && screen.appFree(packageName, user) }
        }
    }

    /** 这个Package([user] 那份)此刻开在 Vexia Zovex 的另一块屏Up(别的任务手里)。 */
    internal fun onOtherDisplay(packageName: String, user: Int?): Boolean {
        val other = runCatching { if (user == null) screen.shell.displayOfPackage(packageName) else screen.shell.displayOfPackageInUser(packageName, user) }.getOrDefault(-1)
        return other >= 0 && other != screen.display.current?.displayId
    }

    /** [openApp] / [openAppCopy] 的共同部分;[user] 为空是本来那份。 */
    internal suspend fun open(packageName: String, user: Int?, cold: Boolean): ActionResult = withContext(Dispatchers.IO) {
        // 同一个 App 不能同时在两块屏Up:系统会把整个任务挪过来,等于从另一个任务手里抢走它。装了两份的,两份各算各的
        if (screen.checkOtherTasks) {
            if (onOtherDisplay(packageName, user)) return@withContext AndroidScreen.IN_USE_BY_OTHER
            if (!(if (user == null) screen.reserve(packageName) else screen.reserveCopy(packageName, user))) return@withContext AndroidScreen.IN_USE_BY_OTHER
        }
        // Open前最Up面的窗口:之后冒出来的才可能是这次Open引起的Choose框(Up次没选", "又Open一次时还是同一个Choose框)
        val before = if (screen.hasDisplay) screen.topWindowPackage().takeIf { it != screen.chooserPackage } else null
        val id = screen.display.get().displayId
        // 画面New鲜度从这次启动From算:之后的Screenshot", "认字只认这之后到的帧(见 FrameFreshness)
        val startedAt = System.nanoTime()
        screen.beforeOpen(packageName, user)
        fun launch(): Int {
            screen.markEventClock()
            return when {
                user != null -> screen.shell.startAppInUser(id, packageName, user, cold)
                cold -> screen.shell.restartApp(id, packageName)
                else -> screen.shell.startApp(id, packageName)
            }
        }
        var code = launch()
        val retryUntil = SystemClock.uptimeMillis() + AndroidScreen.IN_USE_RETRY_MS
        while (code == ShellService.START_IN_USE_ON_MAIN && SystemClock.uptimeMillis() < retryUntil) {
            delay(AndroidScreen.IN_USE_POLL_MS)
            code = launch()
        }
        if (code != ShellService.START_OK && code != ShellService.START_OK_COLD_IGNORED) screen.notOpened(packageName, user)
        when (code) {
            ShellService.START_OK, ShellService.START_OK_COLD_IGNORED -> Unit
            ShellService.START_IN_USE_ON_MAIN -> return@withContext ActionResult.Failed("app_in_use_by_user")
            ShellService.START_IN_USE_BY_OTHER -> return@withContext AndroidScreen.IN_USE_BY_OTHER
            ShellService.START_NOT_FOUND -> return@withContext ActionResult.Failed("app_not_found")
            ShellService.START_USER_NOT_ALLOWED -> return@withContext ActionResult.Failed(AndroidScreen.COPY_NOT_FOUND)
            else -> return@withContext ActionResult.Failed("launch_failed")
        }
        // 同一个 App 只是回到已有静态页时可能不会来New帧,旧帧仍就是Current画面;冷启动", "另一份UserorUse App 必须等New帧。
        val needsNewFrame = cold || user != null || before != packageName
        awaitOpened(packageName, before, hint = if (code == ShellService.START_OK_COLD_IGNORED) AndroidScreen.HINT_COLD_IGNORED else null, user = user,
            launchedAt = if (needsNewFrame) startedAt else 0L)
    }

    /**
     * 把TextShare给 [packageName]:和 [openApp] 一样第一次Time taken才建屏", "User正在主屏用它时不Open,Open后同样等它到前台", "
     * 认系统问Open哪一个。这个 App 不收TextShare为 cannot_share。只OpenShare页,发不发由Model在那一页Up点。
     */
    suspend fun shareText(packageName: String, text: String): ActionResult = withContext(Dispatchers.IO) {
        if (screen.checkOtherTasks) {
            val other = runCatching { screen.shell.displayOfPackage(packageName) }.getOrDefault(-1)
            if (other >= 0 && other != screen.display.current?.displayId) return@withContext AndroidScreen.IN_USE_BY_OTHER
            if (!screen.reserve(packageName)) return@withContext AndroidScreen.IN_USE_BY_OTHER
        }
        val before = if (screen.hasDisplay) screen.topWindowPackage().takeIf { it != screen.chooserPackage } else null
        val id = screen.display.get().displayId
        val startedAt = System.nanoTime()
        screen.beforeOpen(packageName, null)
        screen.markEventClock()
        val code = runCatching { screen.shell.startShare(id, packageName, text) }.getOrDefault(ShellService.START_ERROR)
        if (code != ShellService.START_OK) screen.notOpened(packageName, null)
        when (code) {
            ShellService.START_OK -> Unit
            ShellService.START_IN_USE_ON_MAIN -> return@withContext ActionResult.Failed("app_in_use_by_user")
            ShellService.START_IN_USE_BY_OTHER -> return@withContext AndroidScreen.IN_USE_BY_OTHER
            ShellService.START_UNRESOLVED -> return@withContext ActionResult.Failed("cannot_share")
            else -> return@withContext ActionResult.Failed("launch_failed")
        }
        awaitOpened(packageName, before, hint = null, sharing = true, launchedAt = startedAt)
    }

    val canShareAudio: Boolean get() = screen.shareAudioFile != null
    val canShareImage: Boolean get() = screen.shareImageFile != null
    val canShareVideo: Boolean get() = screen.shareVideoFile != null

    /** 把Audio交给目标 App,流程见 [shareFile];Audio先由 [AndroidScreen.shareAudioFile] 变成 content URI。 */
    suspend fun shareAudio(packageName: String, path: String, text: String?): ActionResult =
        shareFile(screen.shareAudioFile, packageName, path, text)

    /** 和 [shareAudio] 相同,只是把Images交给目标 App。 */
    suspend fun shareImage(packageName: String, path: String, text: String?): ActionResult =
        shareFile(screen.shareImageFile, packageName, path, text)

    /** 和 [shareAudio] 相同,只是把Video交给目标 App。 */
    suspend fun shareVideo(packageName: String, path: String, text: String?): ActionResult =
        shareFile(screen.shareVideoFile, packageName, path, text)

    /** 和 [shareText] 相同的Open/占用/Wait流程;Files先由 [resolve] 变成 content URI(None这项Capabilities为 null)。只OpenShare页,不Send。 */
    private suspend fun shareFile(
        resolve: (suspend (path: String) -> ShareableFile?)?,
        packageName: String,
        path: String,
        text: String?,
    ): ActionResult = withContext(Dispatchers.IO) {
        val share = resolve?.invoke(path) ?: return@withContext ActionResult.Failed("unsupported")
        if (screen.checkOtherTasks) {
            val other = runCatching { screen.shell.displayOfPackage(packageName) }.getOrDefault(-1)
            if (other >= 0 && other != screen.display.current?.displayId) return@withContext AndroidScreen.IN_USE_BY_OTHER
            if (!screen.reserve(packageName)) return@withContext AndroidScreen.IN_USE_BY_OTHER
        }
        val before = if (screen.hasDisplay) screen.topWindowPackage().takeIf { it != screen.chooserPackage } else null
        val id = screen.display.get().displayId
        val startedAt = System.nanoTime()
        screen.beforeOpen(packageName, null)
        screen.markEventClock()
        val code = runCatching { screen.shell.startShareFile(id, packageName, share.uri.toString(), share.mime, text.orEmpty()) }
            .getOrDefault(ShellService.START_ERROR)
        if (code != ShellService.START_OK) screen.notOpened(packageName, null)
        when (code) {
            ShellService.START_OK -> Unit
            ShellService.START_IN_USE_ON_MAIN -> return@withContext ActionResult.Failed("app_in_use_by_user")
            ShellService.START_IN_USE_BY_OTHER -> return@withContext AndroidScreen.IN_USE_BY_OTHER
            ShellService.START_UNRESOLVED -> return@withContext ActionResult.Failed("cannot_share")
            else -> return@withContext ActionResult.Failed("launch_failed")
        }
        awaitOpened(packageName, before, hint = null, sharing = true, launchedAt = startedAt)
    }

    /**
     * 在 Vexia Zovex 的屏UpOpen Vexia Zovex 的Compatibility self-check页([intent] 指明组件;只给Compatibility self-check用)。那一页只对 shell 这一级的Calls方开放,
     * 交给Built-in helper以 shell 身份直接启动到这块屏(助手只认这一个组件);shell 启动不受Background启动页面的限制,Vexia Zovex 在不在前台都一样。
     * 之后和 [openApp] 一样等它到 Vexia Zovex 屏的最Up面;第一次Time taken建屏。
     */
    suspend fun openOwnPage(intent: Intent): ActionResult = withContext(Dispatchers.IO) {
        val before = if (screen.hasDisplay) screen.topWindowPackage().takeIf { it != screen.chooserPackage } else null
        val id = screen.display.get().displayId
        val startedAt = System.nanoTime()
        screen.markEventClock()
        when (runCatching { screen.shell.startSystemAction(id, intent, null) }.getOrDefault(ShellService.START_ERROR)) {
            ShellService.START_OK -> Unit
            ShellService.START_INVALID_LINK -> return@withContext ActionResult.Failed("own_page_not_allowed")
            else -> return@withContext ActionResult.Failed("launch_failed")
        }
        awaitOpened(screen.a11y.packageName, before, hint = null, launchedAt = if (before != screen.a11y.packageName) startedAt else 0L)
    }

    /**
     * 启动Send之后:等 [packageName] 到 Vexia Zovex 屏的最Up面,or系统先问Open哪一个([before] 是启动前最Up面的窗口所在的Package)。
     * [sharing]:这次是Share(App 有几个收Share的页面时系统问用哪一个,选项里不一定有 App 名):最Up面Use成了系统Package的窗口也算在问。
     */
    internal suspend fun awaitOpened(
        packageName: String, before: String?, hint: String?, sharing: Boolean = false, user: Int? = null, launchedAt: Long = 0L,
    ): ActionResult {
        val beforeTree = screen.treeHash()
        screen.targetPackage = packageName
        screen.chooserPackage = null
        screen.requestedUser = user
        // 从Wait窗口到顶起就保护所有Back路径(Package括系统Choose器),不是只有Last的OK路径才拦旧帧。
        // 同 App 静态页可以不另等New帧,但不能借此清掉Up一次尚未由New帧解除的保护。
        if (launchedAt > 0) screen.frameGuardSince = launchedAt
        // 只有确实还在原来的页面,Error后才能Resume用原来的静态帧;已经切走orUse页时仍须等New帧。
        fun clearGuardIfUnchanged() {
            val now = screen.foregroundTaskPackage() ?: ScreenReader.topPackage(screen.windows())
            if (now == before && screen.treeHash() == beforeTree) screen.frameGuardSince = null
        }
        // Open了:Vexia Zovex 屏Up最Up面的任务是它(问不到任务时退回看None障碍读到的最Up面的窗口);指定了哪一份时还得是那份User的任务
        fun launched(): Boolean = (screen.foregroundTaskPackage()?.let { it == packageName } ?: (ScreenReader.topPackage(screen.windows()) == packageName)) &&
            (user == null || screen.userOf(runCatching { screen.shell.topTaskId(screen.displayId) }.getOrDefault(-1)).let { it < 0 || it == user })
        fun picker(): String? = if (sharing) screen.systemPickerOf(packageName, before) else null
        val deadline = SystemClock.uptimeMillis() + AndroidScreen.LAUNCH_WAIT_MS
        // 系统先问Open哪一个时 App 不会自己到前台:看到Choose框就不再干等
        while (!launched() && screen.chooserOf(packageName, before) == null && picker() == null && SystemClock.uptimeMillis() < deadline) delay(AndroidScreen.POLL_MS)
        screen.settleOpened()
        val onTop = launched()
        val task = if (onTop) screen.shell.topTaskId(screen.displayId) else -1
        screen._target.value = AndroidScreen.TargetApp(packageName, task, if (task >= 0) screen.userOf(task) else user ?: -1)
        if (!onTop && user != null) {
            // 要的是另一份,系统却先问Open哪一个:自己逐个点选项,认开出来的是哪一份,不交给Model猜
            if (chooserTargets(packageName, before) != null) return resolveCopyChooser(packageName, user, before, hint)
                .also { if (it is ActionResult.Failed) clearGuardIfUnchanged() }
            // 直接开出来的是这个 App 的别的那份:照实Error,不当成要的那份
            if (screen.foregroundTaskPackage() == packageName) return copyNotOpened(user, screen.userOf(runCatching { screen.shell.topTaskId(screen.displayId) }.getOrDefault(-1)))
                .also { clearGuardIfUnchanged() }
        }
        // 系统在问Open哪一个(App 装了两份等):算Open了,等Model选;选完 App 到了前台,之后的动作照常认它是目标。
        // App 已在最Up面时盖着的系统窗口(Permissions框)不算
        if (!onTop) screen.chooserOf(packageName, before)?.let { first ->
            // 第一次碰到时才去问装了几份,OK标出哪个是另一份
            if (screen.profiles == null) screen.otherProfiles()
            val choice = screen.chooserOf(packageName, before) ?: first
            screen.chooserPackage = choice.packageName
            return screen.ok().copy(chooser = choice, appSwitched = null, switchedByTarget = false)
        }
        // Share时系统问用这个 App 的哪个Share页:同样算Open了,等Model选
        if (!onTop) picker()?.let { pkg ->
            screen.chooserPackage = pkg
            return screen.ok(hint = AndroidScreen.HINT_SHARE_PICKER).copy(appSwitched = null, switchedByTarget = false)
        }
        // 没Open就照实Speak,并Speak清此刻最Up面的是什么,不报OK
        if (!onTop) {
            clearGuardIfUnchanged()
            val now = screen.foregroundTaskPackage() ?: ScreenReader.topPackage(screen.windows())
            // 要的是另一份,最Up面却是这个 App 的别的那份
            val copy = if (user != null && now == packageName) " (a different copy of the app)" else " "
            return ActionResult.Failed("app_not_in_front", hint = now?.let { "In the foreground now: $it$copy." } ?: "Nothing came to the foreground.")
        }
        // 树稳定只是窗口到了顶,画面可能还没合成:等这次启动之后的第一帧;等不到就持续拦住旧帧,
        // 不把Up一屏留在缓冲里的残影当这次Open的画面交给Model(issue #253)
        if (launchedAt > 0) screen.awaitFrameAfter(launchedAt)
        // Open了,但另一个Package的窗口盖在Up面(Permissions弹窗", "AccountChoose器):照实Speak是谁,仍算Open了
        val cover = ScreenReader.topPackage(screen.windows())?.takeIf { it != packageName }
        return screen.ok(hint = hint).let { if (cover != null) it.copy(coveredBy = cover, appSwitched = null, switchedByTarget = false) else it }
    }

    /**
     * 要的是另一份User [user] 里的那份,系统却在 Vexia Zovex 屏Up问Open哪一个(选项可能Name一模一样,看不出哪个是哪份):
     * 逐个点选项,等开出来,读最Up面任务所属的User;是要的那份就算Open。不是就按一次Back让它退到Background(那可能是User手Up那份的任务,
     * 不Until它),再Open一次", "点Next match。都试过还不是,照实Error copy_not_opened,Speak开出来的是哪一份;不把错的那份当OK。
     */
    internal suspend fun resolveCopyChooser(packageName: String, user: Int, before: String?, hint: String?): ActionResult {
        fun topTask() = runCatching { screen.shell.topTaskId(screen.displayId) }.getOrDefault(-1)
        suspend fun opened(): ActionResult? {
            if (screen.foregroundTaskPackage() != packageName) return null
            val task = topTask()
            if (screen.userOf(task) != user) return null
            screen._target.value = AndroidScreen.TargetApp(packageName, task, user)
            return screen.ok(hint = hint)
        }
        var tried = 0
        var shown: Int? = null
        while (true) {
            val targets = chooserTargets(packageName, before) ?: break
            if (tried >= targets.size) break
            val (x, y) = targets[tried++]
            screen.markEventClock()
            if (!runCatching { screen.shell.injectTap(screen.displayId, x, y) }.getOrDefault(false)) break
            val deadline = SystemClock.uptimeMillis() + AndroidScreen.LAUNCH_WAIT_MS
            while (screen.foregroundTaskPackage() != packageName && SystemClock.uptimeMillis() < deadline) delay(AndroidScreen.POLL_MS)
            screen.settleOpened()
            if (screen.foregroundTaskPackage() != packageName) break
            opened()?.let { return it }
            shown = screen.userOf(topTask())
            Log.i(AndroidScreen.TAG, "chooser option $tried opened user $shown, not the requested $user")
            screen.injectKey(KeyEvent.KEYCODE_BACK)
            screen.settleOpened()
            if (tried >= targets.size) break
            if (runCatching { screen.shell.startAppInUser(screen.displayId, packageName, user, false) }.getOrDefault(ShellService.START_ERROR) != ShellService.START_OK) break
            val until = SystemClock.uptimeMillis() + AndroidScreen.LAUNCH_WAIT_MS
            while (chooserTargets(packageName, before) == null && SystemClock.uptimeMillis() < until) {
                // 这一次直接开出了要的那份
                opened()?.let { return it }
                delay(AndroidScreen.POLL_MS)
            }
        }
        return copyNotOpened(user, shown)
    }

    /** 要的那份 [user] 没Open;[shown] 是开出来的那份所属的User(没开出来or读不到为 null / 负数)。 */
    internal fun copyNotOpened(user: Int, shown: Int?): ActionResult.Failed {
        val what = when {
            shown == null || shown < 0 -> "Nothing from the app came to the front."
            shown == AndroidScreen.myUser -> "The main app opened instead (user $shown)."
            else -> "The copy in user $shown opened instead."
        }
        return ActionResult.Failed(AndroidScreen.COPY_NOT_OPENED, "$what Requested: the copy in user $user.")
    }

    /** 系统在 Vexia Zovex 屏Up问Open哪一个时,那几个选项的Medium心点(屏Up像素,先后同选项);不是在问为 null。认法同 [chooserOf]。 */
    internal fun chooserTargets(packageName: String, before: String?): List<Pair<Int, Int>>? {
        val w = ScreenReader.contentWindows(screen.windows()).firstOrNull { it.root != null } ?: return null
        val pkg = w.root?.packageName?.toString() ?: return null
        if (pkg == packageName || pkg == before || !screen.isSystemPackage(pkg)) return null
        val label = screen.appLabel(packageName) ?: return null
        val entries = ScreenReader.read(listOf(w), screen.screenWidth, screen.screenHeight).entries
        val picked = LaunchChooser.optionIndices(label, entries.map { it.element }) ?: return null
        return picked.map { i -> android.graphics.Rect().also(entries[i].node::getBoundsInScreen).let { it.centerX() to it.centerY() } }
    }
}
