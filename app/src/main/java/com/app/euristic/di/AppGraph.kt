package com.app.euristic.di

import android.content.Context
import com.app.euristic.data.EuristicDatabase
import com.app.euristic.data.LibraryStore
import com.app.euristic.data.SettingsStore
import com.app.euristic.shared.SharedFactory
import com.app.euristic.util.CachePolicy
import com.app.euristic.util.Http
import com.app.euristic.util.RequestSequencer
import dagger.BindsInstance
import dagger.Component
import dagger.Module
import dagger.Provides
import okhttp3.OkHttpClient
import javax.inject.Named
import javax.inject.Qualifier
import javax.inject.Singleton

/** Qualifier for the short-timeout HTTP client (lyrics/metadata). */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class FastHttp

/** Qualifier for the default HTTP client (streams/downloads/artwork). */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class DefaultHttp

@Module
class AppModule {

    @Provides
    @Singleton
    fun libraryStore(context: Context): LibraryStore = LibraryStore.getInstance(context)

    @Provides
    @Singleton
    fun settingsStore(context: Context): SettingsStore = SettingsStore(context)

    @Provides
    @Singleton
    fun database(context: Context): EuristicDatabase = EuristicDatabase.create(context)

    @Provides
    @Singleton
    @DefaultHttp
    fun defaultHttpClient(): OkHttpClient = Http.client

    @Provides
    @Singleton
    @FastHttp
    fun fastHttpClient(): OkHttpClient = Http.fastClient

    @Provides
    @Singleton
    @Named("matchThreshold")
    fun matchThreshold(): Int = 55

    @Provides
    @Singleton
    fun sharedFactory(@Named("matchThreshold") threshold: Int): SharedFactory =
        SharedFactory.create(threshold)

    @Provides
    @Singleton
    fun cachePolicy(): CachePolicy = CachePolicy.fromMegabytes(1024, 256, wifiOnly = false)

    @Provides
    @Singleton
    fun requestSequencer(): RequestSequencer = RequestSequencer()
}

/**
 * App dependency graph (Dagger + javax.inject). Access via
 * `(application as EuristicApp).graph`. The shared module's Jakarta factory
 * is provided here as a plain object; the two DI systems stay separate.
 */
@Singleton
@Component(modules = [AppModule::class])
interface AppGraph {
    fun context(): Context
    fun libraryStore(): LibraryStore
    fun settingsStore(): SettingsStore
    fun database(): EuristicDatabase

    @DefaultHttp
    fun defaultHttpClient(): OkHttpClient

    @FastHttp
    fun fastHttpClient(): OkHttpClient

    fun sharedFactory(): SharedFactory
    fun cachePolicy(): CachePolicy
    fun requestSequencer(): RequestSequencer

    @Component.Factory
    interface Factory {
        fun create(@BindsInstance context: Context): AppGraph
    }
}
