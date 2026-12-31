package com.streamhub.iptv.core.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamhub.iptv.core.R
import kotlinx.coroutines.delay

/** Cores de fundo (as mesmas opções dos apps do StreamHub). */
class Tones(val nav: Color, val base: Color, val surface: Color, val surface2: Color, val line: Color, val fg: Color, val muted: Color, val light: Boolean = false)

enum class Background(val id: String, val label: String, val hint: String, val tones: Tones?) {
    DARK("dark", "Escuro", "Azul escuro do StreamHub", Tones(Color(0xFF040A0F), Color(0xFF081118), Color(0xFF0F1E28), Color(0xFF1A2D39), Color(0xFF334A56), Color(0xFFF2F9F8), Color(0xFFA5BAC2))),
    BLACK("black", "Preto", "Preto suave com painéis em grafite", Tones(Color(0xFF040406), Color(0xFF090A0D), Color(0xFF19191D), Color(0xFF303036), Color(0xFF414249), Color.White, Color(0xFFCFD0D4))),
    AMOLED("amoled", "Preto (AMOLED)", "Fundo totalmente preto", Tones(Color.Black, Color.Black, Color(0xFF0E0E10), Color(0xFF1A1A1E), Color(0xFF2C2C32), Color(0xFFF4F4F6), Color(0xFFA8A8B2))),
    LIGHT("light", "Claro", "Fundo branco e texto escuro", Tones(Color.White, Color(0xFFF6F6F9), Color.White, Color(0xFFE4E5ED), Color(0xFFCACBD6), Color(0xFF16161C), Color(0xFF515160), light = true)),
    SYSTEM("system", "Automático", "Acompanha o tema do aparelho", null),
}

class AccentColor(val id: String, val name: String, val color: Color)

val ACCENTS = listOf(
    AccentColor("menta", "Menta", Color(0xFF3AE1C1)), AccentColor("ouro", "Ouro", Color(0xFFFFC14C)), AccentColor("vermelho", "Vermelho", Color(0xFFE50914)),
    AccentColor("laranja", "Laranja", Color(0xFFF47521)), AccentColor("amarelo", "Amarelo", Color(0xFFEAB308)), AccentColor("verde", "Verde", Color(0xFF16A34A)),
    AccentColor("ciano", "Ciano", Color(0xFF06B6D4)), AccentColor("azul", "Azul", Color(0xFF2563EB)), AccentColor("roxo", "Roxo", Color(0xFF8B48E6)), AccentColor("rosa", "Rosa", Color(0xFFEC4899)),
)

/** Personalização do app. Trocar qualquer opção repinta as telas na hora; fica guardada no aparelho. */
object Style {
    var background by mutableStateOf(Background.DARK); private set
    var accent by mutableStateOf(ACCENTS[0]); private set
    /** Cartazes por linha na TV (5 a 8). */
    var columns by mutableIntStateOf(6); private set
    var clock by mutableStateOf(true); private set
    /** Tamanho da legenda: p, m ou g. */
    var subtitles by mutableStateOf("m"); private set
    var systemDark by mutableStateOf(true)
    private var prefs: SharedPreferences? = null

    val tones: Tones get() = background.tones ?: (if (systemDark) Background.DARK else Background.LIGHT).tones!!

    fun load(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)
        prefs = p
        background = Background.entries.firstOrNull { it.id == p.getString("theme", null) } ?: Background.DARK
        accent = ACCENTS.firstOrNull { it.id == p.getString("accent", null) } ?: ACCENTS[0]
        columns = p.getInt("columns", 6).coerceIn(5, 8)
        clock = p.getBoolean("clock", true)
        subtitles = p.getString("subtitles", "m") ?: "m"
    }

    fun set(background: Background = this.background, accent: AccentColor = this.accent, columns: Int = this.columns, clock: Boolean = this.clock, subtitles: String = this.subtitles) {
        this.background = background; this.accent = accent; this.columns = columns; this.clock = clock; this.subtitles = subtitles
        prefs?.edit()?.putString("theme", background.id)?.putString("accent", accent.id)?.putInt("columns", columns)?.putBoolean("clock", clock)?.putString("subtitles", subtitles)?.apply()
    }
}

val Nav get() = Style.tones.nav
val Base get() = Style.tones.base
val Surface1 get() = Style.tones.surface
val Surface2 get() = Style.tones.surface2
val Line get() = Style.tones.line
val Fg get() = Style.tones.fg
val Muted get() = Style.tones.muted
val Accent get() = Style.accent.color
/** Texto sobre a cor de destaque: preto nas cores claras, branco nas outras. */
val OnAccent get() = Accent.let { if (0.299f * it.red + 0.587f * it.green + 0.114f * it.blue > 0.59f) Color(0xFF111111) else Color.White }
/** A cor de destaque como texto: mais clara no fundo escuro e mais escura no branco, para ter contraste. */
val AccentText get() = lerp(Accent, if (Style.tones.light) Color.Black else Color.White, if (Style.tones.light) 0.42f else 0.25f)
/** Vermelho do ícone do StreamHub: logo e "Ao vivo". */
val Red = Color(0xFFE50914)
val Bad = Color(0xFFEF4444)
val Good get() = if (Style.tones.light) Color(0xFF087443) else Color(0xFF22C55E)

val Hanken = FontFamily(
    Font(R.font.hanken_regular, FontWeight.Normal), Font(R.font.hanken_medium, FontWeight.Medium),
    Font(R.font.hanken_semibold, FontWeight.SemiBold), Font(R.font.hanken_bold, FontWeight.Bold),
)
/** Títulos. */
val Display = FontFamily(Font(R.font.bricolage_bold, FontWeight.Bold), Font(R.font.bricolage_extrabold, FontWeight.ExtraBold))

/** `true` no app da TV: foco destacado, cards maiores e navegação pelo controle. */
val LocalTv = compositionLocalOf { false }

@Composable
fun IptvTheme(content: @Composable () -> Unit) {
    val body = TextStyle(fontFamily = Hanken, fontSize = 15.sp, letterSpacing = 0.sp)
    MaterialTheme(
        colorScheme = (if (Style.tones.light) lightColorScheme() else darkColorScheme()).copy(
            primary = Accent, onPrimary = OnAccent, secondary = Accent, background = Base, onBackground = Fg, surface = Surface1, surfaceVariant = Surface2,
            onSurface = Fg, onSurfaceVariant = Muted, outline = Line, surfaceContainer = Surface1, surfaceContainerHigh = Surface2, error = Bad,
        ),
        typography = Typography().let { it.copy(bodyLarge = body, bodyMedium = body.copy(fontSize = 14.sp), bodySmall = body.copy(fontSize = 12.sp), labelLarge = body.copy(fontWeight = FontWeight.SemiBold), labelMedium = body.copy(fontSize = 12.sp)) },
    ) { CompositionLocalProvider(LocalContentColor provides Fg, content = content) }
}

/** Cada gênero de canal tem uma ilustração, usada quando o programa não tem imagem. */
class Look(val label: String, @DrawableRes val art: Int)

private val LOOKS = mapOf(
    "Esportes" to Look("Esportes", R.drawable.scene_esportes), "Notícias" to Look("Notícias", R.drawable.scene_noticias), "Desenho" to Look("Infantil", R.drawable.scene_infantil),
    "Filmes" to Look("Filmes", R.drawable.scene_filmes), "Séries" to Look("Séries", R.drawable.scene_series), "Culinária" to Look("Culinária", R.drawable.scene_culinaria),
    "Documentários" to Look("Documentários", R.drawable.scene_documentarios), "Música" to Look("Música", R.drawable.scene_musica), "Entretenimento" to Look("Entretenimento", R.drawable.scene_musica),
    "Religioso" to Look("Religioso", R.drawable.scene_documentarios), "Educação" to Look("Educação", R.drawable.scene_variedades), "Compras" to Look("Compras", R.drawable.scene_variedades),
)
private val OTHER = Look("Variedades", R.drawable.scene_variedades)
fun look(genre: String?) = LOOKS[genre] ?: OTHER

/** Hora atual, renovada a cada 20 s (barras de progresso e linha do "agora"). */
@Composable
fun rememberNow() = produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }

/** A logo do app (a TV com play), no vermelho do ícone do StreamHub. Não segue a cor de destaque. */
@Composable
fun Mark(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.25f)).background(Brush.linearGradient(listOf(Color(0xFFF01823), Color(0xFFBE060F)))), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val u = this.size.width / 64f
            drawRoundRect(Color.White, Offset(13 * u, 17 * u), Size(38 * u, 26 * u), CornerRadius(4.5f * u), Stroke(4.5f * u))
            drawLine(Color.White, Offset(26 * u, 49 * u), Offset(38 * u, 49 * u), 4.5f * u, StrokeCap.Round)
            drawPath(Path().apply { moveTo(28 * u, 24.5f * u); lineTo(28 * u, 35.5f * u); lineTo(37.5f * u, 30 * u); close() }, Color.White)
        }
    }
}

@Composable
fun Logo(size: Int = 20) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mark((size * 1.7f).dp)
        Spacer(Modifier.width((size * 0.6f).dp))
        Text(
            buildAnnotatedString { append("StreamHub "); withStyle(SpanStyle(color = Red)) { append("IPTV") } },
            fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = size.sp, letterSpacing = (-0.02 * size).sp, maxLines = 1,
        )
    }
}

/** Abertura curta: a logo cresce e o nome aparece. */
@Composable
fun Splash(onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, spring(0.55f, 260f)); delay(420); onDone() }
    Box(Modifier.fillMaxSize().background(Base), contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { val k = 0.7f + 0.3f * t.value; scaleX = k; scaleY = k; alpha = t.value.coerceIn(0f, 1f) }) { Logo(36) }
    }
}
