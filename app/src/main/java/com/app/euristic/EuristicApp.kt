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
import kotlinx.coroutines.SupervisorJob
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

    /**
     * Process-lifetime scope for startup fire-and-forget work. One
     * supervised scope instead of an ad-hoc CoroutineScope per launch
     * (unstructured, and one child's failure would cancel siblings
     * sharing the implicit job). Never cancelled: Application scope,
     * bounded one-shot jobs only — nothing long-lived belongs here.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Auto-updater: periodic background checks, stale APK cleanup,
        // and one initial check so a new release is found without the
        // user ever opening About. All three are fire-and-forget on
        // the manager's own scope; nothing here blocks startup, and a
        // failure must never take the app down with it.
        // Ditunda 4 dtk: jangan bersaing dengan first frame/splash
        // (profil startup 2026-12-30: antrean hitam lama).
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            val _ = runCatching {
                val updates = com.app.euristic.update.UpdateManager.get(this)
                updates.schedulePeriodicChecks()
                updates.cleanupOldApks()
                updates.check(false)
            }
            val _ = runCatching {
                com.app.euristic.releases.ReleaseScheduler.refreshAsync(this)
            }
            appScope.launch {
                val _ = runCatching { CacheManager.enforceOnStartup(applicationContext) }
            }
        }, 4_000L)
        // New-release check for followed artists: reconcile the
        // periodic work with the toggle + followed count (schedules
        // only when both say so, cancels otherwise). Off-main, KEEP
        // policy, so this never pushes the next check out.
        // IO, not Main: this read raced the first frame for the main
        // thread, and going through `graph` forced Dagger graph
        // creation at startup for one settings read (the DataStore
        // delegate is a per-file singleton, so a direct SettingsStore
        // is the same store AppViewModel uses). Only the locale apply
        // (AppCompatDelegate) hops back to Main.
        // Captured before the async read: if any apply() lands while
        // it is in flight (Settings picker, MainActivity's loaded-
        // settings apply), that newer decision wins and this stale
        // startup value must not overwrite it.
        val localeGenerationAtStart =
            com.app.euristic.util.AppLocale.applyGeneration()
        appScope.launch {
            val _ = runCatching {
                val settings =
                    com.app.euristic.data.SettingsStore(applicationContext)
                        .settings.first()
                // Blank = never picked: AppLocale defaults to
                // Indonesian and overwrites any stale English per-app
                // locale; only an explicit "system" follows the device
                // language (verdict 2026-12-28: English everywhere).
                withContext(Dispatchers.Main) {
                    if (com.app.euristic.util.AppLocale.applyGeneration() ==
                        localeGenerationAtStart
                    ) {
                        com.app.euristic.util.AppLocale.apply(
                            applicationContext, settings.languageTag,
                        )
                    }
                }
            }
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val cacheDir = File(cacheDir, "artwork").apply { mkdirs() }
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { graph.defaultHttpClient() }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    // 20% (was 12): scroll-back hits instead of
                    // re-decoding covers evicted mid-fling.
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            // Ordered image pipeline (user verdict 2027-01-01: covers
            // render "all at once, not in sequence" and the app lags).
            // Coil defaults fetch/decode with wide parallelism, so a
            // home screen enqueues 30+ covers that download+decode
            // simultaneously, saturating the Helio G99 cores and
            // bunching GPU texture uploads into the scroll frames.
            // Cap fetch at 4 / decode at 2: covers arrive roughly in
            // enqueue (top-to-bottom) order and two cores stay free
            // for composition/render.
            .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(4))
            .decoderCoroutineContext(Dispatchers.Default.limitedParallelism(2))
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.toOkioPath())
                    .maxSizeBytes(graph.cachePolicy().imageCacheBytes())
                    .build()
            }
            // No crossfade: every cover arrival animated alpha for
            // 120ms, so a batch of images kept the whole screen
            // redrawing while scrolling (Artwork already opted out;
            // HomeArtwork and plain AsyncImage inherited this).
            .crossfade(false)
            .build()
    }
}
