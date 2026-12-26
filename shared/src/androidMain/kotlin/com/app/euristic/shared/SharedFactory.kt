package com.app.euristic.shared

import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Provider
import jakarta.inject.Singleton

/**
 * Jakarta Inject factory for shared pure-logic services. This is deliberately
 * separate from the app's Dagger graph (javax.inject): shared code must not
 * depend on Dagger, and the two graphs are never merged.
 */
@Singleton
class SharedFactory @Inject constructor(
    @Named("matchThreshold") private val matchThreshold: Provider<Int>,
) {
    /** Best candidate index for [source] using the configured threshold. */
    fun bestMatch(source: TrackRef, candidates: List<TrackRef>): Int =
        TrackMatch.bestIndex(source, candidates, matchThreshold.get())

    fun chorusStartMs(lines: List<ChorusLine>): Long? = ChorusDetector.chorusStartMs(lines)

    companion object {
        /** Manual wiring for callers without a Jakarta container. */
        fun create(matchThreshold: Int = 55): SharedFactory =
            SharedFactory(Provider { matchThreshold })
    }
}
