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
 * Why this exists (verdict HP user 2026-12-27 18:22 + 2026-12-28, UI
 * Inggris total: Guest listener / Settings / Playback / Home / Library):
 * Euristic's primary users are Indonesian, but the old default was
 * follow-system — and on the user's phone the system language list
 * starts with English, so follow-system *legitimately* resolved to
 * English. Older builds also persisted a default "en" (and a stale
 * English AppCompat per-app locale) that the user never chose.
 * [MainActivity][com.app.euristic.MainActivity] is a ComponentActivity,
 * not an AppCompatActivity, so nothing else corrected it either.
 *
 * Rules now:
 * - DEFAULT IS INDONESIAN: with no explicit choice the UI is Bahasa
 *   Indonesia (values-in), whatever the system language list says.
 *   A stored tag without an explicit pick is stale-default data from
 *   old builds and is migrated to the default, never honoured.
 * - Follow-system still exists, but only as an explicit picker choice
 *   ([SYSTEM_TAG]); the *system* language then comes from
 *   `Resources.getSystem().configuration.locales`, which per-app
 *   locales and [Locale.setDefault] cannot contaminate.
 * - A manual id/en/zh-CN choice always wins over the system.
 * - The resolved tag is pushed to AppCompat per-app locales (clears the
 *   stale value, keeps Android 13+ app-language settings consistent;
 *   cleared entirely for follow-system) and the activity context is
 *   wrapped with it in attachBaseContext, so resources are correct on
 *   every API level even though the activity is not an
 *   AppCompatActivity.
 */
object AppLocale {

    /** Supported tags, in picker order. */
    val SUPPORTED: List<String> = listOf("id", "en", "zh-CN")

    /** Language shown until the user explicitly picks another one. */
    const val DEFAULT_TAG: String = "id"

    /** Explicit picker value for follow-system (never a default). */
    const val SYSTEM_TAG: String = "system"

    // Bumped by every apply(). EuristicApp's startup apply is async
    // (DataStore read on IO, apply on Main): without this, a language
    // picked in Settings — or MainActivity's own loaded-settings
    // apply — landing while that read is in flight gets overwritten
    // by the stale startup value (cache mirror, Locale default and
    // per-app locale all revert). The startup path captures the
    // generation in Application.onCreate and skips its apply if it
    // moved. wrap() deliberately does not bump: attachBaseContext
    // runs on every recreate and is not a new decision.
    private val applyGenerationCounter =
        java.util.concurrent.atomic.AtomicInteger(0)

    fun applyGeneration(): Int = applyGenerationCounter.get()

    internal fun nextApplyGeneration(): Int =
        applyGenerationCounter.incrementAndGet()

    private const val PREFS = "euristic_locale"
    private const val KEY_SETTING_TAG = "language_tag"
    // v2: one-time reset (verdict HP 2026-12-29, UI still English on the
    // release build). The v1 flag could be set without the user meaning
    // "English forever" (picker exploration / stale per-app locale), so
    // everyone returns to the Indonesian default once; a deliberate
    // pick after this build marks v2 and sticks.
    internal const val KEY_EXPLICIT = "language_explicit_v2"

    /**
     * True once the user has actually picked a language in the picker.
     * Builds before this fix persisted a default "en" into DataStore on
     * any settings write, so a stored non-blank tag alone does NOT
     * prove a deliberate choice (verdict HP 2026-12-28: UI English
     * total). Any non-explicit stored value is stale-default data and
     * migrates to [DEFAULT_TAG]; the picker (and backup restore) mark
     * explicit. Note the one-time cost: a language picked in a build
     * older than the explicit flag is reset to Indonesian once and can
     * simply be picked again.
     */
    fun isExplicitChoice(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_EXPLICIT, false)

    fun markExplicitChoice(context: Context) {
        // A new explicit pick invalidates the apply() short-circuit
        // cache: the same tag string can change meaning (stale
        // default -> deliberate choice).
        lastApplied = null
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_EXPLICIT, true) }
    }

    // Last (resolved, effective) pair apply() actually pushed.
    // apply() is called from startup, MainActivity and Settings on
    // every settings emission; without this each call re-read prefs,
    // re-wrote the cache mirror, re-set Locale default and re-queried
    // AppCompat locales even when nothing changed (Gemini ronde 3).
    @Volatile
    private var lastApplied: Pair<String, String>? = null

    /**
     * Pure decision: the setting value that is actually in force.
     * No explicit choice -> [DEFAULT_TAG] (Indonesian), regardless of
     * the stored stale value ("", "en", "zh", ...) or the system list.
     * Explicit choice -> that tag; explicit blank/unknown is the old
     * picker's follow-system value and becomes [SYSTEM_TAG].
     */
    fun resolvedSettingTag(settingTag: String?, explicitChoice: Boolean): String {
        if (!explicitChoice) return DEFAULT_TAG
        if (settingTag.orEmpty().trim().equals(SYSTEM_TAG, ignoreCase = true)) {
            return SYSTEM_TAG
        }
        return normalize(settingTag) ?: SYSTEM_TAG
    }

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
     * Pure decision: manual [settingTag] wins; [SYSTEM_TAG] follows the
     * first supported language in [systemLanguages] (the device's
     * ordered preference list, English resources if none of id/en/zh);
     * blank/unknown means no choice was made and yields [DEFAULT_TAG]
     * (Indonesian) — never the system language.
     */
    fun effectiveTag(settingTag: String?, systemLanguages: List<String>): String {
        normalize(settingTag)?.let { return it }
        if (settingTag.orEmpty().trim().equals(SYSTEM_TAG, ignoreCase = true)) {
            for (language in systemLanguages) {
                normalize(language)?.let { return it }
            }
            return "en"
        }
        return DEFAULT_TAG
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
     * a stale English per-app locale under the Indonesian default.
     * Returns the effective tag; callers recreate the activity
     * when it differs from the activity's current configuration language.
     */
    fun apply(context: Context, settingTag: String): String {
        nextApplyGeneration()
        val resolved = resolvedSettingTag(settingTag, isExplicitChoice(context))
        val effective = effectiveTag(resolved)
        // Short-circuit: this exact decision is already in force
        // (cache mirror, Locale default and per-app locale were
        // pushed by the previous apply). Generation still bumps
        // above, so the startup-race guard keeps its semantics.
        if (lastApplied == resolved to effective) return effective
        cacheSettingTag(context, resolved)
        Locale.setDefault(Locale.forLanguageTag(effective))
        val current = AppCompatDelegate.getApplicationLocales()
        if (resolved == SYSTEM_TAG) {
            // Follow-system: no per-app locale at all, so Android (and
            // the wrap below) tracks the device language; also clears
            // any stale per-app English left by old builds.
            if (!current.isEmpty) {
                AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.getEmptyLocaleList(),
                )
            }
        } else {
            val currentLanguages =
                (0 until current.size()).map { current[it]?.language.orEmpty() }
            if (!isApplied(currentLanguages, effective)) {
                AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(effective),
                )
            }
        }
        lastApplied = resolved to effective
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
        val resolved = resolvedSettingTag(settingTag, isExplicitChoice(base))
        val effective = effectiveTag(resolved)
        // Resource qualifier is the legacy values-in; some OEM/Android
        // versions fail to match it from a modern "id" configuration
        // locale and silently fall back to English default resources.
        val locale = if (effective == "id") {
            @Suppress("DEPRECATION") Locale("in", "ID")
        } else {
            Locale.forLanguageTag(effective)
        }
        // Short-circuit: base already resolves in the effective
        // language (the common recreate path) -- wrapping again
        // would allocate a Configuration + context for nothing.
        val current = base.resources.configuration.locales
        if (!current.isEmpty &&
            normalize(current[0].language) == normalize(effective)
        ) {
            if (normalize(Locale.getDefault().language) != normalize(effective)) {
                Locale.setDefault(locale)
            }
            return base
        }
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }
}
