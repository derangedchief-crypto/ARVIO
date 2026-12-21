package tv.streamguide.app

import org.junit.Assert.*
import org.junit.Test

class ArtworkMatchTest {
    @Test fun sportsShowCannotMatchSameNamedMovie() {
        val programme = Programme("mlb", "The Aftermath", 0, 1,
            "NFL highlights, news, information and analysis; players' and coaches' press conferences.")
        val kind = ArtworkMatch.kind(programme, null)
        assertEquals("factual", kind)
        assertFalse(ArtworkMatch.compatible(kind, "movie", programme.description, "A British colonel arrives in Hamburg."))
        assertFalse(ArtworkMatch.compatible(kind, "tv", programme.description, "The Aftermath"))
    }

    @Test fun unknownMovieNeedsCorroboratingDescription() {
        assertFalse(ArtworkMatch.compatible("unknown", "movie", "Live now", "An unrelated film"))
        assertTrue(ArtworkMatch.compatible("unknown", "movie",
            "A detective investigates mysterious disappearances.", "A detective investigates mysterious disappearances in London."))
        assertFalse(ArtworkMatch.compatible("tv", "movie", "", ""))
        assertFalse(ArtworkMatch.compatible("movie", "tv", "", ""))
    }
}
