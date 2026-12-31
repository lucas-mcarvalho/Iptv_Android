package com.streamhub.iptv.core.catalog

import java.text.Normalizer
import java.util.Locale

enum class Kind { LIVE, MOVIE, SERIES }

/** Item lido da lista M3U. */
data class M3uEntry(val name: String, val logo: String?, val group: String, val url: String, val tvgId: String? = null)

/** "Nome da Série S01E02" → (Nome da Série, 1, 2). */
data class EpisodeRef(val show: String, val season: Int, val episode: Int)

/** Título sem as marcas de versão, o áudio ("Legendado", "Dublado"…) e a qualidade ("4K", "HDR"…) indicados no nome. */
data class Tags(val base: String, val audio: String?, val quality: List<String>)

/**
 * Separa a lista em canais ao vivo, filmes e séries (a mesma regra do StreamHub IPTV web). Painéis Xtream usam caminhos
 * /movie/ e /series/; nas demais listas vale a extensão do arquivo e o padrão S01E02 no nome.
 */
object Catalog {
    private val EPISODE = Regex("^(.*?)[\\s._|\\-]*\\b[ST](\\d{1,2})[\\s._-]*E[Pp]?(\\d{1,4})\\b.*$", RegexOption.IGNORE_CASE)
    private val EPISODE_X = Regex("^(.*?)[\\s._|\\-]*\\b(\\d{1,2})x(\\d{2,3})\\b.*$", RegexOption.IGNORE_CASE)
    private val YEAR = Regex("[(\\[]((?:19|20)\\d{2})[)\\]]")
    private val SERIES_GROUP = Regex("s[ée]ries?|novelas?|temporadas?|doramas?|seriados?", RegexOption.IGNORE_CASE)
    private val VIDEO_EXT = Regex("\\.(mp4|mkv|avi|m4v|webm|mov)$")
    private val TRAILING_YEAR = Regex("\\s*[(\\[](?:19|20)\\d{2}[)\\]]\\s*$")
    // compiladas uma vez: a carga passa por centenas de milhares de nomes
    private val TRAILING_SEP = Regex("[\\s._|\\-]+$")
    private val ACCENTS = Regex("\\p{M}")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val SPACES = Regex("\\s+")
    private val TRAILING_PUNCT = Regex("[\\s\\-|:]+$")
    private val YEAR_ONLY = Regex("(19|20)\\d{2}")

    /** Marcas entre colchetes/parênteses ("[L]", "(Dublado)", "[HDR]") ou soltas ("4K", "Legendado"). */
    private val MARK = Regex("[\\[(]\\s*([^\\])\\[(]{1,20}?)\\s*[\\])]|\\b(4K|UHD|HDR|LEGENDADO|DUBLADO|DUB)\\b", RegexOption.IGNORE_CASE)
    private val LANGUAGES = setOf("ESPANHOL", "INGLES", "INGLÊS", "JAPONES", "JAPONÊS", "COREANO", "ORIGINAL")

    fun classify(e: M3uEntry): Kind {
        val path = e.url.split('?', '#', limit = 2)[0].lowercase(Locale.ROOT)
        if (path.contains("/series/")) return Kind.SERIES
        if (path.contains("/movie/") || path.contains("/movies/")) return Kind.MOVIE
        val episode = parseEpisode(e.name) != null
        if (VIDEO_EXT.containsMatchIn(path)) {
            return if (episode || SERIES_GROUP.containsMatchIn(e.group)) Kind.SERIES else Kind.MOVIE
        }
        // alguns painéis entregam VOD em HLS: só conta como série se o nome tiver temporada/episódio
        return if (episode && SERIES_GROUP.containsMatchIn(e.group)) Kind.SERIES else Kind.LIVE
    }

    fun parseEpisode(name: String): EpisodeRef? {
        val m = EPISODE.matchEntire(name) ?: EPISODE_X.matchEntire(name) ?: return null
        val show = m.groupValues[1].replace(TRAILING_SEP, "").trim()
        if (show.isEmpty()) return null
        return EpisodeRef(show, m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }

    /** O último ano entre parênteses/colchetes do nome. */
    fun year(name: String): Int? = YEAR.findAll(name).lastOrNull()?.groupValues?.get(1)?.toInt()

    /** "Filme (2023)" → "Filme"; o ano vai num campo próprio. */
    fun cleanTitle(name: String): String = name.replace(TRAILING_YEAR, "").trim().ifEmpty { name }

    /** Chave estável: sem acentos, minúsculas, só letras e números. */
    fun key(s: String): String = noAccents(s).lowercase(Locale.ROOT).replace(NON_ALNUM, "-").trim('-')

    /** Texto para busca: sem acentos e minúsculo. */
    fun fold(s: String?): String = noAccents(s ?: "").lowercase(Locale.ROOT)

    private fun noAccents(s: String) = if (s.all { it.code < 128 }) s else Normalizer.normalize(s, Normalizer.Form.NFD).replace(ACCENTS, "")

    fun tags(name: String): Tags {
        var audio: String? = null
        val quality = LinkedHashSet<String>()
        val base = MARK.replace(name) { r ->
            val t = (r.groups[1]?.value ?: r.groups[2]!!.value).trim().uppercase(Locale.ROOT)
            val a = when (t) {
                "L", "LEG", "LEGENDADO" -> "Legendado"
                "D", "DUB", "DUBLADO" -> "Dublado"
                "NACIONAL" -> "Nacional"
                else -> if (t in LANGUAGES) t[0] + t.substring(1).lowercase(Locale.ROOT) else null
            }
            val q = when (t) {
                "4K", "UHD", "2160P" -> "4K"
                "HDR", "HDR10" -> "HDR"
                "DV" -> "Dolby Vision"
                "FHD", "1080P" -> "1080p"
                "HD", "720P" -> "720p"
                "CAM" -> "CAM"
                else -> null
            }
            when {
                a != null -> { audio = if (audio == null || audio == a) a else "$audio · $a"; " " }
                q != null -> { quality += q; " " }
                t == "HYBRID" || t.matches(YEAR_ONLY) -> " "
                else -> r.value // não é marca: fica no título
            }
        }.replace(SPACES, " ").replace(TRAILING_PUNCT, "").trim()
        return Tags(base.ifEmpty { name.trim() }, audio, quality.toList())
    }
}
