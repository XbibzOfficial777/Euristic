package com.app.euristic.shared

import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.update

/**
 * Thread-safe monotonic counter backed by atomicfu. Used for import/match
 * progress and request sequencing where updates arrive from several
 * coroutines at once.
 */
class AtomicCounter(initial: Long = 0L) {
    private val value = atomic(initial)

    fun increment(): Long = value.incrementAndGet()
    fun add(delta: Long): Long = value.addAndGet(delta)
    fun get(): Long = value.value
    fun reset() {
        value.value = 0L
    }
}

/** Lock-free "latest value wins" cell with a change counter (atomicfu). */
class AtomicLatest<T>(initial: T) {
    private val ref = atomic(initial)
    private val changes = atomic(0L)

    fun set(value: T) {
        ref.update { value }
        changes.incrementAndGet()
    }

    fun get(): T = ref.value
    fun changeCount(): Long = changes.value
}
