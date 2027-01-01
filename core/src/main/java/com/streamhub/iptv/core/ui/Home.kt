package com.streamhub.iptv.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.streamhub.iptv.core.catalog.Genres
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.catalog.Live
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.data.Row
import com.streamhub.iptv.core.data.hm
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(actions: Actions, savedKeys: Set<String>) {
    val repo = actions.repo
    val tv = LocalTv.current
    val now by rememberNow()
    val live by repo.live.collectAsState()
    val version = rememberCatalogVersion(repo)
    val rows by produceState<List<Row>?>(null, version) { value = repo.home() }
    val resume by repo.resume.collectAsState(emptyList())
    val saved by repo.saved.collectAsState(emptyList())
    val syncing by repo.syncProgress.collectAsState()
    val first = remember { FocusRequester() }
    // canais com programação vêm antes: são os que têm imagem e horário para mostrar
    val pool = remember(live, now / 300_000) { live?.filter { !it.adult }?.let { l -> val g = l.filter { it.at(now) != null }; if (g.size >= 5) g else g + (l - g.toSet()) } }
    val rail = remember(pool) { pool?.let { Live.mixed(it, now, 24) } }
    val genres = remember(pool) { pool.orEmpty().groupBy { it.genre }.mapValues { Live.mixed(it.value, now, 20) }.filter { it.value.size >= 4 }.toList().sortedBy { Genres.ORDER.indexOf(it.first) }.take(6) }
    val sync = syncing.values.firstOrNull()?.let { "Atualizando ${it.name}: ${thousands(it.items)} itens" }
    val hasFirst = !rail.isNullOrEmpty()
    val ready = rail != null && rows != null
    // TV: os primeiros canais ficam no mosaico do alto e a fileira segue com os outros
    val mosaic = if (tv) rail.orEmpty().take(9) else emptyList()
    val onAir = rail.orEmpty().let { l -> l.drop(mosaic.size).takeIf { it.size >= 4 } ?: l }
    val firstShelf = if (mosaic.isEmpty()) first else null

    val shelves: @Composable (Modifier, PaddingValues, (@Composable () -> Unit)?) -> Unit = { modifier, padding, top ->
        LazyColumn(modifier, contentPadding = padding) {
            if (top != null) item { top() }
            if (hasFirst) item { Shelf("No ar agora", onAir, firstShelf) { c, fr -> LiveCard(c, now, c.savedIn(savedKeys), { actions.playLive(c) }, width = cardWidth(tv, Kind.LIVE), focusRequester = fr, onLongClick = { actions.toggleLive(c, savedKeys) }) } }
            if (resume.isNotEmpty()) item { Shelf("Continue assistindo", resume, if (!hasFirst) first else null) { r, fr -> ResumeCard(r, { actions.resume(r) }, { actions.forget(r) }, cardWidth(tv, Kind.MOVIE), fr) } }
            if (saved.isNotEmpty()) item { Shelf("Favoritos", saved, if (!hasFirst && resume.isEmpty()) first else null) { it, fr -> SavedCard(it, live, now, savedKeys, actions, fr) } }
            items(genres) { (g, l) -> Shelf(look(g).label, l) { c, fr -> LiveCard(c, now, c.savedIn(savedKeys), { actions.playLive(c) }, width = cardWidth(tv, Kind.LIVE), focusRequester = fr, onLongClick = { actions.toggleLive(c, savedKeys) }) } }
            items(rows.orEmpty()) { row ->
                Shelf(row.title, row.items, if (!hasFirst && resume.isEmpty() && saved.isEmpty() && row === rows?.first()) first else null) { it, fr ->
                    ItemCard(it, it.key in savedKeys, { actions.open(it) }, width = cardWidth(tv, it.kind), focusRequester = fr, onLongClick = { actions.toggleSave(it, it.key !in savedKeys) })
                }
            }
        }
    }

    if (!ready) { Loading(sync ?: "Carregando…"); return }
    if (tv) PivotScroll(48.dp) {
        shelves(Modifier.fillMaxSize(), PaddingValues(bottom = 200.dp)) {
            Column {
                if (sync != null) Text(sync, Modifier.padding(start = pad(true), top = 10.dp), color = Muted, fontSize = 12.sp)
                TvMosaic(mosaic.take(5), mosaic.drop(5), now, savedKeys, actions, first)
            }
        }
    } else shelves(Modifier.fillMaxSize(), PaddingValues(bottom = 24.dp)) { PhoneHero(rail.orEmpty().let { l -> l.filter { it.at(now)?.desc != null }.ifEmpty { l } }.take(5), genres.map { it.first }, now, savedKeys, sync, actions) }
    InitialFocus(first, true)
}

/** Imagem do programa no ar, no fundo do destaque. */
@Composable
private fun HeroImage(image: String?, onShown: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Surface1)) {
        if (image != null) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { onShown() })
    }
}

/** Sem imagem do programa, o destaque mostra o logo do canal. */
@Composable
private fun HeroLogo(c: LiveChannel, modifier: Modifier) =
    ChannelLogo(c.name, c.logo, modifier.aspectRatio(16 / 9f).clip(RoundedCornerShape(18.dp)), PaddingValues(horizontal = 30.dp, vertical = 24.dp))

@Composable
private fun SpotText(c: LiveChannel, now: Long, sync: String?) {
    val p = c.at(now)
    if (sync != null) Text(sync, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
    LiveBadge()
    H(p?.title ?: c.name, 36, Modifier.padding(top = 10.dp), maxLines = 2)
    Text(if (p != null) "${c.name}, ${hm(p.start)} a ${hm(p.stop)}" else "Canal ${c.number}, ${look(c.genre).label}", Modifier.padding(top = 6.dp), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    p?.desc?.let { Text(it, Modifier.padding(top = 4.dp), fontSize = 13.sp, lineHeight = 18.sp, color = Fg.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
    if (p != null) ProgressLine(p.progress(now), Modifier.padding(top = 12.dp).width(320.dp))
}

/** Celular: destaque que troca sozinho, com as seções que não cabem na barra de baixo e os gêneros. */
@Composable
private fun PhoneHero(list: List<LiveChannel>, genres: List<String>, now: Long, savedKeys: Set<String>, sync: String?, actions: Actions) {
    var i by remember { mutableIntStateOf(0) }
    LaunchedEffect(list.size, i) { if (list.size > 1) { delay(9000); i = (i + 1) % list.size } }
    val c = list.getOrNull(if (list.isEmpty()) 0 else i % list.size)
    Column(Modifier.padding(bottom = 26.dp)) {
        Box(Modifier.fillMaxWidth().height(if (c == null) 110.dp else 520.dp)) {
            val image = c?.at(now)?.image
            var shown by remember(image) { mutableStateOf(false) }
            if (c != null) Crossfade(image, animationSpec = tween(600), label = "hero") { HeroImage(it) { shown = true } }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Nav.copy(alpha = 0.5f), 0.25f to Color.Transparent, 0.9f to Base)))
            if (c != null && !shown) HeroLogo(c, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 76.dp).width(248.dp))
            LazyRow(Modifier.statusBarsPadding().padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(Tab.MOVIES, Tab.SERIES, Tab.SAVED)) { t -> PillButton(t.label, { actions.goTo(t, null) }, small = true, icon = t.icon) }
            }
            if (c != null) Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp)) {
                SpotText(c, now, sync)
                Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val fav = c.savedIn(savedKeys)
                    PillButton("Assistir", { actions.playLive(c) }, primary = true, icon = Icons.Filled.PlayArrow)
                    RoundButton(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (fav) "Remover dos favoritos" else "Favoritar", { actions.toggleLive(c, savedKeys) }, tint = if (fav) Accent else null)
                }
            }
        }
        LazyRow(Modifier.padding(top = 20.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(genres) { g -> PillButton(look(g).label, { actions.goTo(Tab.LIVE, g) }, small = true) }
        }
    }
}
