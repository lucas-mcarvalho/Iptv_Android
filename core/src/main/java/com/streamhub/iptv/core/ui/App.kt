package com.streamhub.iptv.core.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.core.view.WindowInsetsControllerCompat
import com.streamhub.iptv.core.data.hm
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Graph
import com.streamhub.iptv.core.data.Item
import com.streamhub.iptv.core.data.Repository
import com.streamhub.iptv.core.update.AppUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    SEARCH("Buscar", Icons.Filled.Search),
    HOME("Início", Icons.Filled.Home),
    GUIDE("Guia", Icons.Filled.CalendarMonth),
    LIVE("Canais", Icons.Filled.LiveTv),
    MOVIES("Filmes", Icons.Filled.Movie),
    SERIES("Séries", Icons.Filled.VideoLibrary),
    SAVED("Favoritos", Icons.Filled.Favorite),
    PROFILE("Perfil", Icons.Filled.Person),
}

/** App inteiro. `tv`: trilho lateral e foco para o controle remoto; senão, barra inferior para o celular. */
@Composable
fun IptvApp(tv: Boolean) {
    val context = LocalContext.current
    val repo = remember { Graph.repo(context) }
    val scope = rememberCoroutineScope()
    remember { Style.load(context) }
    val dark = isSystemInDarkTheme()
    SideEffect {
        Style.systemDark = dark || tv
        // barras do sistema na cor do tema, com ícones que apareçam nela
        (context as? Activity)?.window?.let { w ->
            @Suppress("DEPRECATION")
            run { w.statusBarColor = Base.toArgb(); w.navigationBarColor = Nav.toArgb() }
            WindowInsetsControllerCompat(w, w.decorView).apply { isAppearanceLightStatusBars = Style.tones.light; isAppearanceLightNavigationBars = Style.tones.light }
        }
    }
    var details by remember { mutableStateOf<Item?>(null) }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var splash by rememberSaveable { mutableStateOf(true) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    val actions = remember { Actions(context, repo, scope, { details = it }, { t, g -> genre = g; tab = t }) }
    val memory = remember { FocusMemory() }
    LaunchedEffect(Unit) { repo.start() }
    LifecycleResumeEffect(Unit) {
        repo.updater.onResume()
        repo.updater.checkOnStart()
        repo.scope.launch { repo.guide.refresh() }
        onPauseOrDispose { }
    }
    val ready by repo.ready.collectAsState(initial = null)
    val saved by repo.saved.collectAsState(emptyList())
    val savedKeys = remember(saved) { saved.mapTo(HashSet()) { it.key } }

    CompositionLocalProvider(LocalTv provides tv, LocalFocusMemory provides memory) {
        IptvTheme {
            Surface(Modifier.fillMaxSize(), color = Base, contentColor = Fg) {
                // durante a abertura, o OK do controle não aciona nada do Início que está por baixo
                Box(Modifier.fillMaxSize().onPreviewKeyEvent { splash && it.key != Key.Back }) {
                    when (ready) {
                        null -> {}
                        false -> SyncScreen(actions)
                        true -> {
                            val content: @Composable () -> Unit = {
                                when (tab) {
                                    Tab.SEARCH -> SearchScreen(actions, savedKeys)
                                    Tab.HOME -> HomeScreen(actions, savedKeys)
                                    Tab.GUIDE -> GuideScreen(actions)
                                    Tab.LIVE -> ChannelsScreen(actions, savedKeys, genre) { genre = it }
                                    Tab.MOVIES -> BrowseScreen(Kind.MOVIE, actions, savedKeys)
                                    Tab.SERIES -> BrowseScreen(Kind.SERIES, actions, savedKeys)
                                    Tab.SAVED -> SavedScreen(actions, savedKeys)
                                    Tab.PROFILE -> SettingsScreen(actions)
                                }
                            }
                            val go: (Tab) -> Unit = { if (it == Tab.LIVE) genre = null; tab = it }
                            if (tv) TvShell(tab, go, content) else PhoneShell(tab, go, content)
                            BackHandler(details == null && tab != Tab.HOME) { tab = Tab.HOME }
                        }
                    }
                    details?.let { d ->
                        Overlay { DetailsScreen(d, actions, savedKeys) { details = null } }
                        BackHandler { details = null }
                    }
                    if (!splash) UpdateDialog(repo.updater)
                    Banner(repo, Modifier.align(Alignment.TopCenter))
                    if (splash) Opening { splash = false }
                }
            }
        }
    }
}

/** Janela por cima de tudo: o foco não escapa dela e, ao fechar, volta para o card de antes. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Overlay(content: @Composable BoxScope.() -> Unit) {
    val outer = LocalFocusMemory.current
    val back = remember { outer.last }
    DisposableEffect(Unit) { onDispose { runCatching { back?.requestFocus() } } }
    CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup(), content = content)
    }
}

/** Aviso de lembrete: aparece por alguns segundos em qualquer tela. */
@Composable
fun Banner(repo: Repository, modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { repo.reminders.due.collect { text = it; on = true; delay(8000); on = false; delay(400) } }
    AnimatedVisibility(on, modifier, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
        Row(Modifier.statusBarsPadding().padding(20.dp).clip(RoundedCornerShape(14.dp)).background(Accent).padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.NotificationsActive, null, Modifier.size(20.dp), tint = OnAccent)
            Text(text, Modifier.padding(start = 12.dp), color = OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

/** "Versão nova pronta": instala quando a pessoa confirma. */
@Composable
private fun UpdateDialog(updater: AppUpdater) {
    val state by updater.state.collectAsState()
    val s = state
    val ready = (s as? AppUpdater.State.Ready)?.takeIf { !it.asked } ?: (s as? AppUpdater.State.NeedsPermission)?.ready ?: (s as? AppUpdater.State.Installing)?.ready ?: return
    val first = remember { FocusRequester() }
    Overlay {
        Box(Modifier.fillMaxSize().background(Nav.copy(alpha = 0.82f)), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(20.dp).widthIn(max = 520.dp).clip(RoundedCornerShape(24.dp)).background(Surface1).padding(28.dp)) {
                Mark(34.dp)
                H("Versão ${ready.release.version} disponível", 26, Modifier.padding(top = 16.dp), maxLines = 2)
                val text = when (s) {
                    is AppUpdater.State.NeedsPermission -> "Para atualizar, permita que o StreamHub IPTV instale apps: abra a configuração, ative a opção e volte."
                    is AppUpdater.State.Installing -> "Instalando… O app fecha sozinho; abra de novo em alguns segundos."
                    else -> ready.release.notes.lines().map { it.trim().trimStart('#', '-', '*', ' ') }.filter { it.isNotEmpty() }.take(6).joinToString("\n").ifEmpty { "Já foi baixada. A instalação leva alguns segundos e mantém suas listas e favoritos." }
                }
                Text(text, Modifier.padding(top = 10.dp, bottom = 22.dp), color = Muted, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 9, overflow = TextOverflow.Ellipsis)
                if (s !is AppUpdater.State.Installing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (s is AppUpdater.State.NeedsPermission) PillButton("Abrir configuração", { updater.openPermission() }, primary = true, focusRequester = first)
                        else PillButton("Atualizar agora", { updater.install() }, primary = true, focusRequester = first)
                        PillButton("Depois", { updater.later() })
                    }
                    InitialFocus(first, true)
                }
            }
        }
        if (s !is AppUpdater.State.Installing) BackHandler { updater.later() }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvShell(tab: Tab, onTab: (Tab) -> Unit, content: @Composable () -> Unit) {
    val requesters = remember { Tab.entries.associateWith { FocusRequester() } }
    var open by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (open) 196.dp else RAIL, label = "rail")
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(start = RAIL)) { content() }
        if (Style.clock && tab != Tab.GUIDE) { // a Guia já mostra a hora e tem uma foto nesse canto
            val now by rememberNow()
            Text(hm(now), Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 32.dp).clip(RoundedCornerShape(8.dp)).background(Base.copy(alpha = 0.55f)).padding(horizontal = 9.dp, vertical = 3.dp), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        Column(
            Modifier.fillMaxHeight().width(width).zIndex(1f).background(Nav)
                // ao entrar no trilho pelo controle, o foco vai para a aba aberta (não para o item mais próximo)
                .onFocusChanged { open = it.hasFocus }
                .focusProperties { enter = { requesters.getValue(tab) } }
                .focusGroup()
                .padding(vertical = 22.dp),
        ) {
            Box(Modifier.padding(start = 21.dp, bottom = 24.dp)) { Mark(30.dp) }
            Tab.entries.forEach { t ->
                if (t == Tab.PROFILE) Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(if (t == tab) Accent else Color.Transparent))
                    FocusBox({ onTab(t) }, Modifier.padding(start = 8.dp, end = 12.dp, top = 2.dp, bottom = 2.dp).fillMaxWidth(), RoundedCornerShape(12.dp), focusRequester = requesters.getValue(t), focusScale = 1f) { focused ->
                        Row(Modifier.fillMaxWidth().background(if (focused) Surface2 else Color.Transparent).padding(horizontal = 13.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(t.icon, t.label, Modifier.size(22.dp), tint = if (t == tab) AccentText else if (focused) Fg else Muted)
                            if (width > 130.dp) Text(t.label, Modifier.padding(start = 14.dp), color = if (t == tab || focused) Fg else Muted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

private val RAIL = 72.dp

@Composable
private fun PhoneShell(tab: Tab, onTab: (Tab) -> Unit, content: @Composable () -> Unit) {
    val bottom = listOf(Tab.HOME, Tab.GUIDE, Tab.LIVE, Tab.SEARCH, Tab.PROFILE)
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().then(if (tab == Tab.HOME) Modifier else Modifier.statusBarsPadding())) { content() }
        Row(Modifier.fillMaxWidth().background(Nav).navigationBarsPadding()) {
            bottom.forEach { t ->
                val on = t == tab
                Column(Modifier.weight(1f).clickable { onTab(t) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)).background(if (on) Accent else Color.Transparent))
                    Icon(t.icon, null, Modifier.padding(top = 10.dp).size(23.dp), tint = if (on) AccentText else Muted)
                    Text(t.label, Modifier.padding(top = 3.dp, bottom = 11.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (on) AccentText else Muted)
                }
            }
        }
    }
}
