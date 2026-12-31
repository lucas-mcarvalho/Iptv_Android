package com.streamhub.iptv.core.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.data.hm
import com.streamhub.iptv.core.ui.Accent
import com.streamhub.iptv.core.ui.Base
import com.streamhub.iptv.core.ui.FocusBox
import com.streamhub.iptv.core.ui.Fg
import com.streamhub.iptv.core.ui.H
import com.streamhub.iptv.core.ui.LiveBadge
import com.streamhub.iptv.core.ui.LocalTv
import com.streamhub.iptv.core.ui.Muted
import com.streamhub.iptv.core.ui.NumberTile
import com.streamhub.iptv.core.ui.OnAccent
import com.streamhub.iptv.core.ui.ProgressLine
import com.streamhub.iptv.core.ui.RoundButton
import com.streamhub.iptv.core.ui.Surface2
import com.streamhub.iptv.core.ui.look
import com.streamhub.iptv.core.ui.progress
import com.streamhub.iptv.core.ui.rememberNow
import kotlinx.coroutines.delay

class Option(val label: String, val selected: Boolean, val pick: () -> Unit)
class Menu(val title: String, val options: List<Option>)

/** Tudo o que os controles mostram; a Activity mantém atualizado. */
class PlayerUi {
    var title by mutableStateOf("")
    var subtitle by mutableStateOf("")
    var quality by mutableStateOf("")
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    var position by mutableLongStateOf(0)
    var duration by mutableLongStateOf(0)
    var index by mutableIntStateOf(0)
    var many by mutableStateOf(false)
    var visible by mutableStateOf(true)
    var drawer by mutableStateOf(false)
    var menu by mutableStateOf<Menu?>(null)
    var versions by mutableIntStateOf(0)
    var audios by mutableIntStateOf(0)
    var texts by mutableIntStateOf(0)
    var saved by mutableStateOf(false)
    /** Número digitado no controle. */
    var typed by mutableStateOf("")
    var live by mutableStateOf<List<LiveChannel>?>(null)
    val channel get() = live?.getOrNull(index)
}

interface PlayerControls {
    fun toggle()
    fun step(d: Int)
    fun seekBy(ms: Long)
    fun seekTo(ms: Long)
    fun pick(index: Int)
    fun openQuality()
    fun openAudio()
    fun openSubtitles()
    fun toggleSaved()
    fun touch()
    fun close()
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun PlayerOverlay(ui: PlayerUi, live: Boolean, c: PlayerControls) {
    val tv = LocalTv.current
    val now by rememberNow()
    val side = if (tv) 48.dp else 24.dp
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { if (ui.drawer || ui.menu != null) { ui.drawer = false; ui.menu = null } else { ui.visible = !ui.visible; c.touch() } }) }
            // celular: arrastar para cima ou para baixo troca de canal
            .then(if (live) Modifier.pointerInput(Unit) { var d = 0f; detectVerticalDragGestures({ d = 0f }, { if (d < -120) c.step(1) else if (d > 120) c.step(-1) }) { _, y -> d += y } } else Modifier),
    ) {
        if (ui.buffering && ui.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(46.dp), color = Accent)
        ui.error?.let { e ->
            Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 26.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(e, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (live && ui.many) Text(if (tv) "Cima e baixo trocam de canal." else "Arraste para trocar de canal.", Modifier.padding(top = 4.dp), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
        if (ui.typed.isNotEmpty()) H(ui.typed, 64, Modifier.align(Alignment.TopEnd).padding(40.dp).clip(RoundedCornerShape(16.dp)).background(Accent).padding(horizontal = 22.dp, vertical = 8.dp), color = OnAccent)

        AnimatedVisibility(ui.visible, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.22f to Color.Transparent, 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.92f)))) {
                Row(Modifier.fillMaxWidth().displayCutoutPadding().padding(horizontal = side, vertical = if (tv) 32.dp else 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!tv) RoundButton(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", { c.close() })
                    if (live) LiveBadge()
                    if (ui.quality.isNotEmpty()) Text(ui.quality, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (tv) Text(hm(now), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().displayCutoutPadding().padding(start = side, end = side, bottom = if (tv) 34.dp else 18.dp)) {
                    val ch = ui.channel
                    val p = ch?.at(now)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f).padding(end = 24.dp)) {
                            Text(p?.title ?: ui.title, color = Color.White, fontFamily = com.streamhub.iptv.core.ui.Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 36.sp else 25.sp, lineHeight = if (tv) 40.sp else 29.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (ch != null && p != null) "${ch.name}, ${hm(p.start)} a ${hm(p.stop)}" else ui.subtitle, Modifier.padding(top = 4.dp), color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (ch != null) NumberTile(ch.number, if (tv) 68.dp else 54.dp, on = true)
                    }
                    if (live) { if (p != null) ProgressLine(p.progress(now), Modifier.padding(top = 14.dp).fillMaxWidth()) }
                    else SeekBar(ui, c)
                    Row(Modifier.padding(top = 14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val play = remember { FocusRequester() }
                        LaunchedEffect(Unit) { if (tv) repeat(8) { if (runCatching { play.requestFocus() }.isSuccess) return@LaunchedEffect; delay(60) } }
                        RoundButton(if (ui.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Pausar ou continuar", { c.toggle() }, primary = true, size = 54.dp, focusRequester = play)
                        if (!live) { RoundButton(Icons.Filled.Replay10, "Voltar 10 segundos", { c.seekBy(-10_000) }); RoundButton(Icons.Filled.Forward10, "Avançar 10 segundos", { c.seekBy(10_000) }) }
                        if (ui.many) { RoundButton(Icons.Filled.SkipPrevious, if (live) "Canal anterior" else "Episódio anterior", { c.step(-1) }); RoundButton(Icons.Filled.SkipNext, if (live) "Próximo canal" else "Próximo episódio", { c.step(1) }) }
                        if (live && ui.many) RoundButton(Icons.Filled.List, "Canais", { ui.drawer = true })
                        RoundButton(if (ui.saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (ui.saved) "Remover dos favoritos" else "Favoritar", { c.toggleSaved() }, tint = if (ui.saved) Accent else null)
                        if (ui.versions > 1) RoundButton(Icons.Filled.HighQuality, "Qualidade", { c.openQuality() })
                        if (ui.audios > 1) RoundButton(Icons.Filled.Audiotrack, "Áudio", { c.openAudio() })
                        if (ui.texts > 0) RoundButton(Icons.Filled.ClosedCaption, "Legendas", { c.openSubtitles() })
                        if (tv && live && ui.many) Text("Cima e baixo trocam de canal. Esquerda abre a lista quando os controles somem.", Modifier.weight(1f).padding(start = 8.dp), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 2)
                    }
                }
            }
        }

        AnimatedVisibility(ui.drawer && ui.live != null, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) { Drawer(ui, c, now) }
        ui.menu?.let { m -> MenuPanel(m, Modifier.align(Alignment.CenterEnd)) { ui.menu = null } }
    }
}

/** Barra de posição: esquerda e direita andam 10 s no controle; no celular, toque ou arraste. */
@Composable
private fun SeekBar(ui: PlayerUi, c: PlayerControls) {
    val tv = LocalTv.current
    var focused by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(-1f) }
    val at = if (drag >= 0) drag else if (ui.duration > 0) (ui.position.toFloat() / ui.duration).coerceIn(0f, 1f) else 0f
    Row(Modifier.padding(top = 10.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(clock((at * ui.duration).toLong()), color = Color.White, fontSize = 13.sp)
        Box(
            Modifier.weight(1f).padding(horizontal = 12.dp).height(30.dp).clip(RoundedCornerShape(10.dp))
                .then(if (focused && tv) Modifier.border(3.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { e ->
                    val d = when (e.key) { Key.DirectionLeft -> -10_000L; Key.DirectionRight -> 10_000L; else -> return@onKeyEvent false }
                    if (e.type == KeyEventType.KeyDown) c.seekBy(d)
                    true
                }
                .focusable()
                .pointerInput(Unit) { detectTapGestures { c.seekTo((it.x / size.width * ui.duration).toLong()) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures({ drag = (it.x / size.width).coerceIn(0f, 1f) }, { c.seekTo((drag * ui.duration).toLong()); drag = -1f }, { drag = -1f }) { ch, _ -> drag = (ch.position.x / size.width).coerceIn(0f, 1f); c.touch() }
                }
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.28f)))
            Box(Modifier.fillMaxWidth(at).height(5.dp).clip(CircleShape).background(Accent))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (at > 0.001f) Spacer(Modifier.weight(at))
                Box(Modifier.size(14.dp).clip(CircleShape).background(if (focused) Color.White else Accent))
                if (at < 0.999f) Spacer(Modifier.weight(1f - at))
            }
        }
        Text(clock(ui.duration), color = Color.White, fontSize = 13.sp)
    }
}

/** Lista de canais à esquerda, com o que passa em cada um. */
@Composable
private fun Drawer(ui: PlayerUi, c: PlayerControls, now: Long) {
    val list = ui.live ?: return
    val state = rememberLazyListState((ui.index - 3).coerceAtLeast(0))
    val here = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(10) { delay(50); if (runCatching { here.requestFocus() }.isSuccess) return@LaunchedEffect } }
    Column(Modifier.fillMaxHeight().width(372.dp).background(Base).pointerInput(Unit) { detectTapGestures { } }.padding(top = 26.dp)) {
        H("Canais", 26, Modifier.padding(start = 26.dp, bottom = 12.dp))
        LazyColumn(state = state, modifier = Modifier.padding(horizontal = 14.dp)) {
            itemsIndexed(list, key = { _, x -> x.number }) { i, x -> DrawerRow(x, i == ui.index, now, if (i == ui.index) here else null) { c.pick(i); ui.drawer = false } }
        }
    }
}

@Composable
private fun DrawerRow(x: LiveChannel, on: Boolean, now: Long, fr: FocusRequester?, onClick: () -> Unit) {
    val p = x.at(now)
    FocusBox(onClick, Modifier.fillMaxWidth().padding(vertical = 2.dp), RoundedCornerShape(14.dp), focusRequester = fr, focusScale = 1f) { focused ->
        Row(Modifier.fillMaxWidth().background(if (on || focused) Surface2 else Color.Transparent).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
            NumberTile(x.number, 40.dp, on = on)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(p?.title ?: x.name, color = Fg, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (p != null) x.name else look(x.genre).label, color = Muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (p != null) ProgressLine(p.progress(now), Modifier.width(48.dp), 3.dp)
        }
    }
}

/** Escolha de qualidade, áudio ou legenda. */
@Composable
private fun MenuPanel(m: Menu, modifier: Modifier, onClose: () -> Unit) {
    val first = remember(m) { FocusRequester() }
    LaunchedEffect(m) { repeat(10) { delay(50); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    Column(modifier.fillMaxHeight().width(320.dp).background(Base).pointerInput(Unit) { detectTapGestures { } }.padding(top = 26.dp)) {
        H(m.title, 26, Modifier.padding(start = 26.dp, bottom = 12.dp))
        val focus = m.options.indexOfFirst { it.selected }.coerceAtLeast(0)
        LazyColumn(Modifier.padding(horizontal = 14.dp)) {
            itemsIndexed(m.options) { i, o ->
                FocusBox({ o.pick(); onClose() }, Modifier.fillMaxWidth().padding(vertical = 2.dp), RoundedCornerShape(14.dp), focusRequester = if (i == focus) first else null, focusScale = 1f) { f ->
                    Text(o.label + if (o.selected) "  ✓" else "", Modifier.fillMaxWidth().background(if (f || o.selected) Surface2 else Color.Transparent).padding(horizontal = 14.dp, vertical = 13.dp), color = Fg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }
    }
}
