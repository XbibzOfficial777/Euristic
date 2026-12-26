package com.app.euristic.util;

import com.google.auto.value.AutoValue;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.NullMarked;

import javax.annotation.concurrent.ThreadSafe;

/**
 * One playlist-import match decision (AutoValue): which candidate won for a
 * track and with what score. candidateIndex -1 means no acceptable match.
 */
@AutoValue
@NullMarked
@Immutable
@ThreadSafe
public abstract class ImportMatch {

    public abstract int trackIndex();

    public abstract int candidateIndex();

    public abstract int score();

    public boolean matched() {
        return candidateIndex() >= 0;
    }

    public static ImportMatch create(int trackIndex, int candidateIndex, int score) {
        return new AutoValue_ImportMatch(trackIndex, candidateIndex, score);
    }
}
