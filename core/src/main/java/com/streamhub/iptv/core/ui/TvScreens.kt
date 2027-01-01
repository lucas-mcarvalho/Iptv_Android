package com.streamhub.iptv.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.streamhub.iptv.core.catalog.Catalog
import com.streamhub.iptv.core.catalog.Genres
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.data.hm
import com.streamhub.iptv.core.player.LivePreview
import kotlinx.coroutines.delay

// Telas da TV: abas no alto, início em mosaico e canais em três colunas (categorias, lista e o canal tocando).

/** Largura útil da tela da TV, entre as margens. */
internal const val TV_WIDTH = 888

/** Marca do que está escolhido: a cor de destaque puxando para o azul. */
private val Glow get() = listOf(Accent, lerp(Accent, Color(0xFF3B6CFF), 0.65f))

// ---------- navegação ----------

private val TABS = listOf(Tab.HOME, Tab.LIVE, Tab.MOVIES, Tab.SERIES, Tab.GUIDE, Tab.SAVED)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvShell(tab: Tab, onTab: (Tab) -> Unit, content: @Composable () -> Unit) {
    val requesters = remember { Tab.entries.associateWith { FocusRequester() } }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(62.dp).zIndex(1f).background(Nav)
                // ao subir para as abas, o foco vai para a que está aberta (não para a mais próxima)
                .focusProperties { enter = { requesters.getValue(tab) } }
                .focusGroup()
                .padding(horizontal = pad(true)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Mark(32.dp)
            Spacer(Modifier.width(18.dp))
            TABS.forEach { t ->
                FocusBox({ onTab(t) }, shape = RoundedCornerShape(10.dp), focusRequester = requesters.getValue(t), focusScale = 1f) { focused ->
                    Column(Modifier.background(if (focused) Surface2 else Color.Transparent).padding(horizontal = 15.dp).padding(top = 9.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t.label, color = if (t == tab || focused) Fg else Muted, fontWeight = if (t == tab) FontWeight.Bold else FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1)
                        Box(Modifier.padding(top = 4.dp).width(24.dp).height(3.dp).clip(CircleShape).then(if (t == tab) Modifier.background(Brush.horizontalGradient(Glow)) else Modifier))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            listOf(Tab.SEARCH, Tab.PROFILE).forEach { t ->
                FocusBox({ onTab(t) }, Modifier.padding(start = 6.dp).size(40.dp), CircleShape, focusRequester = requesters.getValue(t), focusScale = 1f) { focused ->
                    Box(Modifier.fillMaxSize().background(if (t == tab) Accent else if (focused) Surface2 else Color.Transparent), contentAlignment = Alignment.Center) {
                        Icon(t.icon, t.label, Modifier.size(22.dp), tint = if (t == tab) OnAccent else if (focused) Fg else Muted)
                    }
                }
            }
            if (Style.clock) {
                val now by rememberNow()
                Text(hm(now), Modifier.padding(start = 14.dp), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

// ---------- início ----------

/** O mosaico rola inteiro: andar entre os blocos dele não mexe na página. */
@OptIn(ExperimentalFoundationApi::class)
private class WholeBlock : BringIntoViewResponder {
    var size = Size.Zero
    override fun calculateRectForParent(localRect: Rect) = Rect(Offset.Zero, size)
    override suspend fun bringChildIntoView(localRect: () -> Rect?) = Unit
}

/** Mosaico do alto do Início: um destaque grande, que troca sozinho, e quatro canais ao lado. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvMosaic(featured: List<LiveChannel>, side: List<LiveChannel>, now: Long, savedKeys: Set<String>, actions: Actions, first: FocusRequester) {
    var i by remember { mutableIntStateOf(0) }
    LaunchedEffect(featured.size, i) { if (featured.size > 1) { delay(8000); i = (i + 1) % featured.size } }
    val c = featured.getOrNull(i % featured.size.coerceAtLeast(1)) ?: return
    val whole = remember { WholeBlock() }
    Row(Modifier.onSizeChanged { whole.size = it.toSize() }.bringIntoViewResponder(whole).padding(start = pad(true), end = pad(true), top = 16.dp, bottom = 22.dp).height(246.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        FocusBox({ actions.playLive(c) }, Modifier.weight(1.55f).fillMaxHeight(), RoundedCornerShape(18.dp), onLongClick = { actions.toggleLive(c, savedKeys) }, focusRequester = first, focusScale = 1.01f) {
            Crossfade(c, animationSpec = tween(500), label = "destaque") { Billboard(it, now) }
            Row(Modifier.align(Alignment.BottomEnd).padding(18.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                featured.indices.forEach { n -> Box(Modifier.width(if (n == i) 18.dp else 6.dp).height(6.dp).clip(CircleShape).background(if (n == i) Accent else Color.White.copy(alpha = 0.35f))) }
            }
        }
        if (side.size >= 4) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            side.take(4).chunked(2).forEach { pair ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pair.forEach { s ->
                        FocusBox({ actions.playLive(s) }, Modifier.weight(1f).fillMaxHeight(), onLongClick = { actions.toggleLive(s, savedKeys) }) { focused ->
                            Column(Modifier.fillMaxSize()) {
                                ChannelLogo(s.name, s.logo, Modifier.weight(1f).fillMaxWidth(), PaddingValues(horizontal = 22.dp, vertical = 12.dp))
                                Text(s.at(now)?.title ?: s.name, Modifier.fillMaxWidth().background(if (focused) Surface2 else Surface1).padding(horizontal = 11.dp, vertical = 7.dp), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Billboard(c: LiveChannel, now: Long) {
    val p = c.at(now)
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Surface1, lerp(Surface2, Accent, 0.28f))))) {
        if (p?.image != null) AsyncImage(p.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        // o texto fica sempre sobre a parte escura
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Nav.copy(alpha = 0.94f), 0.55f to Nav.copy(alpha = 0.55f), 1f to Color.Transparent)))
        ChannelLogo(c.name, c.logo, Modifier.align(Alignment.TopEnd).padding(18.dp).width(if (p?.image != null) 104.dp else 186.dp).aspectRatio(16 / 9f).clip(RoundedCornerShape(12.dp)), if (p?.image != null) PaddingValues(12.dp) else PaddingValues(horizontal = 24.dp, vertical = 18.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(22.dp).widthIn(max = 330.dp)) {
            LiveBadge()
            H(p?.title ?: c.name, 30, Modifier.padding(top = 9.dp), maxLines = 2)
            Text(if (p != null) "${c.name}, ${hm(p.start)} a ${hm(p.stop)}" else "Canal ${c.number}, ${look(c.genre).label}", Modifier.padding(top = 5.dp), color = Fg.copy(alpha = 0.85f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p != null) ProgressLine(p.progress(now), Modifier.padding(top = 11.dp).width(230.dp))
        }
    }
}

/** Canal na TV: o logo, e embaixo, no mesmo bloco, o número e o que está no ar. */
@Composable
internal fun TvLiveCard(c: LiveChannel, now: Long, saved: Boolean, onClick: () -> Unit, modifier: Modifier, width: Dp?, focusRequester: FocusRequester?, onLongClick: (() -> Unit)?, onFocus: (() -> Unit)?) {
    val p = c.at(now)
    FocusBox(onClick, if (width != null) modifier.width(width) else modifier.fillMaxWidth(), onLongClick = onLongClick, focusRequester = focusRequester, onFocus = onFocus) { focused ->
        Column(Modifier.background(if (focused) Surface2 else Surface1)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f)) {
                ChannelLogo(c.name, c.logo, Modifier.fillMaxSize(), PaddingValues(horizontal = 30.dp, vertical = 18.dp))
                if (saved) Icon(Icons.Filled.Favorite, "Nos favoritos", tint = Red, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(17.dp))
            }
            if (p != null) ProgressLine(p.progress(now), Modifier.fillMaxWidth(), 3.dp) else Box(Modifier.fillMaxWidth().height(3.dp).background(Line))
            Row(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p?.title ?: c.name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (p != null) "${c.name}, até ${hm(p.stop)}" else look(c.genre).label, fontSize = 12.sp, lineHeight = 16.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${c.number}", Modifier.padding(start = 8.dp), color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------- categorias ----------

internal class Category(val id: String?, val label: String, val count: Int?)

/** Coluna de categorias: parar numa delas já mostra o que ela tem. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Categories(list: List<Category>, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier, first: FocusRequester? = null) {
    val own = remember { FocusRequester() }
    val current = first ?: own
    var aim by remember { mutableStateOf<Category?>(null) }
    LaunchedEffect(aim) { aim?.let { delay(260); if (it.id != selected) onSelect(it.id) } }
    val state = rememberLazyListState()
    LaunchedEffect(list.size) { list.indexOfFirst { it.id == selected }.let { if (it > 5) state.scrollToItem(it - 3) } }
    LazyColumn(
        modifier.width(172.dp).fillMaxHeight().focusProperties { enter = { if (state.layoutInfo.visibleItemsInfo.any { v -> list.getOrNull(v.index)?.id == selected }) current else FocusRequester.Default } }.focusGroup(),
        state = state, contentPadding = PaddingValues(top = 14.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items(list, key = { it.id ?: "" }) { g ->
            val on = g.id == selected
            FocusBox({ onSelect(g.id) }, Modifier.fillMaxWidth(), RoundedCornerShape(10.dp), focusRequester = if (on) current else null, focusScale = 1f, onFocus = { aim = g }) { focused ->
                Row(Modifier.fillMaxWidth().height(43.dp).background(if (on) Surface1 else if (focused) Surface2 else Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(4.dp).fillMaxHeight().then(if (on) Modifier.background(Brush.verticalGradient(Glow)) else Modifier))
                    Text(g.label, Modifier.weight(1f).padding(start = 12.dp), color = if (on) AccentText else if (focused) Fg else Muted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    g.count?.let { Text(thousands(it), Modifier.padding(horizontal = 10.dp), color = Muted, fontSize = 12.sp) }
                }
            }
        }
    }
}

// ---------- canais ----------

private const val FAVORITES = "*favoritos"

/** Canais na TV. O canal em foco toca ao lado; OK abre em tela cheia. */
@Composable
internal fun TvChannels(actions: Actions, savedKeys: Set<String>, genre: String?, onGenre: (String?) -> Unit) {
    val live by actions.repo.live.collectAsState()
    val now by rememberNow()
    val first = remember { FocusRequester() }
    val all = remember(live) { live?.filter { !it.adult } }
    val saved = remember(all, savedKeys) { all.orEmpty().filter { it.savedIn(savedKeys) } }
    val categories = remember(all, saved.size) {
        listOf(Category(null, "Todos", all?.size), Category(FAVORITES, "Favoritos", saved.size)) +
            all.orEmpty().groupingBy { it.genre }.eachCount().toList().sortedBy { Genres.ORDER.indexOf(it.first) }.map { (g, n) -> Category(g, look(g).label, n) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var term by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) { if (query.isNotBlank()) delay(250); term = query.trim() }
    val shown = remember(all, genre, term, if (genre == FAVORITES) saved else null) {
        val q = Catalog.fold(term)
        (if (genre == FAVORITES) saved else all?.filter { genre == null || it.genre == genre })?.filter { q.isEmpty() || it.matches(q, now) }
    }
    val rows = rememberLazyListState()
    var listed by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(term, genre) { "$genre|$term".let { if (it != listed) { listed = it; rows.scrollToItem(0) } } } // categoria ou busca nova: volta ao começo
    var focus by remember { mutableStateOf<LiveChannel?>(null) }
    // a lista pode mudar (o guia chega depois): vale sempre a versão atual do canal
    val current = focus?.let { f -> all?.firstOrNull { it.number == f.number && it.name == f.name } } ?: shown?.firstOrNull()

    if (all == null) { Loading("Carregando canais…"); return }
    Row(Modifier.fillMaxSize().padding(horizontal = pad(true))) {
        Categories(categories, genre, onGenre)
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 18.dp)) {
            Field(query, { query = it }, "Buscar canal ou programa", Modifier.padding(top = 14.dp, bottom = 8.dp).fillMaxWidth(), search = true)
            when {
                shown.isNullOrEmpty() && term.isNotEmpty() -> Message("Nada encontrado", "Nenhum canal ou programa no ar com \"$term\" nesta categoria.")
                shown.isNullOrEmpty() && genre == FAVORITES -> Message("Nenhum favorito", "Segure OK em um canal para guardá-lo aqui.")
                shown.isNullOrEmpty() -> Message("Nenhum canal", "As listas em uso não têm canais ao vivo.")
                else -> LazyColumn(Modifier.fillMaxSize(), state = rows, contentPadding = PaddingValues(top = 2.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    itemsIndexed(shown, key = { _, c -> c.number }) { i, c ->
                        ChannelRow(c, now, c.savedIn(savedKeys), if (i == 0) first else null, { actions.playLive(c) }, { actions.toggleLive(c, savedKeys) }) { focus = c }
                    }
                }
            }
        }
        if (current != null) NowPlaying(current, now, actions, Modifier.width(326.dp).padding(top = 14.dp))
    }
    InitialFocus(first, !shown.isNullOrEmpty())
}

@Composable
private fun ChannelRow(c: LiveChannel, now: Long, saved: Boolean, requester: FocusRequester?, onClick: () -> Unit, onLongClick: () -> Unit, onFocus: () -> Unit) {
    val p = c.at(now)
    FocusBox(onClick, Modifier.fillMaxWidth(), RoundedCornerShape(11.dp), onLongClick = onLongClick, focusRequester = requester, focusScale = 1f, onFocus = onFocus) { focused ->
        Row(Modifier.fillMaxWidth().height(56.dp).background(if (focused) Surface2 else Surface1).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${c.number}", Modifier.width(50.dp), color = if (focused) AccentText else Muted, fontWeight = FontWeight.Bold, fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 1)
            ChannelLogo(c.name, c.logo, Modifier.width(70.dp).height(40.dp).clip(RoundedCornerShape(7.dp)), PaddingValues(horizontal = 7.dp, vertical = 5.dp), nameSize = 10)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(c.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(p?.title ?: look(c.genre).label, fontSize = 12.sp, lineHeight = 16.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (saved) Icon(Icons.Filled.Favorite, "Nos favoritos", Modifier.padding(start = 8.dp).size(15.dp), tint = Red)
        }
    }
}

/** O canal em foco: vídeo pequeno, o que está no ar e o que vem depois. */
@Composable
private fun NowPlaying(c: LiveChannel, now: Long, actions: Actions, modifier: Modifier) {
    val p = c.at(now)
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
            ProgrammeArt(c.name, c.logo, p?.image, Modifier.fillMaxSize())
            LivePreview(c.url, actions.repo, Modifier.fillMaxSize())
            LiveBadge(Modifier.padding(10.dp))
        }
        H(p?.title ?: c.name, 22, Modifier.padding(top = 14.dp), maxLines = 2)
        Text(if (p != null) "${c.name}, ${hm(p.start)} a ${hm(p.stop)}" else "Canal ${c.number}, ${look(c.genre).label}", Modifier.padding(top = 3.dp), color = Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p != null) ProgressLine(p.progress(now), Modifier.padding(top = 10.dp).fillMaxWidth())
        p?.desc?.let { Text(it, Modifier.padding(top = 9.dp), fontSize = 13.sp, lineHeight = 18.sp, color = Fg.copy(alpha = 0.82f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        val next = c.programmes.filter { it.start > now }.take(2)
        if (next.isNotEmpty()) Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(Surface1).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            next.forEach { n ->
                Row {
                    Text(hm(n.start), Modifier.width(50.dp), color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(n.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text("OK: tela cheia    Segure OK: favoritar", Modifier.padding(top = 10.dp), color = Muted, fontSize = 12.sp, maxLines = 1)
    }
}
