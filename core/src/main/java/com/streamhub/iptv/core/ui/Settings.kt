package com.streamhub.iptv.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamhub.iptv.core.data.Content
import com.streamhub.iptv.core.data.SourceType
import com.streamhub.iptv.core.data.SyncProgress
import com.streamhub.iptv.core.data.hm
import com.streamhub.iptv.core.update.AppUpdater
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun count(n: Int) = thousands(n)

private fun mb(b: Long) = "%.0f MB".format(b / 1_048_576.0)

@Composable
fun SyncLine(p: SyncProgress) {
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
        Text("${p.name}: ${count(p.items)} itens, ${mb(p.bytes)}${if (p.totalBytes > 0) " de ${mb(p.totalBytes)}" else ""}", fontSize = 13.sp, color = Muted)
        Spacer(Modifier.height(6.dp))
        if (p.totalBytes > 0) ProgressLine(p.bytes.toFloat() / p.totalBytes, Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Line)
    }
}

/** Primeira abertura: baixa e organiza as listas (só desta vez demora). Sem nenhuma lista, pede uma. */
@Composable
fun SyncScreen(actions: Actions) {
    val repo = actions.repo
    val scope = rememberCoroutineScope()
    val progress by repo.syncProgress.collectAsState()
    val error by repo.syncError.collectAsState()
    val sources by repo.sources.collectAsState(null)
    val list = sources ?: return
    if (list.isEmpty()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp)) {
            Logo(30)
            Text("Para começar, adicione a sua lista.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 22.dp))
            AddListForm(actions)
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Logo(30)
        Spacer(Modifier.height(8.dp))
        Text("Preparando o catálogo pela primeira vez. As listas são grandes; isso leva alguns minutos e só acontece agora.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        progress.values.forEach { SyncLine(it); Spacer(Modifier.height(14.dp)) }
        if (progress.isEmpty() && error == null) Text("Conectando…", color = Muted)
        error?.let {
            Text(it, color = Bad, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Tentar de novo", { repo.refreshNow() }, primary = true)
                PillButton("Usar outra lista", { scope.launch { list.filter { s -> s.gen == 0 }.forEach { s -> repo.removeList(s.id) } } })
            }
        }
    }
}

@Composable
fun SettingsScreen(actions: Actions) {
    val repo = actions.repo
    val tv = LocalTv.current
    val scope = rememberCoroutineScope()
    val sources by repo.sources.collectAsState(emptyList())
    val progress by repo.syncProgress.collectAsState()
    val error by repo.syncError.collectAsState()
    val reminders by repo.reminders.list.collectAsState()
    var key by remember { mutableStateOf("") }
    var keyStatus by remember { mutableStateOf(if (repo.tmdbKey.isNotBlank()) "Chave configurada." else if (repo.tmdbFromBuild) "Chave incluída no app." else "Nenhuma chave configurada.") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad(tv), end = pad(tv), bottom = 48.dp)) {
        item { Column(Modifier.padding(start = 0.dp)) { ScreenTitleRaw("Perfil") } }

        item { Heading("Personalização"); Appearance() }

        item { Heading("Listas") }
        items(sources) { s ->
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(Surface1).padding(18.dp)) {
                Text(s.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    if (s.gen == 0) "Ainda não carregada" else "${count(s.items)} itens, atualizada em ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.updatedAt))}",
                    color = Muted, fontSize = 13.sp,
                )
                s.error?.let { Text("Última tentativa falhou: $it", color = Bad, fontSize = 12.sp) }
                Spacer(Modifier.height(10.dp))
                ContentPicker(Content.of(s.content)) { c ->
                    if (c.name != s.content) scope.launch { repo.setContent(s.id, c); actions.toast("Carregando ${s.name} com: ${c.label}") }
                }
                progress[s.id]?.let { Spacer(Modifier.height(8.dp)); SyncLine(it) }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Atualizar", { repo.refreshNow(s.id) }, small = true, icon = Icons.Filled.Refresh)
                    PillButton("Remover", { scope.launch { repo.removeList(s.id); actions.toast("Lista removida") } }, small = true,
                        icon = Icons.Filled.Delete)
                }
            }
        }
        item {
            error?.let { Text(it, color = Bad, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Heading("Adicionar nova lista")
            AddListForm(actions)
        }

        item {
            Heading("Guia de programação")
            GuideSettings(actions)
        }

        if (reminders.isNotEmpty()) item {
            Heading("Lembretes")
            Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                reminders.forEach { r ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        NumberTile(r.number)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(r.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                            Text("${r.channel}, ${dayLabel(r.start).lowercase()} às ${hm(r.start)}", color = Muted, fontSize = 13.sp)
                        }
                        PillButton("Remover", { repo.reminders.remove(r) }, small = true, icon = Icons.Filled.Delete)
                    }
                }
            }
        }

        item {
            Heading("Informações dos filmes e séries (TMDB)")
            Column(Modifier.widthIn(max = 760.dp)) {
                Text(
                    "A sinopse, a direção e o elenco vêm do TMDB. Crie uma conta gratuita em themoviedb.org (Configurações → API) e cole a chave (v3) ou o token de leitura (v4).",
                    color = Muted, fontSize = 13.sp,
                )
                Text(keyStatus, color = if (keyStatus.startsWith("Nenhuma")) Muted else Good, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                Field(key, { key = it }, "Chave do TMDB", Modifier.fillMaxWidth(), secret = true)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Salvar chave", {
                        scope.launch {
                            keyStatus = "Verificando…"
                            val err = repo.setTmdbKey(key)
                            keyStatus = err ?: "Chave configurada."
                            if (err == null) key = ""
                        }
                    }, primary = true)
                    if (repo.tmdbKey.isNotBlank()) PillButton("Remover", { scope.launch { repo.setTmdbKey(""); keyStatus = "Nenhuma chave configurada." } })
                }
            }
        }

        item {
            Heading("Versão do app")
            UpdateSettings(repo.updater)
        }

        item {
            Heading("Histórico")
            PillButton("Limpar \"continue assistindo\"", { scope.launch { repo.clearHistory(); actions.toast("Histórico limpo") } })
        }
    }
}

/** Tema de fundo, cor de destaque e detalhes das telas, como nos apps do StreamHub. */
@Composable
private fun Appearance() {
    val tv = LocalTv.current
    val gap = Arrangement.spacedBy(10.dp)
    Column(Modifier.widthIn(max = 760.dp)) {
        Text("Tema de fundo", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
        LazyRow(horizontalArrangement = gap, contentPadding = PaddingValues(4.dp)) {
            items(Background.entries) { b ->
                val on = Style.background == b
                FocusBox({ Style.set(background = b) }, Modifier.width(138.dp), RoundedCornerShape(14.dp), focusScale = 1.03f) { focused ->
                    Column(Modifier.background(if (on || focused) Surface2 else Surface1).padding(10.dp)) {
                        Row(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, Line, RoundedCornerShape(8.dp))) {
                            (b.tones?.let { listOf(it) } ?: listOf(Background.LIGHT.tones!!, Background.DARK.tones!!)).forEachIndexed { i, t ->
                                Box(Modifier.weight(1f).fillMaxHeight().background(t.base).padding(8.dp)) { if (i == 0) Box(Modifier.width(30.dp).height(7.dp).clip(CircleShape).background(Accent)) }
                            }
                        }
                        Text(b.label + if (on) "  ✓" else "", Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                        Text(b.hint, color = Muted, fontSize = 11.sp, lineHeight = 14.sp, minLines = 2, maxLines = 2)
                    }
                }
            }
        }
        Text("Cor de destaque", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(6.dp)) {
            items(ACCENTS) { a ->
                val on = Style.accent == a
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    var focused by remember { mutableStateOf(false) }
                    Box(Modifier.size(52.dp).border(3.dp, if (focused) Fg else if (on) a.color else Color.Transparent, CircleShape).padding(6.dp).onFocusChanged { focused = it.hasFocus }) {
                        FocusBox({ Style.set(accent = a) }, Modifier.fillMaxSize(), CircleShape, focusScale = 1f) {
                            Box(Modifier.fillMaxSize().background(a.color), contentAlignment = Alignment.Center) { if (on) Icon(Icons.Filled.Check, "Escolhida", Modifier.size(20.dp), tint = Color.White) }
                        }
                    }
                    Text(a.name, Modifier.padding(top = 4.dp), fontSize = 11.sp, color = if (on) Fg else Muted, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tv) {
                PillButton("Cartazes por linha: ${Style.columns}", { Style.set(columns = if (Style.columns >= 8) 5 else Style.columns + 1) }, small = true)
                PillButton("Relógio: ${if (Style.clock) "sim" else "não"}", { Style.set(clock = !Style.clock) }, small = true)
            }
            PillButton("Legenda: ${when (Style.subtitles) { "p" -> "pequena"; "g" -> "grande"; else -> "média" }}", { Style.set(subtitles = when (Style.subtitles) { "p" -> "m"; "m" -> "g"; else -> "p" }) }, small = true)
        }
    }
}

@Composable
private fun GuideSettings(actions: Actions) {
    val guide = actions.repo.guide
    val state by guide.state.collectAsState()
    var url by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 760.dp)) {
        Text(
            when {
                state.loading -> "Baixando a programação…"
                state.error != null -> state.error!!
                state.configured -> "Programação carregada. Ela é renovada sozinha duas vezes por dia."
                else -> "Sem guia: os canais aparecem sem horários. Cole o endereço de um guia XMLTV (.xml ou .xml.gz)."
            },
            color = if (state.error != null) Bad else Muted, fontSize = 13.sp,
        )
        Spacer(Modifier.height(10.dp))
        Field(url, { url = it }, if (guide.url.isBlank()) "Endereço do guia (http://…)" else "Trocar o endereço do guia", Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Salvar guia", {
                if (!url.trim().startsWith("http")) actions.toast("O endereço precisa começar com http:// ou https://")
                else { guide.url = url; url = ""; actions.repo.scope.launch { guide.refresh(force = true) } }
            }, primary = true)
            if (state.configured) PillButton("Atualizar agora", { actions.repo.scope.launch { guide.refresh(force = true) } }, icon = Icons.Filled.Refresh)
        }
    }
}

/** O app procura versões novas nas releases do GitHub sozinho; aqui dá para procurar na hora. */
@Composable
private fun UpdateSettings(updater: AppUpdater) {
    val state by updater.state.collectAsState()
    Column(Modifier.widthIn(max = 760.dp)) {
        Text(
            when (val s = state) {
                AppUpdater.State.Checking -> "Procurando versão nova…"
                AppUpdater.State.UpToDate -> "StreamHub IPTV ${updater.version}. É a versão mais nova."
                is AppUpdater.State.Downloading -> "Baixando a versão ${s.release.version}: ${(s.progress * 100).toInt()}%"
                is AppUpdater.State.Ready -> "A versão ${s.release.version} está pronta para instalar."
                is AppUpdater.State.Installing, is AppUpdater.State.NeedsPermission -> "Instalando…"
                is AppUpdater.State.Failed -> s.message
                AppUpdater.State.Idle -> "StreamHub IPTV ${updater.version}. Versões novas são procuradas sozinhas ao abrir o app."
            },
            color = if (state is AppUpdater.State.Failed) Bad else Muted, fontSize = 13.sp,
        )
        Spacer(Modifier.height(10.dp))
        if (state is AppUpdater.State.Ready) PillButton("Atualizar agora", { updater.install() }, primary = true) else PillButton("Procurar atualização", { updater.check() }, icon = Icons.Filled.Refresh)
    }
}

/** O que usar da lista: tudo, só canais, filmes e séries ou só séries. */
@Composable
private fun ContentPicker(current: Content, onPick: (Content) -> Unit) {
    Text("Usar desta lista:", color = Muted, fontSize = 12.sp)
    Spacer(Modifier.height(6.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Content.entries) { c -> PillButton(c.label, { onPick(c) }, selected = c == current, small = true) }
    }
}

@Composable
private fun ScreenTitleRaw(title: String) {
    val tv = LocalTv.current
    H(title, if (tv) 32 else 30, Modifier.padding(top = if (tv) 26.dp else 16.dp, bottom = 6.dp))
}

@Composable
private fun Heading(text: String) {
    H(text, 20, Modifier.padding(top = 26.dp, bottom = 10.dp))
}

/** Formulário para adicionar uma lista M3U ou um portal (no Perfil e na primeira abertura sem listas). */
@Composable
private fun AddListForm(actions: Actions) {
    val repo = actions.repo
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(SourceType.M3U) }
    var content by remember { mutableStateOf(Content.ALL) }
    Column(Modifier.widthIn(max = 760.dp)) {
        Text("Formato:", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Lista M3U", { type = SourceType.M3U }, selected = type == SourceType.M3U, small = true)
            PillButton("Portal Stalker/MAG", { type = SourceType.STALKER }, selected = type == SourceType.STALKER, small = true)
        }
        Spacer(Modifier.height(10.dp))
        Field(name, { name = it }, "Nome (ex.: Minha IPTV)", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        if (type == SourceType.M3U) {
            Field(url, { url = it }, "Link M3U (http://…)", Modifier.fillMaxWidth())
        } else {
            Field(url, { url = it }, "Portal (http://host:porta/c/)", Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Field(mac, { mac = it }, "MAC (00:1A:79:XX:XX:XX)", Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(10.dp))
        ContentPicker(content) { content = it }
        Spacer(Modifier.height(10.dp))
        PillButton("Adicionar lista", {
            scope.launch {
                val err = repo.addList(name, url, content, type, mac)
                if (err != null) actions.toast(err) else { actions.toast("Lista adicionada; carregando…"); name = ""; url = ""; mac = "" }
            }
        }, primary = true, icon = Icons.Filled.Add)
        Text(
            if (type == SourceType.STALKER) "Use apenas o seu portal e o seu MAC. Suporta filmes e canais ao vivo."
            else "Use apenas listas que você tem direito de assistir.",
            color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
        )
    }
}
