package com.streamhub.iptv.core.catalog

/** Programa do guia; horários em milissegundos (época). */
data class Programme(
    val start: Long, val stop: Long, val title: String, val sub: String? = null, val desc: String? = null, val image: String? = null, val category: String? = null,
)

/** Uma das versões do canal ("Full HD", "HD"…). `name`: como está na lista. */
data class Variant(val label: String, val url: String, val name: String)

/** Canal ao vivo: o mesmo canal repetido em várias qualidades vira um só. A primeira versão é a que abre. */
data class LiveChannel(
    val number: Int, val name: String, val logo: String?, val group: String, val genre: String, val adult: Boolean,
    val variants: List<Variant>, val programmes: List<Programme>,
) {
    val url get() = variants[0].url
    fun at(now: Long): Programme? = programmes.firstOrNull { it.stop > now }?.takeIf { it.start <= now }

    /** Busca por número, nome ou programa no ar. `q` já sem acentos e em minúsculas (`Catalog.fold`). */
    fun matches(q: String, now: Long) = "$number" == q || Catalog.fold(name).contains(q) || (!adult && at(now)?.let { Catalog.fold(it.title).contains(q) } == true)
}

/** Canal como está na lista. */
data class LiveEntry(val name: String, val logo: String?, val grp: String, val url: String, val tvgId: String?)

/**
 * Nome de canal sem as marcas de qualidade (a mesma regra do site). As listas repetem o mesmo canal ("Globo SP FHD",
 * "Globo SP HD ¹") e os guias o chamam de "BR - Globo SP": a chave é a mesma para todos.
 */
object ChannelName {
    private const val MARKS = "\\b(8k|4k|uhd|fhd|full ?hd|hd|sd|hdr|hevc|h\\.?26[45]|x26[45]|2160p|1080p|720p|480p|360p|alt)\\b"
    private val BRACKETS = Regex("[\\[(][^\\])]*[\\])]")
    private val QUALITY = Regex(MARKS, RegexOption.IGNORE_CASE)
    private val SUPERSCRIPT = Regex("[¹²³⁴⁵⁶⁷⁸⁹⁰]")
    private val COUNTRY = Regex("^(br|bra|brasil|pt)\\s*[-|:]\\s*")
    private val NOT_KEY = Regex("[^a-z0-9+&]+")
    private val TECH = Regex("[\\[(]\\s*(?:\\d{3,4}[pi]|[^\\])]*(?:blocked|24/7|h\\.?26[45]|hd)[^\\])]*)\\s*[\\])]", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")
    private val TAIL = Regex("[\\s\\-|:.]+$")
    private val H265 = Regex("\\b(h\\.?265|x265|hevc)\\b")
    private val RANKS = listOf(
        Triple(Regex("\\b(8k|4k|uhd|2160p)\\b"), "4K", 2), Triple(Regex("\\b(fhd|full ?hd|1080p)\\b"), "Full HD", 5),
        Triple(Regex("\\b(hd|720p)\\b"), "HD", 4), Triple(Regex("\\b(sd|480p|360p)\\b"), "SD", 1),
    )

    private fun plain(s: String) = Catalog.fold(s.replace(SUPERSCRIPT, " "))

    fun key(name: String): String {
        val p = plain(name)
        val k = p.trim().replace(COUNTRY, "").replace(BRACKETS, " ").replace(QUALITY, " ").replace(NOT_KEY, "")
        return k.ifEmpty { p.replace(SPACES, "") }
    }

    /** "GLOBO SP FHD ¹" → "GLOBO SP". */
    fun display(name: String): String =
        name.replace(SUPERSCRIPT, " ").replace(TECH, " ").replace(QUALITY, " ").replace(SPACES, " ").replace(TAIL, "").trim().ifEmpty { name.trim() }

    /** Rótulo da qualidade e preferência ao escolher a versão principal (H.265 por último: nem todo aparelho toca). */
    fun quality(name: String): Pair<String, Int> {
        val t = plain(name)
        val (label, rank) = RANKS.firstOrNull { it.first.containsMatchIn(t) }?.let { it.second to it.third } ?: ("" to 3)
        return if (H265.containsMatchIn(t)) "$label H.265".trim() to rank - 10 else label to rank
    }
}

/** Gênero dos canais: pela categoria da lista e, sem ela, por palavras do nome. */
object Genres {
    val ORDER = listOf(
        "Desenho", "Filmes", "Séries", "Esportes", "Notícias", "Música", "Documentários", "Entretenimento", "Religioso", "Educação", "Culinária", "Compras", "Outros",
    )
    private val CATEGORY = mapOf(
        "kids" to "Desenho", "animation" to "Desenho", "children" to "Desenho", "movies" to "Filmes", "series" to "Séries", "sports" to "Esportes",
        "news" to "Notícias", "music" to "Música", "documentary" to "Documentários", "religious" to "Religioso", "education" to "Educação", "culture" to "Educação",
        "cooking" to "Culinária", "shop" to "Compras", "entertainment" to "Entretenimento", "comedy" to "Entretenimento", "lifestyle" to "Entretenimento",
        "family" to "Entretenimento", "classic" to "Entretenimento", "relax" to "Entretenimento",
    )
    private val KEYWORDS = listOf(
        "Desenho" to "kids|cartoon|anime|disney|nick|nickelodeon|boomerang|cartoonito|gloob|gloobinho|baby|junior|toon|pocoyo|peppa|infantil|infantis|desenho|desenhos|mickey|turma|patrulha|discovery kids|pequenos",
        "Esportes" to "sport|sports|esporte|esportes|futebol|football|soccer|espn|premiere|combate|nba|nfl|ufc|tennis|golf|racing|f1|sportv|dazn|eurosport|wrestling|motor|fight|bein",
        "Filmes" to "movie|movies|film|filmes|cine|cinema|telecine|hbo|cinemax|megapix|tcm|studio universal|filmex|kino",
        "Séries" to "series|serie|novelas|sitcom|novela|telenovela",
        "Notícias" to "news|noticia|noticias|jornal|cnn|globonews|record news|bbc|al jazeera|euronews|sky news|reuters|tv senado|tv camara",
        "Música" to "music|musica|musicais|radios|mtv|vevo|radio|hits|fm|rock|sertanejo|kiss|rap|jazz|clips",
        "Documentários" to "doc|docs|documentary|documentario|documentarios|discovery|history|nat geo|national geographic|animal planet|science|curiosity|travel|viagem",
        "Religioso" to "relig|religiosos|religioso|gospel|igreja|cancao nova|aparecida|rede vida|church|catolic|cristo|biblia|god",
        "Culinária" to "cook|food|culin|gourmet|receita|chef",
        "Educação" to "educa|escola|univesp|aula|curso|cultura",
    ).map { (g, words) -> g to Regex("\\b($words)\\b") }

    private fun classify(group: String, name: String): String {
        var out = Catalog.fold(group).split(';').mapNotNull { CATEGORY[it.trim()] }.distinct()
        if (out.size > 1) out = out - "Entretenimento" // genérico: só vale quando não há gênero específico
        if (out.isEmpty() || out == listOf("Entretenimento")) {
            val n = Catalog.fold(name)
            out = out + KEYWORDS.filter { it.second.containsMatchIn(n) }.map { it.first }
        }
        return out.minByOrNull { ORDER.indexOf(it) } ?: "Outros"
    }

    /** O nome do canal diz mais do que o grupo quando os dois falam de gêneros ("Canais | Filmes e Séries"). */
    fun of(group: String, name: String): String {
        val g = classify(group, name)
        if (g != "Outros" && g != "Entretenimento") return g
        return classify("", group).takeIf { it != "Outros" } ?: g
    }
}

object Live {
    private const val FIRST_NUMBER = 101
    private val ADULT = Regex("adult|\\+ ?18|18 ?\\+|\\bxxx\\b|⛔|porn|erotic|\\bsexy?\\b")

    /** Junta as versões do mesmo canal, numera a partir de 101 e procura a programação de cada um. */
    fun build(entries: List<LiveEntry>, guide: (tvgId: String?, name: String) -> List<Programme>): List<LiveChannel> {
        val same = LinkedHashMap<String, MutableList<LiveEntry>>()
        for (e in entries) same.getOrPut(ChannelName.key(e.name)) { ArrayList(3) }.add(e)
        return same.values.mapIndexed { n, items ->
            val all = items.sortedByDescending { ChannelName.quality(it.name).second }
            val main = all[0]
            val seen = HashMap<String, Int>()
            LiveChannel(
                number = FIRST_NUMBER + n, name = ChannelName.display(main.name), logo = all.firstNotNullOfOrNull { it.logo?.ifBlank { null } }, group = main.grp,
                genre = Genres.of(main.grp, main.name), adult = all.any { ADULT.containsMatchIn(Catalog.fold(it.grp + " " + it.name)) },
                variants = all.map {
                    val label = ChannelName.quality(it.name).first.ifEmpty { "Padrão" }
                    val times = (seen[label] ?: 0) + 1
                    seen[label] = times
                    Variant(if (times > 1) "$label $times" else label, it.url, it.name)
                },
                programmes = all.firstNotNullOfOrNull { guide(it.tvgId, it.name).ifEmpty { null } } ?: emptyList(),
            )
        }
    }

    /** Um canal de cada gênero por vez, para uma fileira variada; afiliadas com o mesmo programa contam uma vez. */
    fun mixed(list: List<LiveChannel>, now: Long, max: Int): List<LiveChannel> {
        val rows = list.groupBy { it.genre }.values
        val seen = HashSet<String>()
        val out = ArrayList<LiveChannel>()
        for (i in 0 until (rows.maxOfOrNull { it.size } ?: 0)) for (r in rows) {
            val c = r.getOrNull(i) ?: continue
            if (out.size < max && seen.add(c.at(now)?.let { "${it.title}${it.start}" } ?: c.name)) out += c
        }
        return out
    }
}
