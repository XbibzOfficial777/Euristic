package com.app.euristic.shared;

import com.google.errorprone.annotations.CheckReturnValue;
import com.google.errorprone.annotations.Immutable;
import com.google.j2objc.annotations.ObjectiveCName;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.NullMarked;

import javax.annotation.CheckForNull;
import javax.annotation.concurrent.ThreadSafe;

/**
 * Java interop surface for shared code. The annotation libraries are
 * compileOnly: they document nullness/threading contracts for Java callers
 * and static checkers without shipping in the APK.
 */
@NullMarked
@ThreadSafe
@Immutable
@ObjectiveCName("EuristicJavaInterop")
public final class JavaInterop {

    private JavaInterop() {
    }

    /** Normalized match key for a title/artist pair; never null. */
    @CheckReturnValue
    @Contract(pure = true)
    @NotNull
    public static String matchKey(@NonNull String title, @NonNull String artist) {
        return TrackMatch.INSTANCE.normalize(title + " " + artist);
    }

    /** Normalized text, or null when the input has no matchable tokens. */
    @CheckReturnValue
    @CheckForNull
    public static @Nullable String matchKeyOrNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String normalized = TrackMatch.INSTANCE.normalize(value);
        return normalized.isEmpty() ? null : normalized;
    }
}
