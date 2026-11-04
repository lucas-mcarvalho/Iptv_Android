package com.streamhub.iptv.core.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Episode
import com.streamhub.iptv.core.data.GroupCount
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import com.streamhub.iptv.core.data.Resume
import com.streamhub.iptv.core.data.Row
import com.streamhub.iptv.core.player.play
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val KIND_LABEL = mapOf(Kind.MOVIE to "Filmes", Kind.SERIES to "Séries", Kind.LIVE to "Canais ao vivo")

/** O que acontece ao abrir um card: filmes e séries vão para os detalhes, canais tocam direto. */
class Actions(private val context: Context, val repo: Repository, private val scope: CoroutineScope, val openDetails: (Item) -> Unit) {
    fun open(item: Item) = if (item.kind == Kind.LIVE) playLive(item) else openDetails(item)

    fun playLive(item: Item) = scope.launch {
        val url = item.url ?: item.key
        val list = repo.liveGroup(item.group).ifEmpty { listOf(item) }
        val index = list.indexOfFirst { (it.url ?: it.key) == url }.coerceAtLeast(0)
        context.play(item, list.map { Episode(it.name, it.url ?: it.key, 0, 0) }, index)
    }

    fun playMovie(item: Item, startMs: Long) {
        val url = item.url ?: item.key
        context.play(item, listOf(Episode(item.name, url, 0, 0)), 0, startMs)
    }

    fun playEpisodes(show: Item, eps: List<Episode>, index: Int, startMs: Long) = context.play(show, eps, index, startMs)

    /** Continua de onde parou; se o item saiu da lista, avisa (ou abre os detalhes da série). */
    fun resume(r: Resume) = scope.launch {
        val current = repo.current(r.item.kind, r.item.key)
        when {
            current == null && r.item.kind == Kind.MOVIE -> toast("Este filme não está mais na lista.")
            r.item.kind == Kind.MOVIE -> playMovie(current!!, r.position)
            else -> {
                val eps = repo.episodes(r.item.key)
                val i = eps.indexOfFirst { it.url == r.episodeUrl }
                if (i < 0) openDetails(current ?: r.item) else playEpisodes(current ?: r.item, eps, i, r.position)
            }
        }
    }

    fun toggleSave(item: Item, on: Boolean) = scope.launch {
        repo.toggleSave(item, on)
        toast(if (on) "Adicionado aos salvos" else "Removido dos salvos")
    }

    fun forget(r: Resume) = scope.launch {
        repo.forget(r.item.key)
        toast("Removido de continuar assistindo")
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

@Composable
fun ScreenTitle(title: String, sub: String? = null) {
    val tv = LocalTv.current
    Column(Modifier.padding(start = pad(tv), end = pad(tv), top = if (tv) 28.dp else 12.dp, bottom = 14.dp)) {
        Text(title, fontSize = if (tv) 34.sp else 26.sp, fontWeight = FontWeight.ExtraBold)
        sub?.let { Text(it, color = Muted, fontSize = 13.sp) }
    }
}

/** Gerações em uso de cada lista: quando uma atualização termina, as telas recarregam. */
@Composable
fun rememberCatalogVersion(repo: Repository): List<Int> {
    val sources by repo.sources.collectAsState(emptyList())
    return sources.map { it.gen }
}

@Composable
fun HomeScreen(actions: Actions, savedKeys: Set<String>) {
    val repo = actions.repo
    val tv = LocalTv.current
    val version = rememberCatalogVersion(repo)
    val rows by produceState<List<Row>?>(null, version) { value = repo.home() }
    val resume by repo.resume.collectAsState(emptyList())
    val saved by repo.saved.collectAsState(emptyList())
    val syncing by repo.syncProgress.collectAsState()
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            val sync = syncing.values.firstOrNull()?.let { "Atualizando ${it.name}… ${"%,d".format(it.items).replace(',', '.')} itens" }
            // no celular o nome do app já está na barra de cima
            if (tv) ScreenTitle("StreamHub IPTV", sync) else if (sync != null) Text(sync, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = Muted, fontSize = 13.sp)
            else Spacer(Modifier.height(8.dp))
        }
        if (resume.isNotEmpty()) item {
            Shelf("Continuar assistindo", resume, first) { r, fr -> ResumeCard(r, { actions.resume(r) }, { actions.forget(r) }, cardWidth(tv, Kind.MOVIE), fr) }
        }
        if (saved.isNotEmpty()) item {
            Shelf("Salvos", saved, if (resume.isEmpty()) first else null) { it, fr ->
                ItemCard(it, true, { actions.open(it) }, width = cardWidth(tv, it.kind), focusRequester = fr)
            }
        }
        val list = rows
        if (list == null) item { Row(Modifier.fillMaxWidth().padding(40.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
        else list.forEachIndexed { i, row ->
            item {
                Shelf(row.title, row.items, if (i == 0 && resume.isEmpty() && saved.isEmpty()) first else null) { it, fr ->
                    ItemCard(it, it.key in savedKeys, { actions.open(it) }, width = cardWidth(tv, it.kind), focusRequester = fr)
                }
            }
        }
    }
    InitialFocus(first, rows != null)
}

@Composable
fun BrowseScreen(kind: Kind, actions: Actions, savedKeys: Set<String>) {
    val repo = actions.repo
    val tv = LocalTv.current
    val version = rememberCatalogVersion(repo)
    var group by rememberSaveable(kind) { mutableStateOf<String?>(null) }
    var query by rememberSaveable(kind) { mutableStateOf("") }
    var search by remember(kind) { mutableStateOf(query) }
    LaunchedEffect(query) { delay(350); search = query }
    val groups by produceState(emptyList<GroupCount>(), kind, version) { value = repo.groups(kind) }
    val total by remember(kind) { repo.count(kind) }.collectAsState(0)
    val paged = remember(kind, group, version, search) { repo.page(kind, group, search) }.collectAsLazyPagingItems()
    val first = remember { FocusRequester() }
    val shown = group?.let { g -> groups.firstOrNull { it.grp == g }?.total } ?: total
    Column(Modifier.fillMaxSize()) {
        val noun = when (kind) { Kind.SERIES -> "série(s)"; Kind.LIVE -> "canal(is)"; else -> "filme(s)" }
        ScreenTitle(
            KIND_LABEL.getValue(kind),
            if (search.isNotBlank()) "Resultados para \"$search\"${group?.let { " em ${Repository.groupLabel(it)}" } ?: ""}"
            else "${"%,d".format(shown).replace(',', '.')} $noun${group?.let { " em ${Repository.groupLabel(it)}" } ?: ""}",
        )
        OutlinedTextField(
            query, { query = it }, Modifier.padding(start = pad(tv), end = pad(tv), bottom = 12.dp).widthIn(max = 560.dp).fillMaxWidth(),
            singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text("Buscar em ${KIND_LABEL.getValue(kind).lowercase()}") },
        )
        LazyRow(contentPadding = PaddingValues(horizontal = pad(tv)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { PillButton("Todos", { group = null }, selected = group == null, small = true, focusRequester = first) }
            items(groups) { g -> PillButton("${Repository.groupLabel(g.grp)}  ${g.total}", { group = g.grp }, selected = group == g.grp, small = true) }
        }
        Spacer(Modifier.height(14.dp))
        if (search.isNotBlank() && paged.itemCount == 0 && paged.loadState.refresh is LoadState.NotLoading) Message("Nada encontrado em ${KIND_LABEL.getValue(kind).lowercase()}.")
        else LazyVerticalGrid(
            columns = GridCells.Adaptive(cardWidth(tv, kind)),
            contentPadding = PaddingValues(start = pad(tv), end = pad(tv), bottom = 40.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(paged.itemCount) { i -> paged[i]?.let { ItemCard(it, it.key in savedKeys, { actions.open(it) }) } }
        }
    }
    InitialFocus(first, true)
}

@Composable
fun SavedScreen(actions: Actions) {
    val repo = actions.repo
    val tv = LocalTv.current
    val resume by repo.resume.collectAsState(emptyList())
    val saved by repo.saved.collectAsState(emptyList())
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item { ScreenTitle("Salvos", "O que você começou a assistir e o que salvou. Segure um card de \"Continuar\" para removê-lo.") }
        if (resume.isNotEmpty()) item {
            Shelf("Continuar assistindo", resume, first) { r, fr -> ResumeCard(r, { actions.resume(r) }, { actions.forget(r) }, cardWidth(tv, Kind.MOVIE), fr) }
        }
        listOf(Kind.MOVIE, Kind.SERIES, Kind.LIVE).forEachIndexed { n, kind ->
            val items = saved.filter { it.kind == kind }
            if (items.isNotEmpty()) item {
                Shelf(KIND_LABEL.getValue(kind), items, if (resume.isEmpty() && saved.firstOrNull()?.kind == kind) first else null) { it, fr ->
                    ItemCard(it, true, { actions.open(it) }, width = cardWidth(tv, it.kind), focusRequester = fr)
                }
            }
        }
        if (resume.isEmpty() && saved.isEmpty()) item { Message("Nada salvo ainda. Abra um filme, série ou canal e use \"Salvar\".") }
    }
    InitialFocus(first, resume.isNotEmpty() || saved.isNotEmpty())
}

@Composable
fun Loading(text: String) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(Modifier.size(40.dp))
        Spacer(Modifier.height(14.dp))
        Text(text, color = Muted)
    }
}
