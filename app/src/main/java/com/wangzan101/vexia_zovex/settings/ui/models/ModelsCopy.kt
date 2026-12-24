package com.wangzan101.vexia_zovex.settings.ui.models

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.model.oauth.AccountSignInException
import com.wangzan101.vexia_zovex.core.model.oauth.AccountSignInFailure
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.i18n.trPlural
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.wangzan101.vexia_zovex.core.model.chatgpt.SignInFailure
import com.wangzan101.vexia_zovex.core.model.GroupStrategy
import com.wangzan101.vexia_zovex.core.model.ModelRole
import com.wangzan101.vexia_zovex.core.model.ListFailure
import com.wangzan101.vexia_zovex.core.model.ModelListResult
import com.wangzan101.vexia_zovex.settings.ModelOption
import com.wangzan101.vexia_zovex.settings.Provider
import com.wangzan101.vexia_zovex.settings.ProviderConfig
import com.wangzan101.vexia_zovex.settings.ProviderStore
import com.wangzan101.vexia_zovex.settings.RoleChoice
import com.wangzan101.vexia_zovex.settings.RoleChoices
import com.wangzan101.vexia_zovex.settings.VoiceChoice
import com.wangzan101.vexia_zovex.ui.theme.VexiaZovexIcons
import com.wangzan101.vexia_zovex.voice.SpeechChoice
import com.wangzan101.vexia_zovex.voice.SpeechOptions
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import com.wangzan101.vexia_zovex.chat.ui.Exchange

/** Model页(Roles", "Choose页", "ProvidersDetails", "AllModel)的Text(纯函数,便于Test)。三个Roles的Speak法全 App 只在这里。 */
object ModelsCopy {
    val TITLE: String get() = tr(R.string.settings_model)
    val LEAD: String get() = tr(R.string.models_lead)
    val ROLES: String get() = tr(R.string.models_roles)
    val PROVIDERS: String get() = tr(R.string.models_providers)
    val ADD_PROVIDER: String get() = tr(R.string.models_add_provider)
    val KEY_NOTE: String get() = tr(R.string.models_key_note)
    val UNSET: String get() = tr(R.string.settings_not_set)
    val MAIN_ADD_FIRST: String get() = tr(R.string.models_main_add_first)
    val MAIN_PICK: String get() = tr(R.string.models_main_pick)
    val SAME_AS_MAIN: String get() = tr(R.string.models_same_as_main)
    val MAIN_NOT_PICKED: String get() = tr(R.string.models_main_not_picked)
    val OFF: String get() = tr(R.string.models_off)
    val OFF_NOTE: String get() = tr(R.string.models_off_note)
    val VISION_SAME_NOTE: String get() = tr(R.string.models_vision_same_note)
    val LIGHT_SAME_NOTE: String get() = tr(R.string.models_light_same_note)
    val PICK_FROM: String get() = tr(R.string.models_pick_from)
    val FILTER_HINT: String get() = tr(R.string.models_filter_hint)
    val NO_MATCH: String get() = tr(R.string.models_no_match)
    val MODEL_NAME: String get() = tr(R.string.models_model_name)
    val USE: String get() = tr(R.string.models_use)
    val ROLE_EMPTY: String get() = tr(R.string.models_role_empty)
    val PICKER_NOTE: String get() = tr(R.string.models_picker_note)
    val LISTING: String get() = tr(R.string.models_listing)
    val CONNECTION: String get() = tr(R.string.models_connection)
    val STATUS: String get() = tr(R.string.models_status)
    val CONNECTED: String get() = tr(R.string.phone_connected)
    val LIST_FAILED: String get() = tr(R.string.models_list_failed)
    val KIND: String get() = tr(R.string.model_kind)
    val BASE_URL: String get() = tr(R.string.models_url)
    const val API_KEY = "API key"
    val CHANGE: String get() = tr(R.string.models_change)
    val CHANGE_KEY: String get() = tr(R.string.models_change_key)
    val SAVE: String get() = tr(R.string.save)
    val MODELS: String get() = tr(R.string.models_models)
    val MODELS_NOTE: String get() = tr(R.string.models_models_note)
    val NO_LIST_NOTE: String get() = tr(R.string.models_no_list_note)
    val UNTESTED_NOTE: String get() = tr(R.string.models_untested_note)
    val UNVERIFIED: String get() = tr(R.string.models_unverified)
    val RETEST: String get() = tr(R.string.models_retest)
    val SEES_IMAGES: String get() = tr(R.string.models_sees_images)

    // ---------- Model groups ----------

    val GROUPS: String get() = tr(R.string.models_groups)
    val NEW_GROUP: String get() = tr(R.string.models_group_new)
    val GROUP_NAME: String get() = tr(R.string.models_group_name)
    val GROUP_NAME_HINT: String get() = tr(R.string.models_group_name_hint)
    val GROUP_STRATEGY: String get() = tr(R.string.models_group_strategy)
    val GROUP_STICKY: String get() = tr(R.string.models_group_sticky)
    val GROUP_STICKY_NOTE: String get() = tr(R.string.models_group_sticky_note)
    val GROUP_MEMBERS: String get() = tr(R.string.models_group_members)
    val GROUP_NO_MEMBERS: String get() = tr(R.string.models_group_no_members)
    val GROUP_ALL_MEMBERS_ADDED: String get() = tr(R.string.models_group_all_members_added)
    val GROUP_UP: String get() = tr(R.string.models_group_up)
    val GROUP_DOWN: String get() = tr(R.string.models_group_down)
    val GROUP_REMOVE: String get() = tr(R.string.models_group_remove)
    val GROUP_CONTEXT: String get() = tr(R.string.models_group_member_context)
    val GROUP_ADD_MEMBER: String get() = tr(R.string.models_group_add_member)
    val GROUP_MAIN_NEEDS_TOOLS: String get() = tr(R.string.models_group_main_needs_tools)
    val GROUP_VISION_NEEDS_EYES: String get() = tr(R.string.models_group_vision_needs_eyes)
    val GROUP_PRIVACY: String get() = tr(R.string.models_group_privacy)
    val GROUP_SAVE_FAILED: String get() = tr(R.string.models_group_save_failed)
    val GROUP_DELETE: String get() = tr(R.string.models_group_delete)
    val GROUP_DELETE_BODY: String get() = tr(R.string.models_group_delete_body)
    val CANCEL: String get() = tr(R.string.cancel)
    val ADD: String get() = tr(R.string.models_group_add)
    val groupLead: String get() = tr(R.string.models_group_lead)
    val groupEmpty: String get() = tr(R.string.models_group_empty)
    val groupFooter: String get() = tr(R.string.models_group_footer)

    fun groupCount(n: Int): String = tr(R.string.models_group_member_count, n)
    fun groupDeleteTitle(name: String): String = tr(R.string.models_group_delete_title, name)
    fun editGroup(name: String): String = tr(R.string.models_group_edit, name)
    fun groupPriority(n: Int): String = tr(R.string.models_group_priority, n)

    fun groupRoles(roles: RoleChoices, groupId: String): String {
        val used = ModelRole.entries.filter { roles.resolveGroup(it) == groupId }.map { roleLabel(it) }
        return if (used.isEmpty()) " " else tr(R.string.models_group_used_by, used.joinToString(tr(R.string.list_sep)))
    }

    fun strategyTitle(s: GroupStrategy): String = tr(when (s) {
        GroupStrategy.Failover -> R.string.models_group_strategy_failover
        GroupStrategy.Weighted -> R.string.models_group_strategy_weighted
        GroupStrategy.LeastLatency -> R.string.models_group_strategy_latency
        GroupStrategy.CostFirst -> R.string.models_group_strategy_cost
    })

    fun strategyNote(s: GroupStrategy): String = tr(when (s) {
        GroupStrategy.Failover -> R.string.models_group_strategy_failover_note
        GroupStrategy.Weighted -> R.string.models_group_strategy_weighted_note
        GroupStrategy.LeastLatency -> R.string.models_group_strategy_latency_note
        GroupStrategy.CostFirst -> R.string.models_group_strategy_cost_note
    })

    /** 「Can see images」开关Down的Speak明:UserSpeak过的", "用作View image的", "列表写明的", "没写未确认的。 */
    fun seesNote(o: ModelOption, usedForVision: Boolean): String = tr(when {
        o.visionByUser != null -> R.string.models_sees_note_user
        usedForVision -> R.string.models_sees_note_vision
        o.visionKnown -> R.string.models_sees_note_listed
        else -> R.string.models_sees_note_unconfirmed
    })

    fun unverifiedNote(models: List<String>) = tr(R.string.models_unverified_note, models.joinToString(tr(R.string.list_sep)))
    val NOT_LISTED: String get() = tr(R.string.models_not_listed)
    val REFRESH: String get() = tr(R.string.refresh)
    val IN_USE: String get() = tr(R.string.models_in_use)
    val DELETE: String get() = tr(R.string.models_delete)
    val DELETE_CONFIRM: String get() = tr(R.string.confirm_delete)
    val CHATGPT_TITLE: String get() = tr(R.string.chatgpt_use_plan_title)
    val CHATGPT_BODY: String get() = tr(R.string.chatgpt_use_plan_body)
    val CHATGPT_CONTINUE: String get() = tr(R.string.chatgpt_continue)
    val CHATGPT_WAITING: String get() = tr(R.string.chatgpt_waiting)
    val CHATGPT_WELCOME_TITLE: String get() = tr(R.string.chatgpt_welcome_title)
    val CHATGPT_GOT_IT: String get() = tr(R.string.chatgpt_got_it)
    val CHATGPT_ACCOUNT: String get() = tr(R.string.chatgpt_account)
    val CHATGPT_SIGNED_IN: String get() = tr(R.string.chatgpt_signed_in)
    val CHATGPT_SIGNED_OUT: String get() = tr(R.string.chatgpt_signed_out)
    val CHATGPT_SIGN_OUT: String get() = tr(R.string.chatgpt_sign_out)
    val CHATGPT_MANAGE_USAGE: String get() = tr(R.string.chatgpt_manage_usage)
    val CHATGPT_PLAN_NOTE: String get() = tr(R.string.chatgpt_plan_note)
    val CHATGPT_REVOKE_UNCONFIRMED: String get() = tr(R.string.chatgpt_revoke_unconfirmed)

    /**
     * Sign in with ChatGPT没成的原因(界面和回调Web共用)。Speak得出具体原因的照Speak;只有Server端Speak了套餐", "Permissions,
     * or授予的Permissions里None套餐那一项时才提 Plus", "Pro;别的被拒带Up错误代码 [code](不是机密)。
     */
    fun chatGptFailure(reason: SignInFailure, code: String? = null): String = when (reason) {
        SignInFailure.Denied -> tr(R.string.chatgpt_fail_denied)
        SignInFailure.StateMismatch, SignInFailure.ClientMismatch -> tr(R.string.chatgpt_fail_mismatch)
        SignInFailure.NoClientId -> tr(R.string.chatgpt_fail_no_client)
        SignInFailure.TimedOut -> tr(R.string.chatgpt_fail_timed_out)
        SignInFailure.Exchange -> tr(R.string.chatgpt_fail_exchange, code?.takeIf { it.isNotBlank() } ?: "unknown")
        SignInFailure.CodeExpired -> tr(R.string.chatgpt_fail_code_expired)
        SignInFailure.Region -> tr(R.string.chatgpt_fail_region)
        SignInFailure.Blocked -> tr(R.string.chatgpt_fail_blocked)
        SignInFailure.IdToken -> tr(R.string.chatgpt_fail_id_token)
        SignInFailure.NoPlanScope -> tr(R.string.chatgpt_fail_no_plan)
        SignInFailure.Network -> tr(R.string.chatgpt_fail_network)
    }

    /**
     * 列Model没成的原因。[ListFailure] 自带的Text只有Chinese,这里按Error类型取Current界面Language的资源;Address不合法", "Key 的字符", "
     * 代理的两种Error和已有的Speak法是同一件事,直接复用。带细节时仍是「原因(细节)」,细节(Server端or系统的原话)不翻译。
     */
    fun listFailure(r: ModelListResult.Failed): String {
        val reason = when (r.reason) {
            ListFailure.BadUrl -> tr(R.string.model_url_scheme)
            ListFailure.Auth -> tr(R.string.model_list_fail_auth)
            ListFailure.IllegalKey -> tr(R.string.model_key_illegal_chars)
            ListFailure.Quota -> tr(R.string.model_list_fail_quota)
            ListFailure.RateLimited -> tr(R.string.model_list_fail_rate_limited)
            ListFailure.Network -> tr(R.string.model_list_fail_network)
            ListFailure.ProxyUnreachable -> tr(R.string.net_proxy_unreachable)
            ListFailure.ProxyAuth -> tr(R.string.net_proxy_auth_failed)
            ListFailure.NotSupported -> tr(R.string.model_list_fail_not_supported)
            ListFailure.Server -> tr(R.string.model_list_fail_server)
            ListFailure.BadResponse -> tr(R.string.model_list_fail_bad_response)
            else -> r.reason.text
        }
        return if (r.detail.isEmpty()) reason else "$reason(${r.detail})"
    }

    // ---------- Sign in with an account(xAI", "OpenRouter;ChatGPT 的在Up面) ----------

    val SIGN_IN_RUNNING: String get() = tr(R.string.signin_running)
    val SIGN_IN_USE_KEY: String get() = tr(R.string.signin_use_key)
    val SIGN_IN_BUSY: String get() = tr(R.string.signin_busy)

    /**
     * 界面UpProviders的Name,各处都用这一个:Grant来的 OpenRouter 加一句来历,和User自己填 Key 的那一家分得开;
     * 起了备注(见 [Provider.nickname])写成「Name(备注)」;没起备注的 Cloudflare 用Account编号的头尾区分。
     * 括号怎么写由各Language的 provider_name_with_note 决定。
     */
    fun providerName(p: Provider): String {
        val base = if (p.signIn == ProviderStore.OPENROUTER_SIGN_IN) tr(R.string.signin_openrouter_name, p.name) else p.name
        p.nickname?.let { return tr(R.string.provider_name_with_note, base, it) }
        if (p.name == "Cloudflare Workers AI" && p.baseUrl.contains("/accounts/")) {
            val acc = p.baseUrl.substringAfter("/accounts/").substringBefore("/").trim()
            if (acc.isNotEmpty() && !acc.contains("{")) {
                val shortId = if (acc.length >= 8) "${acc.take(4)}…${acc.takeLast(4)}" else acc
                return tr(R.string.provider_name_with_note, base, shortId)
            }
        }
        return base
    }
    val XAI_CODE_TITLE: String get() = tr(R.string.signin_xai_code_title)
    val XAI_CODE_BODY: String get() = tr(R.string.signin_xai_code_body)
    val XAI_CODE_COPY_REOPEN: String get() = tr(R.string.signin_xai_code_copy_reopen)
    val XAI_CODE_WAITING: String get() = tr(R.string.signin_xai_code_waiting)
    val XAI_403_NOTE: String get() = tr(R.string.signin_xai_403_note)
    val XAI_403_LINK: String get() = tr(R.string.signin_xai_403_link)
    val SET_MAIN: String get() = tr(R.string.signin_set_main)
    val SET_MAIN_NOTE: String get() = tr(R.string.signin_set_main_note)
    val SIGN_OUT_NOTE: String get() = tr(R.string.signin_sign_out_note)
    /** xAI 的Account页。 */
    const val ACCOUNT_MANAGE_URL = "https://accounts.x.ai"

    fun codeValid(minutes: Int) = tr(R.string.signin_xai_code_valid, minutes)

    /** 「Sign in with an account」一组里每家Down面那一行Small字。 */
    fun signInRowLine(kind: SignInKind) = when (kind) {
        SignInKind.ChatGpt -> tr(R.string.signin_row_chatgpt)
        SignInKind.Xai -> tr(R.string.signin_row_xai)
        SignInKind.OpenRouter -> tr(R.string.signin_row_openrouter)
    }

    fun signInTitle(kind: SignInKind) = when (kind) {
        SignInKind.ChatGpt -> CHATGPT_TITLE
        SignInKind.Xai -> tr(R.string.signin_xai_title)
        SignInKind.OpenRouter -> tr(R.string.signin_openrouter_title)
    }

    fun signInBody(kind: SignInKind) = when (kind) {
        SignInKind.ChatGpt -> CHATGPT_BODY
        SignInKind.Xai -> tr(R.string.signin_xai_body)
        SignInKind.OpenRouter -> tr(R.string.signin_openrouter_body)
    }

    /** Sign in前要先Speak清的风险(黄底);None为 null。 */
    fun signInRisk(kind: SignInKind): String? = if (kind == SignInKind.Xai) tr(R.string.signin_xai_risk) else null

    /** Sign in前的补充Speak明(灰底);None为 null。 */
    fun signInInfo(kind: SignInKind): String? = when (kind) {
        SignInKind.ChatGpt -> null
        SignInKind.Xai -> tr(R.string.signin_stored_note)
        SignInKind.OpenRouter -> tr(R.string.signin_openrouter_note)
    }

    fun signInStart(kind: SignInKind) = when (kind) {
        SignInKind.ChatGpt -> CHATGPT_CONTINUE
        SignInKind.Xai -> tr(R.string.signin_continue)
        SignInKind.OpenRouter -> tr(R.string.signin_openrouter_authorize)
    }

    fun signInWaiting(kind: SignInKind) = when (kind) {
        SignInKind.ChatGpt -> CHATGPT_WAITING
        SignInKind.Xai -> tr(R.string.signin_xai_starting)
        SignInKind.OpenRouter -> tr(R.string.signin_openrouter_waiting)
    }

    fun accountManage(kind: SignInKind) = when (kind) {
        SignInKind.OpenRouter -> tr(R.string.signin_openrouter_manage)
        else -> tr(R.string.account_manage_xai)
    }

    /** AccountSign inDetailsDown面的Speak明:In use什么", "退出后怎样。 */
    fun accountNote(kind: SignInKind, signedIn: Boolean) = when (kind) {
        SignInKind.OpenRouter -> tr(if (signedIn) R.string.signin_openrouter_signed_in_note else R.string.signin_openrouter_signed_out_note)
        else -> tr(if (signedIn) R.string.account_signed_in_note_xai else R.string.account_signed_out_note)
    }

    fun accountFailure(e: AccountSignInException): String = when (e.reason) {
        AccountSignInFailure.Denied -> tr(R.string.account_fail_denied)
        AccountSignInFailure.Expired -> tr(R.string.account_fail_expired)
        AccountSignInFailure.TimedOut -> tr(R.string.account_fail_timed_out)
        AccountSignInFailure.Rejected -> tr(R.string.account_fail_rejected, e.code ?: "unknown")
        AccountSignInFailure.NoSubscription -> tr(R.string.account_fail_no_sub)
        AccountSignInFailure.Network -> tr(R.string.account_fail_network)
        AccountSignInFailure.BadIssuer -> tr(R.string.account_fail_issuer)
    }

    /** Roles卡Up的一行:[title] 是Model name([isModel])", "「Use main model」「None」or「Not set」([unset]),[subtitle] 是补充Speak明。 */
    data class RoleLine(
        val title: String, val subtitle: String, val isModel: Boolean = false, val unset: Boolean = false,
        /** 副Title用「Ready」的绿色(Speech to text写「Works offline」)。 */
        val subtitleOk: Boolean = false,
    )

    fun roleName(role: ModelRole) = when (role) {
        ModelRole.Main -> tr(R.string.role_main)
        ModelRole.Vision -> tr(R.string.role_vision)
        ModelRole.Light -> tr(R.string.role_light)
    }

    /** 这个Roles做什么。 */
    fun roleWhat(role: ModelRole) = when (role) {
        ModelRole.Main -> tr(R.string.role_main_what)
        ModelRole.Vision -> tr(R.string.role_vision_what)
        ModelRole.Light -> tr(R.string.role_light_what)
    }

    fun roleLabel(role: ModelRole) = roleName(role)

    /** Choose页顶Up的Speak明。 */
    fun roleHint(role: ModelRole) = when (role) {
        ModelRole.Main -> tr(R.string.role_main_hint)
        ModelRole.Vision -> tr(R.string.role_vision_hint)
        ModelRole.Light -> tr(R.string.role_light_hint)
    }

    /** 第四个Roles「Speech to text」不在 [ModelRole] 里(它不是ConversationsModel),卡片的图标", "Right边两行在这里。 */
    val SPEECH_ICON: ImageVector get() = VexiaZovexIcons.Mic

    fun speechLine(ui: ModelSetupUi): RoleLine {
        val s = SpeechOptions.summary(ui.speech, ui.systemSpeech, ui.providers)
        val unset = s.title == UNSET
        return RoleLine(s.title, s.sub.orEmpty(), isModel = !unset && (ui.speech is SpeechChoice.Provider || ui.speech is SpeechChoice.Doubao || ui.speech is SpeechChoice.FunAsr || ui.speech is SpeechChoice.Bailian), unset = unset, subtitleOk = s.subOk)
    }

    /** Main model备援(Project 3)的卡片图标", "Name和Right边两行:和Roles卡同一套Speak法。 */
    val FALLBACK_ICON: ImageVector get() = VexiaZovexIcons.Refresh
    val FALLBACK_CLEAR: String get() = tr(R.string.main_fallback_clear)

    fun fallbackLabel(role: ModelRole, slot: Int) = "${roleName(role)} ${tr(R.string.main_fallback_name, slot + 1)} · ${tr(R.string.main_fallback_what)}"

    fun fallbackLabel(slot: Int) = fallbackLabel(ModelRole.Main, slot)

    fun fallbackLine(ui: ModelSetupUi, role: ModelRole, slot: Int): RoleLine {
        val cfg = ui.roles.fallbacks(role).getOrNull(slot)?.let { id -> ui.configs.firstOrNull { it.id == id } }
        return if (cfg != null) RoleLine(cfg.model, ui.providerOf(cfg)?.let(::providerName) ?: cfg.name, isModel = true)
        else RoleLine(UNSET, tr(R.string.main_fallback_pick), unset = true)
    }

    fun fallbackLine(ui: ModelSetupUi, slot: Int): RoleLine = fallbackLine(ui, ModelRole.Main, slot)

    /** Voice model卡片Show实际选Medium的合成Model和Providers。 */
    val VOICE_ICON: ImageVector get() = VexiaZovexIcons.Sound

    fun voiceLine(providers: List<Provider>, choice: VoiceChoice?): RoleLine {
        if (choice != null) {
            val provider = providers.firstOrNull { it.id == choice.providerId }
            if (provider != null) return RoleLine(choice.model, providerName(provider), isModel = true)
        }
        return RoleLine(UNSET, tr(R.string.role_voice_what), unset = true)
    }

    /** Image model入口的图标。 */
    val IMAGE_ICON: ImageVector get() = VexiaZovexIcons.Photo

    /** Images", "Video model一行Right边的Value:用的Model name;没选「Not set」。 */
    fun mediaModelValue(model: String?): String = if (model.isNullOrBlank()) UNSET else model

    /** 「Video model」:Generate短Video,同样不在 [ModelRole] 里。 */
    val VIDEO_ICON: ImageVector get() = VexiaZovexIcons.Camera

    fun roleIcon(role: ModelRole): ImageVector = when (role) {
        ModelRole.Main -> VexiaZovexIcons.Spark
        ModelRole.Vision -> VexiaZovexIcons.Eye
        ModelRole.Light -> VexiaZovexIcons.Leaf
    }

    /** Roles卡Up写什么:选了Model写Model name和Providers;「Use main model」写Main model是谁;「None」写Reads the screen as text only。 */
    fun roleLine(ui: ModelSetupUi, role: ModelRole): RoleLine {
        fun modelLine(cfg: ProviderConfig) = RoleLine(cfg.model, ui.providerOf(cfg)?.let(::providerName) ?: cfg.name, isModel = true)
        val main = ui.configFor(ModelRole.Main)
        return when (val choice = ui.roles[role]) {
            null -> RoleLine(UNSET, if (ui.providers.isEmpty()) MAIN_ADD_FIRST else MAIN_PICK, unset = true)
            RoleChoice.SameAsMain -> RoleLine(SAME_AS_MAIN, main?.model ?: MAIN_NOT_PICKED)
            RoleChoice.Off -> RoleLine(OFF, OFF_NOTE)
            is RoleChoice.Model -> ui.configs.firstOrNull { it.id == choice.configId }?.let(::modelLine)
                ?: RoleLine(UNSET, MAIN_PICK, unset = true)
            is RoleChoice.Group -> ui.groups.firstOrNull { it.id == choice.groupId }?.let { g ->
                RoleLine(g.name, ModelsCopy.groupCount(g.enabledMembers.size), isModel = false)
            } ?: RoleLine(UNSET, MAIN_PICK, unset = true)
        }
    }

    fun choiceTitle(choice: RoleChoice) = if (choice == RoleChoice.Off) OFF else SAME_AS_MAIN

    fun choiceNote(role: ModelRole, choice: RoleChoice) = when {
        choice == RoleChoice.Off -> OFF_NOTE
        role == ModelRole.Vision -> VISION_SAME_NOTE
        else -> LIGHT_SAME_NOTE
    }

    fun roleNames(roles: List<ModelRole>) = roles.joinToString(tr(R.string.list_sep)) { roleName(it) }

    fun deleteTitle(name: String) = tr(R.string.models_delete_title, name)

    /** Delete前Speak清会影响哪些Roles", "哪些Speech models。 */
    fun deleteBody(roles: List<ModelRole>, voiceModels: List<VoiceModelRef> = emptyList(), usedForThink: Boolean = false) = buildString {
        append(tr(R.string.models_delete_body))
        if (roles.isEmpty() && !usedForThink && voiceModels.isEmpty()) append(tr(R.string.models_delete_unused))
        if (roles.isNotEmpty()) append(tr(R.string.models_delete_used, roleNames(roles)))
        if (usedForThink) {
            val path = listOf(tr(R.string.voice_hub_call_mode), tr(R.string.call_mode_think), tr(R.string.call_think_source_own))
            append("\n").append(tr(R.string.models_used_by, path.joinToString(" › ")))
        }
        if (voiceModels.isNotEmpty()) append("\n").append(tr(R.string.models_delete_voice, voiceModelNames(voiceModels)))
    }

    private fun voiceModelNames(refs: List<VoiceModelRef>) =
        refs.map { it.modelId }.distinct().joinToString(tr(R.string.list_sep))

    fun more(n: Int) = trPlural(R.plurals.models_more, n)

    fun viewAll(n: Int) = trPlural(R.plurals.models_view_all, n)

    fun allModelsTitle(name: String) = tr(R.string.models_all_title, name)

    fun allModelsNote(n: Int) = trPlural(R.plurals.models_all_note, n)

    fun useAsSubtitle(name: String) = tr(R.string.models_use_as, name)

    fun kindLabel(kind: ProviderConfig.Kind) = when (kind) {
        ProviderConfig.Kind.OpenAiCompat -> tr(R.string.models_openai_compat)
        ProviderConfig.Kind.Anthropic -> "Anthropic"
        ProviderConfig.Kind.Gemini -> "Gemini"
        ProviderConfig.Kind.OpenAiResponses -> "OpenAI Responses"
        ProviderConfig.Kind.ChatGpt -> "ChatGPT"
        ProviderConfig.Kind.Xai -> "xAI Responses"
    }

    fun shortUrl(url: String) = url.removePrefix("https://").removePrefix("http://")

    /** 记住的Model数;还没列过时为空,Server不提供列表时Speak明。 */
    fun modelCount(p: Provider): String? = when {
        p.models == null -> null
        p.models.isEmpty() -> tr(R.string.models_no_list)
        else -> trPlural(R.plurals.models_count, p.models.count { it.usable })
    }

    /** Providers一行的Speak明:Connected · N 个Model · 哪些RolesIn use;RefreshError时Speak明。 */
    fun providerLine(p: Provider, ui: ModelSetupUi): String {
        if (ui.listing[p.id] is ListState.Failed) return LIST_FAILED
        val uses = ui.rolesOf(p).mapTo(mutableListOf(), ::roleName)
        if (ui.usedForThink(p.id)) uses.add(tr(R.string.call_mode_think))
        val usage = uses.takeIf { it.isNotEmpty() }?.let { tr(R.string.models_used_by, it.joinToString(tr(R.string.list_sep))) }
        return listOfNotNull(CONNECTED, modelCount(p), usage).joinToString(" · ")
    }
}
