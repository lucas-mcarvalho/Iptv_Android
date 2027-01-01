package com.streamhub.iptv.core.player

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.streamhub.iptv.core.data.Repository
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * O canal tocando em tamanho pequeno. Só começa quando o foco para nele, para não abrir um canal atrás do outro, e para
 * quando a tela sai da frente: muitas listas aceitam uma conexão só, e o player em tela cheia precisa dela.
 * Enquanto não há imagem (ou se o canal não abre), fica transparente.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun LivePreview(url: String, repo: Repository, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val formats = remember { LiveFormats(context.getSharedPreferences("live_formats", Context.MODE_PRIVATE)) }
    var visible by remember { mutableStateOf(false) }
    var ratio by remember { mutableFloatStateOf(16 / 9f) }
    var resumed by remember { mutableStateOf(false) }
    val player = remember {
        val http = repo.http.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
        val source = ResolvingDataSource.Factory(OkHttpDataSource.Factory(http)) { spec ->
            if (spec.uri.scheme == "stalker") spec.withUri(Uri.parse(repo.resolveStalker(spec.uri.toString()))) else spec
        }
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(source)).build()
    }
    fun open(hls: Boolean) {
        val m3u8 = if (hls) hlsUrl(url) else null
        player.setMediaItem(MediaItem.Builder().setUri(m3u8 ?: url).apply { if (m3u8 != null) setMimeType(MimeTypes.APPLICATION_M3U8) }.build())
        player.prepare()
        player.play()
    }
    DisposableEffect(url) {
        var switched = false
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { visible = true }
            override fun onVideoSizeChanged(size: VideoSize) { if (size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height }
            override fun onPlayerError(error: PlaybackException) {
                visible = false
                // uma tentativa no outro formato do mesmo canal
                if (!switched && hlsUrl(url) != null) { switched = true; open(!formats.hlsFirst(url)) }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(url, resumed) {
        visible = false
        player.stop()
        player.clearMediaItems()
        if (!resumed) return@LaunchedEffect
        delay(700)
        open(formats.hlsFirst(url))
    }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false; player.stop() }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView({ TextureView(it).also(player::setVideoTextureView) }, Modifier.aspectRatio(ratio).alpha(if (visible) 1f else 0f))
    }
}
