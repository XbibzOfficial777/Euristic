package com.app.euristic.util

import com.app.euristic.shared.AtomicCounter
import kotlinx.atomicfu.atomic

/**
 * Monotonic request sequencer (atomicfu): only the latest issued request may
 * publish its result, which keeps search/import races from overwriting newer
 * state.
 */
class RequestSequencer {
    private val issued = AtomicCounter()
    private val latest = atomic(0L)

    fun next(): Long {
        val id = issued.increment()
        latest.value = id
        return id
    }

    fun isLatest(id: Long): Boolean = latest.value == id

    fun invalidate() {
        latest.value = issued.increment()
    }
}
