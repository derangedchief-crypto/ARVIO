package tv.streamguide.app

import org.json.JSONObject
import java.time.OffsetDateTime
import java.util.Locale

data class SportsEvent(
    val id: String, val league: String, val title: String, val start: Long, val status: String,
    val live: Boolean, val finished: Boolean, val teams: List<String>, val badges: List<String>,
    val scores: List<String>, val networks: List<String>,
    val shortNames: List<String> = teams,
    val cities: List<String> = emptyList(),
    val colors: List<String> = emptyList(),
) {
    val key get() = "$league:$id"
    companion object {
        private val separators = Regex("[^\\p{L}\\p{N}]+")
        private fun normalized(value: String) =
            " " + value.lowercase(Locale.ROOT).replace(separators, " ").trim() + " "
    }
    fun matchingChannels(channels: List<Channel>, guide: Guide): List<Channel> {
        val aliases = teams.map { team ->
            listOf(team, team.substringAfterLast(' ')).filter { it.length >= 4 }
        }
        if (aliases.size < 2 || aliases.any { it.isEmpty() }) return emptyList()
        val epgMatches = channels.filter { channel ->
            guide.schedule(channel, start).any { programme ->
                programme.start < start + 4 * 3600000L && programme.end > start &&
                    aliases.all { names -> names.any { name -> programme.title.contains(name, true) } }
            }
        }
        val teamNames = teams.map(::normalized)
        val nicknames = aliases.flatten().map(::normalized)
        val leagueName = normalized(league)
        val teamChannels = channels.filter { channel ->
            val name = normalized(channel.name)
            teamNames.any(name::contains) ||
                ((name.contains(leagueName) || normalized(channel.group).contains(leagueName)) &&
                    nicknames.any(name::contains))
        }
        return (epgMatches + teamChannels).distinctBy { it.id }
    }
}

internal object SportsFeed {
    val leagues = linkedMapOf(
        "NFL" to "football/nfl", "NBA" to "basketball/nba", "NHL" to "hockey/nhl",
        "MLB" to "baseball/mlb", "Soccer" to "soccer/eng.1", "College Football" to "football/college-football",
    )
    fun parse(text: String, league: String): List<SportsEvent> {
        val events = JSONObject(text).optJSONArray("events") ?: return emptyList()
        val parsed = (0 until events.length()).mapNotNull { index ->
            runCatching {
                val event = events.getJSONObject(index)
                val competition = event.getJSONArray("competitions").getJSONObject(0)
                val competitors = competition.getJSONArray("competitors")
                val teams = (0 until competitors.length()).map { competitors.getJSONObject(it) }
                    .sortedBy { it.optString("homeAway") == "home" }
                require(teams.size >= 2)
                val info = teams.map { it.getJSONObject("team") }
                val type = event.getJSONObject("status").getJSONObject("type")
                val broadcasts = competition.optJSONArray("broadcasts")
                val networks = broadcasts?.let { list ->
                    (0 until list.length()).flatMap { i ->
                        val names = list.getJSONObject(i).optJSONArray("names")
                        names?.let { (0 until it.length()).map(it::getString) } ?: emptyList()
                    }
                } ?: emptyList()
                SportsEvent(event.getString("id"), league, event.getString("name"),
                    OffsetDateTime.parse(event.getString("date")).toInstant().toEpochMilli(),
                    type.optString("shortDetail", type.optString("detail")), type.optString("state") == "in",
                    type.optBoolean("completed"), teams.map { it.getJSONObject("team").getString("displayName") },
                    teams.map {
                        val team = it.getJSONObject("team")
                        team.optString("logo").takeUnless { url -> url.isBlank() || url == "null" }
                            ?: team.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()
                    },
                    teams.map { it.optString("score") }, networks,
                    info.map { it.optString("shortDisplayName").ifBlank { it.getString("displayName") } },
                    info.map { it.optString("location") },
                    info.map { it.optString("color") })
            }.getOrNull()
        }
        require(events.length() == 0 || parsed.isNotEmpty()) { "Unsupported sports schedule response" }
        return parsed
    }
}
