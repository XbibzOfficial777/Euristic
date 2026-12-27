package com.app.euristic.data

/**
 * Rapid-tap gate for like/unlike: a second toggle of the same song inside
 * [LIKE_TOGGLE_GATE_MS] is a double-tap accident, not an intentional
 * unlike, so it is ignored instead of toggling straight back.
 * LibraryStore applies it centrally, so every surface (Now Playing,
 * mini-player, queue swipe, lockscreen command, Ask) shares one gate and
 * the heart state can never flip twice from one fast double-tap.
 */
const val LIKE_TOGGLE_GATE_MS = 350L

fun likeToggleAccepted(
    lastToggleMs: Long,
    nowMs: Long,
    windowMs: Long = LIKE_TOGGLE_GATE_MS,
): Boolean = lastToggleMs <= 0L || nowMs - lastToggleMs >= windowMs
