package com.wangzan101.vexia_zovex.calls

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.voice.cascade.CallUse
import com.wangzan101.vexia_zovex.voice.model.CallEngine
import com.wangzan101.vexia_zovex.voice.model.RealtimeSelectionController
import com.wangzan101.vexia_zovex.voice.model.VoiceModelError
import com.wangzan101.vexia_zovex.voice.model.VoiceModelRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.wangzan101.vexia_zovex.calls.CallRuntime.Companion.STANDARD_PROFILE_ID

// Phone运行时:Voice档案", "Call voiceChoose与试音
fun CallRuntime.activeVoiceProfile(): CallVoiceProfile {
    val config = settings.state.value
    if (standardCalls) {
        val ready = cascade.blocker(CallUse.Phone) == null
        return CallVoiceProfile(id = STANDARD_PROFILE_ID, name = STANDARD_PROFILE_ID, credentialsConfigured = ready, connectionTested = ready)
    }
    if (realtimeController.migrated) {
        val ref = realtimeController.callCurrent()
        if (ref != null) {
            return runCatching { realtimeController.callProfile() }.getOrElse {
                CallVoiceProfile(id = ref.modelId, name = ref.modelId, credentialsConfigured = false, connectionTested = false)
            }
        }
        return CallVoiceProfile(id = config.activeVoiceProfileId, name = app.getString(R.string.calls_voice_default_name), credentialsConfigured = false, connectionTested = false)
    }
    return voiceProfiles.get(config.activeVoiceProfileId) ?: CallVoiceProfile(
        id = config.activeVoiceProfileId,
        name = app.getString(R.string.calls_voice_default_name),
        speaker = config.speaker,
        credentialsConfigured = config.credentialsConfigured,
        connectionTested = config.credentialsConfigured,
    )
}

/**
 * 「Describe task by voice」(AI calls › 任务页的Microphone)连Realtime voice用的Credentials。Voice迁到Directory以后,[CallRuntime.activeVoiceProfile] 给的档案
 * 编号是Directory里的Model编号,旧档案库里None(那里只有迁移前的 [CallVoiceProfile.DEFAULT_ID] 一类),按旧路查永远是NoneCredentials。
 * 迁了就按Phone实际选用的Model取,和主通话(`CallWorkRun.kt` 里取Credentials那一段)同一条路;没迁仍读旧档案库里的 [profile]。
 */
internal fun briefingCredentials(
    migrated: Boolean,
    profile: CallVoiceProfile,
    legacy: (String) -> VolcRealtimeCredentials?,
    catalog: () -> VolcRealtimeCredentials?,
): VolcRealtimeCredentials? {
    if (!migrated) return legacy(profile.id)
    // Directory那头没选Model时抛 VoiceModelError:收成 null,界面照旧Notes先Set up
    return try { catalog() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

/** [briefingCredentials] 接Up运行时的两条路。Standard通话那条路保持原样:它的档案是占位的,不在这里扩。 */
internal fun CallRuntime.briefingCredentials(profile: CallVoiceProfile): VolcRealtimeCredentials? =
    briefingCredentials(realtimeMigrated && !standardCalls, profile, voiceProfiles::credentials) { realtimeController.callCredentials() }

internal suspend fun CallRuntime.loadVoiceProfiles() {
    if (realtimeController.migrated) {
        syncRealtimeState()
        return
    }
    val migrated = withContext(Dispatchers.IO) {
        try {
            voiceProfiles.migrateLegacy(settings.state.value, settings::readLegacyCredentials)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
    if (!migrated) return
    val config = settings.state.value
    val profile = voiceProfiles.get(config.activeVoiceProfileId)
    val next = config.copy(credentialsConfigured = profile?.credentialsConfigured == true)
    if (next != config) runCatching { settings.save(next) }
}

/** Mirrors whether the call voice has credentials into [CallSettings] so every gate reads one source. */
internal fun CallRuntime.syncRealtimeState() {
    val ref = callVoiceRef()
    runCatching {
        synchronized(settings) {
            settings.mirrorRealtimeState(
                credentialsConfigured = if (standardCalls) cascade.blocker(CallUse.Phone) == null
                else ref?.let { realtimeController.credentialsConfigured(it) } ?: false,
            )
        }
    }
}

/** Legacy connection path uses the plain provider; after migration the catalog creates it. */
internal fun CallRuntime.realtimeProvider(): CallRealtimeProvider =
    if (realtimeController.migrated) realtimeController.callProvider() else ProfileRealtimeProvider()

suspend fun CallRuntime.selectVoiceProfile(id: String): CallActionResult = onMain {
    if (work != null || lockedDial != null) return@onMain fail(CallMsg.END_CALL_FIRST())
    if (realtimeController.migrated) {
        val profile = voiceProfiles.get(id) ?: return@onMain fail(CallMsg.VOICE_PROFILE_MISSING())
        val ref = RealtimeSelectionController.legacyProfileRef(id, profile.model)
        realtimeController.select(ref)
        settings.save(settings.state.value.copy(credentialsConfigured = realtimeController.credentialsConfigured(ref)))
        publish()
        return@onMain ok(CallMsg.VOICE_PROFILE_SELECTED(profile.name))
    }
    val profile = voiceProfiles.get(id) ?: return@onMain fail(CallMsg.VOICE_PROFILE_MISSING())
    settings.save(settings.state.value.copy(
        activeVoiceProfileId = profile.id,
        speaker = profile.speaker,
        credentialsConfigured = profile.credentialsConfigured,
    ))
    publish()
    ok(CallMsg.VOICE_PROFILE_SELECTED(profile.name))
}

/**
 * 迁移后选Phone用的Realtime voice:[ref] 为 null 跟随「Voice call」,否则Phone单独用 [ref](可带Just for phone callsVoice [speaker])。
 * Credentials镜像由Directory同步;Change model不影响AutomaticAnswer。
 */
suspend fun CallRuntime.selectCallVoice(ref: VoiceModelRef?, speaker: String = " "): CallActionResult = onMain {
    if (work != null || lockedDial != null) return@onMain fail(CallMsg.END_CALL_FIRST())
    if (!realtimeController.migrated) return@onMain fail(CallMsg.VOICE_NOT_MIGRATED())
    val before = realtimeController.callCurrent()
    try {
        realtimeController.selectForCalls(ref, speaker)
    } catch (_: VoiceModelError) {
        return@onMain fail(CallMsg.VOICE_MODEL_MISSING())
    }
    val now = realtimeController.callCurrent()
    settings.save(settings.state.value.copy(
        credentialsConfigured = now?.let { realtimeController.credentialsConfigured(it) } ?: false,
    ))
    publish()
    ok(if (now == before) CallMsg.PHONE_VOICE_SAVED() else CallMsg.PHONE_VOICE_CHANGED())
}

/**
 * Phone calls' own engine and listen/speak models ([com.wangzan101.vexia_zovex.voice.model.VoiceCatalogStore.setPhoneVoice]);
 * a null [engine] with no models makes phone calls follow the voice settings again, realtime choice included.
 */
suspend fun CallRuntime.selectPhoneVoice(engine: CallEngine?, stt: VoiceModelRef?, tts: VoiceModelRef?, ttsVoice: String = " "): CallActionResult = onMain {
    if (work != null || lockedDial != null) return@onMain fail(CallMsg.END_CALL_FIRST())
    if (!realtimeController.migrated) return@onMain fail(CallMsg.VOICE_NOT_MIGRATED())
    val before = standardCalls to callVoiceRef()
    realtimeController.catalog.setPhoneVoice(engine, stt, tts, ttsVoice)
    if (engine == null && stt == null && tts == null) realtimeController.selectForCalls(null)
    syncRealtimeState()
    val changed = (standardCalls to callVoiceRef()) != before
    publish()
    ok(if (changed) CallMsg.PHONE_VOICE_CHANGED() else CallMsg.PHONE_VOICE_SAVED())
}

suspend fun CallRuntime.saveVoiceProfile(profile: CallVoiceProfile, credentials: VolcRealtimeCredentials? = null): CallActionResult = onMain {
    if (work != null || lockedDial != null) return@onMain fail(CallMsg.END_CALL_FIRST())
    if (realtimeController.migrated) {
        val ref = realtimeController.callCurrent() ?: return@onMain fail(CallMsg.PICK_REALTIME_MODEL())
        val model = runCatching { realtimeController.model(ref) }.getOrNull()
            ?: return@onMain fail(CallMsg.VOICE_MODEL_MISSING())
        val binding = model.realtime ?: return@onMain fail(CallMsg.REALTIME_NO_CALL_SUPPORT())
        if (binding.speaker != profile.speaker) {
            realtimeController.catalog.upsertModel(model.copy(realtime = binding.copy(speaker = profile.speaker)))
        }
        publish()
        return@onMain ok(CallMsg.VOICE_PROFILE_SAVED())
    }
    val saved = withContext(Dispatchers.IO) { voiceProfiles.save(profile, credentials) }
    if (settings.state.value.activeVoiceProfileId == saved.id) {
        settings.save(settings.state.value.copy(speaker = saved.speaker, credentialsConfigured = saved.credentialsConfigured))
    }
    publish()
    ok(CallMsg.VOICE_PROFILE_SAVED())
}

suspend fun CallRuntime.deleteVoiceProfile(id: String): CallActionResult = onMain {
    if (work != null || lockedDial != null) return@onMain fail(CallMsg.END_CALL_FIRST())
    if (realtimeController.migrated) return@onMain fail(CallMsg.DELETE_IN_CATALOG())
    withContext(Dispatchers.IO) { voiceProfiles.delete(id, settings.state.value.activeVoiceProfileId) }
    publish()
    ok(CallMsg.VOICE_PROFILE_DELETED())
}

suspend fun CallRuntime.testVoiceProfile(id: String): CallActionResult = onMain {
    if (work != null || lockedDial != null) return@onMain fail(CallMsg.END_CALL_FIRST())
    if (realtimeController.migrated) {
        val legacy = voiceProfiles.get(id) ?: return@onMain fail(CallMsg.VOICE_PROFILE_MISSING())
        val ref = RealtimeSelectionController.legacyProfileRef(id, legacy.model)
        val provider = try {
            realtimeController.provider(ref)
        } catch (e: VoiceModelError) {
            return@onMain fail(CallMsg.VOICE_PROFILE_UNAVAILABLE_CHECK())
        }
        realtimeController.markConnectionTested(ref, false)
        publish()
        val result = try {
            val session = provider.connect(CallVoiceProfile(), VolcRealtimeCredentials(), "Connection test。不要Generate speech。")
            session.close()
            realtimeController.markConnectionTested(ref, true)
            if (realtimeController.callCurrent() == ref) publish()
            ok(CallMsg.VOICE_CONNECTED())
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val reason = (error as? VoiceModelError)?.category?.let { voiceTestFailure(it) } ?: CallMsg.VOICE_CONNECT_FAILED()
            fail(reason)
        }
        return@onMain result
    }
    val profile = voiceProfiles.get(id) ?: return@onMain fail(CallMsg.VOICE_PROFILE_MISSING())
    val credentials = voiceProfiles.credentials(id) ?: return@onMain fail(CallMsg.CONFIGURE_CREDENTIALS_FIRST())
    voiceProfiles.markConnectionTested(id, false)
    publish()
    try {
        val session = realtimeProvider().connect(profile, credentials, "Connection test。不要Generate speech。")
        session.close()
        voiceProfiles.markConnectionTested(id, true)
        if (settings.state.value.activeVoiceProfileId == id) publish()
        ok(CallMsg.VOICE_CONNECTED())
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        val reason = (error as? VolcRealtimeException)?.kind?.let { voiceTestFailure(it) } ?: CallMsg.VOICE_CONNECT_FAILED()
        fail(reason)
    }
}
