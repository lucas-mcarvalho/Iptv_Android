package com.streamhub.iptv.core.data

import com.streamhub.iptv.core.catalog.Catalog
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.catalog.M3uReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Andamento da carga de uma lista: itens lidos e bytes baixados (`totalBytes` 0 se o servidor não informa). */
data class SyncProgress(val name: String, val items: Int, val bytes: Long, val totalBytes: Long)

/**
 * Baixa a lista e grava os itens com a geração seguinte da lista; só no fim a geração nova passa a valer e a antiga é
 * apagada. Itens vão em lotes, com comando preparado (centenas de milhares de linhas numa TV).
 */
class Importer(private val db: IptvDb, private val http: OkHttpClient, private val onGuide: (source: Long, url: String) -> Unit = { _, _ -> }) {
    private val _progress = MutableStateFlow<Map<Long, SyncProgress>>(emptyMap())
    val progress: StateFlow<Map<Long, SyncProgress>> = _progress

    suspend fun import(source: SourceRow) = withContext(Dispatchers.IO) {
        val dao = db.dao()
        val gen = source.gen + 1
        _progress.update { it + (source.id to SyncProgress(source.name, 0, 0, 0)) }
        try {
            dao.deleteOtherGens(source.id, source.gen) // sobra de uma carga interrompida
            dao.deleteOtherShowGens(source.id, source.gen)
            val count = if (SourceType.of(source.type) == SourceType.STALKER) stalkerDownload(source, gen) else download(source, gen)
            dao.buildShows(source.id, gen)
            dao.publish(source.id, gen, count, System.currentTimeMillis())
            dao.deleteOtherGens(source.id, gen)
            dao.deleteOtherShowGens(source.id, gen)
        } catch (e: Exception) {
            dao.deleteOtherGens(source.id, source.gen)
            dao.deleteOtherShowGens(source.id, source.gen)
            dao.setError(source.id, e.message ?: e.javaClass.simpleName)
            throw e
        } finally {
            _progress.update { it - source.id }
        }
    }

    /** Linha pronta para gravar (processada na thread de leitura). */
    private class Row(
        val kind: Kind, val name: String, val title: String, val d: Derived, val logo: String?, val group: String, val url: String,
        val year: Int?, val season: Int, val episode: Int, val tvgId: String?,
    )

    /** Monta a [Row] a partir de um item cru (de M3U ou de portal), calculando título, versão e marcas uma vez por nome. */
    private class RowBuilder {
        private val derived = HashMap<String, Derived>()

        fun build(kind: Kind, name: String, logo: String?, group: String, url: String, tvgId: String? = null): Row {
            val ep = if (kind == Kind.SERIES) Catalog.parseEpisode(name) else null
            val title = when (kind) {
                Kind.MOVIE -> Catalog.cleanTitle(name)
                Kind.SERIES -> ep?.show ?: name
                Kind.LIVE -> name
            }
            if (derived.size > 20_000) derived.clear()
            val d = derived.getOrPut(title) {
                val tags = if (kind == Kind.LIVE) null else Catalog.tags(title)
                Derived(Catalog.fold(title), if (kind == Kind.SERIES) Catalog.key(title) else "", tags?.let { Catalog.key(it.base) } ?: "",
                    tags?.audio, tags?.quality?.takeIf { it.isNotEmpty() }?.joinToString(","))
            }
            return Row(kind, name, title, d, logo, group, url, Catalog.year(name), ep?.season ?: 1, ep?.episode ?: 0, tvgId)
        }
    }

    /**
     * Uma thread produz as linhas (lendo o M3U ou varrendo o portal) enquanto esta grava no banco. As duas etapas pesam
     * parecido; em paralelo a carga fica perto de duas vezes mais rápida numa TV.
     */
    private fun pipeline(source: SourceRow, gen: Int, bytes: () -> Pair<Long, Long>, produce: ((Row) -> Unit) -> Unit): Int {
        val queue = ArrayBlockingQueue<List<Row>>(8)
        val failure = AtomicReference<Throwable?>(null)
        val worker = thread(name = "import-reader") {
            var batch = ArrayList<Row>(BATCH)
            try {
                produce { r ->
                    batch.add(r)
                    if (batch.size == BATCH) { queue.put(batch); batch = ArrayList(BATCH) }
                }
            } catch (t: Throwable) {
                failure.set(t)
            } finally {
                if (batch.isNotEmpty()) queue.put(batch)
                queue.put(END)
            }
        }

        val sql = db.openHelper.writableDatabase
        val stmt = sql.compileStatement(
            "INSERT INTO entry (source, gen, kind, name, title, fold, logo, grp, url, year, showKey, season, episode, vkey, audio, quality, tvgId) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        var n = 0
        try {
            while (true) {
                val batch = queue.take()
                if (batch === END) break
                sql.beginTransaction()
                try {
                    for (r in batch) {
                        stmt.clearBindings()
                        stmt.bindLong(1, source.id)
                        stmt.bindLong(2, gen.toLong())
                        stmt.bindString(3, r.kind.name)
                        stmt.bindString(4, r.name)
                        stmt.bindString(5, r.title)
                        stmt.bindString(6, r.d.fold)
                        if (r.logo != null) stmt.bindString(7, r.logo) else stmt.bindNull(7)
                        stmt.bindString(8, r.group)
                        stmt.bindString(9, r.url)
                        if (r.year != null) stmt.bindLong(10, r.year.toLong()) else stmt.bindNull(10)
                        if (r.kind == Kind.SERIES) stmt.bindString(11, r.d.key.ifEmpty { "serie-$n" }) else stmt.bindNull(11)
                        stmt.bindLong(12, r.season.toLong())
                        stmt.bindLong(13, r.episode.toLong())
                        stmt.bindString(14, r.d.vkey)
                        if (r.d.audio != null) stmt.bindString(15, r.d.audio) else stmt.bindNull(15)
                        if (r.d.quality != null) stmt.bindString(16, r.d.quality) else stmt.bindNull(16)
                        if (r.tvgId != null) stmt.bindString(17, r.tvgId) else stmt.bindNull(17)
                        stmt.executeInsert()
                        n++
                    }
                    sql.setTransactionSuccessful()
                } finally {
                    sql.endTransaction()
                }
                val (b, t) = bytes()
                _progress.update { it + (source.id to SyncProgress(source.name, n, b, t)) }
            }
        } finally {
            stmt.close()
            if (worker.isAlive) { worker.interrupt(); queue.clear() }
        }
        failure.get()?.let { throw if (it is IOException) it else IOException(it.message ?: "Falha ao ler a lista", it) }
        if (n == 0) throw IOException("A lista não tem itens reconhecidos")
        return n
    }

    /** Lista M3U: baixa o arquivo e lê linha a linha. */
    private fun download(source: SourceRow, gen: Int): Int {
        val req = Request.Builder().url(source.url).build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("O servidor da lista respondeu ${res.code}")
            val body = res.body ?: throw IOException("Lista vazia")
            val total = body.contentLength().coerceAtLeast(0)
            val counting = CountingStream(body.byteStream())
            val wanted = Content.of(source.content).kinds
            val builder = RowBuilder()
            return pipeline(source, gen, { counting.count to total }) { emit ->
                M3uReader.read(counting.bufferedReader(Charsets.UTF_8), { onGuide(source.id, it) }) { e ->
                    val kind = Catalog.classify(e)
                    if (kind.name !in wanted) return@read // a lista está configurada para outro tipo de conteúdo
                    emit(builder.build(kind, e.name, e.logo, e.group, e.url, if (kind == Kind.LIVE) e.tvgId else null))
                }
            }
        }
    }

    /** Portal Stalker/MAG: handshake com o MAC e varredura paginada do catálogo (filmes e canais). */
    private fun stalkerDownload(source: SourceRow, gen: Int): Int {
        val wanted = Content.of(source.content).kinds
        val builder = RowBuilder()
        return pipeline(source, gen, { 0L to 0L }) { emit ->
            Stalker.walk(http, source.url, source.mac) { e ->
                if (e.kind.name !in wanted) return@walk
                emit(builder.build(e.kind, e.name, e.logo, e.group, Stalker.url(source.id, e.type, e.cmd)))
            }
        }
    }

    /** Na primeira carga não há o que consultar: sem índices a gravação é bem mais rápida; eles voltam no fim. */
    fun dropIndexes() = INDEXES.keys.forEach { db.openHelper.writableDatabase.execSQL("DROP INDEX IF EXISTS `$it`") }

    fun createIndexes() = INDEXES.values.forEach { db.openHelper.writableDatabase.execSQL(it) }

    private class Derived(val fold: String, val key: String, val vkey: String, val audio: String?, val quality: String?)

    companion object {
        private const val BATCH = 2000
        private val END = emptyList<Row>()

        /** Os mesmos índices que o Room cria para `EntryRow`. */
        private val INDEXES = linkedMapOf(
            "index_entry_kind_grp" to "CREATE INDEX IF NOT EXISTS `index_entry_kind_grp` ON `entry` (`kind`, `grp`)",
            "index_entry_source_showKey" to "CREATE INDEX IF NOT EXISTS `index_entry_source_showKey` ON `entry` (`source`, `showKey`)",
            "index_entry_url" to "CREATE INDEX IF NOT EXISTS `index_entry_url` ON `entry` (`url`)",
            "index_entry_vkey" to "CREATE INDEX IF NOT EXISTS `index_entry_vkey` ON `entry` (`vkey`)",
        )
    }

    private class CountingStream(private val inner: java.io.InputStream) : java.io.InputStream() {
        var count = 0L
        override fun read(): Int = inner.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it > 0) count += it }
        override fun close() = inner.close()
    }
}
