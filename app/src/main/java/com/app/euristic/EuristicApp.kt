package com.app.euristic

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.app.euristic.di.AppGraph
import com.app.euristic.data.CacheManager
import com.app.euristic.di.DaggerAppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import java.io.File

class EuristicApp : Application(), SingletonImageLoader.Factory {

    /**
     * App dependency graph. UI obtains shared singletons via
     * `(application as EuristicApp).graph` (libraryStore, settingsStore,
     * database, qualified HTTP clients, sharedFactory, cachePolicy).
     */
    val graph: AppGraph by lazy {
        DaggerAppGraph.factory().create(applicationContext)
    }

    override fun onCreate() {
        spoofSdkIntForCiTrial()
        super.onCreate()
        // Auto-updater: periodic background checks, stale APK cleanup,
        // and one initial check so a new release is found without the
        // user ever opening About. All three are fire-and-forget on
        // the manager's own scope; nothing here blocks startup, and a
        // failure must never take the app down with it.
        val _ = runCatching {
            val updates = com.app.euristic.update.UpdateManager.get(this)
            updates.schedulePeriodicChecks()
            updates.cleanupOldApks()
            updates.check(false)
        }
        // New-release check for followed artists: reconcile the
        // periodic work with the toggle + followed count (schedules
        // only when both say so, cancels otherwise). Off-main, KEEP
        // policy, so this never pushes the next check out.
        com.app.euristic.releases.ReleaseScheduler.refreshAsync(this)
        // Re-apply the persisted per-app language before any activity shows.
        CoroutineScope(Dispatchers.IO).launch { val _ = runCatching { CacheManager.enforceOnStartup(applicationContext) } }
        // IO, not Main: this read raced the first frame for the main
        // thread, and going through `graph` forced Dagger graph
        // creation at startup for one settings read (the DataStore
        // delegate is a per-file singleton, so a direct SettingsStore
        // is the same store AppViewModel uses). Only the locale apply
        // (AppCompatDelegate) hops back to Main.
        CoroutineScope(Dispatchers.IO).launch {
            val _ = runCatching {
                val settings =
                    com.app.euristic.data.SettingsStore(applicationContext)
                        .settings.first()
                // Blank = never picked: AppLocale defaults to
                // Indonesian and overwrites any stale English per-app
                // locale; only an explicit "system" follows the device
                // language (verdict 2026-12-28: English everywhere).
                withContext(Dispatchers.Main) {
                    com.app.euristic.util.AppLocale.apply(
                        applicationContext, settings.languageTag,
                    )
                }
            }
        }
    }

    /**
     * CI experiment ONLY (tinydroid "Android 15+" trial, user order
     * 2026-12-29): debug builds made with -PspoofSdk=35 lie about
     * Build.VERSION.SDK_INT so API 31+/33+ paths (AGSL liquid glass)
     * are taken on tinydroid's AOSP 11 framework. This is a number
     * spoof, NOT Android 15: missing framework classes/methods will
     * crash or fall back, which is exactly what the trial measures.
     * Release and normal debug builds have SPOOF_SDK_INT=0.
     */
    private fun spoofSdkIntForCiTrial() {
        val target = BuildConfig.SPOOF_SDK_INT
        if (!BuildConfig.DEBUG || target <= android.os.Build.VERSION.SDK_INT) return
        val real = android.os.Build.VERSION.SDK_INT
        val ok = runCatching {
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val theUnsafe = unsafeClass.getDeclaredField("theUnsafe")
                .apply { isAccessible = true }.get(null)
            val field = android.os.Build.VERSION::class.java.getField("SDK_INT")
            val base = unsafeClass.getMethod("staticFieldBase", java.lang.reflect.Field::class.java)
                .invoke(theUnsafe, field)
            val offset = unsafeClass.getMethod("staticFieldOffset", java.lang.reflect.Field::class.java)
                .invoke(theUnsafe, field) as Long
            unsafeClass.getMethod(
                "putInt", Any::class.java, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ).invoke(theUnsafe, base, offset, target)
            android.os.Build.VERSION.SDK_INT == target
        }.getOrDefault(false)
        android.util.Log.i(
            "EURISTIC_SPOOF",
            "sdk_spoof target=$target real=$real applied=$ok now=${android.os.Build.VERSION.SDK_INT}",
        )
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val cacheDir = File(cacheDir, "artwork").apply { mkdirs() }
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { graph.defaultHttpClient() }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.12)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.toOkioPath())
                    .maxSizeBytes(graph.cachePolicy().imageCacheBytes())
                    .build()
            }
            .crossfade(120)
            .build()
    }
}
