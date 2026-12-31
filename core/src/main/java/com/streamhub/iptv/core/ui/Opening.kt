package com.streamhub.iptv.core.ui

import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow

/** Os tempos da abertura, em ms. */
internal object OpeningTime {
    /** o contorno da TV se desenha */
    const val DRAW = 300f
    /** a tela liga: um risco de luz que se abre */
    const val ON = 240f
    /** sintoniza: o chiado dá lugar ao play */
    const val TUNE = 640f
    /** a câmera entra pela tela da TV */
    const val GROW = 1050f
    const val END = 1550f

    /** Quanto de um trecho já passou, de 0 a 1. */
    fun part(t: Float, from: Float, length: Float) = ((t - from) / length).coerceIn(0f, 1f)
    fun smooth(x: Float) = x * x * (3 - 2 * x)
    /** Chega passando um pouco do ponto e volta. */
    fun back(x: Float) = 1 + 2.4f * (x - 1).pow(3) + 1.4f * (x - 1).pow(2)
}

private val SCREEN = Color(0xFF0B1116)

/**
 * A abertura do app: a TV da logo se desenha, liga, chia procurando sinal, sintoniza o play e a câmera entra pela tela
 * dela até o Início, que é montado por baixo desde o primeiro quadro.
 */
@Composable
fun Opening(onDone: () -> Unit) {
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        // sem animações no aparelho: a logo parada, por um instante
        val end = if (still) 500f else OpeningTime.END
        var last = 0L
        while (t < end) withFrameNanos { now ->
            // um quadro perdido na carga atrasa a abertura, em vez de cortar um pedaço dela
            if (last != 0L) t += ((now - last) / 1e6f).coerceAtMost(40f)
            last = now
        }
        onDone()
    }
    val hole = remember { Path() }
    val play = remember { Path() }
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .drawBehind { tv(if (still) OpeningTime.GROW - 1 else t, hole, play) },
        contentAlignment = Alignment.Center,
    ) {
        val mark = min(maxWidth, maxHeight) * MARK
        Box(
            Modifier.offset(y = mark * 0.78f).graphicsLayer {
                val a = if (still) 1f else OpeningTime.part(t, 420f, 300f)
                alpha = a * (1 - OpeningTime.part(t, OpeningTime.GROW, 140f).let { if (still) 0f else it })
                translationY = (1 - OpeningTime.smooth(a)) * 18.dp.toPx()
            },
        ) {
            Text(buildAnnotatedString { append("StreamHub "); withStyle(SpanStyle(color = Red)) { append("IPTV") } }, color = Fg, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.6).sp)
        }
    }
}

/** Lado da logo em relação ao menor lado da tela. */
private const val MARK = 0.32f

/** Um quadro. A logo é desenhada numa grade de 64 × 64, com o zoom centrado na tela da TV. */
private fun DrawScope.tv(t: Float, hole: Path, play: Path) {
    val u0 = size.minDimension * MARK / 64
    val grow = OpeningTime.part(t, OpeningTime.GROW, OpeningTime.END - OpeningTime.GROW)
    val g = OpeningTime.smooth(grow)
    // o zoom multiplica: assim a aproximação parece ter velocidade constante, e não uma arrancada no fim
    val zoom = (max(size.width / (33.5f * u0), size.height / (21.5f * u0)) * 1.12f).pow(g)
    val u = u0 * zoom * (0.82f + 0.18f * OpeningTime.back(OpeningTime.part(t, 0f, 260f)))
    val from = Offset(center.x, center.y - u0 * 10)
    val focus = Offset(from.x + (center.x - from.x) * g, from.y + (center.y - from.y) * g)
    fun at(x: Float, y: Float) = Offset(focus.x + (x - 32) * u, focus.y + (y - 30) * u)
    val glass = Rect(at(15.25f, 19.25f), at(48.75f, 40.75f))
    hole.rewind(); hole.addRoundRect(RoundRect(glass, CornerRadius(2.4f * u * (1 - g))))

    if (grow == 0f) drawRect(Base) // inteiro por baixo: a emenda do recorte não deixa ver o Início antes da hora
    clipPath(hole, ClipOp.Difference) {
        drawRect(Base)
        val fade = (g * 1.5f).coerceAtMost(1f)
        val a = at(0f, 0f); val b = at(64f, 64f)
        drawRoundRect(
            Brush.linearGradient(listOf(lerp(Color(0xFFF01823), Base, fade), lerp(Color(0xFFBE060F), Base, fade)), a, b), a, Size(b.x - a.x, b.y - a.y), CornerRadius(16 * u),
            alpha = OpeningTime.part(t, 0f, 90f),
        )
        val drawn = OpeningTime.smooth(OpeningTime.part(t, 40f, OpeningTime.DRAW))
        if (drawn > 0 && fade < 1) {
            val c = at(13f, 17f); val s = Size(38 * u, 26 * u)
            val length = 2 * (s.width + s.height) - (8 - 2 * PI.toFloat()) * 4.5f * u
            drawRoundRect(Color.White, c, s, CornerRadius(4.5f * u), Stroke(4.5f * u, pathEffect = if (drawn < 1) PathEffect.dashPathEffect(floatArrayOf(length * drawn, length)) else null), alpha = 1 - fade)
            val foot = OpeningTime.smooth(OpeningTime.part(t, OpeningTime.DRAW - 60, 140f)) * 6
            if (foot > 0) drawLine(Color.White, at(32 - foot, 49f), at(32 + foot, 49f), 4.5f * u, StrokeCap.Round, alpha = 1 - fade)
        }
    }

    val veil = 1 - OpeningTime.part(t, OpeningTime.GROW + 40, 200f)
    if (veil <= 0f) return
    clipPath(hole) {
        drawRect(SCREEN, glass.topLeft - Offset(2f, 2f), Size(glass.width + 4, glass.height + 4), veil)
        // liga: o risco cresce para os lados e depois se abre
        val wide = OpeningTime.smooth(OpeningTime.part(t, OpeningTime.ON, 90f))
        val open = OpeningTime.smooth(OpeningTime.part(t, OpeningTime.ON + 90, 110f))
        val tuned = OpeningTime.part(t, OpeningTime.TUNE, 160f)
        if (wide > 0f && tuned < 1f) {
            val w = glass.width * wide; val h = max(1.1f * u, glass.height * open)
            val top = Offset(glass.center.x - w / 2, glass.center.y - h / 2)
            if (open < 1f) drawRect(Color.White, top, Size(w, h), alpha = 1 - open * 0.75f)
            if (open > 0f) snow(glass, h, (t / 45).toInt(), open * (1 - tuned))
        }
        val lit = OpeningTime.part(t, OpeningTime.TUNE + 30, 220f)
        if (lit > 0f) {
            val k = OpeningTime.back(lit) * (1 + g)
            // enquanto pega o sinal, a imagem treme para os lados
            val shake = (1 - lit) * (if ((t / 45).toInt() % 2 == 0) 2.2f else -2.2f)
            fun p(x: Float, y: Float) = at(31.2f + shake + (x - 31.2f) * k, 30 + (y - 30) * k)
            play.rewind()
            p(28f, 24.5f).let { play.moveTo(it.x, it.y) }; p(28f, 35.5f).let { play.lineTo(it.x, it.y) }; p(37.5f, 30f).let { play.lineTo(it.x, it.y) }
            play.close()
            drawPath(play, Color.White, (lit * 2).coerceAtMost(1f) * veil)
        }
    }
}

/** O chiado: quadrados de cinza que mudam a cada {@code frame}. */
private fun DrawScope.snow(glass: Rect, height: Float, frame: Int, alpha: Float) {
    val cols = 20; val rows = 13
    val w = glass.width / cols; val h = height / rows
    val top = glass.center.y - height / 2
    for (y in 0 until rows) for (x in 0 until cols) {
        var n = x * 374761393 + y * 668265263 + frame * 1274126177
        n = (n xor (n ushr 13)) * 1103515245
        val v = ((n ushr 16) and 0xFF) / 255f
        if (v > 0.32f) drawRect(Color.White, Offset(glass.left + x * w, top + y * h), Size(w + 0.5f, h + 0.5f), alpha = (v * v * 0.8f * alpha).coerceIn(0f, 1f))
    }
}
