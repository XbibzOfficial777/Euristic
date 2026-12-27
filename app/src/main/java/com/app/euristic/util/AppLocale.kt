package com.app.euristic.util

import android.content.Context
import androidx.core.content.edit
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * Single source of truth for the in-app language (id / en / zh-CN).
 *
 * Why this exists (verdict HP user 2026-12-27 18:22, UI Inggris semua di
 * locale Indonesia): the old follow-system path read
 * [Locale.getDefault], which AppCompat's per-app locale had already
 * overwritten with a stale English value from an older build — so
 * "follow system" resolved to English, re-applied English, and could
 * never recover. [MainActivity][com.app.euristic.MainActivity] is a
 * ComponentActivity, not an AppCompatActivity, so nothing else corrected
 * it either.
 *
 * Rules now:
 * - The *system* language always comes from
 *   `Resources.getSystem().configuration.locales`, which per-app locales
 *   and [Locale.setDefault] cannot contaminate.
 * - A blank setting means follow that system language for real; any
 *   stale per-app locale is overwritten with the resolved tag.
 * - A manual id/en/zh-CN choice always wins over the system.
 * - The resolved tag is pushed to AppCompat per-app locales (clears the
 *   stale value, keeps Android 13+ app-language settings consistent)
 *   and the activity context is wrapped with it in attachBaseContext, so
 *   resources are correct on every API level even though the activity
 *   is not an AppCompatActivity.
 */
object AppLocale {

    /** Supported tags, in picker order. */
    val SUPPORTED: List<String> = listOf("id", "en", "zh-CN")

    private const val PREFS = "euristic_locale"
    private const val KEY_SETTING_TAG = "language_tag"

    /** Normalize any language/tag spelling to a supported tag, or null. */
    fun normalize(tag: String?): String? {
        val language = tag.orEmpty().trim().lowercase()
            .substringBefore('-').substringBefore('_')
        return when (language) {
            "id", "in" -> "id" // "in" is the legacy ISO code Android still emits
            "en" -> "en"
            "zh" -> "zh-CN"
            else -> null
        }
    }

    /**
     * Pure decision: manual [settingTag] wins; blank/unknown follows the
     * first supported language in [systemLanguages] (the device's ordered
     * preference list); a system with none of id/en/zh falls back to en
     * (the default resources).
     */
    fun effectiveTag(settingTag: String?, systemLanguages: List<String>): String {
        normalize(settingTag)?.let { return it }
        for (language in systemLanguages) {
            normalize(language)?.let { return it }
        }
        return "en"
    }

    /**
     * Pure decision: does the currently applied app language
     * ([currentLanguages], e.g. the activity configuration locales or the
     * AppCompat per-app list) already equal [effectiveTag]? Compared on
     * normalized language so "in" vs "id" never triggers a recreate loop.
     */
    fun isApplied(currentLanguages: List<String>, effectiveTag: String): Boolean =
        normalize(currentLanguages.firstOrNull()) == normalize(effectiveTag)

    /** Device system languages, immune to per-app locale contamination. */
    fun systemLanguages(): List<String> {
        val locales = Resources.getSystem().configuration.locales
        return (0 until locales.size()).map { locales[it].language }
    }

    fun effectiveTag(settingTag: String?): String =
        effectiveTag(settingTag, systemLanguages())

    /**
     * Synchronous mirror of the persisted setting so attachBaseContext can
     * wrap the very first activity context before DataStore has loaded.
     * Written on every apply; the DataStore value stays authoritative and
     * re-applies (with recreate) if it ever disagrees.
     */
    fun cachedSettingTag(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SETTING_TAG, "").orEmpty()

    fun cacheSettingTag(context: Context, settingTag: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_SETTING_TAG, settingTag) }
    }

    /**
     * Resolve + apply [settingTag]: mirror it for attachBaseContext, set
     * the JVM default (date/number formatting, InnerTube hl) and overwrite
     * the AppCompat per-app locale when it differs — this is what clears
     * a stale English per-app locale under a blank (follow-system)
     * setting. Returns the effective tag; callers recreate the activity
     * when it differs from the activity's current configuration language.
     */
    fun apply(context: Context, settingTag: String): String {
        cacheSettingTag(context, settingTag)
        val effective = effectiveTag(settingTag)
        Locale.setDefault(Locale.forLanguageTag(effective))
        val current = AppCompatDelegate.getApplicationLocales()
        val currentLanguages = (0 until current.size()).map { current[it]?.language.orEmpty() }
        if (!isApplied(currentLanguages, effective)) {
            AppCompatDelegate.setApplicationLocales(
                LocaleListCompat.forLanguageTags(effective),
            )
        }
        return effective
    }

    /**
     * Wrap [base] so its resources resolve in the effective language.
     * Called from MainActivity.attachBaseContext with the cached setting;
     * on Android 13+ this agrees with the per-app locale [apply] sets, and
     * below that it is the only thing making the language take effect for
     * a ComponentActivity.
     */
    fun wrap(base: Context, settingTag: String): Context {
        val effective = effectiveTag(settingTag)
        val locale = Locale.forLanguageTag(effective)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }
}
