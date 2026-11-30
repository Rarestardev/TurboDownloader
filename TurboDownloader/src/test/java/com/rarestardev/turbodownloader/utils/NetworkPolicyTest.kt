package com.rarestardev.turbodownloader.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyTest {

    @Test
    fun internetWithoutValidationIsUsable() {
        // Captive-portal check blocked (e.g. Iranian ISPs): INTERNET but not VALIDATED.
        assertTrue(NetworkPolicy.isUsable(hasInternet = true, isValidated = false, notSuspended = true))
        assertTrue(NetworkPolicy.isUsable(hasInternet = true, isValidated = true, notSuspended = true))
    }

    @Test
    fun noInternetCapabilityIsNotUsable() {
        assertFalse(NetworkPolicy.isUsable(hasInternet = false, isValidated = true, notSuspended = true))
        assertFalse(NetworkPolicy.isUsable(hasInternet = false, isValidated = false, notSuspended = true))
    }

    @Test
    fun suspendedNetworkIsNotUsable() {
        assertFalse(NetworkPolicy.isUsable(hasInternet = true, isValidated = true, notSuspended = false))
    }
}
