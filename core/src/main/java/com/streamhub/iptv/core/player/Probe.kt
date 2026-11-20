package com.streamhub.iptv.core.player

import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import kotlin.coroutines.resume

/** O que o arquivo tem de fato: resolução, codec de vídeo, faixas de áudio e de legenda. */
data class FileInfo(val resolution: String?, val videoCodec: String?, val audio: List<String>, val subtitles: List<String>)

private fun resolution(w: Int, h: Int) = when {
    w >= 3200 || h >= 1700 -> "4K (2160p)"
    w >= 1800 || h >= 1000 -> "Full HD (1080p)"
    w >= 1200 || h >= 700 -> "HD (720p)"
    else -> "SD (${h}p)"
}

internal fun codec(mime: String?) = when (mime) {
    MimeTypes.VIDEO_H265 -> "HEVC"
    MimeTypes.VIDEO_H264 -> "H.264"
    MimeTypes.VIDEO_AV1 -> "AV1"
    MimeTypes.VIDEO_VP9 -> "VP9"
    MimeTypes.AUDIO_AC3 -> "Dolby Digital"
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus"
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
    MimeTypes.AUDIO_AAC -> "AAC"
    else -> mime?.substringAfter('/')?.uppercase()
}

internal fun lang(l: String?) = when (l?.lowercase()?.take(2)) {
    null, "", "un" -> null
    "pt" -> "Português"
    "en" -> "Inglês"
    "es" -> "Espanhol"
    "ja" -> "Japonês"
    "ko" -> "Coreano"
    "fr" -> "Francês"
    "it" -> "Italiano"
    "de" -> "Alemão"
    "tr" -> "Turco"
    else -> l
}

/** Lê só o cabeçalho do vídeo (sem tocar). `null` se não der para ler (formato desconhecido ou fora do ar). */
@UnstableApi
suspend fun probe(context: Context, http: OkHttpClient, url: String): FileInfo? {
    // itens de portal Stalker só têm endereço tocável depois do create_link; não dá para ler o cabeçalho antes
    if (url.startsWith("stalker:")) return null
    return suspendCancellableCoroutine { cont ->
    val future = MetadataRetriever.retrieveMetadata(
        DefaultMediaSourceFactory(context).setDataSourceFactory(OkHttpDataSource.Factory(http)),
        MediaItem.fromUri(url),
    )
    future.addListener({
        val info = try {
            val groups = future.get()
            var res: String? = null
            var vc: String? = null
            val audio = mutableListOf<String>()
            val subs = mutableListOf<String>()
            for (i in 0 until groups.length) {
                val g = groups[i]
                for (j in 0 until g.length) {
                    val f = g.getFormat(j)
                    val mime = f.sampleMimeType
                    when {
                        MimeTypes.isVideo(mime) && f.width > 0 && res == null -> { res = resolution(f.width, f.height); vc = codec(mime) }
                        MimeTypes.isAudio(mime) -> audio += listOfNotNull(lang(f.language), codec(mime)).joinToString(" · ")
                        MimeTypes.isText(mime) -> subs += lang(f.language) ?: f.label ?: "Legenda"
                    }
                }
            }
            FileInfo(res, vc, audio, subs)
        } catch (e: Exception) {
            null
        }
        if (cont.isActive) cont.resume(info)
    }, { it.run() })
        cont.invokeOnCancellation { future.cancel(true) }
    }
}
