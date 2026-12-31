package com.streamhub.iptv.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.catalog.Programme
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import com.streamhub.iptv.core.data.Resume
import com.streamhub.iptv.core.data.hm
import kotlinx.coroutines.delay

/** Lembra o último card em foco, para voltar a ele quando uma janela por cima fecha. */
class FocusMemory { var last: FocusRequester? = null }
val LocalFocusMemory = compositionLocalOf { FocusMemory() }

/** Área clicável que, na TV, cresce um pouco e ganha o anel na cor de destaque quando recebe o foco do controle. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    focusScale: Float = 1.05f,
    onFocus: (() -> Unit)? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val tv = LocalTv.current
    val memory = LocalFocusMemory.current
    val own = remember { FocusRequester() }
    val requester = focusRequester ?: own
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused && tv) focusScale else 1f, label = "scale")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRequester(requester)
            .onFocusChanged {
                if (it.isFocused && !focused) { memory.last = requester; onFocus?.invoke() }
                focused = it.isFocused
            }
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(if (focused && tv) Modifier.border(3.dp, Accent, shape) else Modifier),
    ) { content(focused) }
}

/** Botão que funciona com toque e com o controle: cor de destaque no principal e no escolhido. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    selected: Boolean = false,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    focusRequester: FocusRequester? = null,
    small: Boolean = false,
) {
    val on = primary || selected
    FocusBox(onClick, modifier, RoundedCornerShape(12.dp), focusRequester = focusRequester) { focused ->
        Row(
            Modifier
                // sobre a cor de destaque, o anel de foco sumiria: o botão em foco inverte
                .background(if (on) (if (focused && LocalTv.current) Fg else Accent) else if (focused) Line else if (small) Surface1 else Surface2)
                .padding(horizontal = if (small) 14.dp else 20.dp, vertical = if (small) 9.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(19.dp), tint = iconTint?.takeIf { !on } ?: if (on) (if (focused && LocalTv.current) Base else OnAccent) else Fg)
            Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (small) 13.sp else 15.sp, color = if (on) (if (focused && LocalTv.current) Base else OnAccent) else Fg, maxLines = 1)
        }
    }
}

@Composable
fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, primary: Boolean = false, tint: Color? = null, size: Dp = 46.dp, focusRequester: FocusRequester? = null) {
    FocusBox(onClick, Modifier.size(size), CircleShape, focusRequester = focusRequester) { focused ->
        Box(Modifier.fillMaxSize().background(if (primary) (if (focused && LocalTv.current) Fg else Accent) else if (focused) Line else Surface2), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(size * 0.46f), tint = tint ?: if (primary) (if (focused && LocalTv.current) Base else OnAccent) else Fg)
        }
    }
}

@Composable
fun H(text: String, size: Int, modifier: Modifier = Modifier, maxLines: Int = 1, color: Color = Color.Unspecified) =
    Text(text, modifier, color = color, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.08f).sp, letterSpacing = (-0.02 * size).sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(6.dp)).background(Red).padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
        Text("Ao vivo", fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

/** Número do canal; `on`: o canal atual. */
@Composable
fun NumberTile(number: Int, size: Dp = 42.dp, on: Boolean = false) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.26f)).background(if (on) Accent else Surface2), contentAlignment = Alignment.Center) {
        Text("$number", color = if (on) OnAccent else Fg, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.33f).sp, lineHeight = (size.value * 0.36f).sp, maxLines = 1)
    }
}

@Composable
fun ProgressLine(value: Float, modifier: Modifier = Modifier, thick: Dp = 4.dp) {
    Box(modifier.height(thick).clip(CircleShape).background(Line)) { Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(Accent)) }
}

fun Programme.progress(now: Long) = ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f)

/** Imagem do programa; sem ela, a ilustração do gênero. */
@Composable
fun ChannelArt(genre: String, image: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(Surface1)) {
        Image(painterResource(look(genre).art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (image != null) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun ChannelLogo(url: String?, modifier: Modifier) {
    var ok by remember(url) { mutableStateOf(false) }
    if (url.isNullOrBlank()) return
    AsyncImage(
        url, null, modifier.padding(8.dp).height(28.dp).width(44.dp).clip(RoundedCornerShape(6.dp)).background(if (ok) Nav.copy(alpha = 0.7f) else Color.Transparent).padding(4.dp),
        contentScale = ContentScale.Fit, onSuccess = { ok = true },
    )
}

/** Canal com o programa que está no ar. */
@Composable
fun LiveCard(c: LiveChannel, now: Long, saved: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp? = null, focusRequester: FocusRequester? = null, onLongClick: (() -> Unit)? = null, onFocus: (() -> Unit)? = null) {
    val p = c.at(now)
    Column(if (width != null) modifier.width(width) else modifier.fillMaxWidth()) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(16 / 9f), onLongClick = onLongClick, focusRequester = focusRequester, onFocus = onFocus) {
            // a lista pode mudar com o card em foco (o guia chega depois): avisa o canal novo
            if (it) LaunchedEffect(c.number, c.name) { onFocus?.invoke() }
            ChannelArt(c.genre, p?.image, Modifier.fillMaxSize())
            LiveBadge(Modifier.align(Alignment.TopStart).padding(8.dp))
            ChannelLogo(c.logo, Modifier.align(Alignment.BottomEnd))
            if (saved) Icon(Icons.Filled.Favorite, "Nos favoritos", tint = Accent, modifier = Modifier.align(Alignment.TopEnd).padding(9.dp).size(17.dp))
        }
        if (p != null) ProgressLine(p.progress(now), Modifier.padding(top = 9.dp).fillMaxWidth(), 3.dp) else Box(Modifier.padding(top = 9.dp).height(3.dp))
        Text(p?.title ?: c.name, Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (p != null) "${c.name}, até ${hm(p.stop)}" else "Canal ${c.number}, ${look(c.genre).label.lowercase()}", fontSize = 12.sp, lineHeight = 16.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pôster com o nome por baixo (aparece se a imagem não carregar). */
@Composable
fun Poster(url: String?, name: String, modifier: Modifier = Modifier) {
    Box(modifier.background(Surface2)) {
        H(name, 15, Modifier.align(Alignment.BottomStart).padding(12.dp), maxLines = 4)
        if (!url.isNullOrBlank()) AsyncImage(url, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

fun cardWidth(tv: Boolean, kind: Kind): Dp = when {
    kind == Kind.LIVE -> if (tv) (816 / (Style.columns - 2) - 8).dp else 236.dp
    else -> if (tv) (816 / Style.columns - 18).dp else 118.dp
}

@Composable
fun ItemCard(item: Item, saved: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp? = null, focusRequester: FocusRequester? = null, onLongClick: (() -> Unit)? = null, onFocus: (() -> Unit)? = null) {
    val live = item.kind == Kind.LIVE
    Column(if (width != null) modifier.width(width) else modifier.fillMaxWidth()) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(if (live) 16 / 9f else 2 / 3f), onLongClick = onLongClick, focusRequester = focusRequester, onFocus = onFocus) {
            if (live) { ChannelArt("", null, Modifier.fillMaxSize()); ChannelLogo(item.poster, Modifier.align(Alignment.BottomEnd)) } else Poster(item.poster, item.name, Modifier.fillMaxSize())
            if (saved) Icon(Icons.Filled.Favorite, "Nos favoritos", tint = Accent, modifier = Modifier.align(Alignment.TopEnd).padding(9.dp).size(17.dp))
        }
        Text(item.name, Modifier.padding(top = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(item.year?.toString(), item.episodes?.let { "$it episódios" }).joinToString(", ").ifEmpty { Repository.groupLabel(item.group) },
            fontSize = 12.sp, lineHeight = 16.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

fun timeLeft(position: Long, duration: Long): String? {
    if (duration <= 0) return null
    val m = ((duration - position) / 60_000).coerceAtLeast(1)
    return "Faltam " + if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

@Composable
fun ResumeCard(r: Resume, onClick: () -> Unit, onRemove: () -> Unit, width: Dp, focusRequester: FocusRequester? = null, onFocus: (() -> Unit)? = null) {
    val pct = if (r.duration > 0) (r.position.toFloat() / r.duration).coerceIn(0f, 1f) else 0f
    val ep = if (r.item.kind == Kind.SERIES && r.season != null) "T${r.season} E${r.episode}" else null
    Column(Modifier.width(width)) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(2 / 3f), onLongClick = onRemove, focusRequester = focusRequester, onFocus = onFocus) { Poster(r.item.poster, r.item.name, Modifier.fillMaxSize()) }
        ProgressLine(pct, Modifier.padding(top = 9.dp).fillMaxWidth(), 3.dp)
        Text(r.item.name, Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(ep, if (ep != null && pct == 0f) "próximo episódio" else timeLeft(r.position, r.duration)).joinToString(", "), fontSize = 12.sp, lineHeight = 16.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Na TV, o item em foco fica sempre no mesmo lugar e a fileira anda por baixo dele. */
@OptIn(ExperimentalFoundationApi::class)
class Pivot(private val lead: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - lead
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PivotScroll(lead: Dp, content: @Composable () -> Unit) {
    if (!LocalTv.current) { content(); return }
    val px = with(LocalDensity.current) { lead.toPx() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides remember(px) { Pivot(px) }, content = content)
}

/** Fileira com título e cards lado a lado (rolagem horizontal; o controle anda entre elas). */
@Composable
fun <T> Shelf(title: String, items: List<T>, firstFocus: FocusRequester? = null, card: @Composable (T, FocusRequester?) -> Unit) {
    val tv = LocalTv.current
    Column(Modifier.padding(bottom = if (tv) 22.dp else 26.dp)) {
        H(title, if (tv) 20 else 21, Modifier.padding(start = pad(tv), end = pad(tv), bottom = if (tv) 6.dp else 12.dp))
        PivotScroll(pad(tv)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 6.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 14.dp),
            ) { itemsIndexed(items) { i, it -> card(it, if (i == 0) firstFocus else null) } }
        }
    }
}

fun pad(tv: Boolean) = if (tv) 36.dp else 16.dp

/** Na TV, leva o foco para `fr` quando a tela abre (tenta de novo enquanto o conteúdo termina de aparecer). */
@Composable
fun InitialFocus(fr: FocusRequester, ready: Boolean) {
    if (!LocalTv.current) return
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready || done) return@LaunchedEffect
        repeat(15) {
            delay(120)
            if (runCatching { fr.requestFocus() }.isSuccess) { done = true; return@LaunchedEffect }
        }
    }
}

@Composable
fun Chip(text: String, accent: Boolean = false) {
    Text(text, Modifier.clip(RoundedCornerShape(8.dp)).background(if (accent) Accent else Surface2).padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (accent) OnAccent else Fg)
}

@Composable
fun Message(title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        H(title, 22)
        Text(text, color = Muted, textAlign = TextAlign.Center, fontSize = 14.sp)
        action()
    }
}
