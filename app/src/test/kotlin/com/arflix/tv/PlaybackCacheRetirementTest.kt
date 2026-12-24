package com.arflix.tv

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class PlaybackCacheRetirementTest {
    @Test fun upgradeRemovesOnlyRetiredSegments() {
        val context = RuntimeEnvironment.getApplication()
        val directory = context.cacheDir.resolve("media3_playback_cache")
        directory.resolve("0").mkdirs()
        directory.resolve("0/1.0.123.v3.exo").writeBytes(ByteArray(1024))
        directory.resolve("abc.uid").createNewFile()
        val subtitle = context.cacheDir.resolve("matched_subs/42.srt")
        val installer = context.cacheDir.resolve("required-updates/new.apk")
        listOf(subtitle, installer).forEach { it.parentFile!!.mkdirs(); it.writeText("keep") }
        repeat(2) { retirePlaybackCache(context) }
        assertFalse(directory.exists())
        assertEquals("keep", subtitle.readText())
        assertEquals("keep", installer.readText())
    }
}
