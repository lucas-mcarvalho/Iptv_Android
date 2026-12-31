package com.streamhub.iptv.core.data

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Transaction
import com.streamhub.iptv.core.catalog.LiveEntry
import kotlinx.coroutines.flow.Flow

/**
 * Lista M3U. `gen` é a geração em uso: uma atualização grava os itens com a geração seguinte e só troca no fim, para o
 * catálogo não ficar vazio enquanto baixa.
 */
@Entity(tableName = "source")
data class SourceRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val gen: Int = 0,
    val items: Int = 0,
    val updatedAt: Long = 0,
    val error: String? = null,
    /** O que aproveitar da lista: ver [Content]. */
    @ColumnInfo(defaultValue = "ALL") val content: String = Content.ALL.name,
    /** Formato da fonte: ver [SourceType]. */
    @ColumnInfo(defaultValue = "M3U") val type: String = SourceType.M3U.name,
    /** MAC do decodificador (só portais Stalker/MAG), ex.: 00:1A:79:XX:XX:XX. */
    @ColumnInfo(defaultValue = "") val mac: String = "",
)

/** Formato da fonte: arquivo M3U (link direto) ou portal Stalker/MAG (portal + MAC). */
enum class SourceType {
    M3U, STALKER;

    companion object {
        fun of(s: String?) = entries.firstOrNull { it.name == s } ?: M3U
    }
}

/** O que aproveitar de uma lista (listas mistas trazem canais, filmes e séries juntos). */
enum class Content(val label: String, val kinds: Set<String>) {
    ALL("Tudo", setOf("LIVE", "MOVIE", "SERIES")),
    LIVE("Só canais", setOf("LIVE")),
    VOD("Filmes e séries", setOf("MOVIE", "SERIES")),
    SERIES("Só séries", setOf("SERIES"));

    companion object {
        fun of(s: String?) = entries.firstOrNull { it.name == s } ?: ALL
    }
}

/** Item da lista. Em séries, `title` é o nome da série (sem "S01E02") e `showKey` a agrupa. `vkey` junta versões do mesmo título. */
@Entity(
    tableName = "entry",
    indices = [
        Index(value = ["kind", "grp"]),
        Index(value = ["source", "showKey"]),
        Index(value = ["url"]),
        Index(value = ["vkey"]),
    ],
)
data class EntryRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: Long,
    val gen: Int,
    val kind: String,
    val name: String,
    val title: String,
    val fold: String,
    val logo: String?,
    val grp: String,
    val url: String,
    val year: Int?,
    val showKey: String?,
    val season: Int,
    val episode: Int,
    val vkey: String,
    val audio: String?,
    val quality: String?,
    /** Código do canal no guia de programação (`tvg-id`). */
    val tvgId: String? = null,
)

/** Programa do guia. `channel`: id do canal no guia. */
@Entity(tableName = "programme", primaryKeys = ["channel", "start"])
data class ProgrammeRow(
    val channel: String, val start: Long, val stop: Long, val title: String, val sub: String?, val about: String?, val image: String?, val category: String?,
)

/** Nome simplificado de um canal → id dele no guia. */
@Entity(tableName = "guide_name")
data class GuideNameRow(@PrimaryKey val name: String, val channel: String)

/** Série montada a partir dos episódios (uma linha por série e geração). */
@Entity(tableName = "show", primaryKeys = ["source", "gen", "key"], indices = [Index(value = ["grp"]), Index(value = ["vkey"])])
data class ShowRow(
    val source: Long,
    val gen: Int,
    val key: String,
    val name: String,
    val fold: String,
    val poster: String?,
    val grp: String,
    val episodes: Int,
    val year: Int?,
    val vkey: String,
    val audio: String?,
    val quality: String?,
    val firstId: Long,
)

/** Salvos. `key`: endereço do vídeo (filmes e canais) ou "lista|série". */
@Entity(tableName = "saved")
data class SavedRow(
    @PrimaryKey val key: String,
    val kind: String,
    val name: String,
    val poster: String?,
    val grp: String,
    val year: Int?,
    val savedAt: Long,
)

/** Continuar assistindo (posições em milissegundos). Em séries, o episódio onde parou. */
@Entity(tableName = "progress")
data class ProgressRow(
    @PrimaryKey val key: String,
    val kind: String,
    val name: String,
    val poster: String?,
    val grp: String,
    val year: Int?,
    val episodeUrl: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val position: Long,
    val duration: Long,
    val updatedAt: Long,
)

/** Resposta do TMDB guardada por título pesquisado (inclusive "não encontrado", com `json` nulo). */
@Entity(tableName = "meta")
data class MetaRow(@PrimaryKey val key: String, val json: String?, val fetchedAt: Long)

/** Linha genérica para cards e listas. `key` segue a mesma regra dos salvos. */
data class ItemRow(
    val kind: String,
    val key: String,
    val name: String,
    val poster: String?,
    val grp: String,
    val year: Int?,
    val url: String?,
    val episodes: Int?,
    val audio: String?,
    val quality: String?,
)

data class GroupCount(val grp: String, val total: Int)

/** Só a geração em uso de cada lista. */
private const val LIVE_ENTRY = "FROM entry e JOIN source s ON e.source = s.id AND e.gen = s.gen"
private const val LIVE_SHOW = "FROM show h JOIN source s ON h.source = s.id AND h.gen = s.gen"
private const val ENTRY_ITEM = "SELECT e.kind AS kind, e.url AS `key`, e.title AS name, e.logo AS poster, e.grp AS grp, e.year AS year, " +
    "e.url AS url, NULL AS episodes, e.audio AS audio, e.quality AS quality"
private const val SHOW_ITEM = "SELECT 'SERIES' AS kind, h.source || '|' || h.`key` AS `key`, h.name AS name, h.poster AS poster, h.grp AS grp, " +
    "h.year AS year, NULL AS url, h.episodes AS episodes, h.audio AS audio, h.quality AS quality"

@Dao
interface CatalogDao {
    @Query("SELECT * FROM source ORDER BY id")
    fun sources(): Flow<List<SourceRow>>

    @Query("SELECT * FROM source ORDER BY id")
    suspend fun sourceList(): List<SourceRow>

    @Query("SELECT * FROM source WHERE id = :id")
    suspend fun source(id: Long): SourceRow?

    @Insert
    suspend fun insertSource(s: SourceRow): Long

    @Query("UPDATE source SET gen = :gen, items = :items, updatedAt = :at, error = NULL WHERE id = :id")
    suspend fun publish(id: Long, gen: Int, items: Int, at: Long)

    @Query("UPDATE source SET content = :content WHERE id = :id")
    suspend fun setContent(id: Long, content: String)

    @Query("UPDATE source SET error = :error WHERE id = :id")
    suspend fun setError(id: Long, error: String?)

    @Query("DELETE FROM source WHERE id = :id")
    suspend fun deleteSource(id: Long)

    @Query("DELETE FROM entry WHERE source = :source AND gen != :keep")
    suspend fun deleteOtherGens(source: Long, keep: Int)

    @Query("DELETE FROM show WHERE source = :source AND gen != :keep")
    suspend fun deleteOtherShowGens(source: Long, keep: Int)

    @Query("DELETE FROM entry WHERE source = :source")
    suspend fun deleteEntries(source: Long)

    @Query("DELETE FROM show WHERE source = :source")
    suspend fun deleteShows(source: Long)

    /** Monta as séries da geração recém-baixada (dados do primeiro episódio de cada uma). */
    @Query(
        "INSERT OR REPLACE INTO show (source, gen, `key`, name, fold, poster, grp, episodes, year, vkey, audio, quality, firstId) " +
            "SELECT source, gen, showKey, title, fold, logo, grp, COUNT(*), year, vkey, audio, quality, MIN(id) FROM entry " +
            "WHERE source = :source AND gen = :gen AND kind = 'SERIES' GROUP BY showKey",
    )
    suspend fun buildShows(source: Long, gen: Int)

    @Query("SELECT COUNT(*) FROM source WHERE gen > 0")
    fun readySources(): Flow<Int>

    // ---------- catálogo ----------

    @Query("SELECT e.grp AS grp, COUNT(*) AS total $LIVE_ENTRY WHERE e.kind = :kind GROUP BY e.grp ORDER BY MIN(e.id)")
    suspend fun entryGroups(kind: String): List<GroupCount>

    @Query("SELECT h.grp AS grp, COUNT(*) AS total $LIVE_SHOW GROUP BY h.grp ORDER BY MIN(h.firstId)")
    suspend fun showGroups(): List<GroupCount>

    @Query("$ENTRY_ITEM $LIVE_ENTRY WHERE e.kind = :kind AND e.grp = :grp ORDER BY e.id LIMIT :limit")
    suspend fun entriesInGroup(kind: String, grp: String, limit: Int): List<ItemRow>

    @Query("$SHOW_ITEM $LIVE_SHOW WHERE h.grp = :grp ORDER BY h.firstId LIMIT :limit")
    suspend fun showsInGroup(grp: String, limit: Int): List<ItemRow>

    /** `q`: texto já sem acentos e minúsculo ("" = sem busca). */
    @Query(
        "$ENTRY_ITEM $LIVE_ENTRY WHERE e.kind = :kind AND (:grp IS NULL OR e.grp = :grp) " +
            "AND (:q = '' OR e.fold LIKE '%' || :q || '%') ORDER BY e.id",
    )
    fun pageEntries(kind: String, grp: String?, q: String): PagingSource<Int, ItemRow>

    @Query("$SHOW_ITEM $LIVE_SHOW WHERE (:grp IS NULL OR h.grp = :grp) AND (:q = '' OR h.fold LIKE '%' || :q || '%') ORDER BY h.firstId")
    fun pageShows(grp: String?, q: String): PagingSource<Int, ItemRow>

    @Query("SELECT COUNT(*) $LIVE_ENTRY WHERE e.kind = :kind")
    fun countEntries(kind: String): Flow<Int>

    @Query("SELECT COUNT(*) $LIVE_SHOW")
    fun countShows(): Flow<Int>



    @Query("$ENTRY_ITEM $LIVE_ENTRY WHERE e.url = :url LIMIT 1")
    suspend fun entryByUrl(url: String): ItemRow?

    @Query("$ENTRY_ITEM $LIVE_ENTRY WHERE e.kind = 'MOVIE' AND e.vkey = :vkey ORDER BY e.id")
    suspend fun movieVersions(vkey: String): List<ItemRow>

    @Query("SELECT e.vkey $LIVE_ENTRY WHERE e.url = :url LIMIT 1")
    suspend fun vkeyOfUrl(url: String): String?

    @Query("SELECT e.name $LIVE_ENTRY WHERE e.url = :url LIMIT 1")
    suspend fun nameOfUrl(url: String): String?

    @Query("$SHOW_ITEM $LIVE_SHOW WHERE h.source = :source AND h.`key` = :key LIMIT 1")
    suspend fun show(source: Long, key: String): ItemRow?

    @Query("SELECT h.vkey $LIVE_SHOW WHERE h.source = :source AND h.`key` = :key LIMIT 1")
    suspend fun showVkey(source: Long, key: String): String?

    @Query("$SHOW_ITEM $LIVE_SHOW WHERE h.vkey = :vkey ORDER BY h.firstId")
    suspend fun showVersions(vkey: String): List<ItemRow>

    @Query(
        "SELECT e.name AS name, e.url AS url, e.season AS season, e.episode AS episode $LIVE_ENTRY " +
            "WHERE e.source = :source AND e.showKey = :key AND e.kind = 'SERIES' ORDER BY e.season, e.episode, e.id",
    )
    suspend fun episodes(source: Long, key: String): List<EpisodeRow>

    @Query("$ENTRY_ITEM $LIVE_ENTRY WHERE e.kind = 'LIVE' AND e.grp = :grp ORDER BY e.id")
    suspend fun liveGroup(grp: String): List<ItemRow>

    @Query("SELECT e.name AS name, e.logo AS logo, e.grp AS grp, e.url AS url, e.tvgId AS tvgId $LIVE_ENTRY WHERE e.kind = 'LIVE' ORDER BY e.id")
    suspend fun liveEntries(): List<LiveEntry>

    @Query("$ENTRY_ITEM $LIVE_ENTRY WHERE e.kind = 'MOVIE' AND e.fold LIKE '%' || :q || '%' ORDER BY e.id LIMIT :limit")
    suspend fun searchMovies(q: String, limit: Int): List<ItemRow>

    @Query("$SHOW_ITEM $LIVE_SHOW WHERE h.fold LIKE '%' || :q || '%' ORDER BY h.firstId LIMIT :limit")
    suspend fun searchShows(q: String, limit: Int): List<ItemRow>

    // ---------- guia de programação ----------

    @Query("SELECT * FROM programme WHERE stop > :from ORDER BY channel, start")
    suspend fun programmes(from: Long): List<ProgrammeRow>

    @Query("SELECT * FROM guide_name")
    suspend fun guideNames(): List<GuideNameRow>

    @Query("DELETE FROM programme")
    suspend fun clearProgrammes()

    @Query("DELETE FROM guide_name")
    suspend fun clearGuideNames()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putProgrammes(l: List<ProgrammeRow>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putGuideNames(l: List<GuideNameRow>)

    @Transaction
    suspend fun replaceGuide(names: List<GuideNameRow>, programmes: List<ProgrammeRow>) {
        clearProgrammes()
        clearGuideNames()
        putGuideNames(names)
        programmes.chunked(1000).forEach { putProgrammes(it) }
    }

    // ---------- salvos e progresso ----------

    @Query("SELECT * FROM saved ORDER BY savedAt DESC")
    fun saved(): Flow<List<SavedRow>>

    @Upsert
    suspend fun save(s: SavedRow)

    @Query("DELETE FROM saved WHERE `key` = :key")
    suspend fun unsave(key: String)

    @Query("SELECT * FROM progress ORDER BY updatedAt DESC LIMIT 40")
    fun progress(): Flow<List<ProgressRow>>

    @Query("SELECT * FROM progress WHERE `key` = :key")
    suspend fun progressOf(key: String): ProgressRow?

    @Upsert
    suspend fun upsertProgress(p: ProgressRow)

    @Query("DELETE FROM progress WHERE `key` = :key")
    suspend fun deleteProgress(key: String)

    @Query("DELETE FROM progress")
    suspend fun clearProgress()

    // ---------- TMDB ----------

    @Query("SELECT * FROM meta WHERE `key` = :key")
    suspend fun meta(key: String): MetaRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(m: MetaRow)

    @Query("DELETE FROM meta")
    suspend fun clearMeta()
}

data class EpisodeRow(val name: String, val url: String, val season: Int, val episode: Int)

@Database(entities = [SourceRow::class, EntryRow::class, ShowRow::class, SavedRow::class, ProgressRow::class, MetaRow::class, ProgrammeRow::class, GuideNameRow::class], version = 4)
abstract class IptvDb : RoomDatabase() {
    abstract fun dao(): CatalogDao

    companion object {
        fun open(context: Context): IptvDb =
            Room.databaseBuilder(context, IptvDb::class.java, "iptv.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(
                    object : Migration(1, 2) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE source ADD COLUMN content TEXT NOT NULL DEFAULT 'ALL'")
                        }
                    },
                    object : Migration(2, 3) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE source ADD COLUMN type TEXT NOT NULL DEFAULT 'M3U'")
                            db.execSQL("ALTER TABLE source ADD COLUMN mac TEXT NOT NULL DEFAULT ''")
                        }
                    },
                    object : Migration(3, 4) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            db.execSQL("ALTER TABLE entry ADD COLUMN tvgId TEXT")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `programme` (`channel` TEXT NOT NULL, `start` INTEGER NOT NULL, `stop` INTEGER NOT NULL, `title` TEXT NOT NULL, `sub` TEXT, `about` TEXT, `image` TEXT, `category` TEXT, PRIMARY KEY(`channel`, `start`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `guide_name` (`name` TEXT NOT NULL, `channel` TEXT NOT NULL, PRIMARY KEY(`name`))")
                            // as listas são relidas em segundo plano para trazer o código de cada canal no guia
                            db.execSQL("UPDATE source SET updatedAt = 0")
                        }
                    },
                )
                .build()
    }
}
