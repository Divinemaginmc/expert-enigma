package com.wangzan101.vexia_zovex.calls.persona

import android.content.Context
import android.util.Log
import com.wangzan101.vexia_zovex.BuildConfig
import com.wangzan101.vexia_zovex.calls.CallScenes
import com.wangzan101.vexia_zovex.calls.CallTaskBrief
import com.wangzan101.vexia_zovex.core.model.Author
import com.wangzan101.vexia_zovex.core.model.Message
import com.wangzan101.vexia_zovex.core.model.Part
import com.wangzan101.vexia_zovex.core.model.Role
import com.wangzan101.vexia_zovex.core.model.decision.DecisionPolicy
import com.wangzan101.vexia_zovex.frontdesk.deskModel
import com.wangzan101.vexia_zovex.frontdesk.phoneEffortCap
import com.wangzan101.vexia_zovex.settings.DecisionSettings
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 把人设Phone的预备台词接到This phone的ModelUp。 */
internal object PersonaCalls {
    /**
     * 外拨带任务的Standard通话用的计划器:写台词用Phone的思考Model(档位同Phone),选句用决策Server。
     * 决策Server没配or思考Model建不出来时为 null,Phone照常现Think。
     */
    fun planner(context: Context, cfg: CallPersonaConfig, brief: CallTaskBrief): CallPlanner? {
        val app = context.applicationContext
        val decision = runCatching { DecisionSettings.get(app).createModel() }.getOrNull() ?: return null
        val model = runCatching { deskModel(app, effortCap = phoneEffortCap) }.getOrNull() ?: return null
        return CallPlanner(
            cfg = cfg,
            task = PersonaPrompt.task(brief),
            commonAsks = brief.sceneKind?.let(CallScenes::commonAsksZh),
            chat = { system, user ->
                model.complete(system, listOf(Message(Role.User, listOf(Part.Text(user)), Author.User)), emptyList())
                    .parts.filterIsInstance<Part.Text>().joinToString(" ") { it.text }
            },
            decide = { state, intro, options ->
                val choice = decision.choose(buildJsonObject { state.forEach { (k, v) -> put(k, v) } }, intro, options, null)
                choice.choice to choice.probability
            },
            threshold = DecisionPolicy.MIN_PROBABILITY,
            log = { if (BuildConfig.DEBUG) Log.d("VexiaZovexPersona", it) },
        )
    }
}
