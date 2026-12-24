package com.wangzan101.vexia_zovex.setup.ui

import android.content.Context
import com.wangzan101.vexia_zovex.settings.ui.models.edit

/** 首次Up手的三步。 */
enum class OnboardingStep { Welcome, Model, Phone }

/**
 * 首次Open时走哪几步(纯函数,便于Test)。和PhoneSteer一样按「看过None」判断,不每次都弹:
 * - 欢迎和Set up a model:None yetMain model", "也没在Up手流程里配过Model时才走。已经配过Model的(Package括老User)直接Skipped。
 * - Phone control:系统够New", "Phone control还没就绪", "Steer没看过时走。
 */
object Onboarding {
    data class Inputs(
        val hasMainModel: Boolean,
        val modelSetupDone: Boolean,
        /** 系统够New且Phone control还没就绪。 */
        val phoneNeeded: Boolean,
        val phoneGuideSeen: Boolean,
    )

    fun start(i: Inputs): OnboardingStep? = when {
        !i.hasMainModel && !i.modelSetupDone -> OnboardingStep.Welcome
        i.phoneNeeded && !i.phoneGuideSeen -> OnboardingStep.Phone
        else -> null
    }

    /** [step] 做完后的Next;None了为 null(进Conversations)。 */
    fun next(step: OnboardingStep, i: Inputs): OnboardingStep? = when (step) {
        OnboardingStep.Welcome -> OnboardingStep.Model
        OnboardingStep.Model -> if (i.phoneNeeded && !i.phoneGuideSeen) OnboardingStep.Phone else null
        OnboardingStep.Phone -> null
    }

    /** 底部分页点:三步里的第几步。 */
    fun dot(step: OnboardingStep): Int = step.ordinal
    const val DOTS = 3
}

/** Up手流程里「Set up a model」做完None;存在本机。 */
class OnboardingState(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun modelSetupDone(): Boolean = prefs.getBoolean(MODEL_DONE, false)

    fun markModelSetupDone() {
        prefs.edit().putBoolean(MODEL_DONE, true).apply()
    }

    private companion object {
        const val PREFS = "onboarding"
        const val MODEL_DONE = "model_setup_done"
    }
}
