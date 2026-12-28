package com.cinepr.sources

import com.cinepr.core.tr

/**
 * Buscadores conocidos para Stremio que no salen en el directorio público. Solo son sus direcciones: ninguno viene
 * puesto ni forma parte de CinePR. Van sin claves: CinePR pasa el torrent al servicio debrid conectado, o lo baja directo.
 */
object KnownSources {
    /** Preferencias de Comet en Base64: torrents activados, latino y castellano primero, sin servicios debrid. */
    private const val COMET_ES =
        "eyJtYXhSZXN1bHRzUGVyUmVzb2x1dGlvbiI6MCwibWF4U2l6ZSI6MCwiY2FjaGVkT25seSI6ZmFsc2UsInNvcnRDYWNoZWRVbmNhY2hlZFRvZ2V0aGVyIjpmYWxzZSwicmVtb3ZlVHJhc2giOnRydWUs" +
            "InJlc3VsdEZvcm1hdCI6WyJhbGwiXSwiZGVicmlkU2VydmljZXMiOltdLCJlbmFibGVUb3JyZW50Ijp0cnVlLCJkZWR1cGxpY2F0ZVN0cmVhbXMiOmZhbHNlLCJzY3JhcGVEZWJyaWRBY2NvdW50VG9ycmVudHMiOmZhbHNlLCJkZWJyaWRTdHJlYW1Qcm94eVBhc3N3b3JkIjoiIiwi" +
            "bGFuZ3VhZ2VzIjp7InJlcXVpcmVkIjpbXSwiYWxsb3dlZCI6W10sImV4Y2x1ZGUiOltdLCJwcmVmZXJyZWQiOlsibGEiLCJlcyJdfSwicmVzb2x1dGlvbnMiOnt9LCJvcHRpb25zIjp7InJlbW92ZV9yYW5rc191bmRlciI6LTEwMDAwMDAwMDAwLCJhbGxvd19lbmdsaXNoX2luX2xh" +
            "bmd1YWdlcyI6ZmFsc2UsInJlbW92ZV91bmtub3duX2xhbmd1YWdlcyI6ZmFsc2V9fQ=="

    fun list(spanish: Boolean): List<DirectoryEntry> = listOf(
        entry(
            "Torrentio",
            "https://torrentio.strem.fun/" + (if (spanish) "sort=qualitysize%7Clanguage=latino,spanish%7Cqualityfilter=scr,cam/" else "") + "manifest.json",
            tr("Busca en muchas webs de torrents a la vez. Lo latino y lo castellano van primero.", "Searches many torrent sites at once."),
        ),
        entry(
            "Comet", "https://comet.feels.legal/" + (if (spanish) "$COMET_ES/" else "") + "manifest.json",
            tr("Parecido a Torrentio, con otros resultados. Lo latino y lo castellano van primero.", "Like Torrentio, with different results."),
        ),
        entry("TorrentsDB", "https://torrentsdb.com/manifest.json", tr("Otra alternativa a Torrentio, por si un día no responde.", "Another alternative for when Torrentio is down.")),
        // Responde sin configurar, pero no da ningún resultado.
        entry("MediaFusion", "https://mediafusion.elfhosted.com/manifest.json", tr("Películas y series, con filtros por idioma y calidad.", "Movies and series, with language and quality filters."), setup = true),
        entry("AIOStreams", "https://aiostreams.elfhosted.com/stremio/manifest.json", tr("Junta varios buscadores en uno. Es el que más opciones tiene.", "Combines several add-ons into one. The most configurable."), setup = true),
    )

    private fun entry(name: String, url: String, about: String, setup: Boolean = false) =
        DirectoryEntry(SourceConfig(url, SourceKind.ADDON, name, about), null, configurable = true, needsSetup = setup)
}
