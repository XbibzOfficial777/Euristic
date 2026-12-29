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
        super.onCreate()
        // Prewarm Rive native runtime off the main thread: first
        // splash frame used to pay Rive.init (native lib load) inline
        // in the AndroidView factory, holding a black window on a
        // fresh install (user 2026-12-30: hitam lama lalu FC).
        Thread {
            val _ = runCatching { app.rive.runtime.kotlin.core.Rive.init(this) }
        }.apply { name = "rive-prewarm"; isDaemon = true; start() }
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
        val _ = runCatching { com.app.euristic.releases.ReleaseScheduler.refreshAsync(this) }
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
