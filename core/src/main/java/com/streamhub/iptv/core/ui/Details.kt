package com.streamhub.iptv.core.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Details
import com.streamhub.iptv.core.data.Episode
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.versionLabel
import com.streamhub.iptv.core.player.FileInfo
import com.streamhub.iptv.core.player.probe
import kotlinx.coroutines.delay

private fun runtime(min: Int) = if (min >= 60) "${min / 60} h ${"%02d".format(min % 60)} min" else "$min min"

/** Detalhes de um filme ou série: sinopse, direção, elenco (TMDB), versões e qualidade, e os episódios. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(item: Item, actions: Actions, savedKeys: Set<String>, onBack: () -> Unit) {
    val repo = actions.repo
    val tv = LocalTv.current
    val context = LocalContext.current
    val series = item.kind == Kind.SERIES
    val details by produceState<Details?>(null, item.key) { value = repo.details(item) }
    var versionKey by remember(item.key) { mutableStateOf(item.key) }
    val version = details?.versions?.firstOrNull { it.key == versionKey } ?: details?.versions?.firstOrNull() ?: item
    val info = details?.info
    val resume by repo.resume.collectAsState(emptyList())
    val progress = resume.firstOrNull { it.item.key == version.key }

    val episodes by produceState<List<Episode>?>(null, version.key) { value = if (series) repo.episodes(version.key) else emptyList() }
    val seasons = remember(episodes) { episodes.orEmpty().map { it.season }.distinct().sorted() }
    val at = progress?.episodeUrl?.let { u -> episodes?.indexOfFirst { it.url == u }?.takeIf { it >= 0 } }
    var season by remember(version.key) { mutableStateOf<Int?>(null) }
    val cur = season ?: at?.let { episodes!![it].season } ?: seasons.firstOrNull()
    val probeUrl = if (series) episodes?.firstOrNull { it.season == cur }?.url else version.url ?: version.key
    val file by produceState<FileInfo?>(null, probeUrl) { value = probeUrl?.let { probe(context, repo.http, it) } }
    val playFocus = remember { FocusRequester() }

    val play: () -> Unit = {
        if (!series) actions.playMovie(version, progress?.position ?: 0)
        else episodes?.takeIf { it.isNotEmpty() }?.let { eps -> actions.playEpisodes(version, eps, at ?: 0, if (at != null) progress?.position ?: 0 else 0) }
    }
    val playLabel = when {
        series && at != null -> "${if ((progress?.position ?: 0) > 0) "Continuar" else "Assistir"} T${episodes!![at].season} E${episodes!![at].episode}"
        series -> "Assistir T1 E1"
        progress != null -> "Continuar"
        else -> "Assistir"
    }
    val saved = version.key in savedKeys
    val poster = item.poster ?: info?.poster
    val backdrop = info?.backdrop ?: poster
    val side = pad(tv)

    Box(Modifier.fillMaxSize().background(Canvas)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(if (tv) 330.dp else 300.dp)) {
                    if (backdrop != null) {
                        AsyncImage(
                            backdrop, null, Modifier.fillMaxSize().alpha(if (info?.backdrop != null) 0.7f else 0.4f)
                                .then(if (info?.backdrop == null) Modifier.blur(30.dp) else Modifier),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Canvas.copy(alpha = 0.6f), Canvas))))
                Row(Modifier.align(Alignment.BottomStart).padding(horizontal = side), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.width(if (tv) 150.dp else 110.dp).aspectRatio(2 / 3f).clip(RoundedCornerShape(12.dp))) {
                        Poster(poster, item.name, false, Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(18.dp))
                    Column {
                        Text(info?.title ?: details?.title ?: item.name, fontSize = if (tv) 36.sp else 24.sp, fontWeight = FontWeight.ExtraBold, lineHeight = if (tv) 40.sp else 28.sp)
                        info?.originalTitle?.takeIf { it != info.title }?.let { Text(it, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            (info?.year ?: details?.year ?: item.year)?.let { Text("$it", color = Color(0xFFD4D4D8), fontSize = 14.sp) }
                            info?.runtime?.let {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Schedule, null, Modifier.size(15.dp), tint = Color(0xFFD4D4D8))
                                    Text(" ${runtime(it)}${if (series) " por episódio" else ""}", color = Color(0xFFD4D4D8), fontSize = 14.sp)
                                }
                            }
                            info?.rating?.let {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Star, null, Modifier.size(15.dp), tint = Color(0xFFFCD34D))
                                    Text(" ${"%.1f".format(it)}", color = Color(0xFFFCD34D), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (series && seasons.isNotEmpty()) Text("${seasons.size} temporada(s)", color = Color(0xFFD4D4D8), fontSize = 14.sp)
                        }
                    }
                }
                }
            }
            item {
                Column(Modifier.padding(horizontal = side).padding(top = 18.dp)) {
                    if (!info?.genres.isNullOrEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { info!!.genres.forEach { Chip(it) } }
                        Spacer(Modifier.height(16.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(playLabel, play, primary = true, focusRequester = playFocus, icon = { Icon(Icons.Filled.PlayArrow, null, tint = Color.White) })
                        PillButton(if (saved) "Salvo" else "Salvar", { actions.toggleSave(version, !saved) },
                            icon = { Icon(if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, tint = if (saved) Accent400 else Color.White) })
                        if (!tv) FocusBox(onBack, Modifier.size(46.dp), CircleShape) {
                            Box(Modifier.fillMaxSize().background(Surface2), contentAlignment = Alignment.Center) { Icon(Icons.Filled.ArrowBack, "Voltar", tint = Color.White) }
                        }
                    }
                    if (!series && progress != null && progress.duration > 0) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(220.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.15f))) {
                                Box(Modifier.fillMaxWidth((progress.position.toFloat() / progress.duration).coerceIn(0f, 1f)).height(4.dp).background(Accent))
                            }
                            Text("  ${timeLeft(progress.position, progress.duration)}", color = Muted, fontSize = 12.sp)
                        }
                    }

                    val d = details
                    if (d == null) {
                        Spacer(Modifier.height(20.dp)); CircularProgressIndicator(Modifier.size(28.dp))
                    } else {
                        if (d.versions.size > 1) {
                            Section("Versões e qualidade")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(d.versions) { v ->
                                    PillButton(v.versionLabel + (v.episodes?.let { " · $it eps" } ?: ""), { versionKey = v.key; season = null },
                                        selected = v.key == version.key, small = true)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Qualidade:", color = Muted, fontSize = 12.sp)
                            version.quality.forEach { Chip(it, accent = true) }
                            file?.resolution?.let { Chip(it, accent = true) }
                            file?.videoCodec?.let { Chip(it) }
                            if (file == null && version.quality.isEmpty()) Text("lendo o arquivo…", color = Muted, fontSize = 12.sp)
                            Text("  Áudio:", color = Muted, fontSize = 12.sp)
                            Chip(version.audio ?: "Padrão da lista")
                            file?.audio?.takeIf { it.size > 1 }?.let { Chip("${it.size} faixas: ${it.joinToString(", ")}") }
                            file?.subtitles?.takeIf { it.isNotEmpty() }?.let { Text("  Legendas:", color = Muted, fontSize = 12.sp); Chip(it.distinct().joinToString(", ")) }
                            if (version.audio?.contains("Legendado") == true) Chip("Legenda embutida")
                        }

                        Section("Sinopse")
                        Text(
                            info?.overview ?: d.error ?: if (!d.metadata) "Para ver sinopse, direção e elenco, adicione uma chave do TMDB nas Configurações."
                            else "O TMDB não tem sinopse para este título.",
                            Modifier.widthIn(max = 820.dp), fontSize = 14.sp, lineHeight = 21.sp, color = Color(0xFFE4E4E7),
                        )
                        if (!info?.directors.isNullOrEmpty()) {
                            Section(if (series) "Criação e direção" else "Direção")
                            Text(info!!.directors.joinToString(", ") { it.name }, fontSize = 14.sp)
                        }
                        if (!info?.cast.isNullOrEmpty()) {
                            Section("Elenco")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                items(info!!.cast) { c ->
                                    Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(Modifier.size(76.dp).clip(CircleShape).background(Surface2), contentAlignment = Alignment.Center) {
                                            Text(c.name.split(' ').take(2).mapNotNull { it.firstOrNull() }.joinToString(""), color = Muted, fontWeight = FontWeight.Bold)
                                            if (c.photo != null) AsyncImage(c.photo, c.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        }
                                        Text(c.name, Modifier.padding(top = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
                                        c.role?.let { Text(it, fontSize = 11.sp, color = Muted, textAlign = TextAlign.Center, maxLines = 2) }
                                    }
                                }
                            }
                        }
                    }
                    if (series) {
                        Section("Episódios")
                        if (episodes == null) CircularProgressIndicator(Modifier.size(28.dp))
                        if (seasons.size > 1) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(seasons) { s -> PillButton("Temporada $s", { season = s }, selected = s == cur, small = true) }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
            if (series) {
                val eps = episodes.orEmpty()
                itemsIndexed(eps.filter { it.season == cur }) { _, e ->
                    val i = eps.indexOf(e)
                    val here = at == i && progress != null
                    FocusBox(
                        { actions.playEpisodes(version, eps, i, if (here) progress!!.position else 0) },
                        Modifier.padding(horizontal = side, vertical = 4.dp).fillMaxWidth().widthIn(max = 900.dp),
                        RoundedCornerShape(12.dp),
                        focusScale = 1.01f,
                    ) { focused ->
                        Row(
                            Modifier.fillMaxWidth().background(if (focused) Surface2 else Surface1).padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(36.dp).clip(CircleShape).background(if (focused || here) Accent else Surface2), contentAlignment = Alignment.Center) {
                                Text("${e.episode}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(e.title, Modifier.weight(1f).padding(horizontal = 12.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (here) Text(if (progress!!.position > 0) timeLeft(progress.position, progress.duration) ?: "" else "Próximo", color = Accent400, fontSize = 12.sp)
                            Icon(Icons.Filled.PlayArrow, null, tint = Muted)
                        }
                    }
                }
            }
            if (info != null) item { Text("Informações: TMDB (themoviedb.org)", Modifier.padding(horizontal = side, vertical = 16.dp), fontSize = 11.sp, color = Color(0xFF52525B)) }
        }
    }
    InitialFocus(playFocus, true)
}

@Composable
private fun Section(title: String) {
    Text(title.uppercase(), Modifier.padding(top = 22.dp, bottom = 8.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF71717A), letterSpacing = 1.sp)
}
