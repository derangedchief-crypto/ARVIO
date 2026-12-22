package com.arflix.tv.management

/** No input-idle mode while STARTED: watching without pressing buttons is active use. */
internal const val MANAGEMENT_VISIBLE_ACTIVITY = "active"
internal const val MANAGEMENT_MIN_CHECK_IN_MS = 4_000L
internal fun managementCheckInDelay(serverSeconds: Int, live: Boolean): Long =
    serverSeconds.coerceIn(15, if (live) 30 else 15) * 1000L

internal fun managementCheckInRemaining(now: Long, lastStart: Long): Long =
    (MANAGEMENT_MIN_CHECK_IN_MS - (now - lastStart)).coerceIn(0, MANAGEMENT_MIN_CHECK_IN_MS)

/** Polling for an operator decision is cheap; repeated signed enrollment is not.
 * Approval can finish immediately, while an unresolved hold keeps its delivery
 * token until the server's retry interval, regardless of network/manual wakes. */
internal fun managementRecoveryRetryDue(state: String, allowed: Boolean, now: Long, retryAt: Long): Boolean =
    allowed && (state == "owner_authorized" || now >= retryAt)

internal fun managementRetryAfterSeconds(header: String?): Int =
    header?.toLongOrNull()?.coerceIn(60,3600)?.toInt() ?: 60

internal fun managementNetworkDelay(now: Long, lastStart: Long, retryNotBefore: Long): Long =
    maxOf(managementCheckInRemaining(now,lastStart),(retryNotBefore-now).coerceAtLeast(0L))

/** Live notifications are optional. Failed authentication must not become a request storm. */
internal fun managementLiveRetryDelay(failures: Int, status: Int?, retryAfterSeconds: Int = 60): Long {
    val backoff = (5_000L shl (failures.coerceIn(1, 6) - 1)).coerceAtMost(120_000L)
    return when (status) {
        429 -> maxOf(backoff, retryAfterSeconds.coerceIn(60, 3600) * 1000L)
        401, 403 -> maxOf(backoff, 60_000L)
        else -> backoff
    }
}
