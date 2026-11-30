package com.rarestardev.turbodownloader.utils

/**
 * Pure rule that decides whether a network counts as "connected" for starting a download
 * (since 1.6.0). No Android dependency, so it is unit tested; [NetworkMonitor] feeds it the
 * capabilities read from `ConnectivityManager`.
 *
 * A network is usable when it has `NET_CAPABILITY_INTERNET` and is not suspended
 * (`NET_CAPABILITY_NOT_SUSPENDED`, API 28+; always true below).
 *
 * `NET_CAPABILITY_VALIDATED` is intentionally **not** required. Android sets it only after its
 * captive-portal probe (Google's `connectivitycheck` endpoints) succeeds. On networks where that
 * probe is blocked or filtered (common on Iranian ISPs) a working connection stays
 * unvalidated, and requiring it would block every download. The value is still passed in so
 * the decision is explicit and tested. Real reachability is checked by the download itself,
 * which retries with backoff and ends as FAILED with a Resume button.
 */
internal object NetworkPolicy {

    @Suppress("UNUSED_PARAMETER") // isValidated is ignored on purpose, see the class KDoc.
    fun isUsable(hasInternet: Boolean, isValidated: Boolean, notSuspended: Boolean): Boolean =
        hasInternet && notSuspended
}
