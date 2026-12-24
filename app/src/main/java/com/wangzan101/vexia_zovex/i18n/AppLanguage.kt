package com.wangzan101.vexia_zovex.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.util.ULocale
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The app UI language: follow the system, or pick one of the entries below. English is the default
 * resource set (`values/`); there are no other locale resource folders, so every selection renders the
 * English resources.
 *
 * From Android 13 the system "App languages" setting manages this (LocaleManager): the system remembers
 * the choice, applies it process-wide and recreates the UI, and the system setting and the in-app switch
 * are the same value. Android 11 and 12 have no such setting, so the choice is stored locally here,
 * applied to the UI Context via [wrap] and to non-UI text lookups via [resources], recreating the current
 * screen after a change.
 */
enum class AppLanguage(val tag: String?, val speechTag: String?) {
    System(null, null),
    SimplifiedChinese("zh-Hans", "zh-CN"),
    TraditionalChinese("zh-Hant", "zh-TW"),
    Uyghur("ug", "ug-CN"),
    UyghurLatin("ug-Latn", "ug-CN"),
    Arabic("ar", "ar-MA"),
    Persian("fa", "fa-IR"),
    English("en", "en-US"),
    Japanese("ja", "ja-JP"),
    Korean("ko", "ko-KR"),
    Spanish("es", "es-ES"),
    Portuguese("pt", "pt-BR"),
    Russian("ru", "ru-RU"),
    Indonesian("id", "id-ID"),
    Turkish("tr", "tr-TR"),
    Vietnamese("vi", "vi-VN");

    /** Language code (without script and region); null when following the system. */
    val language: String? get() = tag?.let { Locale.forLanguageTag(it).language.let(::modernCode) }

    companion object {
        private const val PREFS = "app_language"
        private const val KEY_TAG = "tag"
        private const val KEY_PROMPTED = "language_prompted"

        /** Whether the first-run/update language prompt has already been shown. */
        fun hasPrompted(context: Context): Boolean =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PROMPTED, false)

        /** Marks the prompt as shown or a language as chosen, so we stop asking proactively. */
        fun markPrompted(context: Context) {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PROMPTED, true).apply()
        }

        /** Language chosen on Android 12 and below; null means follow the system. Read once per process, updated on change. */
        @Volatile
        private var legacyTag: String? = null
        @Volatile
        private var legacyLoaded = false

        /** Resources built for the chosen language on Android 12 and below; they swap with the language. */
        @Volatile
        private var cached: Pair<String, Resources>? = null

        private val systemManaged get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        fun current(context: Context): AppLanguage = fromTag(
            if (systemManaged) {
                context.getSystemService(LocaleManager::class.java).applicationLocales.takeUnless { it.isEmpty }?.get(0)?.toLanguageTag()
            } else {
                legacy(context)
            },
        )

        /**
         * The language that actually takes effect: a chosen language is returned as is; when following the
         * system, the current system language maps to a supported entry (Chinese splits by script,
         * unsupported falls to English). Used wherever the UI needs a definite language tag for stay-put
         * notes, language instructions and similar, and the user's explicit choice is unavailable — so
         * "follow the system" is never mistaken for Chinese.
         */
        fun resolved(context: Context): AppLanguage {
            val cur = current(context)
            if (cur != System) return cur
            return fromTag(Locale.getDefault().toLanguageTag())
        }

        /**
         * Language tag used for speaking scenarios (phone calls, voice briefings): the chosen language's
         * tag when one is chosen; when following the system the current system language is passed straight
         * through (not mapped to the supported UI languages like [resolved]), so languages with no UI
         * translation but which the model can speak — Hebrew, for example — are still used instead of
         * falling back to English.
         */
        fun spokenTag(language: AppLanguage, system: Locale = Locale.getDefault()): String =
            if (language != System) language.tag ?: English.tag!!
            else system.toLanguageTag().takeIf { it.isNotBlank() } ?: English.tag!!

        /** Which entry a language tag maps to: see [fromTag]; when the tag omits a script, a conventional one is filled in per ICU practice. */
        fun fromTag(tag: String?): AppLanguage = fromTag(tag) { ULocale.addLikelySubtags(ULocale.forLanguageTag(it)).script }

        /**
         * Chinese splits by script: a written or [likelyScript]-filled Hant means Traditional Chinese, other
         * Chinese means Simplified; Uyghur splits by script: an explicit Latn means Latin Uyghur, otherwise
         * Arabic-script Uyghur; other languages match an entry by language code (region ignored), with no
         * match falling to English. A stored zh-Hans from the old "Chinese" choice is still Simplified.
         */
        internal fun fromTag(tag: String?, likelyScript: (String) -> String): AppLanguage {
            if (tag.isNullOrEmpty()) return System
            val l = Locale.forLanguageTag(tag)
            val code = modernCode(l.language)
            if (code == "zh") return if (l.script.ifEmpty { likelyScript(tag) } == "Hant") TraditionalChinese else SimplifiedChinese
            // Uyghur is Latin-script only when Latn is explicit; everything else is Arabic script
            if (code == "ug") return if (l.script == "Latn") UyghurLatin else Uyghur
            return entries.firstOrNull { it.tag != null && it.language == code } ?: English
        }

        /** On Android java.util.Locale still uses legacy codes for a few languages (Indonesian is in, Hebrew is iw…); normalize to current codes before comparing. */
        internal fun modernCode(language: String): String = when (language) {
            "in" -> "id"
            "iw" -> "he"
            "ji" -> "yi"
            else -> language
        }

        /** Switch language and recreate the UI. From Android 13 this is handed to the system (which recreates the UI itself); before that the choice is stored locally and the UI around [context] is recreated. */
        fun set(context: Context, language: AppLanguage) {
            markPrompted(context)
            if (systemManaged) {
                context.getSystemService(LocaleManager::class.java).applicationLocales =
                    language.tag?.let(LocaleList::forLanguageTags) ?: LocaleList.getEmptyLocaleList()
                return
            }
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TAG, language.tag).commit()
            legacyTag = language.tag
            legacyLoaded = true
            cached = null
            applyDefaultLocale(context)
            context.activity()?.recreate()
        }

        /** When restoring a backup, write the backed-up language tag back to the system (Android 13+) or clear the in-memory cache so the next launch re-reads the old configuration. */
        fun restoreTag(context: Context, tag: String?) {
            if (systemManaged) {
                context.getSystemService(LocaleManager::class.java).applicationLocales =
                    tag?.let(LocaleList::forLanguageTags) ?: LocaleList.getEmptyLocaleList()
                return
            }
            legacyLoaded = false
            cached = null
        }

        /** Called at app start: on Android 12 and below with a chosen language, also switch the process default Locale (date and number formatting) to it. */
        fun applyDefaultLocale(context: Context) {
            if (systemManaged) return
            val locales = legacyLocales(context) ?: Resources.getSystem().configuration.locales
            Locale.setDefault(locales[0])
        }

        /** Context wrapped in the app language: used in Activity.attachBaseContext and wherever non-Activity UI is built. From Android 13 it is returned unchanged. */
        fun wrap(base: Context): Context {
            val locales = legacyLocales(base) ?: return base
            return base.createConfigurationContext(Configuration().apply { setLocales(locales) })
        }

        /**
         * Resources for text lookups outside the UI: they follow the app language. From Android 13 a second
         * copy is built from the system's remembered app language instead of using the Application's
         * resources directly: when the process was not started normally by the system (a test launch, for
         * example), those resources would still be the system language.
         */
        fun resources(app: Context): Resources {
            val tag = if (systemManaged) {
                app.getSystemService(LocaleManager::class.java).applicationLocales.takeUnless { it.isEmpty }?.toLanguageTags()
            } else {
                legacy(app)
            }
            if (tag == null) return app.resources
            cached?.takeIf { it.first == tag }?.let { return it.second }
            val r = app.createConfigurationContext(Configuration().apply { setLocales(LocaleList.forLanguageTags(tag)) }).resources
            cached = tag to r
            return r
        }

        private fun legacyLocales(context: Context): LocaleList? =
            if (systemManaged) null else legacy(context)?.let(LocaleList::forLanguageTags)

        private fun legacy(context: Context): String? {
            if (!legacyLoaded) {
                legacyTag = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, null)
                legacyLoaded = true
            }
            return legacyTag
        }

        private fun Context.activity(): Activity? {
            var c: Context? = this
            while (c is ContextWrapper) {
                if (c is Activity) return c
                c = c.baseContext
            }
            return null
        }
    }
}
