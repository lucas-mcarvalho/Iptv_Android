package com.streamhub.iptv.core.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamhub.iptv.core.catalog.Kind
import com.streamhub.iptv.core.data.Graph
import com.streamhub.iptv.core.data.Item

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Início", Icons.Filled.Home),
    MOVIES("Filmes", Icons.Filled.Movie),
    SERIES("Séries", Icons.Filled.VideoLibrary),
    LIVE("Ao vivo", Icons.Filled.LiveTv),
    SAVED("Salvos", Icons.Filled.Favorite),
    SETTINGS("Configurações", Icons.Filled.Settings),
}

/** App inteiro. `tv`: menu lateral e foco para o controle remoto; senão, barra inferior para o celular. */
@Composable
fun IptvApp(tv: Boolean) {
    val context = LocalContext.current
    val repo = remember { Graph.repo(context) }
    val scope = rememberCoroutineScope()
    var details by remember { mutableStateOf<Item?>(null) }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val actions = remember { Actions(context, repo, scope) { details = it } }
    LaunchedEffect(Unit) { repo.start() }
    val ready by repo.ready.collectAsState(initial = null)
    val saved by repo.saved.collectAsState(emptyList())
    val savedKeys = saved.mapTo(HashSet()) { it.key }

    CompositionLocalProvider(LocalTv provides tv) {
        IptvTheme {
            Surface(Modifier.fillMaxSize(), color = Canvas, contentColor = Color(0xFFF4F4F5)) {
            Box(Modifier.fillMaxSize()) {
                when (ready) {
                    null -> Loading("Abrindo…")
                    false -> SyncScreen(actions)
                    true -> {
                        val content: @Composable () -> Unit = {
                            when (tab) {
                                Tab.HOME -> HomeScreen(actions, savedKeys)
                                Tab.MOVIES -> BrowseScreen(Kind.MOVIE, actions, savedKeys)
                                Tab.SERIES -> BrowseScreen(Kind.SERIES, actions, savedKeys)
                                Tab.LIVE -> BrowseScreen(Kind.LIVE, actions, savedKeys)
                                Tab.SAVED -> SavedScreen(actions)
                                Tab.SETTINGS -> SettingsScreen(actions)
                            }
                        }
                        if (tv) TvShell(tab, { tab = it }, content) else PhoneShell(tab, { tab = it }, content)
                        BackHandler(details == null && tab != Tab.HOME) { tab = Tab.HOME }
                    }
                }
                details?.let { d ->
                    BackHandler { details = null }
                    DetailsScreen(d, actions, savedKeys) { details = null }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvShell(tab: Tab, onTab: (Tab) -> Unit, content: @Composable () -> Unit) {
    val requesters = remember { Tab.entries.associateWith { FocusRequester() } }
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxHeight().width(200.dp).background(Color(0xFF0B0A12))
                // ao entrar no menu pelo controle, o foco vai para a aba aberta (não para o item mais próximo)
                .focusProperties { enter = { requesters.getValue(tab) } }
                .focusGroup()
                .padding(vertical = 24.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("StreamHub", Modifier.padding(start = 12.dp), fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            Text("IPTV", Modifier.padding(start = 12.dp, bottom = 18.dp), color = Accent400, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            Tab.entries.forEach { t ->
                FocusBox({ onTab(t) }, shape = RoundedCornerShape(12.dp), focusRequester = requesters.getValue(t)) { focused ->
                    Row(
                        Modifier.width(176.dp).background(if (t == tab) Accent.copy(alpha = 0.35f) else if (focused) Surface2 else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(t.icon, null, Modifier.size(20.dp), tint = if (t == tab || focused) Color.White else Muted)
                        Spacer(Modifier.width(12.dp))
                        Text(t.label, color = if (t == tab || focused) Color.White else Muted, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) { content() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneShell(tab: Tab, onTab: (Tab) -> Unit, content: @Composable () -> Unit) {
    val bottom = listOf(Tab.HOME, Tab.MOVIES, Tab.SERIES, Tab.LIVE, Tab.SAVED)
    Scaffold(
        containerColor = Canvas,
        topBar = {
            TopAppBar(
                title = { Row { Text("StreamHub ", fontWeight = FontWeight.ExtraBold); Text("IPTV", color = Accent400, fontWeight = FontWeight.ExtraBold) } },
                actions = {
                    IconButton({ onTab(Tab.SETTINGS) }) { Icon(Icons.Filled.Settings, "Configurações") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF0B0A12)) {
                bottom.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab, onClick = { onTab(t) }, icon = { Icon(t.icon, null) }, label = { Text(t.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Accent.copy(alpha = 0.35f)),
                    )
                }
            }
        },
    ) { inner -> Box(Modifier.padding(inner).fillMaxSize()) { content() } }
}
