package com.streamhub.iptv.core.data

import com.streamhub.iptv.core.catalog.Kind
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Cliente de portal Stalker/MAG. O usuário cadastra o **seu** portal e o **seu** MAC; aqui fazemos o handshake (MAC no
 * cookie, User-Agent de MAG), varremos o catálogo de filmes (vod) e canais (itv) paginado e, na hora de tocar,
 * resolvemos o endereço real com `create_link`. Séries (estrutura aninhada, muito variável entre portais) ainda não.
 */
object Stalker {
    private const val UA =
        "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"

    /** Item do catálogo lido do portal. */
    data class Entry(val kind: Kind, val type: String, val name: String, val logo: String?, val group: String, val cmd: String)

    private data class Session(val api: String, val root: String, val token: String)

    // token por portal|mac (expira; recriamos ao dar erro)
    private val sessions = ConcurrentHashMap<String, Session>()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** URL guardada no catálogo para cada item; o player resolve isso em `create_link` antes de tocar. */
    fun url(sourceId: Long, type: String, cmd: String) = "stalker://s/$sourceId?t=$type&c=${enc(cmd)}"

    private fun root(portal: String): String {
        val m = Regex("^(https?://[^/]+)", RegexOption.IGNORE_CASE).find(portal.trim())
            ?: throw IOException("Portal inválido (precisa começar com http:// ou https://)")
        return m.groupValues[1]
    }

    /** Caminhos de API que diferentes portais usam. */
    private fun apiCandidates(portal: String): List<String> {
        val root = root(portal)
        return listOf("$root/portal.php", "$root/server/load.php", "$root/stalker_portal/server/load.php", "$root/c/portal.php")
    }

    private fun call(http: OkHttpClient, url: String, root: String, mac: String, token: String?): String {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "$root/c/")
            .header("Accept", "*/*")
            .header("X-User-Agent", "Model: MAG250; Link: WiFi")
            .header("Cookie", "mac=${enc(mac)}; stb_lang=en; timezone=Europe/London")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("portal respondeu ${r.code}")
            return r.body?.string() ?: throw IOException("resposta vazia do portal")
        }
    }

    private fun js(body: String): JSONObject? = try {
        JSONObject(body).optJSONObject("js")
    } catch (e: Exception) {
        null
    }

    private fun handshake(http: OkHttpClient, api: String, root: String, mac: String): String? {
        val body = call(http, "$api?type=stb&action=handshake&token=&JsHttpRequest=1-xml", root, mac, null)
        return js(body)?.optString("token")?.ifBlank { null }
    }

    private fun session(http: OkHttpClient, portal: String, mac: String): Session {
        val key = "$portal|$mac"
        sessions[key]?.let { return it }
        val root = root(portal)
        var last: Exception? = null
        for (api in apiCandidates(portal)) {
            try {
                val token = handshake(http, api, root, mac) ?: continue
                // get_profile: alguns portais só liberam o catálogo depois dele (falha aqui não é fatal)
                try { call(http, "$api?type=stb&action=get_profile&JsHttpRequest=1-xml", root, mac, token) } catch (_: Exception) {}
                return Session(api, root, token).also { sessions[key] = it }
            } catch (e: Exception) {
                last = e
            }
        }
        throw IOException("Não foi possível conectar ao portal (handshake). Confira portal e MAC.", last)
    }

    private fun invalidate(portal: String, mac: String) = sessions.remove("$portal|$mac")

    /** Categorias (vod/series) ou gêneros (itv). */
    private fun categories(http: OkHttpClient, s: Session, mac: String, type: String): List<Pair<String, String>> {
        val action = if (type == "itv") "get_genres" else "get_categories"
        val body = call(http, "${s.api}?type=$type&action=$action&JsHttpRequest=1-xml", s.root, mac, s.token)
        val arr = try { JSONObject(body).optJSONArray("js") } catch (e: Exception) { null } ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").ifBlank { o.optString("category_id") }
            if (id.isBlank() || id == "*") continue
            out += id to o.optString("title").ifBlank { o.optString("name").ifBlank { "Outros" } }
        }
        return out
    }

    /**
     * Varre o portal e entrega cada filme e canal. `onEntry` grava; chamamos página a página para não segurar tudo na
     * memória (portais grandes têm dezenas de milhares de itens).
     */
    fun walk(http: OkHttpClient, portal: String, mac: String, onEntry: (Entry) -> Unit) {
        val s = session(http, portal, mac)
        for ((kind, type) in listOf(Kind.MOVIE to "vod", Kind.LIVE to "itv")) {
            val param = if (type == "itv") "genre" else "category"
            val cats = try { categories(http, s, mac, type) } catch (e: Exception) { emptyList() }
            // sem categorias: tenta a lista toda de uma vez (category=*)
            val targets = cats.ifEmpty { listOf("*" to "Todos") }
            for ((catId, catName) in targets) {
                var page = 1
                var seen = 0
                while (true) {
                    val url = "${s.api}?type=$type&action=get_ordered_list&$param=$catId&p=$page&JsHttpRequest=1-xml"
                    val body = try { call(http, url, s.root, mac, s.token) } catch (e: Exception) {
                        invalidate(portal, mac); break
                    }
                    val data = js(body)
                    val items = data?.optJSONArray("data") ?: break
                    if (items.length() == 0) break
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val cmd = o.optString("cmd")
                        if (cmd.isBlank()) continue
                        val name = o.optString("name").ifBlank { o.optString("o_name").ifBlank { "Sem nome" } }
                        val logo = listOf("screenshot_uri", "cover", "logo", "pic").map { o.optString(it) }.firstOrNull { it.isNotBlank() }
                        onEntry(Entry(kind, type, name, logo, catName, cmd))
                        seen++
                    }
                    val total = data.optInt("total_items", seen)
                    if (seen >= total) break
                    page++
                    if (page > 2000) break
                }
            }
        }
    }

    /** Resolve o endereço real de um item na hora de tocar (o `cmd` guardado não é tocável direto). */
    fun createLink(http: OkHttpClient, portal: String, mac: String, type: String, cmd: String): String {
        repeat(2) { attempt ->
            val s = session(http, portal, mac)
            try {
                val url = "${s.api}?type=$type&action=create_link&cmd=${enc(cmd)}&JsHttpRequest=1-xml&forced_storage=undefined&disable_ad=0"
                val body = call(http, url, s.root, mac, s.token)
                val resolved = js(body)?.optString("cmd")?.ifBlank { null }
                    ?: throw IOException("o portal não devolveu o link do vídeo")
                // o cmd costuma vir como "ffmpeg http://..." ou "http://..."; ficamos só com a URL
                val i = resolved.indexOf("http")
                return (if (i >= 0) resolved.substring(i) else resolved).trim()
            } catch (e: Exception) {
                invalidate(portal, mac)
                if (attempt == 1) throw e
            }
        }
        throw IOException("não foi possível obter o link do vídeo")
    }
}
