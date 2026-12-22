package com.arflix.tv.management

import org.junit.Assert.assertEquals
import org.junit.Test

class ManagementLiveRetryTest {
    @Test fun rejectedCredentialsDoNotRetryEveryFiveSeconds() {
        assertEquals(60_000L, managementLiveRetryDelay(1, 401))
        assertEquals(60_000L, managementLiveRetryDelay(1, 403))
        assertEquals(120_000L, managementLiveRetryDelay(6, 401))
    }

    @Test fun repeatedTransportFailuresBackOffAndRemainBounded() {
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 80_000L, 120_000L),
            (1..6).map { managementLiveRetryDelay(it, null) })
        assertEquals(120_000L, managementLiveRetryDelay(Int.MAX_VALUE, 503))
    }

    @Test fun rateLimitUsesTheServerIntervalWithoutUnboundedOrNegativeDelays() {
        assertEquals(300_000L, managementLiveRetryDelay(1, 429, 300))
        assertEquals(60_000L, managementLiveRetryDelay(1, 429, -1))
        assertEquals(3_600_000L, managementLiveRetryDelay(1, 429, Int.MAX_VALUE))
    }
}
