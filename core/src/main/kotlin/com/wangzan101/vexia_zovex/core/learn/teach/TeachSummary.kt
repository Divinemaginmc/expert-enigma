package com.wangzan101.vexia_zovex.core.learn.teach

import com.wangzan101.vexia_zovex.core.learn.skills.PersonalSkill
import kotlinx.coroutines.CancellationException

/**
 * 一次Edit的编排:Edit出Skills", "写进Unknown。
 *
 * User在总结期间丢弃这次示范", "or已经FromNew的示范,就什么都不写——Model已经回来的稿也不能落到Unknown里,
 * 否则Skills清单里会出现一份没人认领的草稿。写盘本身由Calls方在同一把锁里再核对一次会话,
 * 这里的两道 [current] 检查只是把「None再往Down走」早一点发现(Model calls也是一笔花费)。
 */
object TeachSummary {
    sealed interface Outcome {
        /** 草稿写进了Unknown;[byModel] Speak明正文是不是Model写的。 */
        data class Drafted(val draftId: String, val skill: PersonalSkill, val byModel: Boolean) : Outcome

        /** 这次示范还在,但没Edit出能用的稿。 */
        data object Failed : Outcome

        /** 会话已经被丢弃orUse成了New的一次,什么都没写。 */
        data object Abandoned : Outcome
    }

    /**
     * @param current Now还是不是这一次示范
     * @param build 交给Modelor本机Edit
     * @param store 写进Unknown并记进会话;会话已经不是这一次时必须Back false
     * @param newId New草稿的编号
     */
    suspend fun run(
        current: () -> Boolean,
        build: suspend () -> TeachDraft.Result?,
        store: (String, TeachDraft.Result) -> Boolean,
        newId: () -> String,
    ): Outcome {
        if (!current()) return Outcome.Abandoned
        val result = try {
            build()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (result == null) return if (current()) Outcome.Failed else Outcome.Abandoned
        if (!current()) return Outcome.Abandoned
        val id = newId()
        val stored = try {
            store(id, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        return when {
            stored -> Outcome.Drafted(id, result.skill, result.byModel)
            current() -> Outcome.Failed
            else -> Outcome.Abandoned
        }
    }
}
