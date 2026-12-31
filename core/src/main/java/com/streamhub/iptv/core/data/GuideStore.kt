package com.streamhub.iptv.core.data

import android.content.SharedPreferences
import com.streamhub.iptv.core.BuildConfig
import com.streamhub.iptv.core.catalog.Guide
import com.streamhub.iptv.core.catalog.Programme
import com.streamhub.iptv.core.catalog.Xmltv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

data class GuideState(val loading: Boolean = false, val configured: Boolean = false, val error: String? = null)

/** Programação dos canais (XMLTV): baixa duas vezes por dia e guarda no banco, para abrir já com os horários. */
class GuideStore(private val dao: CatalogDao, private val http: OkHttpClient, private val prefs: SharedPreferences) {
    private val lock = Mutex()
    private val _state = MutableStateFlow(GuideState())
    val state: StateFlow<GuideState> = _state
    /** Muda quando a programação é trocada. */
    val version = MutableStateFlow(0)

    /** Endereço escolhido nos ajustes ou o que veio no app. */
    var url: String
        get() = prefs.getString("epg_url", null)?.ifBlank { null } ?: BuildConfig.EPG_URL.ifBlank { prefs.getString("epg_build", "") ?: "" }
        set(v) { prefs.edit().putString("epg_url", v.trim()).apply() }

    /** Sem guia escolhido, vale o que a própria lista informa (`x-tvg-url`) ou o do painel (`xmltv.php`). */
    private suspend fun urls(): List<String> = url.ifBlank { null }?.let { listOf(it) } ?: dao.sourceList().mapNotNull { s ->
        prefs.getString("epg_list_${s.id}", null) ?: if ("/get.php?" in s.url) s.url.replace("/get.php?", "/xmltv.php?") else null
    }.distinct()

    suspend fun refresh(force: Boolean = false) = withContext(Dispatchers.IO) {
        lock.withLock {
            val urls = urls()
            val id = urls.joinToString(" ").hashCode()
            val now = System.currentTimeMillis()
            _state.value = GuideState(configured = urls.isNotEmpty())
            if (urls.isEmpty() || (!force && prefs.getInt("guide_id", 0) == id && now - prefs.getLong("guide_at", 0) < EVERY)) return@withLock
            _state.value = GuideState(loading = true, configured = true)
            var error: String? = null
            for (u in urls) {
                try {
                    val g = http.newCall(Request.Builder().url(u).build()).execute().use { res ->
                        if (!res.isSuccessful) throw IOException("o servidor do guia respondeu ${res.code}")
                        Xmltv.parse(res.body!!.byteStream(), now - 3 * HOUR, now + 72 * HOUR)
                    }
                    if (g.byId.isEmpty()) throw IOException("o guia não tem programas para os próximos dias")
                    dao.replaceGuide(
                        g.names.map { GuideNameRow(it.key, it.value) },
                        g.byId.flatMap { (c, l) -> l.map { ProgrammeRow(c, it.start, it.stop, it.title, it.sub, it.desc, it.image, it.category) } },
                    )
                    prefs.edit().putInt("guide_id", id).putLong("guide_at", now).apply()
                    version.value++
                    error = null
                    break
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    error = "Não foi possível ler o guia: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            _state.value = GuideState(configured = true, error = error)
        }
    }

    suspend fun load(): Guide = Guide(
        dao.programmes(System.currentTimeMillis() - 3 * HOUR).groupBy({ it.channel }) { Programme(it.start, it.stop, it.title, it.sub, it.about, it.image, it.category) },
        dao.guideNames().associate { it.name to it.channel },
    )

    private companion object {
        const val HOUR = 3_600_000L
        const val EVERY = 12 * HOUR
    }
}
