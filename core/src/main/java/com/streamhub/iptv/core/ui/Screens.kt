package com.streamhub.iptv.core.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import com.streamhub.iptv.core.catalog.Catalog
import com.streamhub.iptv.core.catalog.Genres
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.data.Episode
import com.streamhub.iptv.core.data.GroupCount
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import com.streamhub.iptv.core.data.Resume
import com.streamhub.iptv.core.player.play
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val KIND_LABEL = mapOf(Kind.MOVIE to "Filmes", Kind.SERIES to "Séries", Kind.LIVE to "Canais")

/** Como o canal fica nos favoritos (`url`: a versão escolhida). */
fun LiveChannel.item(url: String = this.url) = Item(Kind.LIVE, url, variants.firstOrNull { it.url == url }?.name ?: name, logo, group, url = url)
fun LiveChannel.savedIn(keys: Set<String>) = variants.any { it.url in keys }

/** O que acontece ao abrir um card: filmes e séries vão para os detalhes, canais tocam direto. */
class Actions(private val context: Context, val repo: Repository, private val scope: CoroutineScope, val openDetails: (Item) -> Unit, val goTo: (Tab, genre: String?) -> Unit) {
    fun open(item: Item) = if (item.kind == Kind.LIVE) playSaved(item) else openDetails(item)

    private fun playSaved(item: Item) {
        val url = item.url ?: item.key
        val c = repo.live.value?.firstOrNull { c -> c.variants.any { it.url == url } }
        if (c != null) playLive(c, url) else context.play(item, listOf(Episode(item.name, url, 0, 0)))
    }

    /** Toca o canal; no player, cima e baixo passam pelos outros. `url`: versão escolhida. */
    fun playLive(c: LiveChannel, url: String = c.url) {
        val list = repo.live.value.orEmpty().filter { it.adult == c.adult }.ifEmpty { listOf(c) }
        val i = list.indexOfFirst { it.number == c.number }.coerceAtLeast(0)
        context.play(c.item(url), list.mapIndexed { n, x -> Episode(x.name, if (n == i) url else x.url, 0, 0) }, i, live = list)
    }

    fun toggleLive(c: LiveChannel, keys: Set<String>) {
        val old = c.variants.firstOrNull { it.url in keys }
        toggleSave(c.item(old?.url ?: c.url), old == null)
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
        toast(if (on) "Adicionado aos favoritos" else "Removido dos favoritos")
    }

    fun forget(r: Resume) = scope.launch {
        repo.forget(r.item.key)
        toast("Removido de continue assistindo")
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

fun thousands(n: Int) = "%,d".format(n).replace(',', '.')

@Composable
fun ScreenTitle(title: String, sub: String? = null) {
    val tv = LocalTv.current
    Column(Modifier.padding(start = pad(tv), end = pad(tv), top = if (tv) 18.dp else 16.dp, bottom = 12.dp)) {
        H(title, if (tv) 26 else 30)
        sub?.let { Text(it, Modifier.padding(top = 3.dp), color = Muted, fontSize = 13.sp) }
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, search: Boolean = false, secret: Boolean = false) {
    val tv = LocalTv.current
    val focus = LocalFocusManager.current
    val self = remember { FocusRequester() }
    OutlinedTextField(
        value, onChange,
        // no controle remoto o campo engole as setas (movem o cursor) e o foco ficaria preso nele
        modifier.focusRequester(self).onPreviewKeyEvent { e ->
            val to = when (e.key) { Key.DirectionDown -> FocusDirection.Down; Key.DirectionUp -> FocusDirection.Up; Key.DirectionLeft -> FocusDirection.Left; Key.DirectionRight -> FocusDirection.Right; else -> null }
            if (!tv || to == null) false else { if (e.type == KeyEventType.KeyDown) focus.moveFocus(to); true }
        },
        singleLine = true,
        keyboardOptions = if (search) KeyboardOptions(imeAction = ImeAction.Search) else KeyboardOptions.Default,
        // "Buscar" no teclado: fecha e, na TV, já vai para o que está embaixo
        keyboardActions = if (search) KeyboardActions(onSearch = { if (tv) focus.moveFocus(FocusDirection.Down) else focus.clearFocus() }) else KeyboardActions.Default, placeholder = { Text(label, color = Muted) }, shape = RoundedCornerShape(12.dp),
        trailingIcon = if (search && value.isNotEmpty()) ({ IconButton({ self.requestFocus(); onChange("") }) { Icon(Icons.Filled.Close, "Limpar busca", tint = Muted) } }) else null,
        leadingIcon = if (search) ({ Icon(Icons.Filled.Search, null, tint = Muted) }) else null,
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Surface2, unfocusedContainerColor = Surface1, focusedBorderColor = Accent, unfocusedBorderColor = Color.Transparent, cursorColor = Accent),
    )
}

/** Gerações em uso de cada lista: quando uma atualização termina, as telas recarregam. */
@Composable
fun rememberCatalogVersion(repo: Repository): List<Int> {
    val sources by repo.sources.collectAsState(emptyList())
    return sources.map { it.gen }
}

/** Todos os canais, por gênero. */
@Composable
fun ChannelsScreen(actions: Actions, savedKeys: Set<String>, genre: String?, onGenre: (String?) -> Unit) {
    val tv = LocalTv.current
    if (tv) { TvChannels(actions, savedKeys, genre, onGenre); return }
    val live by actions.repo.live.collectAsState()
    val now by rememberNow()
    val first = remember { FocusRequester() }
    val all = remember(live) { live?.filter { !it.adult } }
    val genres = remember(all) { all.orEmpty().groupingBy { it.genre }.eachCount().toList().sortedBy { Genres.ORDER.indexOf(it.first) } }
    var query by rememberSaveable { mutableStateOf("") }
    var term by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) { if (query.isNotBlank()) delay(250); term = query.trim() }
    val shown = remember(all, genre, term) {
        val q = Catalog.fold(term)
        all?.filter { (genre == null || it.genre == genre) && (q.isEmpty() || it.matches(q, now)) }
    }
    val grid = rememberLazyGridState()
    var listed by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(term, genre) { "$genre|$term".let { if (it != listed) { listed = it; grid.scrollToItem(0) } } } // busca ou gênero novo: volta ao começo
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Canais", shown?.let { "${thousands(it.size)} ${if (it.size == 1) "canal" else "canais"}" + (genre?.let { g -> " de ${look(g).label.lowercase()}" } ?: "") })
        Field(query, { query = it }, "Buscar canal, número ou programa", Modifier.padding(horizontal = pad(tv)).padding(bottom = 10.dp).widthIn(max = 560.dp).fillMaxWidth(), search = true)
        LazyRow(contentPadding = PaddingValues(horizontal = pad(tv), vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { PillButton("Todos", { onGenre(null) }, selected = genre == null, small = true, focusRequester = first) }
            items(genres) { (g, n) -> PillButton("${look(g).label}  $n", { onGenre(g) }, selected = genre == g, small = true) }
        }
        Spacer(Modifier.height(12.dp))
        when {
            shown == null -> Loading("Carregando canais…")
            shown.isEmpty() && term.isNotEmpty() -> Message("Nada encontrado", "Nenhum canal ou programa no ar com \"$term\"${genre?.let { " em ${look(it).label.lowercase()}" } ?: ""}.")
            shown.isEmpty() -> Message("Nenhum canal", "As listas em uso não têm canais ao vivo.")
            else -> LazyVerticalGrid(
                GridCells.Adaptive(if (tv) 184.dp else 158.dp), Modifier.fillMaxSize(), state = grid, contentPadding = PaddingValues(start = pad(tv), end = pad(tv), top = 6.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
            ) { items(shown, key = { it.number }) { c -> LiveCard(c, now, c.savedIn(savedKeys), { actions.playLive(c) }, onLongClick = { actions.toggleLive(c, savedKeys) }) } }
        }
    }
    InitialFocus(first, true)
}

@Composable
fun BrowseScreen(kind: Kind, actions: Actions, savedKeys: Set<String>) {
    val repo = actions.repo
    val tv = LocalTv.current
    val version = rememberCatalogVersion(repo)
    var group by rememberSaveable(kind) { mutableStateOf<String?>(null) }
    val groups by produceState(emptyList<GroupCount>(), kind, version) { value = repo.groups(kind) }
    val total by remember(kind) { repo.count(kind) }.collectAsState(0)
    val paged = remember(kind, group, version) { repo.page(kind, group, "") }.collectAsLazyPagingItems()
    val first = remember { FocusRequester() }
    val shown = group?.let { g -> groups.firstOrNull { it.grp == g }?.total } ?: total
    val label = KIND_LABEL.getValue(kind)
    if (tv) {
        Row(Modifier.fillMaxSize().padding(start = pad(true))) {
            Categories(listOf(Category(null, "Todos", total)) + groups.map { Category(it.grp, Repository.groupLabel(it.grp), it.total) }, group, { group = it }, first = first)
            if (paged.itemCount == 0 && paged.loadState.refresh is LoadState.NotLoading) Message("Nada por aqui", "As listas em uso não têm ${label.lowercase()}.")
            else LazyVerticalGrid(
                GridCells.Fixed(Style.columns - 1), Modifier.weight(1f).fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = pad(true), top = 16.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
            ) { items(paged.itemCount) { i -> paged[i]?.let { ItemCard(it, it.key in savedKeys, { actions.open(it) }, onLongClick = { actions.toggleSave(it, it.key !in savedKeys) }) } } }
        }
        InitialFocus(first, true)
        return
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle(label, "${thousands(shown)} ${label.lowercase()}${group?.let { " em ${Repository.groupLabel(it)}" } ?: ""}")
        LazyRow(contentPadding = PaddingValues(horizontal = pad(tv), vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { PillButton("Todos", { group = null }, selected = group == null, small = true, focusRequester = first) }
            items(groups) { g -> PillButton("${Repository.groupLabel(g.grp)}  ${thousands(g.total)}", { group = g.grp }, selected = group == g.grp, small = true) }
        }
        Spacer(Modifier.height(12.dp))
        if (paged.itemCount == 0 && paged.loadState.refresh is LoadState.NotLoading) Message("Nada por aqui", "As listas em uso não têm ${label.lowercase()}.")
        else LazyVerticalGrid(
            GridCells.Adaptive(cardWidth(tv, kind) - 10.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad(tv), end = pad(tv), bottom = 40.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
        ) { items(paged.itemCount) { i -> paged[i]?.let { ItemCard(it, it.key in savedKeys, { actions.open(it) }, onLongClick = { actions.toggleSave(it, it.key !in savedKeys) }) } } }
    }
    InitialFocus(first, true)
}

@Composable
fun SearchScreen(actions: Actions, savedKeys: Set<String>) {
    val repo = actions.repo
    val tv = LocalTv.current
    val now by rememberNow()
    val live by repo.live.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var term by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) { delay(350); term = query.trim() }
    val channels = remember(live, term) {
        val q = Catalog.fold(term)
        if (q.length < 2) emptyList() else live.orEmpty().filter { it.matches(q, now) }.take(30)
    }
    val vod by produceState<Pair<List<Item>, List<Item>>?>(null, term) { value = null; value = if (term.length < 2) null else repo.search(Kind.MOVIE, term) to repo.search(Kind.SERIES, term) }
    val genres = remember(live) { live.orEmpty().filter { !it.adult }.map { it.genre }.distinct().sortedBy { Genres.ORDER.indexOf(it) } }
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Buscar")
        Field(query, { query = it }, "Canal, programa ou filme", Modifier.padding(horizontal = pad(tv)).padding(bottom = 16.dp).widthIn(max = 560.dp).fillMaxWidth(), search = true)
        if (term.length < 2) {
            LazyVerticalGrid(
                GridCells.Adaptive(if (tv) 190.dp else 158.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad(tv), end = pad(tv), top = 6.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) { items(genres) { g -> GenreTile(g, if (g == genres.first()) first else null) { actions.goTo(Tab.LIVE, g) } } }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            if (channels.isNotEmpty()) item { Shelf("Canais e programas no ar", channels) { c, fr -> LiveCard(c, now, c.savedIn(savedKeys), { actions.playLive(c) }, width = cardWidth(tv, Kind.LIVE), focusRequester = fr) } }
            vod?.let { (movies, series) ->
                listOf("Filmes" to movies, "Séries" to series).forEach { (t, l) ->
                    if (l.isNotEmpty()) item { Shelf(t, l) { it, fr -> ItemCard(it, it.key in savedKeys, { actions.open(it) }, width = cardWidth(tv, it.kind), focusRequester = fr) } }
                }
                if (channels.isEmpty() && movies.isEmpty() && series.isEmpty()) item { Message("Nada encontrado", "Nenhum canal, programa, filme ou série com \"$term\".") }
            }
        }
    }
    InitialFocus(first, genres.isNotEmpty() && term.length < 2)
}

@Composable
private fun GenreTile(genre: String, fr: FocusRequester?, onClick: () -> Unit) {
    val l = look(genre)
    FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(2f), RoundedCornerShape(16.dp), focusRequester = fr) {
        Box(Modifier.fillMaxSize()) {
            Image(painterResource(l.art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
            Text(l.label, Modifier.align(Alignment.BottomStart).padding(14.dp), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
        }
    }
}

@Composable
fun SavedScreen(actions: Actions, savedKeys: Set<String>) {
    val repo = actions.repo
    val tv = LocalTv.current
    val now by rememberNow()
    val live by repo.live.collectAsState()
    val resume by repo.resume.collectAsState(emptyList())
    val saved by repo.saved.collectAsState(emptyList())
    val first = remember { FocusRequester() }
    val byKind = listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES).map { k -> k to saved.filter { it.kind == k } }.filter { it.second.isNotEmpty() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item { ScreenTitle("Favoritos", if (resume.isEmpty() && saved.isEmpty()) null else "Segure um card para tirá-lo daqui.") }
        if (resume.isNotEmpty()) item {
            Shelf("Continue assistindo", resume, first) { r, fr -> ResumeCard(r, { actions.resume(r) }, { actions.forget(r) }, cardWidth(tv, Kind.MOVIE), fr) }
        }
        byKind.forEachIndexed { n, (kind, items) ->
            item { Shelf(KIND_LABEL.getValue(kind), items, if (resume.isEmpty() && n == 0) first else null) { it, fr -> SavedCard(it, live, now, savedKeys, actions, fr) } }
        }
        if (resume.isEmpty() && saved.isEmpty()) item { Message("Nada por aqui ainda", "Segure um canal, filme ou série para guardar nesta página.") }
    }
    InitialFocus(first, resume.isNotEmpty() || saved.isNotEmpty())
}

/** Favorito: canais mostram o programa que está no ar. */
@Composable
fun SavedCard(item: Item, live: List<LiveChannel>?, now: Long, savedKeys: Set<String>, actions: Actions, fr: FocusRequester?, onFocus: ((LiveChannel?) -> Unit)? = null) {
    val tv = LocalTv.current
    val c = if (item.kind == Kind.LIVE) remember(live, item.key) { live?.firstOrNull { c -> c.variants.any { it.url == item.key } } } else null
    val focus: (() -> Unit)? = onFocus?.let { f -> { f(c) } }
    if (c != null) LiveCard(c, now, true, { actions.open(item) }, width = cardWidth(tv, Kind.LIVE), focusRequester = fr, onLongClick = { actions.toggleLive(c, savedKeys) }, onFocus = focus)
    else ItemCard(item, true, { actions.open(item) }, width = cardWidth(tv, item.kind), focusRequester = fr, onLongClick = { actions.toggleSave(item, false) }, onFocus = focus)
}

@Composable
fun Loading(text: String) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator(Modifier.size(36.dp), color = AccentText)
        Spacer(Modifier.height(14.dp))
        Text(text, color = Muted)
    }
}
