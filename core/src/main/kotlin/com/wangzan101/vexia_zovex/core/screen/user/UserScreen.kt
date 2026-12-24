package com.wangzan101.vexia_zovex.core.screen.user

/** 屏Up的一行字:[x]/[y] 是它的Medium心,和点按同一套 0–999 坐标(LeftUp 0,0)。 */
data class ScreenLine(val text: String, val x: Int, val y: Int)

/**
 * User发来的「此刻的屏幕」:双击胶囊or卡片里的截屏按钮时,User主屏Up正看着的那一屏。
 * 和从Photos", "Files里挑的Images不是一回事:它Speak的是「我Now在看这个」,带着前台 App", "截Down的时刻和屏Up的字。
 * [packageName]/[appLabel] 是前台 App(读不到为 null);[blocked] 时页面不让Screenshot(防截屏),None画面,[lines] 也是空的;
 * [lines] 是屏Up的字(None障碍树里的,树不够Time taken补Up认出来的字),[fromOcr] 时其Medium有认出来的字。
 */
data class UserScreen(
    val id: String,
    val takenAt: Long,
    val packageName: String?,
    val appLabel: String?,
    val blocked: Boolean = false,
    val lines: List<ScreenLine> = emptyList(),
    val fromOcr: Boolean = false,
) {
    /** 怎么Nickname那个 App:有Name用Name,None用Package名。 */
    val app: String get() = appLabel?.takeIf(String::isNotBlank) ?: packageName ?: UNKNOWN_APP

    companion object {
        const val UNKNOWN_APP = "某个 App"
    }
}

/** 按编号取这个Conversations里User发来的屏幕:Speak明和Screenshot都可能已经不在(读不到Back null)。 */
interface UserScreenSource {
    suspend fun screen(id: String): UserScreen?

    /** 截Down的画面(JPEG or PNG);不让Screenshot的页面", "读不到时为 null。 */
    suspend fun image(id: String): ByteArray?
}

/** 截Down来", "还没Send去的一屏:画面([jpeg],不让Screenshot时为 null)和Speak明([screen],编号在存进Conversations时才定)。 */
class CapturedScreen(val jpeg: ByteArray?, val screen: UserScreen, val sourcePackages: Set<String> = setOfNotNull(screen.packageName))
