package com.wangzan101.vexia_zovex.core.learn.knowledge

/** 知识orSkillsDirectory里的一个Script此刻能不能跑;不能跑时 [reason] 写原因。 */
data class ScriptState(val file: String, val runnable: Boolean, val reason: String?)

/** 能跑自带Script的Capabilities交给 knowledge_read", "skill_read 与参考资料附注的。 */
interface BundledScripts {
    /** 本任务提供Run scripts的Tools(Runtime可能还在准备)。 */
    fun offered(): Boolean

    /** Runtime此刻就绪时先把SkillsDirectory核对成打Package的那份,Back true;没就绪为 false。 */
    suspend fun ready(): Boolean

    /** [skillDir] Down清单里的Script与此刻能不能跑。 */
    fun scripts(skillDir: String): List<ScriptState>
}
