package com.streamhub.iptv.core.data

import android.content.Context
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.streamhub.iptv.core.BuildConfig
import com.streamhub.iptv.core.catalog.Catalog
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.catalog.Live
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.update.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Card do catálogo. `key`: endereço do vídeo (filmes e canais) ou "lista|série". */
data class Item(
    val kind: Kind,
    val key: String,
    val name: String,
    val poster: String?,
    val group: String,
    val year: Int? = null,
    val url: String? = null,
    val episodes: Int? = null,
    val audio: String? = null,
    val quality: List<String> = emptyList(),
)

fun ItemRow.toItem() = Item(Kind.valueOf(kind), key, name, poster, grp, year, url, episodes, audio, quality?.split(',')?.filter { it.isNotBlank() } ?: emptyList())

data class Episode(val title: String, val url: String, val season: Int, val episode: Int)

/** Versão do mesmo título (ex.: "4K, HDR", "Legendado"). */
val Item.versionLabel: String get() = (listOfNotNull(audio) + quality).joinToString(", ").ifEmpty { "Versão padrão" }

data class Details(
    val item: Item,
    val title: String,
    val year: Int?,
    val versions: List<Item>,
    val info: Info?,
    val metadata: Boolean,
    val error: String?,
)

data class Row(val title: String, val kind: Kind, val group: String?, val items: List<Item>)

data class Resume(val item: Item, val episodeUrl: String?, val season: Int?, val episode: Int?, val episodeTitle: String?, val position: Long, val duration: Long)

class Repository(context: Context) {
    private val prefs = context.getSharedPreferences("iptv", Context.MODE_PRIVATE)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build()) }
        .build()
    private val db = IptvDb.open(context)
    val dao = db.dao()
    private val importer = Importer(db, http) { source, url -> prefs.edit().putString("epg_list_$source", url).apply() }
    val tmdb = Tmdb(http, dao) { prefs.getString("tmdb_key", null)?.ifBlank { null } ?: buildKey }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Chave que veio no app; guardada para continuar valendo depois de atualizar por um APK sem ela (o da release). */
    private val buildKey: String get() = BuildConfig.TMDB_KEY.ifBlank { prefs.getString("tmdb_build", "") ?: "" }
    val guide = GuideStore(dao, http, prefs)
    val reminders = Reminders(prefs, scope)
    val updater = AppUpdater(context, http, scope)
    private val syncLock = Mutex()

    val sources: Flow<List<SourceRow>> = dao.sources()
    /** Primeira carga em andamento (sem índices): o catálogo só abre quando ela termina. */
    private val firstLoad = MutableStateFlow(false)
    val ready: Flow<Boolean> = combine(dao.readySources(), firstLoad) { n, loading -> n > 0 && !loading }
    val syncProgress: StateFlow<Map<Long, SyncProgress>> = importer.progress
    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError

    /** Canais únicos, numerados e com a programação (`null` enquanto carrega). Refeito quando a lista ou o guia mudam. */
    val live: StateFlow<List<LiveChannel>?> = combine(dao.sources().map { l -> l.map { it.id to it.gen } }.distinctUntilChanged(), guide.version) { _, _ -> }
        .map { val g = guide.load(); Live.build(dao.liveEntries(), g::find) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    // ---------- listas ----------

    /** Grava as listas que vêm no APK e atualiza as que estão com mais de um dia. */
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)

    fun start() {
        if (started.getAndSet(true)) return // uma vez por processo (a tela pode ser recriada)
        scope.launch { startOnce() }
    }

    private suspend fun startOnce() {
        // cada lista embutida entra uma vez só: as novas chegam também a quem atualiza o app, e as removidas não voltam
        val builtin = BuildConfig.BUILTIN_LISTS.lines().filter { '\t' in it }.map { it.split('\t') }
        val offered = prefs.getStringSet("seeded_urls", null).orEmpty()
        val have = dao.sourceList().map { it.url }
        builtin.filter { it[1] !in offered && it[1] !in have }.forEach { dao.insertSource(SourceRow(name = it[0], url = it[1], content = Content.of(it.getOrNull(2)).name)) }
        prefs.edit().putStringSet("seeded_urls", offered + builtin.map { it[1] }).apply()
        prefs.edit().apply {
            if (BuildConfig.TMDB_KEY.isNotBlank()) putString("tmdb_build", BuildConfig.TMDB_KEY)
            if (BuildConfig.EPG_URL.isNotBlank()) putString("epg_build", BuildConfig.EPG_URL)
        }.apply()
        updater.checkOnStart()
        if (guide.url.isNotBlank()) scope.launch { guide.refresh() }
        refresh(dao.sourceList(), force = false)
        guide.refresh()
    }

    /** Sem `force`, só baixa as listas nunca carregadas ou com mais de um dia (conferido já com a trava). */
    private suspend fun refresh(list: List<SourceRow>, force: Boolean = true) = syncLock.withLock {
        _syncError.value = null
        val first = dao.sourceList().none { it.gen > 0 }
        if (first) { firstLoad.value = true; importer.dropIndexes() }
        try {
            for (s in list) {
                val fresh = dao.source(s.id) ?: continue
                if (!force && fresh.gen > 0 && fresh.updatedAt >= System.currentTimeMillis() - DAY) continue
                try {
                    importer.import(fresh)
                } catch (e: Exception) {
                    _syncError.value = "${s.name}: ${e.message ?: "falha ao baixar"}"
                }
            }
        } finally {
            importer.createIndexes()
            firstLoad.value = false
        }
    }

    fun refreshNow(id: Long? = null) = scope.launch { refresh(dao.sourceList().filter { id == null || it.id == id }) }

    suspend fun addList(name: String, url: String, content: Content = Content.ALL, type: SourceType = SourceType.M3U, mac: String = ""): String? {
        val u = url.trim()
        if (!(u.startsWith("http://") || u.startsWith("https://"))) return "O endereço precisa começar com http:// ou https://"
        val m = mac.trim().uppercase()
        if (type == SourceType.STALKER && !Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(m)) {
            return "Informe um MAC válido, ex.: 00:1A:79:XX:XX:XX"
        }
        val id = dao.insertSource(SourceRow(name = name.trim().ifEmpty { "Lista" }, url = u, content = content.name, type = type.name, mac = m))
        scope.launch { refresh(listOfNotNull(dao.source(id))) }
        return null
    }

    /** Resolve a URL real de um item de portal Stalker (`stalker://…`) na hora de tocar. Síncrono: roda na thread de carga do player. */
    fun resolveStalker(uri: String): String {
        val parsed = android.net.Uri.parse(uri)
        val id = parsed.lastPathSegment?.toLongOrNull() ?: throw java.io.IOException("item inválido")
        val type = parsed.getQueryParameter("t") ?: "vod"
        val cmd = parsed.getQueryParameter("c") ?: throw java.io.IOException("item sem endereço")
        val src = kotlinx.coroutines.runBlocking { dao.source(id) } ?: throw java.io.IOException("a lista foi removida")
        return Stalker.createLink(http, src.url, src.mac, type, cmd)
    }

    /** Muda o que se aproveita da lista e baixa de novo (o catálogo só troca quando a carga termina). */
    suspend fun setContent(id: Long, content: Content) {
        dao.setContent(id, content.name)
        refreshNow(id)
    }

    suspend fun removeList(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteEntries(id)
        dao.deleteShows(id)
        dao.deleteSource(id)
    }

    // ---------- catálogo ----------

    suspend fun home(): List<Row> = withContext(Dispatchers.IO) {
        val rows = mutableListOf<Row>()
        val movieGroups = dao.entryGroups("MOVIE").take(10)
        val showGroups = dao.showGroups().take(10)
        for (n in 0 until maxOf(movieGroups.size, showGroups.size)) {
            movieGroups.getOrNull(n)?.let { g -> rows += Row("Filmes: ${groupLabel(g.grp)}", Kind.MOVIE, g.grp, dao.entriesInGroup("MOVIE", g.grp, 20).map { it.toItem() }) }
            showGroups.getOrNull(n)?.let { g -> rows += Row("Séries: ${groupLabel(g.grp)}", Kind.SERIES, g.grp, dao.showsInGroup(g.grp, 20).map { it.toItem() }) }
        }
        rows.filter { it.items.isNotEmpty() }
    }

    /** Filmes e séries pelo nome. */
    suspend fun search(kind: Kind, query: String): List<Item> = withContext(Dispatchers.IO) {
        val q = Catalog.fold(query.trim())
        (if (kind == Kind.SERIES) dao.searchShows(q, 30) else dao.searchMovies(q, 30)).map { it.toItem() }
    }

    /** Sinopse e imagem de fundo (TMDB) para o destaque; `null` sem chave ou se não achar. */
    suspend fun info(item: Item): Info? = withContext(Dispatchers.IO) {
        if (!tmdb.configured) null else runCatching { tmdb.find(if (item.kind == Kind.SERIES) "tv" else "movie", Catalog.tags(item.name).base, item.year) }.getOrNull()
    }

    suspend fun groups(kind: Kind): List<GroupCount> = withContext(Dispatchers.IO) {
        if (kind == Kind.SERIES) dao.showGroups() else dao.entryGroups(kind.name)
    }

    fun count(kind: Kind): Flow<Int> = if (kind == Kind.SERIES) dao.countShows() else dao.countEntries(kind.name)

    /** Itens da aba (filmes, séries ou canais), com filtro de grupo e busca só naquele tipo. */
    fun page(kind: Kind, group: String?, query: String = ""): Flow<PagingData<Item>> {
        val q = Catalog.fold(query.trim())
        return Pager(PagingConfig(pageSize = 60, enablePlaceholders = false)) {
            if (kind == Kind.SERIES) dao.pageShows(group, q) else dao.pageEntries(kind.name, group, q)
        }.flow.map { p -> p.map { it.toItem() } }
    }

    /** Canais do mesmo grupo, para trocar de canal no player. */
    suspend fun liveGroup(group: String): List<Item> = withContext(Dispatchers.IO) { dao.liveGroup(group).map { it.toItem() } }

    suspend fun episodes(seriesKey: String): List<Episode> = withContext(Dispatchers.IO) {
        val (source, key) = splitShow(seriesKey) ?: return@withContext emptyList()
        dao.episodes(source, key).map { Episode(it.name, it.url, it.season, it.episode) }
    }

    /** Item como está na lista agora (`null` se saiu dela). */
    suspend fun current(kind: Kind, key: String): Item? = withContext(Dispatchers.IO) {
        if (kind == Kind.SERIES) splitShow(key)?.let { (s, k) -> dao.show(s, k)?.toItem() } else dao.entryByUrl(key)?.toItem()
    }

    /** Versões do mesmo título (ex.: 4K, 1080p, Legendado). Sempre traz ao menos o próprio item. */
    suspend fun versions(item: Item): List<Item> = withContext(Dispatchers.IO) {
        when (item.kind) {
            Kind.SERIES -> {
                val (s, k) = splitShow(item.key) ?: return@withContext listOf(item)
                val vkey = dao.showVkey(s, k)
                (if (vkey.isNullOrEmpty()) emptyList() else dao.showVersions(vkey).map { it.toItem() }).ifEmpty { listOf(item) }
            }
            Kind.MOVIE -> {
                val vkey = dao.vkeyOfUrl(item.key)
                (if (vkey.isNullOrEmpty()) emptyList() else dao.movieVersions(vkey).map { it.toItem() }).ifEmpty { listOf(item) }
            }
            Kind.LIVE -> listOf(item)
        }
    }

    suspend fun details(item: Item): Details = withContext(Dispatchers.IO) {
        if (item.kind == Kind.SERIES && splitShow(item.key) == null) {
            return@withContext Details(item, item.name, item.year, listOf(item), null, tmdb.configured, null)
        }
        val versions = versions(item)
        val rawName = if (item.kind == Kind.SERIES) item.name else (dao.nameOfUrl(item.key) ?: item.name)
        val title = Catalog.tags(item.name).base
        val year = Catalog.year(rawName) ?: item.year
        var info: Info? = null
        var error: String? = null
        try {
            info = tmdb.find(if (item.kind == Kind.SERIES) "tv" else "movie", title, year)
        } catch (e: TmdbException) {
            error = e.message
        }
        Details(item, title, year, versions, info, tmdb.configured, error)
    }

    // ---------- salvos ----------

    val saved: Flow<List<Item>> = dao.saved().map { list ->
        list.map { Item(Kind.valueOf(it.kind), it.key, it.name, it.poster, it.grp, it.year, url = if (it.kind != "SERIES") it.key else null) }
    }

    suspend fun toggleSave(item: Item, on: Boolean) = withContext(Dispatchers.IO) {
        if (on) dao.save(SavedRow(item.key, item.kind.name, item.name, item.poster, item.group, item.year, System.currentTimeMillis()))
        else dao.unsave(item.key)
    }

    // ---------- continuar assistindo ----------

    val resume: Flow<List<Resume>> = dao.progress().map { list ->
        list.map {
            Resume(
                Item(Kind.valueOf(it.kind), it.key, it.name, it.poster, it.grp, it.year, url = if (it.kind == "MOVIE") it.key else null),
                it.episodeUrl, it.season, it.episode, it.episodeTitle, it.position, it.duration,
            )
        }
    }

    suspend fun progressOf(key: String): ProgressRow? = withContext(Dispatchers.IO) { dao.progressOf(key) }

    /**
     * Guarda onde parou (filmes e séries). Filme visto até o fim sai da lista; episódio visto até o fim passa para o
     * próximo (ou sai, se era o último). Abrir e fechar em menos de 30 s não cria um "continuar".
     */
    suspend fun saveProgress(item: Item, episode: Episode?, position: Long, duration: Long) = withContext(Dispatchers.IO) {
        if (item.kind == Kind.LIVE) return@withContext
        val existing = dao.progressOf(item.key)
        val finished = duration > 0 && position >= duration * FINISHED
        var ep = episode
        var pos = position
        var dur = duration
        if (finished) {
            val next = if (item.kind == Kind.SERIES && episode != null) {
                val eps = episodes(item.key)
                eps.getOrNull(eps.indexOfFirst { it.url == episode.url } + 1)?.takeIf { eps.any { e -> e.url == episode.url } }
            } else null
            if (next == null) {
                dao.deleteProgress(item.key)
                return@withContext
            }
            ep = next
            pos = 0
            dur = 0
        } else if (existing == null && position < MIN_MS) {
            return@withContext
        }
        dao.upsertProgress(
            ProgressRow(
                item.key, item.kind.name, item.name, item.poster, item.group, item.year,
                ep?.url, ep?.season, ep?.episode, ep?.title, pos.coerceAtLeast(0), dur.coerceAtLeast(0), System.currentTimeMillis(),
            ),
        )
    }

    suspend fun forget(key: String) = withContext(Dispatchers.IO) { dao.deleteProgress(key) }

    suspend fun clearHistory() = withContext(Dispatchers.IO) { dao.clearProgress() }

    // ---------- configurações ----------

    var tmdbKey: String
        get() = prefs.getString("tmdb_key", null) ?: ""
        set(v) { prefs.edit().putString("tmdb_key", v.trim()).apply() }

    val tmdbFromBuild: Boolean get() = buildKey.isNotBlank()

    suspend fun setTmdbKey(k: String): String? {
        if (k.isNotBlank()) {
            try { tmdb.check(k) } catch (e: TmdbException) { return e.message }
        }
        tmdbKey = k
        withContext(Dispatchers.IO) { dao.clearMeta() }
        return null
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android) StreamHubIPTV"
        private const val DAY = 86_400_000L
        private const val FINISHED = 0.93
        private const val MIN_MS = 30_000L
        private val GROUP_PREFIX = Regex("^\\s*(filmes|s[ée]ries|canais)\\s*[|/:\\-]\\s*", RegexOption.IGNORE_CASE)

        /** "FILMES | Ação" → "Ação" (o tipo já aparece na tela). */
        fun groupLabel(g: String) = g.replace(GROUP_PREFIX, "").ifBlank { g }

        fun splitShow(key: String): Pair<Long, String>? {
            val i = key.indexOf('|')
            if (i <= 0) return null
            return key.substring(0, i).toLongOrNull()?.let { it to key.substring(i + 1) }
        }
    }
}

/** Acesso único ao repositório (um processo, um banco). */
object Graph {
    @Volatile private var instance: Repository? = null

    fun repo(context: Context): Repository = instance ?: synchronized(this) {
        instance ?: Repository(context.applicationContext).also { instance = it }
    }
}
