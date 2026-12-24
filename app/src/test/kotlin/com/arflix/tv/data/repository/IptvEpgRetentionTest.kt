package com.arflix.tv.data.repository

import android.app.Application
import com.arflix.tv.data.model.IptvNowNext
import com.arflix.tv.data.model.IptvProgram
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class IptvEpgRetentionTest {
    private lateinit var index: IptvEpgIndex
    private val now = System.currentTimeMillis()
    private fun programme(title: String, offset: Long = 0) = IptvProgram(title,
        startUtcMillis = now + offset, endUtcMillis = now + offset + 3_600_000)
    @Before fun setup() {
        RuntimeEnvironment.getApplication().deleteDatabase("arvio_iptv_epg_index.db")
        index = IptvEpgIndex(RuntimeEnvironment.getApplication())
    }
    @After fun close() { index.close() }

    @Test fun homePruningReturnsPagesAndProtectsOtherSources() = kotlinx.coroutines.runBlocking {
        val db = index.writableDatabase
        val show = IptvNowNext(now = programme("Offline show"))
        index.mergeChannels("extra", mapOf("offline" to show), now)
        index.mergeChannels("primary", mapOf("original" to show), now)
        db.execSQL("""WITH RECURSIVE n(i) AS (VALUES(1) UNION ALL SELECT i+1 FROM n WHERE i<20000)
            INSERT INTO epg_programs SELECT source_key,generation,'ch-'||i,start_ms,end_ms,title,'Synopsis'
            FROM epg_programs,n WHERE source_key='primary' AND channel_id='original'""")
        fun pages() = db.compileStatement("PRAGMA page_count").use { it.simpleQueryForLong() }
        val before = pages()
        index.retainHomeGuide("primary", (1..1200).mapTo(hashSetOf()) { "ch-$it" })
        index.compactStorage()
        assertTrue(pages() < before / 4)
        assertEquals(1200, index.countPrograms("primary"))
        assertFalse(index.onlyHomeSources())
        index.retainHomeGuide("primary", emptySet())
        assertEquals(0, index.countPrograms("primary"))
        assertEquals(1, index.countPrograms("extra"))
    }

    @Test fun failedCopyRollsBackToOriginalGuide() = kotlinx.coroutines.runBlocking {
        val db = index.writableDatabase
        index.mergeChannels("one", mapOf("a" to IptvNowNext(now = programme("Saved"))), now)
        // Simulate a legacy table with a damaged row that the replacement cannot accept.
        db.execSQL("CREATE TABLE legacy AS SELECT * FROM epg_programs")
        db.execSQL("DROP TABLE epg_programs")
        db.execSQL("ALTER TABLE legacy RENAME TO epg_programs")
        db.execSQL("INSERT INTO epg_programs SELECT * FROM epg_programs")
        try {
            index.compactStorage()
            fail("Duplicate primary key must abort the migration")
        } catch (_: android.database.sqlite.SQLiteConstraintException) { }
        assertEquals(2, index.countPrograms("one"))
        assertEquals("Saved", index.loadWindow("one", setOf("a"), now, now + 1000).getValue("a").first().title)
    }

    @Test fun compactExistingIndexPreservesBothProfilesAfterReopen() = kotlinx.coroutines.runBlocking {
        val db = index.writableDatabase
        db.execSQL("DROP TABLE epg_programs")
        db.execSQL("""CREATE TABLE epg_programs(source_key TEXT NOT NULL, generation INTEGER NOT NULL,
            channel_id TEXT NOT NULL, start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL,
            title TEXT NOT NULL, description TEXT,
            PRIMARY KEY(source_key,generation,channel_id,start_ms,end_ms,title))""")
        db.execSQL("CREATE INDEX idx_epg_programs_window ON epg_programs(source_key,generation,channel_id,start_ms,end_ms)")
        val keys = listOf("one", "two").map { "$it|${"a".repeat(64)}" }
        keys.forEach { key ->
            index.mergeChannels(key, mapOf("a" to IptvNowNext(now = programme(key))), now)
            db.execSQL("""WITH RECURSIVE n(i) AS (VALUES(1) UNION ALL SELECT i+1 FROM n WHERE i<6000)
                INSERT INTO epg_programs SELECT source_key,generation,'ch-'||i,start_ms,end_ms,title,'Synopsis'
                FROM epg_programs,n WHERE source_key=? AND channel_id='a'""", arrayOf(key))
        }
        fun size() = db.compileStatement("PRAGMA page_count").use { it.simpleQueryForLong() }
        val before = size()
        index.compactStorage()
        index.compactStorage()
        assertTrue("Expected fewer SQLite pages: $before -> ${size()}", size() < before)
        index.close()
        index = IptvEpgIndex(RuntimeEnvironment.getApplication())
        keys.forEach { key ->
            assertEquals(6001, index.countPrograms(key))
            val row = index.loadWindow(key, setOf("ch-6000"), now, now + 1000).getValue("ch-6000").single()
            assertEquals(key, row.title)
            assertEquals("Synopsis", row.description)
        }
    }

    @Test fun shortRefreshPreservesOtherChannelAndLaterProgrammes() {
        val live = programme("Now")
        val later = programme("Later", 7_200_000)
        val other = programme("Other channel")
        index.replaceAll("source", mapOf("a" to IptvNowNext(now = live, upcoming = listOf(later)),
            "b" to IptvNowNext(now = other)), now)
        index.mergeChannels("source", mapOf("a" to IptvNowNext(now = live.copy(title = "Corrected now"))), now)
        val rows = index.loadWindow("source", setOf("a", "b"), now - 1, now + 14_400_000)
        assertEquals(listOf("Corrected now", "Later"), rows.getValue("a").map { it.title })
        assertEquals(listOf(other), rows.getValue("b"))
    }

    @Test fun repeatedRefreshReplacesSameStartWithoutGrowingDuplicates() {
        index.mergeChannels("source", mapOf("a" to IptvNowNext(now = programme("Old"))), now)
        repeat(3) { index.mergeChannels("source", mapOf("a" to IptvNowNext(now = programme("New"))), now) }
        assertEquals(1, index.countPrograms("source"))
        assertEquals("New", index.loadWindow("source", setOf("a"), now - 1, now + 7_200_000).getValue("a").single().title)
    }

    @Test fun interruptedRefreshAndReopenKeepLoadedGuide() {
        val saved = programme("Persisted programme")
        index.mergeChannels("source", mapOf("b" to IptvNowNext(now = saved)), now)
        index.beginRefresh("source", now)
        index.mergeChannels("source", mapOf("a" to IptvNowNext(now = programme("Partial"))), now)
        index.markRefreshFailed("source")
        index.close()
        index = IptvEpgIndex(RuntimeEnvironment.getApplication())
        assertEquals(saved, index.loadWindow("source", setOf("b"), now - 1, now + 7_200_000).getValue("b").single())
    }

    @Test fun differentSourcesNeverShareGuideRows() {
        index.mergeChannels("first", mapOf("a" to IptvNowNext(now = programme("First"))), now)
        index.mergeChannels("second", mapOf("a" to IptvNowNext(now = programme("Second"))), now)
        assertEquals("First", index.loadWindow("first", setOf("a"), now - 1, now + 7_200_000).getValue("a").single().title)
    }

    @Test fun mergingPrunesExpiredHistoryButNotFutureSchedule() {
        index.mergeChannels("source", mapOf("a" to IptvNowNext(
            recent = listOf(programme("Expired", -4 * 86_400_000L)),
            upcoming = listOf(programme("Tomorrow", 86_400_000L)))), now)
        assertEquals(1, index.countPrograms("source"))
    }
}
