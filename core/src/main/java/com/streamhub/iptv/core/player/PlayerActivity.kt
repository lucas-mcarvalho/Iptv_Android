package com.streamhub.iptv.core.player

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Episode
import com.streamhub.iptv.core.data.Graph
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import kotlinx.coroutines.launch

/** O que tocar: um filme (fila de um item), os episódios de uma série ou os canais de um grupo. */
data class PlayRequest(val item: Item, val queue: List<Episode>, val index: Int, val startMs: Long)

/** A fila vai em memória (listas de episódios/canais não cabem bem num Intent). */
object PlayQueue {
    @Volatile var request: PlayRequest? = null
}

fun Context.play(item: Item, queue: List<Episode>, index: Int = 0, startMs: Long = 0) {
    if (queue.isEmpty()) return
    PlayQueue.request = PlayRequest(item, queue, index.coerceIn(0, queue.size - 1), startMs)
    startActivity(Intent(this, PlayerActivity::class.java))
}

/**
 * Player (Media3/ExoPlayer): toca MP4, MKV, TS e HLS com os decodificadores do aparelho, tem botões de faixa de áudio e
 * legenda, passa para o próximo episódio sozinho e guarda onde parou (filmes e séries).
 */
@UnstableApi
class PlayerActivity : ComponentActivity() {
    private val repo by lazy { Graph.repo(this) }
    private var player: ExoPlayer? = null
    private lateinit var req: PlayRequest
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var index = 0
    private var position = 0L
    private var duration = 0L
    private var ticks = 0
    private val triedHls = mutableSetOf<Int>()

    private val tick = object : Runnable {
        override fun run() {
            capture()
            if (++ticks % 15 == 0) save(index, position, duration)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        req = PlayQueue.request ?: run { finish(); return }
        index = req.index
        // no celular o vídeo abre deitado (a TV já é horizontal)
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val selector = DefaultTrackSelector(this).apply {
            setParameters(buildUponParameters().setPreferredAudioLanguages("pt", "por"))
        }
        val p = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(OkHttpDataSource.Factory(repo.http)))
            .setTrackSelector(selector)
            .build()
        player = p
        p.setMediaItems(req.queue.map { media(it.url, it.title) }, index, req.startMs)
        p.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // o anterior terminou sozinho (conta como visto) ou o usuário pulou (guarda onde estava)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) save(index, duration, duration)
                else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) save(index, position, duration)
                index = p.currentMediaItemIndex
                position = 0
                duration = 0
                showTitles()
            }

            override fun onPlayerError(error: PlaybackException) {
                val url = req.queue[index].url
                // canal Xtream sem extensão: alguns servidores só entregam a versão HLS
                if (req.item.kind == Kind.LIVE && index !in triedHls && !url.substringAfterLast('/').contains('.')) {
                    triedHls += index
                    p.replaceMediaItem(index, media("$url.m3u8", req.queue[index].title))
                    p.prepare()
                    p.play()
                    return
                }
                Toast.makeText(this@PlayerActivity, message(error), Toast.LENGTH_LONG).show()
            }
        })
        p.prepare()
        p.playWhenReady = true

        val view = PlayerView(this).apply {
            player = p
            setShowSubtitleButton(true)
            setShowNextButton(req.queue.size > 1)
            setShowPreviousButton(req.queue.size > 1)
            setShowFastForwardButton(req.item.kind != Kind.LIVE)
            setShowRewindButton(req.item.kind != Kind.LIVE)
            controllerShowTimeoutMs = 4000
            keepScreenOn = true
            setBackgroundColor(Color.BLACK)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(20), dp(32), dp(40))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC000000.toInt(), 0x00000000),
            )
        }
        title = TextView(this).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); paint.isFakeBoldText = true }
        subtitle = TextView(this).apply { setTextColor(0xFFBBBBBB.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
        header.addView(title)
        header.addView(subtitle)
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> header.visibility = v })
        setContentView(FrameLayout(this).apply {
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(header, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        })
        showTitles()
        handler.post(tick)
    }

    private fun media(url: String, name: String) =
        MediaItem.Builder().setUri(url).setMediaMetadata(MediaMetadata.Builder().setTitle(name).build()).build()

    private fun showTitles() {
        val ep = req.queue.getOrNull(index) ?: return
        when (req.item.kind) {
            Kind.SERIES -> { title.text = ep.title; subtitle.text = "${req.item.name} · T${ep.season} E${ep.episode}" }
            Kind.LIVE -> { title.text = ep.title; subtitle.text = Repository.groupLabel(req.item.group) }
            Kind.MOVIE -> { title.text = req.item.name; subtitle.text = listOfNotNull(req.item.year?.toString(), Repository.groupLabel(req.item.group)).joinToString(" · ") }
        }
    }

    private fun capture() {
        val p = player ?: return
        if (p.currentMediaItemIndex != index) return
        val d = p.duration
        if (d != C.TIME_UNSET && d > 0 && !p.isCurrentMediaItemLive) {
            position = p.currentPosition
            duration = d
        }
    }

    private fun save(at: Int, pos: Long, dur: Long) {
        if (req.item.kind == Kind.LIVE || dur <= 0 || pos <= 0) return
        val ep = req.queue.getOrNull(at) ?: return
        val item = req.item
        repo.scope.launch { repo.saveProgress(item, if (item.kind == Kind.SERIES) ep else null, pos, dur) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val p = player
        if (p != null && event.action == KeyEvent.ACTION_DOWN && req.queue.size > 1) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP -> { p.seekToNextMediaItem(); return true }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> { p.seekToPreviousMediaItem(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        capture()
        save(index, position, duration)
        handler.removeCallbacks(tick)
        player?.release()
        player = null
        finish()
    }

    private fun message(e: PlaybackException) = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Este vídeo saiu do ar ou o servidor recusou."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Sem conexão com o servidor do vídeo."
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "Este aparelho não decodifica o formato deste vídeo."
        else -> "Não foi possível tocar: ${e.errorCodeName}"
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
