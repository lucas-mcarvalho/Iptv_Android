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
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.media3.ui.SubtitleView
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.ui.Banner
import com.streamhub.iptv.core.ui.FocusMemory
import com.streamhub.iptv.core.ui.IptvTheme
import com.streamhub.iptv.core.ui.LocalFocusMemory
import com.streamhub.iptv.core.ui.LocalTv
import com.streamhub.iptv.core.ui.Style
import com.streamhub.iptv.core.ui.item
import com.streamhub.iptv.core.ui.look
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import androidx.lifecycle.lifecycleScope
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Episode
import com.streamhub.iptv.core.data.Graph
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import com.streamhub.iptv.core.data.versionLabel
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** O que tocar: um filme (fila de um item), os episódios de uma série ou os canais de um grupo. */
data class PlayRequest(val item: Item, val queue: List<Episode>, val index: Int, val startMs: Long, val live: List<LiveChannel>? = null)

/** A fila vai em memória (listas de episódios/canais não cabem bem num Intent). */
object PlayQueue {
    @Volatile var request: PlayRequest? = null
}

/** `live`: os canais da fila, na mesma ordem, com número e programação. */
fun Context.play(item: Item, queue: List<Episode>, index: Int = 0, startMs: Long = 0, live: List<LiveChannel>? = null) {
    if (queue.isEmpty()) return
    PlayQueue.request = PlayRequest(item, queue, index.coerceIn(0, queue.size - 1), startMs, live)
    startActivity(Intent(this, PlayerActivity::class.java))
}

/**
 * Player (Media3/ExoPlayer): toca MP4, MKV, TS e HLS com os decodificadores do aparelho, tem botões de faixa de áudio e
 * legenda, passa para o próximo episódio sozinho e guarda onde parou (filmes e séries).
 */
@UnstableApi
class PlayerActivity : ComponentActivity(), PlayerControls {
    private val repo by lazy { Graph.repo(this) }
    private var player: ExoPlayer? = null
    private lateinit var req: PlayRequest
    private val ui = PlayerUi()
    private val handler = Handler(Looper.getMainLooper())
    private var index = 0
    private var position = 0L
    private var duration = 0L
    private var ticks = 0
    // canais ao vivo: formato em uso (TS da lista ou HLS) e se já trocamos neste canal
    private val formats by lazy { LiveFormats(getSharedPreferences("live_formats", Context.MODE_PRIVATE)) }
    private var usingHls = false
    private var switched = false
    private var stalls = 0
    private val tooSlow = Runnable { if (!started) switchFormat() }
    /** O canal atual já mostrou imagem? Uma queda depois disso é passageira: tenta de novo em vez de desistir. */
    private var started = false
    private var retries = 0

    private var versions: List<Item> = emptyList()
    private var savedKeys: Set<String> = emptySet()
    private var swallow = 0
    private var readyAt = 0L
    private var drops = 0
    private val tv by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    private val hide = Runnable { if (player?.isPlaying == true && !ui.drawer && ui.menu == null) ui.visible = false }
    private val jump = Runnable {
        val n = ui.typed.toIntOrNull()
        ui.typed = ""
        val i = req.live?.indexOfFirst { it.number == n } ?: -1
        if (i >= 0) pick(i) else if (n != null) Toast.makeText(this, "Não há canal $n", Toast.LENGTH_SHORT).show()
    }

    private val tick = object : Runnable {
        override fun run() {
            capture()
            player?.let { p -> if (req.item.kind != Kind.LIVE) { ui.position = p.currentPosition; ui.duration = p.duration.coerceAtLeast(0) } }
            if (++ticks % 15 == 0) save(index, position, duration)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        req = PlayQueue.request ?: run { finish(); return }
        index = req.index
        // no celular o vídeo abre deitado (a TV já é horizontal)
        if (!tv) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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
        val live = req.item.kind == Kind.LIVE
        // ao vivo: um servidor morto deve ser percebido logo, não em um minuto (as conexões abertas são as mesmas do app)
        val http = if (!live) repo.http else repo.http.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
        val dataSource = ResolvingDataSource.Factory(OkHttpDataSource.Factory(http)) { spec ->
            if (spec.uri.scheme == "stalker") spec.withUri(Uri.parse(repo.resolveStalker(spec.uri.toString()))) else spec
        }
        val p = ExoPlayer.Builder(this, Renderers(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSource).apply {
                if (live) setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy() {
                    // canal que não abre: uma nova tentativa e já passa para o outro formato
                    override fun getMinimumLoadableRetryCount(dataType: Int) = if (dataType == C.DATA_TYPE_MANIFEST && !started) 1 else super.getMinimumLoadableRetryCount(dataType)
                })
            })
            .setTrackSelector(selector)
            .apply {
                // ao vivo: começa com 1 s de vídeo pronto (o padrão espera 2,5 s) e volta com 3 s depois de uma travada
                if (live) setLoadControl(DefaultLoadControl.Builder()
                    .setBufferDurationsMs(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS, 1000, 3000)
                    .build())
            }
            .build()
        player = p
        p.setMediaItems(req.queue.map { media(it.url, it.title) }, index, if (live) C.TIME_UNSET else req.startMs)
        p.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                ui.audios = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.sumOf { it.length }
                ui.texts = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.sumOf { it.length }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (live && reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) return // só trocou o formato do canal
                // o anterior terminou sozinho (conta como visto) ou o usuário pulou (guarda onde estava)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) save(index, duration, duration)
                else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) save(index, position, duration)
                index = p.currentMediaItemIndex
                position = 0
                duration = 0
                watchChannel()
                showTitles()
                touch()
            }

            override fun onPlaybackStateChanged(state: Int) {
                ui.buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) { ui.error = null; readyAt = SystemClock.elapsedRealtime() }
                if (state == Player.STATE_READY && !started) {
                    started = true
                    handler.removeCallbacks(tooSlow)
                    learnFormat()
                } else if (state == Player.STATE_BUFFERING && started && live && !usingHls && ++stalls >= 3) switchFormat()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                showTitles()
                if (isPlaying) touch() else if (!p.playWhenReady) ui.visible = true
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (live && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) reconnect() else ui.playing = playWhenReady
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) = showTitles()

            override fun onPlayerError(error: PlaybackException) {
                if (live && started && retries < 3) { // tocava e caiu (ou ficou para trás): volta para o ao vivo
                    retries++
                    p.seekToDefaultPosition()
                    p.prepare()
                    return
                }
                if (switchFormat()) return
                ui.error = message(error)
                ui.buffering = false
                ui.visible = true
            }
        })
        if (live) p.pauseAtEndOfMediaItems = true
        p.prepare()
        p.playWhenReady = true
        watchChannel()

        Style.load(this)
        ui.live = req.live
        ui.many = req.queue.size > 1
        ui.playing = true
        val view = PlayerView(this).apply {
            player = p
            useController = false
            keepScreenOn = true
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setBackgroundColor(Color.BLACK)
            subtitleView?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * when (Style.subtitles) { "p" -> 0.8f; "g" -> 1.35f; else -> 1f })
        }
        // vídeo numa camada nativa, com os controles em Compose por cima
        val controls = ComposeView(this)
        setContentView(FrameLayout(this).apply { addView(view, MATCH_PARENT, MATCH_PARENT); addView(controls, MATCH_PARENT, MATCH_PARENT) })
        controls.setContent {
            CompositionLocalProvider(LocalTv provides tv, LocalFocusMemory provides remember { FocusMemory() }) {
                IptvTheme {
                    // com os controles na tela, a legenda sobe
                    LaunchedEffect(ui.visible) { view.subtitleView?.setBottomPaddingFraction(if (ui.visible) 0.34f else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION) }
                    Box(Modifier.fillMaxSize()) {
                        PlayerOverlay(ui, live, this@PlayerActivity)
                        Banner(repo, Modifier.align(Alignment.TopCenter))
                    }
                }
            }
        }
        lifecycleScope.launch { repo.saved.collect { l -> savedKeys = l.mapTo(HashSet()) { it.key }; showSaved() } }
        showTitles()
        handler.post(tick)

        // carrega as versões do mesmo título (4K, 1080p, Legendado…) para o botão de qualidade
        if (req.item.kind != Kind.LIVE) lifecycleScope.launch {
            versions = repo.versions(req.item)
            ui.versions = versions.size
        }
    }

    /** O servidor encerrou a transmissão: abre o mesmo canal de novo (sem isto a fila passaria sozinha para o próximo). */
    private fun reconnect() {
        if (SystemClock.elapsedRealtime() - readyAt > 20_000) drops = 0
        if (++drops > 5) {
            ui.error = "O canal encerrou a transmissão"
            ui.playing = false
            ui.buffering = false
            ui.visible = true
            return
        }
        val at = index
        ui.buffering = true
        handler.postDelayed({ player?.let { if (index == at) { it.seekToDefaultPosition(at); it.prepare(); it.play() } } }, 600)
    }

    // ---------- controles ----------

    override fun toggle() { player?.let { if (ui.error != null) { ui.error = null; watchChannel(); it.prepare(); it.play() } else if (it.playWhenReady) it.pause() else it.play() }; touch() }

    override fun step(d: Int) {
        val p = player ?: return
        val n = req.queue.size
        if (n < 2) return
        if (req.item.kind == Kind.LIVE) pick((index + d + n) % n)
        else if (d > 0) p.seekToNextMediaItem() else p.seekToPreviousMediaItem()
        touch()
    }

    override fun pick(index: Int) {
        val p = player ?: return
        if (index == this.index) return
        ui.error = null
        p.seekToDefaultPosition(index)
        p.prepare() // depois de um erro o player fica parado
        p.play()
        touch()
    }

    override fun seekBy(ms: Long) { player?.let { seekTo(it.currentPosition + ms) } }

    override fun seekTo(ms: Long) {
        val p = player ?: return
        p.seekTo(ms.coerceIn(0, p.duration.coerceAtLeast(0)))
        ui.position = p.currentPosition
        touch()
    }

    /** Mostra os controles e reinicia a contagem para escondê-los. */
    override fun touch() {
        if (!ui.drawer) ui.visible = ui.visible || player?.isPlaying != true || req.item.kind == Kind.LIVE && !started
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, 4500)
    }

    override fun close() = finish()

    override fun toggleSaved() {
        val c = ui.channel
        val item = if (req.item.kind != Kind.LIVE) req.item else c?.let { it.item(it.variants.firstOrNull { v -> v.url in savedKeys }?.url ?: req.queue[index].url) } ?: req.item
        val on = item.key !in savedKeys
        repo.scope.launch { repo.toggleSave(item, on) }
        touch()
    }

    private fun showSaved() { ui.saved = ui.channel?.let { c -> c.variants.any { it.url in savedKeys } } ?: (req.item.key in savedKeys) }

    override fun openQuality() {
        val url = req.queue.getOrNull(index)?.url
        val c = ui.channel
        val options = if (c != null) c.variants.map { v -> Option(v.label, v.url == url) { switchVariant(v.url) } }
        else versions.map { v -> Option(v.versionLabel, if (req.item.kind == Kind.SERIES) v.key == req.item.key else (v.url ?: v.key) == url) { switchVersion(v) } }
        ui.menu = Menu("Qualidade", options)
    }

    /** Outra versão do mesmo canal ("Full HD", "HD"…). */
    private fun switchVariant(url: String) {
        val p = player ?: return
        val ep = req.queue[index].copy(url = url)
        req = req.copy(queue = req.queue.toMutableList().also { it[index] = ep })
        ui.error = null
        p.replaceMediaItem(index, media(ep.url, ep.title))
        watchChannel()
        p.prepare(); p.play()
    }

    override fun openAudio() {
        val p = player ?: return
        val options = mutableListOf<Option>()
        p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEach { g ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val label = listOfNotNull(lang(f.language) ?: f.label, codec(f.sampleMimeType)).joinToString(", ").ifEmpty { "Faixa ${options.size + 1}" }
                val group = g.mediaTrackGroup
                options += Option(label, g.isTrackSelected(i)) { setOverride(group, i) }
            }
        }
        ui.menu = Menu("Áudio", options)
    }

    override fun openSubtitles() {
        val p = player ?: return
        val disabled = p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val options = mutableListOf(Option("Desativar", disabled) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        })
        p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { g ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val group = g.mediaTrackGroup
                options += Option(lang(f.language) ?: f.label ?: "Legenda ${options.size}", !disabled && g.isTrackSelected(i)) { enableText(group, i) }
            }
        }
        ui.menu = Menu("Legendas", options)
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

    /** `hls`: em canais ao vivo, tocar pela versão HLS; sem dizer, vale o que funcionou melhor nesse servidor. */
    private fun media(url: String, name: String, hls: Boolean = req.item.kind == Kind.LIVE && formats.hlsFirst(url)): MediaItem {
        val m3u8 = if (hls) hlsUrl(url) else null
        return MediaItem.Builder().setUri(m3u8 ?: url)
            .apply { if (m3u8 != null) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build()).build()
    }

    // ---------- formato dos canais ao vivo ----------
    // O mesmo canal existe em TS contínuo e em HLS. Há servidores que mandam vários segundos de TS de uma vez (abre
    // antes que o HLS) e outros que o entregam no ritmo da transmissão (demora e trava; o HLS abre bem melhor).

    /** Canal novo na tela: zera o acompanhamento e dá 4 s para o TS mostrar imagem. */
    private fun watchChannel() {
        started = false
        switched = false
        retries = 0
        stalls = 0
        handler.removeCallbacks(tooSlow)
        val url = req.queue.getOrNull(index)?.url ?: return
        if (req.item.kind != Kind.LIVE || hlsUrl(url) == null) return
        usingHls = player?.currentMediaItem?.localConfiguration?.uri?.toString() != url
        if (!usingHls) handler.postDelayed(tooSlow, 4000)
    }

    /** Passa o canal atual para o outro formato, uma vez só. `false` se não há outro para tentar. */
    private fun switchFormat(): Boolean {
        val p = player ?: return false
        val ep = req.queue.getOrNull(index) ?: return false
        if (req.item.kind != Kind.LIVE || switched || hlsUrl(ep.url) == null) return false
        handler.removeCallbacks(tooSlow)
        switched = true
        started = false
        usingHls = !usingHls
        p.replaceMediaItem(index, media(ep.url, ep.title, usingHls))
        p.prepare()
        p.play()
        return true
    }

    /** O canal abriu: conta a favor do formato em uso; se a preferência do servidor mudou, os outros canais da fila acompanham. */
    private fun learnFormat() {
        val p = player ?: return
        val url = req.queue.getOrNull(index)?.url ?: return
        if (req.item.kind != Kind.LIVE || hlsUrl(url) == null || (usingHls && !switched)) return
        if (!formats.worked(url, usingHls)) return
        val items = req.queue.map { media(it.url, it.title) }
        if (index + 1 < items.size) p.replaceMediaItems(index + 1, items.size, items.subList(index + 1, items.size))
        if (index > 0) p.replaceMediaItems(0, index, items.subList(0, index))
    }

    /** "1080p, Português, 5.1": o que está tocando agora. */
    private fun quality(): String {
        val p = player ?: return ""
        val v = p.videoSize
        val res = when {
            v.width <= 0 -> null
            v.width >= 3200 || v.height >= 1700 -> "4K"
            v.width >= 1800 || v.height >= 1000 -> "1080p"
            v.width >= 1200 || v.height >= 700 -> "720p"
            else -> "${v.height}p"
        }
        val a = p.audioFormat
        val channels = when (val n = a?.channelCount ?: 0) { 0, -1 -> null; 1 -> "Mono"; 2 -> "Estéreo"; 6 -> "5.1"; 8 -> "7.1"; else -> "$n canais" }
        return listOfNotNull(res, a?.language?.let { lang(it) }, channels).joinToString(", ")
    }

    private fun showTitles() {
        val ep = req.queue.getOrNull(index) ?: return
        ui.index = index
        when (req.item.kind) {
            Kind.SERIES -> { ui.title = ep.title; ui.subtitle = "${req.item.name}, T${ep.season} E${ep.episode}" }
            Kind.LIVE -> { ui.title = ep.title; ui.subtitle = ui.channel?.let { "Canal ${it.number}, ${look(it.genre).label}" } ?: Repository.groupLabel(req.item.group); ui.versions = ui.channel?.variants?.size ?: 0 }
            Kind.MOVIE -> { ui.title = req.item.name; ui.subtitle = listOfNotNull(req.item.year?.toString(), Repository.groupLabel(req.item.group)).joinToString(", ") }
        }
        ui.quality = quality()
        showSaved()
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

    /**
     * Controle remoto. Ao vivo, cima e baixo trocam de canal e os números vão direto a ele; com os controles escondidos, a
     * esquerda abre a lista de canais (ou volta 10 s, em filmes e séries). O resto é navegação normal entre os botões.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP) {
            if (swallow == code) { swallow = 0; return true }
            return super.dispatchKeyEvent(event)
        }
        if (event.action != KeyEvent.ACTION_DOWN || !::req.isInitialized) return super.dispatchKeyEvent(event)
        val used = onKey(code)
        if (used) swallow = code else touch()
        return used || super.dispatchKeyEvent(event)
    }

    private fun onKey(code: Int): Boolean {
        val live = req.item.kind == Kind.LIVE
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        when (code) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> { step(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { step(-1); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { toggle(); ui.visible = true; return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> if (!live) { ui.visible = true; seekBy(-10_000); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (!live) { ui.visible = true; seekBy(10_000); return true }
        }
        if (ui.menu != null) { if (code == KeyEvent.KEYCODE_BACK) { ui.menu = null; return true }; return false }
        if (ui.drawer) { if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_DPAD_RIGHT) { ui.drawer = false; return true }; return false }
        if (live && ui.many) {
            if (code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 && ui.live != null) {
                ui.typed = (ui.typed + (code - KeyEvent.KEYCODE_0)).takeLast(4)
                handler.removeCallbacks(jump)
                handler.postDelayed(jump, 1400)
                return true
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP) { ui.visible = true; step(1); return true }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) { ui.visible = true; step(-1); return true }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && !ui.visible && ui.live != null) { ui.drawer = true; return true }
        }
        if (ui.visible) { if (code == KeyEvent.KEYCODE_BACK && tv && ui.error == null) { ui.visible = false; return true }; return false }
        when {
            ok && !live -> { toggle(); ui.visible = true }
            !live && code == KeyEvent.KEYCODE_DPAD_LEFT -> { ui.visible = true; seekBy(-10_000) }
            !live && code == KeyEvent.KEYCODE_DPAD_RIGHT -> { ui.visible = true; seekBy(10_000) }
            ok || code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT -> ui.visible = true
            else -> return false
        }
        touch()
        return true
    }

    override fun onStop() {
        super.onStop()
        capture()
        save(index, position, duration)
        handler.removeCallbacks(tick)
        handler.removeCallbacksAndMessages(null)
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
}
