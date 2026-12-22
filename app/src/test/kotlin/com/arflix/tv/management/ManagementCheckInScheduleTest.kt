package com.arflix.tv.management

import org.junit.Assert.*
import org.junit.Test

class ManagementCheckInScheduleTest {
    @Test fun updateDuringRenewalPollsBeforeAcknowledgingTheReplacement() = kotlinx.coroutines.runBlocking {
        val installed = ManagementSession("a".repeat(64), "b".repeat(32), credential="old", policy="active")
        var session = installed
        var polls = 0
        suspend fun cycle() = resumeManagementDelivery({ session }, { fail("Unexpected re-enrollment") }, {
            polls++
            session = session.copy(credential="replacement", requestId=null, pollToken=null)
            false
        })
        cycle()
        assertEquals(0, polls)
        session = installed.copy(requestId="request", pollToken="delivery")
        cycle()
        assertEquals(1, polls)
        assertEquals(installed.copy(credential="replacement"), session)
    }

    @Test fun interruptedApprovalKeepsDeliveryAndResumesWithoutAnotherManualRetry() = kotlinx.coroutines.runBlocking {
        val held = ManagementSession("a".repeat(64), "b".repeat(32), requestId="request", pollToken="delivery",
            policy="suspended", recoveryPending=true, recoveryRetryAtMs=1_300_000)
        val gson = com.google.gson.Gson()
        var session = gson.fromJson(gson.toJson(held), ManagementSession::class.java)
        val deadline = session.recoveryDeadline(1_030_000, 200)
        assertEquals(270_200L, deadline)
        assertFalse(managementRecoveryRetryDue("unidentified", true, 200, deadline))
        var attempts = 0
        suspend fun cycle() = resumeManagementDelivery({ session }, {
            if (++attempts == 1) throw java.io.IOException("Network lost")
            session = session.copy(pollToken="replacement")
        }, {
            if (session.pollToken == "delivery") managementRecoveryRetryDue("owner_authorized", true, 200, deadline)
            else {
                session = approvedRecoveryPolicy(session.copy(credential="new", pollToken=null, requestId=null),
                    "approved", "recovered", "active")
                false
            }
        })
        try { cycle(); fail("Expected interruption") } catch (_: java.io.IOException) {}
        assertEquals(held, session)
        cycle()
        assertEquals("active", session.policy)
        assertEquals(held.installationId, session.installationId)
        assertFalse(session.recoveryPending)
        assertEquals(2, attempts)
    }

    @Test fun oldServerCannotPutVisibleAppOnFiveMinutePolling() {
        assertEquals(15_000L, managementCheckInDelay(300, false))
        assertEquals(30_000L, managementCheckInDelay(300, true))
        assertEquals(15_000L, managementCheckInDelay(15, true))
        assertEquals(15_000L, managementCheckInDelay(0, false))
    }

    @Test fun pushAndNetworkBurstsStayBelowServerTwentyCheckInsPerMinuteLimit() {
        var last = -MANAGEMENT_MIN_CHECK_IN_MS
        var starts = 0
        for (now in 0L until 60_000L step 100) {
            if (managementCheckInRemaining(now, last) == 0L) { last = now; starts++ }
        }
        assertEquals(15, starts)
        assertEquals(4_000L, managementCheckInRemaining(last, last))
    }

    @Test fun reopeningCanCheckInImmediatelyWithoutWaitingForOldInterval() {
        assertEquals(0L, managementCheckInRemaining(800_000L, 796_000L))
    }

    @Test fun frequentRecoveryPollsDoNotExhaustTheEnrollmentBudget() {
        var retryAt=300_000L
        var registrations=0
        // Includes wake bursts faster than the normal 15-second poll schedule.
        for(now in 0L until 3_600_000L step 4_000L){
            if(managementRecoveryRetryDue("unidentified",true,now,retryAt)){
                registrations++
                retryAt=now+300_000L
            }
        }
        assertTrue(registrations in 11..12)
        assertTrue(registrations<20)
        assertTrue(managementRecoveryRetryDue("owner_authorized",true,15_000L,300_000L))
        assertFalse(managementRecoveryRetryDue("restricted",false,600_000L,300_000L))
    }

    @Test fun rateLimitDeadlineCannotBeShortenedByManualOrNetworkWakes() {
        for(now in 4_000L until 60_000L step 1_000L)
            assertEquals(60_000L-now,managementNetworkDelay(now,0L,60_000L))
        assertEquals(0L,managementNetworkDelay(60_000L,0L,60_000L))
        assertEquals(60,managementRetryAfterSeconds(null))
        assertEquals(60,managementRetryAfterSeconds("invalid"))
        assertEquals(60,managementRetryAfterSeconds("-1"))
        assertEquals(900,managementRetryAfterSeconds("900"))
        assertEquals(3600,managementRetryAfterSeconds("999999"))
    }

    @Test fun liveIdentityTracksCredentialRotationWithoutReplacingInstallation() {
        val saved = ManagementSession("a".repeat(64), "b".repeat(32), deviceId="c".repeat(32), credential="d".repeat(64))
        val rotated = saved.copy(credential="e".repeat(64))
        assertEquals(managementLiveIdentity(saved)?.deviceId, managementLiveIdentity(rotated)?.deviceId)
        assertNotEquals(managementLiveIdentity(saved), managementLiveIdentity(rotated))
        assertEquals(saved.installationId, rotated.installationId)
        assertNull(managementLiveIdentity(saved.copy(credential=null)))
    }
}
