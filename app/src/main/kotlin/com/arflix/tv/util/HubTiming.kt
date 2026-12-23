package com.arflix.tv.util

import android.os.SystemClock
import android.util.Log
import com.arflix.tv.BuildConfig

/** Monotonic test-build milestones. No account, title, source URL or profile data. */
internal object HubTiming {
    fun mark(event: String) {
        if (BuildConfig.BUILD_TYPE == "internalTest") {
            Log.println(Log.INFO, "HubTiming", "${SystemClock.elapsedRealtime()} $event")
        }
    }
}
