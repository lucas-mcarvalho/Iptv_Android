package com.streamhub.iptv.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.Normalizer

data class Person(val name: String, val role: String?, val photo: String?)

/** Informações do TMDB. `directors` traz a criação (séries) e a direção. */
data class Info(
    val title: String,
    val originalTitle: String?,
    val overview: String?,
    val year: Int?,
    val genres: List<String>,
    val runtime: Int?,
    val rating: Double?,
    val poster: String?,
    val backdrop: String?,
    val directors: List<Person>,
    val cast: List<Person>,
    val seasons: Int?,
)

class TmdbException(message: String) : Exception(message)

/** Sinopse, gêneros, direção e elenco (TMDB, em português), com cache no banco por 30 dias. */
class Tmdb(private val http: OkHttpClient, private val dao: CatalogDao, private val key: () -> String) {
    val configured: Boolean get() = key().isNotBlank()

    suspend fun find(type: String, title: String, year: Int?): Info? = withContext(Dispatchers.IO) {
        val k = key().trim()
        if (k.isEmpty() || title.isBlank()) return@withContext null
        val cacheKey = "$type|${norm(title)}|$year"
        dao.meta(cacheKey)?.let { if (System.currentTimeMillis() - it.fetchedAt < 30L * 86_400_000) return@withContext it.json?.let(::fromJson) }
        val found = search(k, type, title, year)
        dao.putMeta(MetaRow(cacheKey, found?.let(::toJson)?.toString(), System.currentTimeMillis()))
        found
    }

    /** Confere a chave antes de salvar. */
    suspend fun check(k: String) = withContext(Dispatchers.IO) { get(k.trim(), "/configuration") }

    private fun get(k: String, path: String, vararg kv: Pair<String, Any?>): JSONObject {
        val bearer = k.length > 40 // token de leitura (v4) em vez da chave curta (v3)
        val url = "https://api.themoviedb.org/3$path".toHttpUrl().newBuilder().addQueryParameter("language", "pt-BR")
        for ((a, b) in kv) if (b != null) url.addQueryParameter(a, b.toString())
        if (!bearer) url.addQueryParameter("api_key", k)
        val req = Request.Builder().url(url.build()).apply { if (bearer) header("Authorization", "Bearer $k") }.build()
        try {
            http.newCall(req).execute().use { res ->
                if (res.code == 401) throw TmdbException("O TMDB recusou a chave. Confira nas Configurações.")
                if (!res.isSuccessful) throw TmdbException("O TMDB respondeu ${res.code}.")
                return JSONObject(res.body!!.string())
            }
        } catch (e: IOException) {
            throw TmdbException("Sem conexão com o TMDB agora.")
        }
    }

    private fun search(k: String, type: String, title: String, year: Int?): Info? {
        val movie = type == "movie"
        val queries = linkedSetOf(title.trim())
        if (" - " in title) title.split(" - ").map { it.trim() }.filter { it.length >= 3 }.forEach { queries += it }
        for (q in queries) {
            for (withYear in listOf(true, false)) {
                if (withYear && year == null) continue
                val res = if (withYear) get(k, "/search/$type", "query" to q, (if (movie) "year" else "first_air_date_year") to year)
                else get(k, "/search/$type", "query" to q)
                val results = res.optJSONArray("results") ?: continue
                for (i in 0 until results.length()) {
                    val m = results.getJSONObject(i)
                    if (similar(q, m.optStr(if (movie) "title" else "name"), m.optStr(if (movie) "original_title" else "original_name"))) {
                        return details(k, type, m.getLong("id"))
                    }
                }
            }
        }
        return null
    }

    private fun details(k: String, type: String, id: Long): Info {
        val movie = type == "movie"
        val m = get(k, "/$type/$id", "append_to_response" to "credits")
        val genres = m.optJSONArray("genres").objects().map { it.optString("name") }
        var runtime = m.optInt("runtime", 0).takeIf { it > 0 }
        if (runtime == null) runtime = m.optJSONArray("episode_run_time")?.optInt(0, 0)?.takeIf { it > 0 }
        val directors = mutableListOf<Person>()
        m.optJSONArray("created_by").objects().forEach { directors += person(it, "Criação") }
        val credits = m.optJSONObject("credits")
        credits?.optJSONArray("crew").objects().forEach { c ->
            if (c.optString("job") == "Director" && directors.none { it.name == c.optString("name") }) directors += person(c, "Direção")
        }
        val cast = credits?.optJSONArray("cast").objects().take(15).map { person(it, it.optStr("character")) }
        val date = m.optStr(if (movie) "release_date" else "first_air_date")
        return Info(
            title = m.optStr(if (movie) "title" else "name") ?: "",
            originalTitle = m.optStr(if (movie) "original_title" else "original_name"),
            overview = m.optStr("overview")?.trim()?.ifEmpty { null },
            year = date?.takeIf { it.length >= 4 }?.substring(0, 4)?.toIntOrNull(),
            genres = genres,
            runtime = runtime,
            rating = m.optDouble("vote_average", 0.0).takeIf { it > 0 },
            poster = img(m.optStr("poster_path"), "w342"),
            backdrop = img(m.optStr("backdrop_path"), "w1280"),
            directors = directors.take(4),
            cast = cast,
            seasons = m.optInt("number_of_seasons", 0).takeIf { it > 0 },
        )
    }

    private fun person(m: JSONObject, role: String?) = Person(m.optString("name"), role, img(m.optStr("profile_path"), "w185"))

    private fun img(path: String?, size: String) = path?.let { "https://image.tmdb.org/t/p/$size$it" }

    companion object {
        private fun JSONObject.optStr(k: String): String? = if (isNull(k)) null else optString(k).ifEmpty { null }

        private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

        private fun norm(s: String?) = Normalizer.normalize(s ?: "", Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

        /** Mesmo título (ignorando acentos e pontuação) ou um contido no outro, para nomes com subtítulo. */
        fun similar(query: String, vararg names: String?): Boolean {
            val q = norm(query)
            if (q.length < 2) return false
            return names.any { n ->
                val x = norm(n)
                x.length >= 2 && (x == q || (x.length >= 5 && q.contains(x)) || (q.length >= 5 && x.contains(q)))
            }
        }

        private fun persons(list: List<Person>) = JSONArray().apply {
            list.forEach { put(JSONObject().put("name", it.name).put("role", it.role).put("photo", it.photo)) }
        }

        private fun toJson(i: Info) = JSONObject()
            .put("title", i.title).put("originalTitle", i.originalTitle).put("overview", i.overview).put("year", i.year)
            .put("genres", JSONArray(i.genres)).put("runtime", i.runtime).put("rating", i.rating).put("poster", i.poster)
            .put("backdrop", i.backdrop).put("directors", persons(i.directors)).put("cast", persons(i.cast)).put("seasons", i.seasons)

        private fun fromJson(s: String): Info {
            val j = JSONObject(s)
            fun people(k: String) = j.optJSONArray(k).objects().map { Person(it.optString("name"), it.optStr("role"), it.optStr("photo")) }
            return Info(
                title = j.optString("title"), originalTitle = j.optStr("originalTitle"), overview = j.optStr("overview"),
                year = j.optInt("year", 0).takeIf { it > 0 },
                genres = j.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                runtime = j.optInt("runtime", 0).takeIf { it > 0 }, rating = j.optDouble("rating", 0.0).takeIf { it > 0 },
                poster = j.optStr("poster"), backdrop = j.optStr("backdrop"), directors = people("directors"), cast = people("cast"),
                seasons = j.optInt("seasons", 0).takeIf { it > 0 },
            )
        }
    }
}
