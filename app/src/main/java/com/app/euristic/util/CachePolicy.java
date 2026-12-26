package com.app.euristic.util;

import com.google.auto.value.AutoValue;
import com.google.errorprone.annotations.CheckReturnValue;
import com.google.errorprone.annotations.Immutable;
import com.google.j2objc.annotations.ObjectiveCName;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NullMarked;

import javax.annotation.concurrent.ThreadSafe;

/**
 * Immutable cache policy (AutoValue). Sizes come from settings; the Wi-Fi
 * flag gates prefetch/cache fills on metered networks. Annotation libraries
 * are compileOnly contracts for Java callers and static checkers.
 */
@AutoValue
@NullMarked
@Immutable
@ThreadSafe
@ObjectiveCName("EuristicCachePolicy")
public abstract class CachePolicy {

    public abstract long audioCacheBytes();

    public abstract long imageCacheBytes();

    public abstract boolean wifiOnly();

    @CheckReturnValue
    @Contract(pure = true)
    public boolean allowsFill(boolean onWifi, boolean metered) {
        return !wifiOnly() || (onWifi && !metered);
    }

    @NonNull
    public static CachePolicy create(long audioCacheBytes, long imageCacheBytes, boolean wifiOnly) {
        return builder()
                .audioCacheBytes(Math.max(0L, audioCacheBytes))
                .imageCacheBytes(Math.max(0L, imageCacheBytes))
                .wifiOnly(wifiOnly)
                .build();
    }

    @NonNull
    public static CachePolicy fromMegabytes(int audioMb, int imageMb, boolean wifiOnly) {
        return create(audioMb * 1024L * 1024L, imageMb * 1024L * 1024L, wifiOnly);
    }

    @NonNull
    public static Builder builder() {
        return new AutoValue_CachePolicy.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder audioCacheBytes(long value);

        public abstract Builder imageCacheBytes(long value);

        public abstract Builder wifiOnly(boolean value);

        public abstract CachePolicy build();
    }
}
