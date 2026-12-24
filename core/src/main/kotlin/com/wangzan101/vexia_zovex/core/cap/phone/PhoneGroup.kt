package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.screen.uistate.ScreenFamily
import com.wangzan101.vexia_zovex.core.screen.uistate.tools.ScreenTool
import com.wangzan101.vexia_zovex.core.tool.AgentTool

/** PhoneCapabilities的 id,也是Phone那一套ToolsName的前缀。 */
const val PHONE = "phone"

/** PhoneReading the screen的 snapshotId 以它开头(Port的随机编号与稳定编号都是),看编号就知道是Phone的。 */
const val PHONE_SNAPSHOT_PREFIX = "p"

/** Phone那一套屏幕Tools:经验路线只记PhoneUp的How-tos。 */
internal val PHONE_FAMILY = ScreenFamily(PHONE, snapshotPrefix = PHONE_SNAPSHOT_PREFIX, routable = true, sandboxCallable = true, ownPrompts = setOf("observe", "back", "scroll", "type_text", "clear_text"))

/** Phone专属的Tools。 */
internal interface PhoneTool : AgentTool {
    override val capability: String get() = PHONE
    override val sandboxCallable: Boolean get() = true
}

/**
 * Phone一组:那一套屏幕Tools(Reading the screen", "View image", "点", "滑", "Input", "Press key", "诊断屏幕),再加列出", "Open app 与链接,
 * 标出任务Until时 App 留着还是关掉,经系统StandardAPI typeSet alarm", "计时器", "日程,和转滚轮。按发给Model的顺序。
 */
internal object PhoneGroup {
    val tools: List<AgentTool> = ScreenTool.of(PHONE_FAMILY) + listOf(
        PhoneQuery, PhoneFind, PhoneExtract, PhoneCollect, PhoneWait, PhoneEventTool,
        PhoneDialog, PhoneGesture, SetWheel, PhoneRun, DoEach, PhoneCommand, ListApps, LaunchApp, TakeUserApp, PresentToUser, AppAfterTask, ShareText, ShareAudio, ShareImage, ShareVideo, OpenLink,
        SetAlarm, SetTimer, ShowAlarms, AddCalendarEvent, BulkAddCalendarEvents,
    )
}
