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
        // Re-apply the persisted per-app language before any activity shows.
        CoroutineScope(Dispatchers.IO).launch { val _ = runCatching { CacheManager.enforceOnStartup(applicationContext) } }
        CoroutineScope(Dispatchers.Main).launch {
            val _ = runCatching {
                val settings = graph.settingsStore().settings.first()
                // Blank = follow system for real: AppLocale resolves it
                // from Resources.getSystem() and overwrites any stale
                // per-app locale. Skipping blank here (the old code) let
                // a stale English per-app locale survive forever on an
                // Indonesian device (verdict 18:22).
                com.app.euristic.util.AppLocale.apply(
                    applicationContext, settings.languageTag,
                )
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
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.toOkioPath())
                    .maxSizeBytes(graph.cachePolicy().imageCacheBytes())
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
