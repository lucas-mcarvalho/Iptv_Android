package com.streamhub.iptv.core.ui

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.streamhub.iptv.core.catalog.ChannelLogos

/** Fundo do logo: o que dá contraste com as cores dele. */
internal object LogoPlate {
    const val LIGHT = 0xFFEEF1F4.toInt()
    const val DARK = 0xFF14202A.toInt()

    /** `pixels`: amostra do logo, em ARGB, começando por um canto. Logo sem transparência: a cor da própria borda, sem emenda. */
    fun of(pixels: IntArray, lightTheme: Boolean): Int {
        var seen = 0; var dark = 0; var light = 0
        for (p in pixels) {
            if (p ushr 24 < 128) continue
            seen++
            val y = 0.299f * (p shr 16 and 255) + 0.587f * (p shr 8 and 255) + 0.114f * (p and 255)
            if (y < 70) dark++ else if (y > 200) light++
        }
        return when {
            pixels.isNotEmpty() && seen == pixels.size -> pixels[0]
            dark > seen / 4 && dark >= light -> LIGHT
            light > seen / 4 -> DARK
            else -> if (lightTheme) LIGHT else DARK
        }
    }
}

private const val SAMPLE = 24

private fun plateOf(d: Drawable, lightTheme: Boolean): Color {
    val b = (d as? BitmapDrawable)?.bitmap ?: return Color(LogoPlate.DARK)
    val pixels = IntArray(SAMPLE * SAMPLE) { i -> b.getPixel((i % SAMPLE) * (b.width - 1) / (SAMPLE - 1), (i / SAMPLE) * (b.height - 1) / (SAMPLE - 1)) }
    return Color(LogoPlate.of(pixels, lightTheme))
}

/** O logo do canal: o da lista, o do acervo de canais conhecidos ou, sem nenhum dos dois, o nome. */
@Composable
fun ChannelLogo(name: String, logo: String?, modifier: Modifier = Modifier, inset: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 27.dp)) {
    val urls = remember(name, logo) { listOfNotNull(logo?.ifBlank { null }, ChannelLogos.of(name)).distinct() }
    val lightTheme = Style.tones.light
    var i by remember(urls) { mutableIntStateOf(0) }
    var plate by remember(urls, lightTheme) { mutableStateOf<Color?>(null) }
    Box(modifier.background(plate ?: Surface2), contentAlignment = Alignment.Center) {
        if (plate == null) H(name, 17, Modifier.padding(horizontal = 12.dp), maxLines = 2)
        urls.getOrNull(i)?.let { url ->
            AsyncImage(
                // as cores do logo são lidas para escolher o fundo: não pode ser bitmap de hardware
                ImageRequest.Builder(LocalContext.current).data(url).allowHardware(false).build(), name, Modifier.fillMaxSize().padding(inset),
                contentScale = ContentScale.Fit, onSuccess = { plate = plateOf(it.result.drawable, lightTheme) }, onError = { i++ },
            )
        }
    }
}

/** Imagem do programa; sem ela, o logo do canal. */
@Composable
fun ProgrammeArt(name: String, logo: String?, image: String?, modifier: Modifier = Modifier) {
    Box(modifier) {
        ChannelLogo(name, logo, Modifier.fillMaxSize())
        if (image != null) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** Fundo do destaque de um filme ou série; sem imagem, a ilustração do gênero. */
@Composable
fun SceneArt(genre: String, image: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(Surface1)) {
        Image(painterResource(look(genre).art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (image != null) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
