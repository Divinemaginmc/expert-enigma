package com.wangzan101.vexia_zovex.settings

import android.content.Context
import android.content.SharedPreferences
import com.wangzan101.vexia_zovex.capsule.CapsuleCardScale
import com.wangzan101.vexia_zovex.capsule.CapsuleDock
import com.wangzan101.vexia_zovex.capsule.CardDocking
import com.wangzan101.vexia_zovex.capsule.CapsuleIdleOpacity
import com.wangzan101.vexia_zovex.capsule.CapsuleLauncher
import com.wangzan101.vexia_zovex.capsule.CapsuleMode
import com.wangzan101.vexia_zovex.capsule.DockSide
import com.wangzan101.vexia_zovex.capsule.LaunchSlot
import com.wangzan101.vexia_zovex.core.agent.SpeedFlags
import com.wangzan101.vexia_zovex.core.cap.phone.OperatingPace
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 功能开关。提速开关存成 [SpeedFlags.describe] 的Format,评测跑器Ready参数覆盖。 */
class FeatureFlags(private val prefs: SharedPreferences) {
    /** User自己Open app 时Automatic点掉开屏广告(Vexia Zovex 任务里Open的 App 一直会点)。Default开。 */
    fun splashSkip(): Boolean = prefs.getBoolean(SPLASH_SKIP, true)

    fun setSplashSkip(on: Boolean) {
        prefs.edit().putBoolean(SPLASH_SKIP, on).apply()
    }

    /** 还没做过的DefaultValue升级(见 [SPEED_UPGRADES])各做一次;升级之后User手动关掉就保持Turn off。 */
    fun speedFlags(): SpeedFlags {
        val flags = prefs.getString(SPEED_FLAGS, null)?.let { runCatching { SpeedFlags.parse(it) }.getOrNull() } ?: SpeedFlags.OFF
        val pending = SPEED_UPGRADES.filter { (key, _) -> !prefs.getBoolean(key, false) }
        if (pending.isEmpty()) return flags
        val upgraded = pending.fold(flags) { f, (_, upgrade) -> upgrade(f) }
        setSpeed(upgraded)
        return upgraded
    }

    fun setSpeed(flags: SpeedFlags) {
        val edit = prefs.edit().putString(SPEED_FLAGS, flags.describe())
        SPEED_UPGRADES.forEach { (key, _) -> edit.putBoolean(key, true) }
        edit.commit()
    }

    /** 在 App 里Actions的节奏:Fast(Default)", "Standard", "Human-like(见 [OperatingPace])。 */
    fun operatingPace(): OperatingPace = OperatingPace.parse(prefs.getString(OPERATING_PACE, null)) ?: OperatingPace.DEFAULT

    fun setOperatingPace(pace: OperatingPace) {
        prefs.edit().putString(OPERATING_PACE, pace.name).commit()
    }

    /**
     * 按Apply的Operating pace覆盖(Package名 → 档位)。列表还没初始化过时先把Built in App 知识标 careful 的 App 预置为「Human-like」
     * (见 [GuideCatalog.carefulApps]);之后运行时只看这份列表,App 知识的 pace 不再参与。
     * 解析Error按没初始化处理(Down次Read重New预置)。
     */
    fun appPaceOverrides(): Map<String, OperatingPace> {
        val stored = prefs.getString(APP_PACE_OVERRIDES, null)
        if (stored != null) {
            val parsed = runCatching { parseAppPaceOverrides(stored) }.getOrNull()
            if (parsed != null) return parsed
        }
        val seeded = GuideCatalog.loadBundled().carefulApps().associateWith { OperatingPace.HUMAN }
        setAppPaceOverrides(seeded)
        return seeded
    }

    /** 整表写回(Settings页增删Change后Calls);空表也落盘(User删光 = 明确不再按Apply区分,别再重New预置)。 */
    fun setAppPaceOverrides(overrides: Map<String, OperatingPace>) {
        val json = JsonObject(overrides.toSortedMap().mapValues { (_, pace) -> JsonPrimitive(pace.name) })
        prefs.edit().putString(APP_PACE_OVERRIDES, json.toString()).commit()
    }

    private fun parseAppPaceOverrides(json: String): Map<String, OperatingPace> =
        Json.parseToJsonElement(json).let { o ->
            buildMap {
                for ((k, v) in (o as JsonObject)) {
                    OperatingPace.parse((v as JsonPrimitive).content)?.let { pace -> put(k, pace) }
                }
            }
        }

    /** 界面配色:Follow the system", "Always light", "Always dark(见 [ThemeMode])。界面跟着 [themeModeChanges] 当场Use,None重建。 */
    fun themeMode(): ThemeMode = ThemeMode.parse(prefs.getString(THEME_MODE, null))

    /** Appearance的CurrentValue,之后每次Change动再发一次(Settings页Change的", "任务里Change的都一样)。 */
    fun themeModeChanges(): Flow<ThemeMode> = changes(setOf(THEME_MODE), ::themeMode)

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(THEME_MODE, mode.name).commit()
    }

    /** Accent color(见 [ThemeAccent]),DefaultBlue。和Appearance一样跟着 [themeAccentChanges] 当场Use,None重建。 */
    fun themeAccent(): ThemeAccent = ThemeAccent.parse(prefs.getString(THEME_ACCENT, null))

    /** Accent color的CurrentValue,之后每次Change动再发一次。 */
    fun themeAccentChanges(): Flow<ThemeAccent> = changes(setOf(THEME_ACCENT), ::themeAccent)

    fun setThemeAccent(accent: ThemeAccent) {
        prefs.edit().putString(THEME_ACCENT, accent.name).commit()
    }

    /** Background image怎么Show(见 [SkinSpec]);存的Value超出范围时拉回范围内。跟着 [skinChanges] 当场Use,None重建。 */
    fun skin(): SkinSpec = SkinSpec(
        version = prefs.getLong(SKIN_VERSION, 0L),
        scrim = prefs.getInt(SKIN_SCRIM, SkinSpec.DEFAULT_SCRIM).coerceIn(SkinSpec.MIN_SCRIM, SkinSpec.MAX_SCRIM),
        blur = SkinBlur.parse(prefs.getString(SKIN_BLUR, null)),
        focus = prefs.getFloat(SKIN_FOCUS, 0f).coerceIn(-1f, 1f),
        accentFromImage = prefs.getBoolean(SKIN_ACCENT_FOLLOW, true),
        hue = if (prefs.contains(SKIN_HUE)) prefs.getFloat(SKIN_HUE, 0f) else null,
    )

    fun skinChanges(): Flow<SkinSpec> = changes(SKIN_KEYS, ::skin)

    fun setSkin(spec: SkinSpec) {
        prefs.edit()
            .putLong(SKIN_VERSION, spec.version)
            .putInt(SKIN_SCRIM, spec.scrim.coerceIn(SkinSpec.MIN_SCRIM, SkinSpec.MAX_SCRIM))
            .putString(SKIN_BLUR, spec.blur.name)
            .putFloat(SKIN_FOCUS, spec.focus.coerceIn(-1f, 1f))
            .putBoolean(SKIN_ACCENT_FOLLOW, spec.accentFromImage)
            .also { e -> if (spec.hue == null) e.remove(SKIN_HUE) else e.putFloat(SKIN_HUE, spec.hue) }
            .commit()
    }

    /** Custom logo 的Versions号(图在 `files/logo/`,见 `ui/theme/LogoImage.kt`);0 是Default logo。 */
    fun logoVersion(): Long = prefs.getLong(LOGO_VERSION, 0L)

    fun logoVersionChanges(): Flow<Long> = changes(setOf(LOGO_VERSION), ::logoVersion)

    fun setLogoVersion(version: Long) {
        prefs.edit().putLong(LOGO_VERSION, version).commit()
    }

    /** 主动Capabilities(见 [com.wangzan101.vexia_zovex.proactive.ProactiveRuntime]):读所选 App 的Notifications;Default关。 */
    fun proactive(): Boolean = prefs.getBoolean(PROACTIVE, false)

    fun setProactive(on: Boolean) {
        prefs.edit().putBoolean(PROACTIVE, on).commit()
    }

    /** 主动Capabilities开关的CurrentValue,之后每次Change动再发一次(胶囊据此才去取「Worth a look」的条数,关着时不建主动Capabilities)。 */
    fun proactiveChanges(): Flow<Boolean> = changes(setOf(PROACTIVE), ::proactive)

    /** Persona:Default开。开关留着,出问题时能整体关掉(关掉后界面不Show入口,任务也不读ConversationsUp的绑定)。 */
    fun persona(): Boolean = prefs.getBoolean(PERSONA, true)

    fun setPersona(on: Boolean) {
        prefs.edit().putBoolean(PERSONA, on).commit()
    }
    /** Floating capsule:Turn off", "During tasks(Default)", "Always。 */
    fun capsuleMode(): CapsuleMode = CapsuleMode.parse(prefs.getString(CAPSULE_MODE, null))

    fun setCapsuleMode(mode: CapsuleMode) {
        val previous = capsuleMode()
        val edit = prefs.edit().putString(CAPSULE_MODE, mode.name)
        val resume = if (mode != CapsuleMode.Off) mode else previous
        if (resume != CapsuleMode.Off) edit.putString(CAPSULE_RESUME_MODE, resume.name)
        edit.commit()
    }

    /** Quick Settings restores the user's previous non-off mode. */
    fun toggleCapsule() {
        val saved = CapsuleMode.parse(prefs.getString(CAPSULE_RESUME_MODE, null))
        setCapsuleMode(if (capsuleMode() == CapsuleMode.Off) saved.takeIf { it != CapsuleMode.Off } ?: CapsuleMode.Always else CapsuleMode.Off)
    }

    fun capsuleHideAtEdge(): Boolean = prefs.getBoolean(CAPSULE_HIDE_AT_EDGE, false)
    fun setCapsuleHideAtEdge(on: Boolean) { prefs.edit().putBoolean(CAPSULE_HIDE_AT_EDGE, on).commit() }
    fun capsuleHideAtEdgeChanges(): Flow<Boolean> = changes(setOf(CAPSULE_HIDE_AT_EDGE), ::capsuleHideAtEdge)

    fun capsuleHideFullscreen(): Boolean = prefs.getBoolean(CAPSULE_HIDE_FULLSCREEN, false)
    fun setCapsuleHideFullscreen(on: Boolean) { prefs.edit().putBoolean(CAPSULE_HIDE_FULLSCREEN, on).commit() }
    fun capsuleHideFullscreenChanges(): Flow<Boolean> = changes(setOf(CAPSULE_HIDE_FULLSCREEN), ::capsuleHideFullscreen)

    /** [read] 的CurrentValue,之后 [keys] 里任一项Change动再发一次(Clear allSettings时 key 为 null,也发)。 */
    private fun <T> changes(keys: Set<String>, read: () -> T): Flow<T> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in keys) trySend(read())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        send(read())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    /** 胶囊开关的CurrentValue,之后每次Change动再发一次。 */
    fun capsuleModeChanges(): Flow<CapsuleMode> = changes(setOf(CAPSULE_MODE), ::capsuleMode)

    /** 胶囊静置后的不透明度;只认 20/40/70/100,Default 40。 */
    fun capsuleIdleOpacity(): CapsuleIdleOpacity = CapsuleIdleOpacity.parse(prefs.getInt(CAPSULE_IDLE_OPACITY, CapsuleIdleOpacity.DEFAULT.percent))

    fun setCapsuleIdleOpacity(opacity: CapsuleIdleOpacity) {
        prefs.edit().putInt(CAPSULE_IDLE_OPACITY, opacity.percent).commit()
    }

    fun capsuleIdleOpacityChanges(): Flow<CapsuleIdleOpacity> = changes(setOf(CAPSULE_IDLE_OPACITY), ::capsuleIdleOpacity)

    /** Expand的胶囊卡片整体缩放的档位;只认 85/100/115/130,Default 100(Standard)。 */
    fun capsuleCardScale(): CapsuleCardScale = CapsuleCardScale.parse(prefs.getInt(CAPSULE_CARD_SCALE, CapsuleCardScale.DEFAULT.percent))

    fun setCapsuleCardScale(scale: CapsuleCardScale) {
        prefs.edit().putInt(CAPSULE_CARD_SCALE, scale.percent).commit()
    }

    fun capsuleCardScaleChanges(): Flow<CapsuleCardScale> = changes(setOf(CAPSULE_CARD_SCALE), ::capsuleCardScale)

    /** 点开胶囊后扇形里能Use的那四格,按从Up到Down的顺序;没存过or存坏了就是Default四个。 */
    fun capsuleSlots(): List<LaunchSlot> = CapsuleLauncher.parse(prefs.getString(CAPSULE_SLOTS, null))

    fun setCapsuleSlots(slots: List<LaunchSlot>) {
        prefs.edit().putString(CAPSULE_SLOTS, CapsuleLauncher.format(slots)).commit()
    }

    fun capsuleSlotsChanges(): Flow<List<LaunchSlot>> = changes(setOf(CAPSULE_SLOTS), ::capsuleSlots)

    /** Hold capsule to talk;Default开。 */
    fun capsuleHoldToTalk(): Boolean = prefs.getBoolean(CAPSULE_HOLD_TO_TALK, true)
    fun setCapsuleHoldToTalk(on: Boolean) { prefs.edit().putBoolean(CAPSULE_HOLD_TO_TALK, on).commit() }
    fun capsuleHoldToTalkChanges(): Flow<Boolean> = changes(setOf(CAPSULE_HOLD_TO_TALK), ::capsuleHoldToTalk)

    /** 胶囊停在哪:Left边还是Right边", "High度占可摆范围的比例;没拖过时在RightUp角。 */
    fun capsuleDock(): CapsuleDock = CapsuleDock(
        if (prefs.getString(CAPSULE_SIDE, null) == DockSide.Left.name) DockSide.Left else DockSide.Right,
        prefs.getFloat(CAPSULE_HEIGHT, 0f).coerceIn(0f, 1f),
    )

    fun setCapsuleDock(dock: CapsuleDock) {
        prefs.edit().putString(CAPSULE_SIDE, dock.side.name).putFloat(CAPSULE_HEIGHT, dock.fraction).apply()
    }

    /**
     * Expand的卡片停在哪:Up边在可摆范围里的比例(见 [com.wangzan101.vexia_zovex.capsule.CardDocking.release]);没记过时Maximum的卡片在正Medium。
     * 以前按固定High的卡片记的比例正OK就是它的Up边比例,照样读。
     */
    fun capsuleCardFraction(): Float = prefs.getFloat(CAPSULE_CARD_HEIGHT, CardDocking.DEFAULT_FRACTION).coerceIn(0f, 1f)

    fun setCapsuleCardFraction(fraction: Float) {
        prefs.edit().putFloat(CAPSULE_CARD_HEIGHT, fraction.coerceIn(0f, 1f)).apply()
    }

    companion object {
        const val PREFS = "feature_flags"
        private const val SPEED_FLAGS = "speed_flags"
        /**
         * 提速开关DefaultValue的升级,各做一次(键Remember做过None)。以前分 v2–v5 逐项Open,v6 把六项(分级Reading the screen", "连续Actions", "按需View image", "
         * 经验回放", "LargeSmallModel分工", "界面元素压成表)一起转正", "以前在调试版关掉过的一并Open,已覆盖前几次,只留这一条
         * (直接Open页面不动,仍在Experiments)。之后只有评测经 [setSpeed] 临时关掉它们做对比。
         */
        private val SPEED_UPGRADES: List<Pair<String, (SpeedFlags) -> SpeedFlags>> = listOf(
            "speed_defaults_applied_v6" to { f ->
                f.copy(inlineScreen = true, batchSteps = true, adaptiveVision = true, replay = true, lightSteps = true, tablesAtBirth = true)
            },
        )
        private const val OPERATING_PACE = "operating_pace"
        private const val APP_PACE_OVERRIDES = "app_pace_overrides"
        private const val PROACTIVE = "proactive"
        private const val PERSONA = "persona"
        private const val THEME_MODE = "theme_mode"
        private const val SPLASH_SKIP = "splash_skip"
        private const val THEME_ACCENT = "theme_accent"
        private const val SKIN_VERSION = "skin_version"
        private const val SKIN_SCRIM = "skin_scrim"
        private const val SKIN_BLUR = "skin_blur"
        private const val SKIN_FOCUS = "skin_focus"
        private const val SKIN_ACCENT_FOLLOW = "skin_accent_follow"
        private const val SKIN_HUE = "skin_hue"
        private const val LOGO_VERSION = "logo_version"
        private val SKIN_KEYS = setOf(SKIN_VERSION, SKIN_SCRIM, SKIN_BLUR, SKIN_FOCUS, SKIN_ACCENT_FOLLOW, SKIN_HUE)
        private const val CAPSULE_MODE = "capsule_mode"
        private const val CAPSULE_RESUME_MODE = "capsule_resume_mode"
        private const val CAPSULE_HIDE_AT_EDGE = "capsule_hide_at_edge"
        private const val CAPSULE_HIDE_FULLSCREEN = "capsule_hide_fullscreen"
        private const val CAPSULE_IDLE_OPACITY = "capsule_idle_opacity"
        private const val CAPSULE_CARD_SCALE = "capsule_card_scale"
        private const val CAPSULE_SLOTS = "capsule_slots"
        private const val CAPSULE_HOLD_TO_TALK = "capsule_hold_to_talk"
        private const val CAPSULE_SIDE = "capsule_side"
        private const val CAPSULE_HEIGHT = "capsule_height"
        private const val CAPSULE_CARD_HEIGHT = "capsule_card_height"

        fun get(context: Context) = FeatureFlags(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
}
