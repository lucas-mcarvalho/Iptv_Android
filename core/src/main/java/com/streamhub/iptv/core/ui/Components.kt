package com.streamhub.iptv.core.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import com.streamhub.iptv.core.data.Resume

// grafite arroxeado com violeta (as mesmas cores do site)
val Canvas = Color(0xFF100E18)
val Surface1 = Color(0xFF1A1726)
val Surface2 = Color(0xFF272338)
val Line = Color(0xFF3A3452)
val Accent = Color(0xFF8B5CF6)
val Accent400 = Color(0xFFA78BFA)
val Muted = Color(0xFFA1A1AA)

/** `true` no app da TV: foco destacado, cards maiores e navegação pelo controle. */
val LocalTv = compositionLocalOf { false }

@Composable
fun IptvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.White, secondary = Accent400, background = Canvas, surface = Surface1,
            surfaceVariant = Surface2, onSurface = Color(0xFFF4F4F5), onSurfaceVariant = Muted, outline = Line,
            surfaceContainer = Surface1, surfaceContainerHigh = Surface2,
        ),
        content = content,
    )
}

/** Área clicável que, na TV, cresce e ganha borda quando recebe o foco do controle. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    focusScale: Float = 1.06f,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val tv = LocalTv.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused && tv) focusScale else 1f, label = "scale")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier),
    ) { content(focused) }
}

/** Botão de texto/ícone que funciona com toque e com o controle. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    selected: Boolean = false,
    icon: (@Composable () -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    small: Boolean = false,
) {
    FocusBox(onClick, modifier, RoundedCornerShape(50), focusRequester = focusRequester) { focused ->
        Row(
            Modifier
                .background(
                    when {
                        primary || selected -> Accent
                        focused -> Color.White.copy(alpha = 0.18f)
                        else -> Surface2
                    },
                )
                .padding(horizontal = if (small) 14.dp else 20.dp, vertical = if (small) 7.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            icon?.invoke()
            Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (small) 13.sp else 15.sp, color = Color.White, maxLines = 1)
        }
    }
}

/** Pôster com o nome por baixo (aparece se a imagem não carregar). */
@Composable
fun Poster(url: String?, name: String, live: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.background(Brush.linearGradient(listOf(Accent.copy(alpha = 0.35f), Surface2))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(10.dp)) {
            Icon(if (live) Icons.Filled.Tv else Icons.Filled.Movie, null, tint = Muted, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(6.dp))
            Text(name, color = Color(0xFFD4D4D8), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url, contentDescription = name, modifier = Modifier.fillMaxSize().then(if (live) Modifier.padding(14.dp) else Modifier),
                contentScale = if (live) ContentScale.Fit else ContentScale.Crop,
            )
        }
    }
}

fun cardWidth(tv: Boolean, kind: Kind): Dp = when {
    kind == Kind.LIVE -> if (tv) 210.dp else 170.dp
    else -> if (tv) 150.dp else 112.dp
}

@Composable
fun ItemCard(item: Item, saved: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp? = null, focusRequester: FocusRequester? = null, onLongClick: (() -> Unit)? = null) {
    val tv = LocalTv.current
    val live = item.kind == Kind.LIVE
    Column(if (width != null) modifier.width(width) else modifier.fillMaxWidth()) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(if (live) 16 / 9f else 2 / 3f), onLongClick = onLongClick, focusRequester = focusRequester) {
            Poster(item.poster, item.name, live, Modifier.fillMaxSize())
            if (live) Badge("● AO VIVO", Color(0xFFDC2626), Modifier.align(Alignment.TopStart))
            item.episodes?.let { Badge("$it eps", Color.Black.copy(alpha = 0.7f), Modifier.align(Alignment.TopStart)) }
            if (saved) Icon(Icons.Filled.Favorite, null, tint = Accent400, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp))
        }
        Text(item.name, Modifier.padding(top = 8.dp), fontSize = if (tv) 14.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(item.year?.toString(), Repository.groupLabel(item.group)).joinToString(" · "), fontSize = 11.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(7.dp).clip(RoundedCornerShape(50)).background(color).padding(horizontal = 8.dp, vertical = 2.dp),
        fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White,
    )
}

fun timeLeft(position: Long, duration: Long): String? {
    if (duration <= 0) return null
    val m = ((duration - position) / 60_000).coerceAtLeast(1)
    return "Faltam " + if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

@Composable
fun ResumeCard(r: Resume, onClick: () -> Unit, onRemove: () -> Unit, width: Dp, focusRequester: FocusRequester? = null) {
    val pct = if (r.duration > 0) (r.position.toFloat() / r.duration).coerceIn(0f, 1f) else 0f
    val ep = if (r.item.kind == Kind.SERIES && r.season != null) "T${r.season} E${r.episode}" else null
    Column(Modifier.width(width)) {
        FocusBox(onClick, Modifier.fillMaxWidth().aspectRatio(2 / 3f), onLongClick = onRemove, focusRequester = focusRequester) {
            Poster(r.item.poster, r.item.name, false, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape).background(Accent.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White)
            }
            ep?.let { Badge(it, Color.Black.copy(alpha = 0.7f), Modifier.align(Alignment.TopStart)) }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth(pct).height(5.dp).background(Accent))
            }
        }
        Text(r.item.name, Modifier.padding(top = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (ep != null && pct == 0f) "Próximo episódio" else timeLeft(r.position, r.duration) ?: r.item.group, fontSize = 11.sp, color = Muted, maxLines = 1)
    }
}

/** Fileira com título e cards lado a lado (rolagem horizontal; o controle anda entre elas). */
@Composable
fun <T> Shelf(title: String, items: List<T>, firstFocus: FocusRequester? = null, card: @Composable (T, FocusRequester?) -> Unit) {
    val tv = LocalTv.current
    Column(Modifier.padding(bottom = if (tv) 26.dp else 18.dp)) {
        Text(title, Modifier.padding(start = pad(tv), bottom = 10.dp), fontSize = if (tv) 22.sp else 18.sp, fontWeight = FontWeight.Bold)
        LazyRow(
            contentPadding = PaddingValues(horizontal = pad(tv), vertical = if (tv) 8.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp),
        ) {
            itemsIndexed(items) { i, it -> card(it, if (i == 0) firstFocus else null) }
        }
    }
}

fun pad(tv: Boolean) = if (tv) 40.dp else 16.dp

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
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50)).background(if (accent) Accent.copy(alpha = 0.22f) else Surface2).padding(horizontal = 12.dp, vertical = 5.dp),
        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (accent) Accent400 else Color(0xFFD4D4D8),
    )
}

@Composable
fun Message(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth().padding(40.dp), color = Muted, textAlign = TextAlign.Center)
}
