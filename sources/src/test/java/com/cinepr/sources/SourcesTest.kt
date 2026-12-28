package com.cinepr.sources

import com.cinepr.core.MediaType
import com.cinepr.core.Network
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SourcesTest {
    private val movie = StreamQuery(MediaType.MOVIE, "Metrópolis", "Metropolis", "1927", "tt0017136", 19)
    private val show = StreamQuery(MediaType.TV, "Serie", "Show", "2020", "tt1234567", 55, 2, 7)

    private fun detect(json: String) =
        SourceRepository.detect("https://x.org/abc/manifest.json", Network.json.parseToJsonElement(json).jsonObject)

    @Test
    fun detectaAddonConRecursosMixtos() {
        val s = detect("""{"id":"a","name":"A","version":"1.0","resources":["catalog",{"name":"stream","types":["movie"],"idPrefixes":["tt"]}],"types":["movie","series"]}""")
        assertEquals(SourceKind.ADDON, s.kind)
        assertEquals(listOf("movie"), s.types)
        assertEquals("tt0017136", AddonProtocol.streamId(s, movie))
        assertTrue(s.canPlay)
    }

    @Test
    fun addonSoloDeCatalogoNoSeConsulta() {
        assertFalse(detect("""{"id":"a","name":"A","version":"1","resources":["catalog"],"types":[]}""").canPlay)
    }

    @Test
    fun idDeEpisodioYPrefijoTmdb() {
        val s = detect("""{"id":"a","name":"A","resources":["stream"],"idPrefixes":["tmdb:"]}""")
        assertEquals("tmdb:55:2:7", AddonProtocol.streamId(s, show))
        assertNull(AddonProtocol.streamId(s.copy(idPrefixes = listOf("kitsu:")), show))
    }

    @Test
    fun repositorioCloudstreamSeListaPeroNoSeReproduce() {
        val s = detect("""{"name":"Repo","manifestVersion":1,"pluginLists":["https://x.org/plugins.json"]}""")
        assertEquals(SourceKind.CLOUDSTREAM, s.kind)
        assertFalse(s.canPlay)
    }

    @Test
    fun leeStreamsDeAddon() {
        val s = detect("""{"id":"a","name":"A","resources":["stream"]}""")
        val items = AddonProtocol.parse(
            """{"streams":[
              {"name":"A\n1080p","title":"Metropolis.1927.1080p.x265\n👤 42 💾 2.5 GB ⚙️ Archivo","infoHash":"ABCDEF0123456789ABCDEF0123456789ABCDEF01","fileIdx":1,"sources":["tracker:udp://t.org:80","dht:x"]},
              {"name":"HLS","url":"https://x.org/v.m3u8","behaviorHints":{"proxyHeaders":{"request":{"Referer":"https://x.org"}}}},
              {"name":"externo","externalUrl":"https://x.org"}]}""",
            s, 0,
        )
        assertEquals(2, items.size)
        assertEquals(1080, items[0].quality)
        assertEquals(42, items[0].seeds)
        assertEquals((2.5 * (1L shl 30)).toLong(), items[0].sizeBytes)
        assertTrue(items[0].magnet!!.contains("&tr=udp%3A%2F%2Ft.org%3A80"))
        assertTrue(items[1].isDirect)
        assertEquals("https://x.org", items[1].headers["Referer"])
    }

    /** El plugin de ejemplo del repositorio, contra una respuesta con la forma real de archive.org. */
    @Test
    fun pluginDeEjemplo() {
        val json = File("../docs/plugins/internet-archive.json").readText()
        val source = detect(json)
        val spec = source.plugin!!
        assertEquals(listOf("movie"), source.types)
        val url = PluginEngine.requestUrl(spec, movie)!!
        assertTrue(url, url.contains("Metropolis"))
        assertNull(PluginEngine.requestUrl(spec, show))
        val items = PluginEngine.parse(
            spec,
            """{"response":{"docs":[{"btih":"576235765c892a03da682c81ad4d68bd2681de70","downloads":373,"identifier":"double-feature","item_size":1770019748,"title":["Double Feature 720p"]},{"identifier":"x","title":"sin torrent"}]}}""",
            "Archive", 0,
        )
        assertEquals(1, items.size)
        assertEquals(1770019748L, items[0].sizeBytes)
        assertEquals(720, items[0].quality)
        assertTrue(items[0].magnet!!.startsWith("magnet:?xt=urn:btih:576235765c"))
    }

    @Test
    fun plantillaConDatoAusenteNoSePide() {
        val spec = detect("""{"cinepr":1,"name":"P","movie":"https://a.org/{title}/{year}","fields":{"title":"t","url":"https://a.org/{id}.mp4"}}""").plugin!!
        assertEquals("https://a.org/Metr%C3%B3polis/1927", PluginEngine.requestUrl(spec, movie))
        assertNull(PluginEngine.requestUrl(spec, movie.copy(year = null)))
        val items = PluginEngine.parse(spec, """[{"t":"uno","id":7},{"t":"dos"}]""", "P", 0)
        assertEquals(listOf("https://a.org/7.mp4"), items.map { it.url })
    }

    @Test
    fun configuracionSeGuardaYSeLee() {
        val s = detect("""{"cinepr":1,"name":"P","movie":"https://a.org/{title}","fields":{"title":"t","url":"u"}}""")
        val text = Network.json.encodeToString(SourceConfig.serializer(), s)
        assertEquals(s, Network.json.decodeFromString(SourceConfig.serializer(), text))
    }

    @Test
    fun ordenaPorCalidadPreferidaYQuitaRepetidos() {
        fun item(q: Int, seeds: Int, hash: String, p: Int = 0) =
            StreamItem("S", p, "t", quality = q, seeds = seeds, infoHash = hash, magnet = "magnet:?x")
        val list = listOf(item(2160, 90, "a"), item(1080, 5, "b", 1), item(720, 99, "c"), item(1080, 5, "b"))
        val best = StreamRanker.arrange(list, StreamSort.BEST, 1080)
        assertEquals(3, best.size)
        assertEquals("b", best.first().infoHash)
        assertEquals(0, best.first().sourcePriority)
        assertEquals("a", best.last().infoHash)
        assertEquals("a", StreamRanker.arrange(list, StreamSort.QUALITY, 1080).first().infoHash)
        assertEquals("c", StreamRanker.arrange(list, StreamSort.SEEDS, 1080).first().infoHash)
    }

    @Test
    fun enRecomendadoElLatinoVaPrimero() {
        val en = StreamItem("S", 0, "en", quality = 1080, seeds = 99, infoHash = "a", magnet = "magnet:?x")
        val es = en.copy(title = "es", infoHash = "b", quality = 720, seeds = 3, tags = listOf("Español"))
        val la = es.copy(title = "la", infoHash = "c", quality = 480, tags = listOf("Latino"))
        val list = listOf(en, es, la)
        assertEquals("la", StreamRanker.arrange(list, StreamSort.BEST, 1080, language = "es-MX").first().title)
        assertEquals("es", StreamRanker.arrange(list, StreamSort.BEST, 1080, language = "es-ES").first().title)
        assertEquals("en", StreamRanker.arrange(list, StreamSort.BEST, 1080, language = "en-US").first().title)
        assertEquals("en", StreamRanker.arrange(list, StreamSort.SEEDS, 1080, language = "es-MX").first().title)
    }

    @Test
    fun leeListasDeAddon() {
        val s = detect("""{"id":"b","name":"B","resources":["catalog","meta"],"catalogs":[
            {"type":"movie","id":"tmdb-latest","name":"Latest Movies","extra":[{"name":"skip","isRequired":false}]},
            {"type":"movie","id":"bp-search","name":"B","extra":[{"name":"search","isRequired":true}]},
            {"type":"channel","id":"tv","name":"TV"}]}""")
        assertFalse(s.canPlay)
        val c = s.catalogs.single()
        assertTrue(c.hasSkip)
        assertEquals("Estrenos: películas", c.displayName)
        assertEquals("https://x.org/abc/catalog/movie/tmdb-latest/skip=20.json", AddonProtocol.catalogUrl(s, c, 20))
        val items = AddonProtocol.parseCatalog(
            """{"metas":[{"id":"tt1","type":"movie","name":"Uno","releaseInfo":"2026","poster":"https://x.org/p.png?lang=es-MX","imdbRating":"8.6"},
               {"id":"tmdb:5","name":"Dos","imdbRating":7.1},{"id":"kitsu:3","name":"No"}]}""",
            MediaType.MOVIE,
        )
        assertEquals(listOf("tt1", "tmdb:5"), items.map { it.id })
        assertEquals(8.6, items[0].rating, 0.001)
    }

    @Test
    fun traduceSoloNombresConocidos() {
        assertEquals("Las 25 de hoy: anime", CatalogNames.spanish("Top 25 Anime"))
        assertEquals("Mejor valoradas", CatalogNames.spanish("Top Rated"))
        assertEquals("Noir de los 40", CatalogNames.spanish("Noir de los 40"))
    }

    @Test
    fun reconoceElLatinoPorSuEmoji() {
        assertTrue("Latino" in StreamParser.tags("Pelicula.1080p.mkv\n💾 1.6 GB 🔎 StremThru\n💃🏻"))
        assertTrue("Latino" in StreamParser.tags("Pelicula.1080p.mkv\n🇲🇽"))
        assertFalse("Latino" in StreamParser.tags("Pelicula.1080p.mkv\n🇪🇸"))
    }

    @Test
    fun eligeElSubtituloDeLaMismaVersion() {
        val hits = SubtitleRanker.parse(
            """{"subtitles":[
              {"id":"1","url":"https://s.org/1","lang":"eng","movieReleaseName":"Movie.1968.1080p.BluRay.x264-HV"},
              {"id":"2","url":"https://s.org/2","lang":"spa","movieReleaseName":"Movie DVDRip"},
              {"id":"3","url":"https://s.org/3","lang":"spa","movieReleaseName":"Movie.1968.1080p.BluRay.x264-HV","subtitleFileName":"m.srt"},
              {"id":"4","url":"https://s.org/4","lang":"spa","movieReleaseName":"Movie.1968.1080p.BluRay.x264-HV","subtitleFileName":"m.sub"}]}""",
        )
        assertEquals(listOf("https://s.org/3", "https://s.org/2"), SubtitleRanker.best(hits, "es", "Movie.1968.1080p.BluRay.x264-HV.mkv").map { it.url })
    }

    @Test
    fun sinServicioMandanLosSeedsYElEspacio() {
        val dead = StreamItem("S", 0, "muerto", quality = 1080, seeds = 1, sizeBytes = 1L shl 30, infoHash = "a", magnet = "magnet:?x")
        val alive = dead.copy(title = "vivo", infoHash = "b", quality = 720, seeds = 90)
        val huge = dead.copy(title = "enorme", infoHash = "c", seeds = 900, sizeBytes = 40L shl 30)
        fun first(room: Long?) = StreamRanker.arrange(listOf(dead, alive, huge), StreamSort.BEST, 1080, p2pRoom = room).map { it.title }
        assertEquals(listOf("vivo", "muerto", "enorme"), first(8L shl 30))
        assertEquals("enorme", first(null).first())
    }

    @Test
    fun loListoGanaACalidadPeroNoAIdioma() {
        val uhd = StreamItem("S", 0, "uhd", quality = 1080, seeds = 90, infoHash = "a", magnet = "magnet:?x")
        val hd = uhd.copy(title = "hd", infoHash = "b", quality = 720)
        val la = uhd.copy(title = "la", infoHash = "c", quality = 480, tags = listOf("Latino"))
        assertEquals("hd", StreamRanker.arrange(listOf(uhd, hd), StreamSort.BEST, 1080, language = "es-MX", ready = setOf("b")).first().title)
        assertEquals("la", StreamRanker.arrange(listOf(uhd, hd, la), StreamSort.BEST, 1080, language = "es-MX", ready = setOf("b")).first().title)
    }

    @Test
    fun noConfundeAnioConCalidad() {
        assertEquals(0, StreamParser.quality("Pelicula 1927"))
        assertEquals(2160, StreamParser.quality("Show 4K HDR"))
    }

    @Test
    fun normalizaEnlaces() {
        assertEquals("https://a.org/manifest.json", SourceRepository.normalizeUrl(" stremio://a.org/manifest.json "))
        assertEquals("https://a.org/repo.json", SourceRepository.normalizeUrl("cloudstreamrepo://a.org/repo.json"))
    }

    @Test
    fun losBuscadoresConocidosVanSinClaves() {
        val all = KnownSources.list(true) + KnownSources.list(false)
        all.forEach { assertTrue(it.source.url, it.source.url.startsWith("https://") && it.source.url.endsWith("/manifest.json") && "debrid=" !in it.source.url && "torbox=" !in it.source.url) }
        val comet = KnownSources.list(true).first { it.source.name == "Comet" }.source.url.split("/")[3]
        val config = String(java.util.Base64.getDecoder().decode(comet))
        assertTrue(config, "\"debridServices\":[]" in config && "\"preferred\":[\"la\",\"es\"]" in config)
        assertTrue(KnownSources.list(true).first().setupUrl.endsWith("qualityfilter=scr,cam/configure"))
    }

    @Test
    fun elDirectorioSoloTraeLoQueSirve() {
        fun e(name: String, body: String, url: String = "https://$name.x/manifest.json") =
            """{"transportUrl":"$url","transportName":"http","manifest":{"id":"$name","version":"1","name":"$name",$body}}"""
        val list = """"catalogs":[{"type":"movie","id":"a","name":"A"}]"""
        val all = SourceDirectory.parse(
            listOf(
                e("listas", """"types":["movie"],"resources":["catalog"],$list,"behaviorHints":{"configurable":true}"""),
                e("Alfa", """"types":["movie","series"],"resources":["subtitles"],"logo":"https://l/a.png""""),
                e("porhacer", """"types":["series"],"resources":["catalog"],"catalogs":[],"behaviorHints":{"configurable":true,"configurationRequired":true}"""),
                e("radio", """"types":["radio"],"resources":["stream"]"""),
                e("adultos", """"types":["movie"],"resources":["catalog"],$list,"behaviorHints":{"adult":true}"""),
                e("nada", """"types":["movie"],"resources":["meta"]"""),
                e("viejo", """"types":["movie"],"resources":["stream"]""", "ipfs://x/manifest.json"),
                "{}",
            ).joinToString(",", "[", "]"),
        )
        assertEquals(listOf("Alfa", "listas", "porhacer"), all.map { it.source.name })
        assertEquals("https://l/a.png", all[0].logo)
        assertEquals("https://listas.x/configure", all[1].setupUrl)
        assertEquals(listOf(false, false, true), all.map { it.needsSetup })
    }

    @Test
    fun juntaLosDirectoriosSinRepetir() {
        fun e(name: String, host: String, about: String = "") =
            """{"transportUrl":"https://$host/manifest.json","manifest":{"id":"$name","version":"1","name":"$name","description":"$about","types":["movie"],"resources":["stream"]}}"""
        val net = SourceDirectory.parse("""{"addons":[${e("Uno", "uno.x")},${e("Torrentio", "torrentio.strem.fun")},${e("Hub", "h.x", "NSFW videos")},${e("OnlyPorn", "o.x")},${e("Essex", "s.x", "Sussex films")}]}""")
        val old = SourceDirectory.parse("[${e("uno", "viejo.x")},${e("Dos", "dos.x")}]")
        assertEquals(listOf("Uno", "Torrentio", "Essex").sorted(), net.map { it.source.name }.sorted())
        assertEquals(listOf("https://dos.x/manifest.json", "https://s.x/manifest.json", "https://uno.x/manifest.json"), SourceDirectory.merge(listOf(net, old)).map { it.source.url })
    }

    /** Con los directorios de verdad, si están a mano. */
    @Test
    fun leeElDirectorioPublicado() {
        val file = java.io.File("/tmp/directorio.json")
        org.junit.Assume.assumeTrue(file.exists())
        val net = java.io.File("/tmp/net.json").takeIf { it.exists() }?.let { SourceDirectory.parse(it.readText()) }.orEmpty()
        val all = SourceDirectory.merge(listOf(net, SourceDirectory.parse(file.readText())))
        println("RED net ${net.size}")
        println("DIRECTORIO ${all.size}, listos ${all.count { !it.needsSetup }}, listas ${all.count { it.source.catalogs.isNotEmpty() }}, subtitulos ${all.count { it.source.hasSubtitles }}, enlaces ${all.count { it.source.hasStreams }}")
        println("ESPANOL ${all.filter { Regex("español|spanish|castellano|latino|latam", RegexOption.IGNORE_CASE).containsMatchIn(it.source.name + " " + it.source.description) }.map { it.source.name }}")
        println("CONFIGURAR ${all.filter { it.needsSetup }.map { it.source.name }}")
        println("LISTOS ${all.filter { !it.needsSetup }.map { it.source.name }}")
    }
}
