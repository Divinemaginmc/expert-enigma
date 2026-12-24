package com.wangzan101.vexia_zovex.cap.phone.a11y

import com.wangzan101.vexia_zovex.cap.phone.shell.ShellService
import com.wangzan101.vexia_zovex.core.screen.uistate.AppCopies
import com.wangzan101.vexia_zovex.core.screen.uistate.AppCopy
import com.wangzan101.vexia_zovex.core.screen.uistate.AppProfiles
import com.wangzan101.vexia_zovex.core.screen.uistate.UserProfile
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell

/** 问Built-in helper:能Open的另一份 App(装在分身", "工作资料一类的另一份User里)。 */
internal object AppCopyReader {
    /** Vexia Zovex 所在的User:本来那份 App 在这里;别的User里的是另一份。 */
    val myUser: Int get() = android.os.Process.myUid() / 100_000 // UserHandle.PER_USER_RANGE

    /**
     * Built-in helper判哪几份User能用(规则见 [AppCopies]),再查那几份User里装了什么,和CurrentUser能Open的 [apps] 对Up;
     * Name取 `pm list users` 里系统给的(随系统Language)。问不到为 null,None另一份为空。
     */
    fun read(shell: IVexiaZovexShell, apps: List<Pair<String, String>>): List<AppCopy>? {
        val ids = shell.appCopyUsers()?.getIntArray(ShellService.KEY_COPY_USERS) ?: return null
        if (ids.isEmpty()) return emptyList()
        val names = AppProfiles.parseUsers(shell.listUsers().orEmpty()).associate { it.id to it.name }
        val packages = ids.associateWith { AppProfiles.parsePackages(shell.listPackages(it) ?: return null) }
        return AppCopies.copies(apps, ids.map { UserProfile(it, names[it].orEmpty(), running = true) }, packages)
    }
}
