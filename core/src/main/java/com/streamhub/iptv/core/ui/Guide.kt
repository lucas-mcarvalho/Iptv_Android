package com.streamhub.iptv.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamhub.iptv.core.catalog.Genres
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.catalog.Programme
import com.streamhub.iptv.core.data.hm
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val MIN = 60_000L
private const val DAY = 86_400_000L
private const val SPAN = 24 * 60 * MIN

fun dayStart(t: Long): Long = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

fun dayLabel(t: Long): String = when (((dayStart(t) - dayStart(System.currentTimeMillis())) / DAY.toDouble()).roundToInt()) {
    0 -> "Hoje"
    1 -> "Amanhã"
    else -> SimpleDateFormat("EEE d", Locale("pt", "BR")).format(Date(t)).replace(".", "").replaceFirstChar { it.uppercase() }
}

/** Grade de programação. Um só elemento recebe o foco e as setas andam pelos programas: leve mesmo em TVs simples. */
@Composable
fun GuideScreen(actions: Actions) {
    val repo = actions.repo
    val tv = LocalTv.current
    val now by rememberNow()
    val live by repo.live.collectAsState()
    val state by repo.guide.state.collectAsState()
    val reminders by repo.reminders.list.collectAsState()
    val marks = remember(reminders) { reminders.mapTo(HashSet()) { it.key } }
    var day by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    val all = remember(live) { live?.filter { !it.adult && it.programmes.isNotEmpty() } }
    val genres = remember(all) { all.orEmpty().map { it.genre }.distinct().sortedBy { Genres.ORDER.indexOf(it) } }
    // "Hoje" começa meia hora antes de agora; os outros dias, à meia-noite
    val from = remember(day) { if (day == 0) System.currentTimeMillis().let { it - it % (30 * MIN) - 30 * MIN } else dayStart(System.currentTimeMillis() + day * DAY) }
    val list = remember(all, genre, from) { all?.filter { c -> (genre == null || c.genre == genre) && c.programmes.any { it.stop > from && it.start < from + SPAN } } }
    var pick by remember { mutableStateOf<Pair<LiveChannel, Programme>?>(null) }
    var row by remember(list) { mutableIntStateOf(0) }
    var cursor by remember(list) { mutableLongStateOf(if (day == 0) System.currentTimeMillis() else from + 8 * 60 * MIN) }
    val grid = remember { FocusRequester() }
    val channel = list?.getOrNull(row)
    val sel = remember(channel, cursor) { channel?.pick(cursor, from) }

    Column(Modifier.fillMaxSize()) {
        if (tv) Preview(channel, sel, now) else ScreenTitle("Guia")
        LazyRow(contentPadding = PaddingValues(horizontal = pad(tv), vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(0, 1, 2)) { d -> PillButton(dayLabel(System.currentTimeMillis() + d * DAY), { day = d }, selected = day == d, small = true) }
            if (genres.size > 1) {
                item { Box(Modifier.padding(horizontal = 4.dp, vertical = 9.dp).width(1.dp).height(20.dp).background(Surface2)) }
                item { PillButton("Todos", { genre = null }, selected = genre == null, small = true) }
                items(genres) { g -> PillButton(look(g).label, { genre = g }, selected = genre == g, small = true) }
            }
        }
        when {
            list == null || (list.isEmpty() && state.loading) -> Loading("Carregando a programação…")
            list.isEmpty() -> Message("Sem programação", state.error ?: if (state.configured) "O guia não tem horários para estes canais neste dia." else "Informe o endereço de um guia XMLTV no Perfil para ver os horários dos canais.") {
                PillButton("Abrir o Perfil", { actions.goTo(Tab.PROFILE, null) }, Modifier.padding(top = 10.dp), primary = true)
            }
            else -> {
                Grid(list, from, now, row, sel, marks, grid,
                    onMove = { r, t -> row = r; cursor = t }, onPick = { c, p -> pick = c to p }, onPlay = { actions.playLive(it) })
                InitialFocus(grid, true)
            }
        }
    }
    pick?.let { (c, p) ->
        BackHandler { pick = null }
        Overlay { ProgrammePanel(c, p, now, actions, "${c.name}|${p.start}" in marks) { pick = null } }
    }
}

/** Programa no instante `t` ou, num buraco da programação, o seguinte. */
private fun LiveChannel.pick(t: Long, from: Long): Programme? {
    val l = programmes.filter { it.stop > from && it.start < from + SPAN }
    return l.firstOrNull { it.stop > t } ?: l.lastOrNull()
}

/** TV: o programa escolhido aparece no alto, com imagem e descrição. */
@Composable
private fun Preview(c: LiveChannel?, p: Programme?, now: Long) {
    Row(Modifier.fillMaxWidth().height(182.dp).padding(start = pad(true), end = pad(true), top = 24.dp, bottom = 8.dp)) {
        Column(Modifier.weight(1f).padding(end = 28.dp)) {
            if (c != null && p != null) {
                val on = p.start <= now && p.stop > now
                if (on) LiveBadge()
                H(p.title, 30, Modifier.padding(top = if (on) 8.dp else 0.dp), maxLines = 2)
                Text("${c.name}, ${dayLabel(p.start).lowercase()} das ${hm(p.start)} às ${hm(p.stop)}", Modifier.padding(top = 4.dp), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                p.desc?.let { Text(it, Modifier.padding(top = 4.dp), color = Fg.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            } else H("Guia", 32)
        }
        if (c != null) ProgrammeArt(c.name, c.logo, p?.image, Modifier.fillMaxHeight().aspectRatio(16 / 9f).clip(RoundedCornerShape(14.dp)))
    }
}

@Composable
private fun Grid(
    list: List<LiveChannel>, from: Long, now: Long, row: Int, sel: Programme?, marks: Set<String>, requester: FocusRequester,
    onMove: (Int, Long) -> Unit, onPick: (LiveChannel, Programme) -> Unit, onPlay: (LiveChannel) -> Unit,
) {
    val tv = LocalTv.current
    val memory = LocalFocusMemory.current
    val density = LocalDensity.current
    val ppm = with(density) { (if (tv) 5.4.dp else 4.4.dp).toPx() } // pixels por minuto
    val col = if (tv) 178.dp else 58.dp
    val rowH = if (tv) 54.dp else 66.dp
    val x = remember(from) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val rows = rememberLazyListState()
    var focused by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize().padding(start = pad(tv))) {
        val view = with(density) { (maxWidth - col).toPx() }
        val max = (SPAN / MIN * ppm - view).coerceAtLeast(0f)
        fun move(r: Int, p: Programme?, cursor: Long) {
            onMove(r, cursor)
            if (r != row) scope.launch { rows.animateScrollToItem((r - 2).coerceAtLeast(0)) }
            val s = p?.start ?: return
            val at = ((s.coerceAtLeast(from) - from) / MIN) * ppm
            if (at < x.value || at > x.value + view * 0.62f) scope.launch { x.animateTo((at - view * 0.12f).coerceIn(0f, max), tween(220)) }
        }
        val keys = Modifier.onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent e.key == Key.DirectionCenter || e.key == Key.Enter
            val c = list.getOrNull(row) ?: return@onKeyEvent false
            val day = c.programmes.filter { it.stop > from && it.start < from + SPAN }
            val i = day.indexOf(sel)
            when (e.key) {
                Key.DirectionLeft -> day.getOrNull(i - 1)?.let { move(row, it, it.start.coerceAtLeast(from)); true } ?: false // no começo, o foco sai para o menu
                Key.DirectionRight -> { day.getOrNull(i + 1)?.let { move(row, it, it.start) }; true }
                Key.DirectionUp, Key.DirectionDown -> {
                    val r = row + if (e.key == Key.DirectionUp) -1 else 1
                    if (r < 0) return@onKeyEvent false
                    if (r < list.size) {
                        // fica na mesma coluna: a do que está visível do programa atual
                        val t = maxOf(sel?.start ?: from, from + (x.value / ppm).toLong() * MIN).let { if (sel != null && sel.start <= now && sel.stop > now) now else it }
                        move(r, list[r].pick(t, from), t)
                    }
                    true
                }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (sel != null) { if (sel.start <= now && sel.stop > now) onPlay(c) else onPick(c, sel) }; true }
                Key.Menu, Key.Info -> { if (sel != null) onPick(c, sel); true }
                else -> false
            }
        }
        Column(
            Modifier.fillMaxSize().focusRequester(requester).onFocusChanged { focused = it.isFocused; if (it.isFocused) memory.last = requester }.then(keys).focusable()
                .scrollable(rememberScrollableState { d -> val before = x.value; scope.launch { x.snapTo((before - d).coerceIn(0f, max)) }; d }, Orientation.Horizontal),
        ) {
            // régua de horários
            Box(Modifier.padding(start = col).fillMaxWidth().height(26.dp).clipToBounds()) {
                val half by remember { derivedStateOf { (x.value / (30 * ppm)).toInt() } }
                for (h in half..(half + (view / (30 * ppm)).toInt() + 1)) {
                    val t = from + h * 30 * MIN
                    if (now - t !in -5 * MIN..13 * MIN) Text(hm(t), Modifier.offset { IntOffset((h * 30 * ppm - x.value).roundToInt(), 0) }.padding(top = 5.dp), color = Muted, fontSize = 12.sp)
                }
                if (now in from..(from + SPAN)) Text(
                    hm(now), Modifier.offset { IntOffset(((now - from) / MIN * ppm - x.value).roundToInt() - 19.dp.roundToPx(), 0) }.padding(top = 3.dp).clip(RoundedCornerShape(6.dp)).background(Accent).padding(horizontal = 5.dp, vertical = 1.dp),
                    color = OnAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                )
            }
            Box(Modifier.fillMaxSize()) {
                LazyColumn(state = rows, contentPadding = PaddingValues(bottom = 60.dp)) {
                    itemsIndexed(list, key = { _, c -> c.number }) { r, c ->
                        Row(Modifier.height(rowH), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.width(col).fillMaxHeight().pointerInput(c) { detectTapGestures { onPlay(c) } }, verticalAlignment = Alignment.CenterVertically) {
                                NumberTile(c.number, if (tv) 38.dp else 44.dp, on = focused && r == row)
                                if (tv) Text(c.name, Modifier.padding(horizontal = 11.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (focused && r == row) AccentText else Fg)
                            }
                            ProgrammeRow(c, from, now, { x.value }, view, ppm, if (r == row && (focused || tv)) sel else null, focused, marks, Modifier.weight(1f).fillMaxHeight()) { onPick(c, it) }
                        }
                    }
                }
                if (now in from..(from + SPAN)) Box(Modifier.padding(start = col).fillMaxSize().clipToBounds()) {
                    Box(Modifier.offset { IntOffset(((now - from) / MIN * ppm - x.value).roundToInt(), 0) }.width(2.dp).fillMaxHeight().background(Accent))
                }
            }
        }
    }
}

@Composable
private fun ProgrammeRow(c: LiveChannel, from: Long, now: Long, x: () -> Float, view: Float, ppm: Float, sel: Programme?, focused: Boolean, marks: Set<String>, modifier: Modifier, onPick: (Programme) -> Unit) {
    val density = LocalDensity.current
    // só desenha os programas perto da janela visível (renovada a cada meia hora de rolagem)
    val step by remember(from) { derivedStateOf { (x() / (30 * ppm)).toInt() } }
    val shown = remember(c, from, step, view) {
        val a = from + (step - 1) * 30 * MIN
        val b = a + ((view / ppm).toLong() + 90) * MIN
        c.programmes.filter { it.stop > maxOf(a, from) && it.start < minOf(b, from + SPAN) }
    }
    Box(modifier.clipToBounds()) {
        shown.forEach { p ->
            val a = (p.start.coerceAtLeast(from) - from) / MIN * ppm
            val w = (p.stop - p.start.coerceAtLeast(from)) / MIN * ppm
            val on = p.start <= now && p.stop > now
            val here = p === sel
            val width: Dp = with(density) { w.toDp() }
            Box(
                Modifier.offset { IntOffset((a - x()).roundToInt(), 0) }.width(width).fillMaxHeight().padding(end = 4.dp, top = 3.dp, bottom = 3.dp).alpha(if (p.stop <= now) 0.5f else 1f)
                    .clip(RoundedCornerShape(8.dp)).background(if (here && focused) Line else if (on) Surface2 else Surface1)
                    .then(if (here && focused) Modifier.border(3.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                    .pointerInput(p) { detectTapGestures { onPick(p) } },
            ) {
                if (on && !(here && focused)) Box(Modifier.width(3.dp).fillMaxHeight().background(Accent))
                // o nome acompanha a parte visível do bloco
                Column(Modifier.offset { IntOffset((x() - a).coerceIn(0f, (w - 60.dp.toPx()).coerceAtLeast(0f)).roundToInt(), 0) }.padding(start = 13.dp, end = 6.dp).align(Alignment.CenterStart)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.title, Modifier.weight(1f, fill = false), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if ("${c.name}|${p.start}" in marks) Icon(Icons.Filled.Notifications, "Com lembrete", Modifier.padding(start = 5.dp).size(13.dp), tint = Accent)
                    }
                    Text(hm(p.start), fontSize = 11.sp, lineHeight = 14.sp, color = Muted, maxLines = 1)
                }
            }
        }
    }
}

/** Detalhes do programa: gaveta à direita na TV, folha embaixo no celular. */
@Composable
private fun ProgrammePanel(c: LiveChannel, p: Programme, now: Long, actions: Actions, has: Boolean, onClose: () -> Unit) {
    val tv = LocalTv.current
    val on = p.start <= now && p.stop > now
    val future = p.start > now
    var early by remember { mutableStateOf(true) }
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Nav.copy(alpha = 0.72f)).pointerInput(Unit) { detectTapGestures { onClose() } }) {
        Column(
            (if (tv) Modifier.align(Alignment.CenterEnd).width(360.dp).fillMaxHeight() else Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)))
                .background(Surface1).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()),
        ) {
            Box { ProgrammeArt(c.name, c.logo, p.image, Modifier.fillMaxWidth().aspectRatio(16 / 9f)); if (on) LiveBadge(Modifier.padding(16.dp)) }
            Column(Modifier.padding(22.dp).then(if (tv) Modifier else Modifier.navigationBarsPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    NumberTile(c.number, 46.dp)
                    Column { H(p.title, 22, maxLines = 3); Text("${c.name}, ${dayLabel(p.start).lowercase()} das ${hm(p.start)} às ${hm(p.stop)}", Modifier.padding(top = 4.dp), color = Muted, fontSize = 13.sp) }
                }
                Text(p.desc ?: p.sub ?: "O guia não traz a descrição deste programa.", fontSize = 13.sp, lineHeight = 19.sp, maxLines = if (tv) 5 else 9, overflow = TextOverflow.Ellipsis)
                if (on) PillButton("Assistir agora", { onClose(); actions.playLive(c) }, primary = true, icon = Icons.Filled.PlayArrow, focusRequester = first)
                if (future) {
                    PillButton(if (has) "Remover lembrete" else "Criar lembrete", {
                        val created = actions.repo.reminders.toggle(c, p, early)
                        actions.toast(if (!created) "Lembrete removido" else if (early) "Aviso 5 minutos antes" else "Aviso no início")
                        onClose()
                    }, primary = !has, icon = if (has) Icons.Filled.Check else Icons.Filled.Notifications, focusRequester = first)
                    if (!has) PillButton(if (early) "Avisar 5 minutos antes" else "Avisar no início", { early = !early })
                }
                if (!on) PillButton("Abrir ${c.name}", { onClose(); actions.playLive(c) }, focusRequester = if (future) null else first)
                if (future) Text("O aviso aparece enquanto o StreamHub IPTV estiver aberto.", color = Muted, fontSize = 12.sp)
            }
        }
    }
    InitialFocus(first, true)
}
