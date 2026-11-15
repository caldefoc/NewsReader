package com.newsreader.work

import java.util.concurrent.atomic.AtomicBoolean

/**
 * "Update on start" has to run once per process, not once per Activity: a rotation, or the system
 * recreating the screen after it was reclaimed, would otherwise fetch again every time. The process
 * itself is the natural boundary, so the claim is a single atomic flag rather than a timestamp.
 */
object UpdateOnStartGate {
    private val claimed = AtomicBoolean(false)

    /** @return true for the first caller in this process only. */
    fun claim(): Boolean = claimed.compareAndSet(false, true)

    fun reset() = claimed.set(false)
}
