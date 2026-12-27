package com.cinepr.sources.sports

import com.cinepr.core.tr
import kotlinx.serialization.Serializable
import java.text.Normalizer

enum class Sport(private val es: String, private val en: String) {
    SOCCER("Fútbol", "Soccer"),
    FOOTBALL("Fútbol americano", "Football"),
    BASEBALL("Béisbol", "Baseball"),
    BASKETBALL("Baloncesto", "Basketball"),
    HOCKEY("Hockey", "Hockey"),
    COMBAT("Lucha y boxeo", "Fighting"),
    MOTOR("Motor", "Racing"),
    OTHER("Tenis y golf", "Tennis and golf"),
    GENERAL("Variados", "Mixed");

    val label: String get() = tr(es, en)
}

/** Un canal de la lista del usuario. [url] puede llevar su clave: solo se guarda cifrado. */
@Serializable
data class Channel(
    val name: String,
    val url: String,
    val group: String = "",
    val logo: String? = null,
    val sport: Sport = Sport.GENERAL,
    /** Cadena general (ABC, FOX…): no se enseña como deportiva, pero sirve cuando da un partido. */
    val network: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
) {
    /** Nombre listo para buscar en él; se calcula una vez. */
    internal val text: String by lazy { ChannelText.normal(name) }
    internal val core: String by lazy { ChannelText.core(text) }
    val quality: String? get() = ChannelText.quality(text)
}

/** Entrada en bruto de una lista, antes de decidir si interesa. */
data class RawChannel(val name: String, val url: String, val group: String, val logo: String?, val headers: Map<String, String> = emptyMap())

object ChannelText {
    private val marks = Regex("\\p{M}+")
    private val symbols = Regex("[^A-Z0-9]+")
    private val numbered = Regex("""\b(ESPN|FS|TSN|DAZN|SPORTS?|BEIN|TUDN) (\d{1,2})\b""")
    private val usaNetwork = Regex("""\bUSA NET(?:WORK)?\b""")
    private val foxSports = Regex("""\bFOX SPORTS([12])\b""")

    /** Mayúsculas, sin acentos ni signos. «ᴴᴰ» pasa a «HD» y «ESPN 2» a «ESPN2». */
    fun normal(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKD)
        .replace(marks, "").uppercase().replace("+", " PLUS ").replace(symbols, " ").trim()
        .replace(numbered, "$1$2").replace(foxSports, "FS$1").replace(usaNetwork, "USANETWORK")

    private val noise = setOf(
        "HD", "FHD", "UHD", "4K", "8K", "SD", "HEVC", "H264", "H265", "RAW", "60FPS", "50FPS", "FPS", "VIP", "BACKUP", "FEED", "LIVE",
        "1080P", "720P", "1080", "720", "EN", "ENG", "LAT", "LATINO", "LATAM", "EAST", "HQ", "LQ", "TV",
    )
    private val home = setOf("US", "USA", "PR")
    private val abroad = setOf(
        "UK", "GB", "AU", "NZ", "CA", "BR", "AR", "MX", "CO", "CL", "PE", "ES", "DE", "FR", "IT", "PT", "NL", "PL", "TR", "ZA", "IE", "IN", "PK", "AFR", "NEW", "AUSTRALIA", "MEXICO", "BRASIL", "ARGENTINA", "CARIBBEAN",
    )

    /** El nombre sin país ni calidad: «US ESPN2 FHD» queda en «ESPN2». */
    fun core(text: String): String {
        val words = text.split(' ').filter { it !in noise }.toMutableList()
        while (words.size > 1 && (words.first() in home || words.first() in abroad)) words.removeAt(0)
        while (words.size > 1 && words.last() in home) words.removeAt(words.lastIndex)
        return words.joinToString(" ")
    }

    fun foreign(text: String): Boolean = text.split(' ').let { w -> w.first() in abroad || w.last() in abroad }

    fun quality(text: String): String? {
        val w = text.split(' ')
        return when {
            "4K" in w || "UHD" in w -> "4K"
            "FHD" in w || "1080P" in w -> "FHD"
            "HD" in w || "720P" in w -> "HD"
            "SD" in w || "LQ" in w -> "SD"
            else -> null
        }
    }
}

/**
 * Decide qué canales de una lista son deportes. Las listas traen de todo y cada una nombra a su
 * manera, así que se mira el grupo y el nombre. Es una criba por palabras: puede equivocarse.
 */
object SportsFilter {
    private fun words(s: String) = Regex("""\b(?:$s)\b""")

    // El orden importa: «fútbol americano» antes que «fútbol».
    private val sports = listOf(
        Sport.FOOTBALL to words("NFL|NCAAF|XFL|UFL|COLLEGE FOOTBALL|AMERICAN FOOTBALL|FUTBOL AMERICANO|SUPER BOWL|RED ?ZONE"),
        Sport.BASKETBALL to words("W?NBA|NCAAB|NCAAM|BASKET(?:BALL)?|BALONCESTO|BASQUET\\w*|EUROLEAGUE|BSN"),
        Sport.BASEBALL to words("MLB|BASEBALL|BEISBOL|LIDOM|LBPRC|WORLD SERIES|SERIE DEL CARIBE"),
        Sport.HOCKEY to words("NHL|HOCKEY"),
        Sport.COMBAT to words("UFC|MMA|BOXING|BOXEO|WWE|AEW|WRESTLING|LUCHA(?: LIBRE)?|CMLL|FIGHT ?(?:NETWORK|NIGHT|SPORTS?|PASS|BOX)|BELLATOR|PFL"),
        Sport.MOTOR to words("F1|FORMULA ?(?:1|ONE|UNO)|NASCAR|MOTO ?GP|MOTORSPORTS?|MOTOR ?SPORTS?|INDYCAR"),
        Sport.OTHER to words("TENNIS|TENIS|ATP|WTA|GOLF|PGA"),
        Sport.SOCCER to words("SOCCER|FUTBOL|FOOTBALL|PREMIER LEAGUE|EPL|LA ?LIGA|LIGA (?:MX|1|BBVA|BETPLAY|PROFESIONAL)|SERIE A|BUNDESLIGA|LIGUE ?1|UEFA|CHAMPIONS LEAGUE|MLS|GOL ?TV|LIBERTADORES|SUDAMERICANA|FIFA|WORLD CUP|COPA (?:AMERICA|MUNDIAL|DEL REY)"),
        Sport.GENERAL to words("(?!TRANSPORT|PASSPORT)\\w*SPORTS?\\w*|DEPORTES?|DEPORTIV[OA]S?|ESPN\\w*|BEIN\\w*|DAZN\\d*|TUDN\\d*|FS[12]|TSN\\d*|MSG|YES NETWORK|NESN|SNY|MASN|MARQUEE|ACC NETWORK|SEC NETWORK|BIG TEN(?: NETWORK)?|BTN|OLYMPICS?|OLIMPI\\w+|PPV"),
    )
    private val adult = words("XXX|ADULTS?|ADULTOS?|PORN\\w*|18 PLUS")
    private val notSports = words("PELICULAS?|PELIS|MOVIES?|FILMS?|CINE\\w*|SERIES?|VOD|NOVELAS?|TELENOVELAS?|KIDS|INFANTIL\\w*|NINOS|MUSIC\\w*|NEWS|NOTICIAS|RADIO|DOCUMENTA\\w*|24 7|247|ANIME")
    private val episode = Regex("""\bS\d{1,2} ?E\d{1,3}\b|\bT\d{1,2} ?E\d{1,3}\b""")
    private val year = Regex("""\((?:19|20)\d\d\)""")
    private val vodUrl = Regex("""/(?:movie|movies|series|vod)/|\.(?:mp4|mkv|avi|mov|m4v|webm)(?:[?|]|$)""", RegexOption.IGNORE_CASE)
    private val networks = Regex("""^(?:US |USA |PR )?(?:ABC|NBC|CBS|FOX|TNT|TBS|TRU ?TV|USANETWORK|PEACOCK|PRIME VIDEO|TELEMUNDO|UNIVISION|UNIMAS|WAPA)\b""")
    private val notNetworks = words("NEWS|NOW|KIDS|BUSINESS|WEATHER|NOTICIAS")

    private fun sportOf(text: String): Sport? = sports.firstOrNull { it.second.containsMatchIn(text) }?.first

    /** El canal ya clasificado, o null si no interesa. */
    fun pick(raw: RawChannel): Channel? {
        if (raw.url.isBlank() || vodUrl.containsMatchIn(raw.url)) return null
        // Los títulos de sección: «##### NBA #####».
        val trimmed = raw.name.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("##") || trimmed.startsWith("==") || trimmed.startsWith("--") || trimmed.startsWith("**")) return null
        val name = ChannelText.normal(raw.name)
        val group = ChannelText.normal(raw.group)
        if (name.isEmpty() || adult.containsMatchIn(name) || adult.containsMatchIn(group) || episode.containsMatchIn(name)) return null
        val byName = sportOf(name)
        val byGroup = sportOf(group)
        if (byGroup == null && (notSports.containsMatchIn(group) || year.containsMatchIn(raw.name))) return null
        // Un grupo como «Películas de deportes» sigue siendo de películas.
        if (byGroup == Sport.GENERAL && words("PELICULAS?|MOVIES?|CINE|VOD|DOCUMENTA\\w*").containsMatchIn(group)) return null
        val sport = byName?.takeIf { it != Sport.GENERAL } ?: byGroup ?: byName
        if (sport != null) return Channel(trimmed, raw.url, raw.group.trim(), raw.logo, sport, headers = raw.headers)
        if (networks.containsMatchIn(name) && !notNetworks.containsMatchIn(name)) {
            return Channel(trimmed, raw.url, raw.group.trim(), raw.logo, Sport.GENERAL, network = true, headers = raw.headers)
        }
        return null
    }
}

/** Lee una lista M3U línea a línea: algunas pasan de cien megas y no caben en memoria. */
object M3u {
    private val attribute = Regex("""([A-Za-z0-9-]+)="([^"]*)"""")

    fun parse(lines: Sequence<String>): Sequence<RawChannel> = sequence {
        var name: String? = null
        var group = ""
        var logo: String? = null
        val headers = mutableMapOf<String, String>()
        for (raw in lines) {
            val line = raw.trim().removePrefix("\uFEFF")
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attributes = attribute.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    // El nombre va tras la coma que sigue al último atributo; puede llevar comas dentro.
                    val comma = line.indexOf(',', line.lastIndexOf('"') + 1)
                    name = (if (comma >= 0) line.substring(comma + 1).trim() else "").ifEmpty { attributes["tvg-name"].orEmpty() }
                    group = attributes["group-title"].orEmpty()
                    logo = attributes["tvg-logo"]?.takeIf { it.startsWith("http") }
                    headers.clear()
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> if (group.isEmpty()) group = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val value = line.substringAfter('=', "").trim()
                    when (line.substringAfter(':').substringBefore('=').trim().lowercase()) {
                        "http-user-agent" -> headers["User-Agent"] = value
                        "http-referrer", "http-referer" -> headers["Referer"] = value
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    name?.let { n ->
                        // Algunas listas pegan las cabeceras a la dirección: http://…|User-Agent=…
                        val extra = line.substringAfter('|', "").split('&').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
                        yield(RawChannel(n, line.substringBefore('|'), group, logo, headers + extra))
                    }
                    name = null
                }
            }
        }
    }
}
