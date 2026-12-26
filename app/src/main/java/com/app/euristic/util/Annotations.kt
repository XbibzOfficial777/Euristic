package com.app.euristic.util

import com.google.errorprone.annotations.CheckReturnValue
import org.checkerframework.checker.nullness.qual.NonNull
import org.jetbrains.annotations.Contract
import org.jetbrains.annotations.VisibleForTesting
import javax.annotation.CheckForNull

/**
 * Small contract helpers carrying the compileOnly annotation libraries
 * (JetBrains Annotations, Checker Framework, Error Prone, JSR-305) so Java
 * and Kotlin callers share the same nullness/purity contracts.
 */
object Contracts {

    /** Trimmed song id, or null when blank. */
    @CheckReturnValue
    @CheckForNull
    @Contract(pure = true)
    fun songIdOrNull(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    @CheckReturnValue
    @Contract(pure = true)
    fun requireSongId(@NonNull raw: String): String =
        songIdOrNull(raw) ?: throw IllegalArgumentException("song id must not be blank")

    @VisibleForTesting
    fun isBlankId(raw: String?): Boolean = songIdOrNull(raw) == null
}
