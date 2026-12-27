package com.cinepr.sources.sports

data class Pick(val channel: Channel, val score: Int) {
    /** Casi seguro que es ese canal; si no, conviene preguntar. */
    val sure: Boolean get() = score >= SURE

    private companion object {
        const val SURE = 80
    }
}

/** Busca en la lista del usuario los canales que pueden dar un partido. */
object Matcher {
    private val qualityBonus = mapOf("FHD" to 3, "HD" to 2, "4K" to 1)

    fun find(game: Game, channels: List<Channel>): List<Pick> {
        val home = names(game.home)
        val away = names(game.away)
        val stations = game.broadcasts.map(ChannelText::normal)
            // «League Pass» y parecidos son servicios con todos los partidos, no un canal.
            .filterNot { "LEAGUE PASS" in it || it == "MLB TV" || it.endsWith(" PLUS") }
        val cores = stations.map(ChannelText::core).filter { it.isNotEmpty() }.toSet()
        return channels.mapNotNull { c ->
            val hasHome = home.any { has(c.text, it) }
            val hasAway = away.any { has(c.text, it) }
            val base = when {
                hasHome && hasAway -> 100
                c.core in cores || c.text in stations -> if (ChannelText.foreign(c.text)) 65 else 90
                // «Kings» juega en dos ligas: con un solo equipo, el deporte tiene que coincidir.
                (hasHome || hasAway) && c.sport == game.league.sport -> 75
                cores.any { has(c.core, it) } -> 50
                else -> return@mapNotNull null
            }
            Pick(c, base + (qualityBonus[c.quality] ?: 0))
        }.sortedByDescending { it.score }.take(LIMIT)
    }

    private fun names(s: Side?): List<String> = listOfNotNull(s?.short, s?.name).map(ChannelText::normal).filter { it.length >= 3 }.distinct()

    private fun has(text: String, name: String): Boolean {
        var i = text.indexOf(name)
        while (i >= 0) {
            val end = i + name.length
            if ((i == 0 || text[i - 1] == ' ') && (end == text.length || text[end] == ' ')) return true
            i = text.indexOf(name, i + 1)
        }
        return false
    }

    private const val LIMIT = 30
}
