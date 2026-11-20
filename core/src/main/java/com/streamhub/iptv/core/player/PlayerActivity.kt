package com.streamhub.iptv.core.player

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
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
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.lifecycle.lifecycleScope
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Episode
import com.streamhub.iptv.core.data.Graph
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import com.streamhub.iptv.core.data.versionLabel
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

    // escolha de qualidade / áudio / legenda
    private lateinit var menuBar: LinearLayout
    private lateinit var qualityBtn: TextView
    private lateinit var audioBtn: TextView
    private lateinit var subBtn: TextView
    private var versions: List<Item> = emptyList()
    private var audioCount = 0
    private var textCount = 0
    private var controllerVisible = false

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
        // portais Stalker entregam um `stalker://…`; aqui resolvemos para o endereço real (create_link) ao carregar
        val dataSource = ResolvingDataSource.Factory(OkHttpDataSource.Factory(repo.http)) { spec ->
            if (spec.uri.scheme == "stalker") spec.withUri(Uri.parse(repo.resolveStalker(spec.uri.toString()))) else spec
        }
        val p = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSource))
            .setTrackSelector(selector)
            .build()
        player = p
        p.setMediaItems(req.queue.map { media(it.url, it.title) }, index, req.startMs)
        p.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                audioCount = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.sumOf { it.length }
                textCount = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.sumOf { it.length }
                updateMenuButtons()
            }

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
            setShowSubtitleButton(false)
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

        qualityBtn = menuButton("Qualidade") { showQualityMenu(it) }
        audioBtn = menuButton("Áudio") { showAudioMenu(it) }
        subBtn = menuButton("Legendas") { showSubtitleMenu(it) }
        menuBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(20), dp(24), dp(16))
            addView(qualityBtn)
            addView(audioBtn)
            addView(subBtn)
        }
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
            header.visibility = v
            controllerVisible = v == View.VISIBLE
            updateMenuButtons()
        })
        setContentView(FrameLayout(this).apply {
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(header, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
            addView(menuBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        })
        showTitles()
        handler.post(tick)

        // carrega as versões do mesmo título (4K, 1080p, Legendado…) para o botão de qualidade
        if (req.item.kind != Kind.LIVE) lifecycleScope.launch {
            versions = repo.versions(req.item)
            updateMenuButtons()
        }
    }

    /** Botão em forma de pílula na barra superior (foco pelo controle remoto, toque no celular). */
    private fun menuButton(label: String, onClick: (View) -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(dp(18), dp(9), dp(18), dp(9))
        isFocusable = true
        isClickable = true
        visibility = View.GONE
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(0xCC1C1C1E.toInt())
            setStroke(dp(1), 0x33FFFFFF)
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginStart = dp(8)
        layoutParams = lp
        setOnClickListener { onClick(it) }
    }

    private fun updateMenuButtons() {
        if (!::menuBar.isInitialized) return
        qualityBtn.visibility = if (controllerVisible && versions.size > 1) View.VISIBLE else View.GONE
        audioBtn.visibility = if (controllerVisible && audioCount > 1) View.VISIBLE else View.GONE
        subBtn.visibility = if (controllerVisible && textCount > 0) View.VISIBLE else View.GONE
    }

    private fun showQualityMenu(anchor: View) {
        if (versions.size <= 1) return
        val menu = PopupMenu(this, anchor)
        val currentUrl = req.queue.getOrNull(index)?.url
        versions.forEachIndexed { i, v ->
            val current = if (req.item.kind == Kind.SERIES) v.key == req.item.key else (v.url ?: v.key) == currentUrl
            menu.menu.add(0, i, i, v.versionLabel + if (current) "  ✓" else "")
        }
        menu.setOnMenuItemClickListener { switchVersion(versions[it.itemId]); true }
        menu.show()
    }

    private fun showAudioMenu(anchor: View) {
        val p = player ?: return
        val menu = PopupMenu(this, anchor)
        val actions = mutableListOf<() -> Unit>()
        p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEach { g ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val label = listOfNotNull(lang(f.language) ?: f.label, codec(f.sampleMimeType)).joinToString(" · ")
                    .ifEmpty { "Faixa ${actions.size + 1}" }
                menu.menu.add(0, actions.size, actions.size, label + if (g.isTrackSelected(i)) "  ✓" else "")
                val group = g.mediaTrackGroup
                actions += { setOverride(group, i) }
            }
        }
        menu.setOnMenuItemClickListener { actions[it.itemId](); true }
        menu.show()
    }

    private fun showSubtitleMenu(anchor: View) {
        val p = player ?: return
        val menu = PopupMenu(this, anchor)
        val disabled = p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        menu.menu.add(0, -1, 0, "Desativar" + if (disabled) "  ✓" else "")
        val actions = mutableMapOf<Int, () -> Unit>()
        p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { g ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val id = actions.size
                val label = lang(f.language) ?: f.label ?: "Legenda ${id + 1}"
                menu.menu.add(0, id, id + 1, label + if (!disabled && g.isTrackSelected(i)) "  ✓" else "")
                val group = g.mediaTrackGroup
                actions[id] = { enableText(group, i) }
            }
        }
        menu.setOnMenuItemClickListener {
            if (it.itemId == -1) {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            } else {
                actions[it.itemId]?.invoke()
            }
            true
        }
        menu.show()
    }

    private fun setOverride(group: TrackGroup, trackIndex: Int) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            .build()
    }

    private fun enableText(group: TrackGroup, trackIndex: Int) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            .build()
    }

    /** Troca a versão (qualidade) mantendo a posição; em séries carrega o mesmo episódio da outra versão. */
    private fun switchVersion(target: Item) {
        val p = player ?: return
        val pos = p.currentPosition
        if (target.kind == Kind.SERIES) {
            val cur = req.queue.getOrNull(index)
            lifecycleScope.launch {
                val eps = repo.episodes(target.key)
                if (eps.isEmpty()) return@launch
                val i = eps.indexOfFirst { it.season == cur?.season && it.episode == cur?.episode }
                    .let { if (it >= 0) it else index.coerceIn(0, eps.size - 1) }
                req = req.copy(item = target, queue = eps)
                index = i
                p.setMediaItems(req.queue.map { media(it.url, it.title) }, i, pos)
                p.prepare(); p.playWhenReady = true
                showTitles()
                Toast.makeText(this@PlayerActivity, target.versionLabel, Toast.LENGTH_SHORT).show()
            }
        } else {
            val url = target.url ?: target.key
            req = req.copy(item = target, queue = listOf(Episode(target.name, url, 0, 0)))
            index = 0
            p.setMediaItems(req.queue.map { media(it.url, it.title) }, 0, pos)
            p.prepare(); p.playWhenReady = true
            showTitles()
            Toast.makeText(this, target.versionLabel, Toast.LENGTH_SHORT).show()
        }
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
