package com.rarestardev.turbodownloader.utils

/**
 * Limits how often a progress notification is re-posted per key (since 1.6.0).
 *
 * Android drops notification updates from an app that posts too often (roughly more than
 * ~5-10 per second), which makes the status bar look frozen. The download service receives a
 * new state map whenever *any* download changes, so without this every running download would
 * be re-posted many times per second. One update per [intervalMillis] is allowed per key.
 * Not thread-safe; call it from one thread (the service collects on the main thread).
 */
class NotificationThrottle(private val intervalMillis: Long = DEFAULT_INTERVAL_MILLIS) {

    private val lastPosted = HashMap<Any, Long>()

    /** True when [key] was never posted or its last post is at least [intervalMillis] old. */
    fun shouldPost(key: Any, nowMillis: Long): Boolean {
        val last = lastPosted[key]
        if (last != null && nowMillis - last < intervalMillis) return false
        lastPosted[key] = nowMillis
        return true
    }

    /** Forgets [key] so its next update (e.g. after pause/resume) is posted immediately. */
    fun reset(key: Any) {
        lastPosted.remove(key)
    }

    /** Default values. */
    companion object {
        /** Default minimum time between two posts of the same key: one second. */
        const val DEFAULT_INTERVAL_MILLIS = 1_000L
    }
}
