package com.streamhub.iptv.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun count(n: Int) = "%,d".format(n).replace(',', '.')

private fun mb(b: Long) = "%.0f MB".format(b / 1_048_576.0)

@Composable
fun SyncLine(p: SyncProgress) {
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
        Text("${p.name}: ${count(p.items)} itens · ${mb(p.bytes)}${if (p.totalBytes > 0) " de ${mb(p.totalBytes)}" else ""}", fontSize = 13.sp, color = Muted)
        Spacer(Modifier.height(6.dp))
        if (p.totalBytes > 0) LinearProgressIndicator({ (p.bytes.toFloat() / p.totalBytes).coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

/** Primeira abertura: baixa e organiza as listas (só desta vez demora). */
@Composable
fun SyncScreen(actions: Actions) {
    val repo = actions.repo
    val progress by repo.syncProgress.collectAsState()
    val error by repo.syncError.collectAsState()
    val sources by repo.sources.collectAsState(emptyList())
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("StreamHub IPTV", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(8.dp))
        Text("Preparando o catálogo pela primeira vez. As listas são grandes; isso leva alguns minutos e só acontece agora.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        progress.values.forEach { SyncLine(it); Spacer(Modifier.height(14.dp)) }
        if (progress.isEmpty() && error == null) Text(if (sources.isEmpty()) "Nenhuma lista configurada." else "Conectando…", color = Muted)
        error?.let {
            Text(it, color = Color(0xFFF87171), fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            PillButton("Tentar de novo", { repo.refreshNow() }, primary = true)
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
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(SourceType.M3U) }
    var content by remember { mutableStateOf(Content.ALL) }
    var key by remember { mutableStateOf("") }
    var keyStatus by remember { mutableStateOf(if (repo.tmdbKey.isNotBlank()) "Chave configurada." else if (repo.tmdbFromBuild) "Chave incluída no app." else "Nenhuma chave configurada.") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad(tv), end = pad(tv), bottom = 48.dp)) {
        item { Column(Modifier.padding(start = 0.dp)) { ScreenTitleRaw("Configurações") } }

        item { Heading("Listas") }
        items(sources) { s ->
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Surface1).padding(16.dp)) {
                Text(s.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    if (s.gen == 0) "Ainda não carregada" else "${count(s.items)} itens · atualizada em ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.updatedAt))}",
                    color = Muted, fontSize = 13.sp,
                )
                s.error?.let { Text("Última tentativa falhou: $it", color = Color(0xFFF87171), fontSize = 12.sp) }
                Spacer(Modifier.height(10.dp))
                ContentPicker(Content.of(s.content)) { c ->
                    if (c.name != s.content) scope.launch { repo.setContent(s.id, c); actions.toast("Carregando ${s.name} com: ${c.label}") }
                }
                progress[s.id]?.let { Spacer(Modifier.height(8.dp)); SyncLine(it) }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Atualizar", { repo.refreshNow(s.id) }, small = true, icon = { Icon(Icons.Filled.Refresh, null, tint = Color.White) })
                    PillButton("Remover", { scope.launch { repo.removeList(s.id); actions.toast("Lista removida") } }, small = true,
                        icon = { Icon(Icons.Filled.Delete, null, tint = Color.White) })
                }
            }
        }
        item {
            error?.let { Text(it, color = Color(0xFFF87171), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Heading("Adicionar nova lista")
            Column(Modifier.widthIn(max = 760.dp)) {
                Text("Formato:", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Lista M3U", { type = SourceType.M3U }, selected = type == SourceType.M3U, small = true)
                    PillButton("Portal Stalker/MAG", { type = SourceType.STALKER }, selected = type == SourceType.STALKER, small = true)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Nome (ex.: Minha IPTV)") })
                Spacer(Modifier.height(8.dp))
                if (type == SourceType.M3U) {
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Link M3U (http://…)") })
                } else {
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Portal (http://host:porta/c/)") })
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(mac, { mac = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("MAC (00:1A:79:XX:XX:XX)") })
                }
                Spacer(Modifier.height(10.dp))
                ContentPicker(content) { content = it }
                Spacer(Modifier.height(10.dp))
                PillButton("Adicionar lista", {
                    scope.launch {
                        val err = repo.addList(name, url, content, type, mac)
                        if (err != null) actions.toast(err) else { actions.toast("Lista adicionada; carregando…"); name = ""; url = ""; mac = "" }
                    }
                }, primary = true, icon = { Icon(Icons.Filled.Add, null, tint = Color.White) })
                Text(
                    if (type == SourceType.STALKER) "Use apenas o seu portal e o seu MAC. Suporta filmes e canais ao vivo."
                    else "Use apenas listas que você tem direito de assistir.",
                    color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        item {
            Heading("Informações dos filmes e séries (TMDB)")
            Column(Modifier.widthIn(max = 760.dp)) {
                Text(
                    "A sinopse, a direção e o elenco vêm do TMDB. Crie uma conta gratuita em themoviedb.org (Configurações → API) e cole a chave (v3) ou o token de leitura (v4).",
                    color = Muted, fontSize = 13.sp,
                )
                Text(keyStatus, color = if (keyStatus.startsWith("Nenhuma")) Muted else Color(0xFF34D399), fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Chave do TMDB") }, visualTransformation = PasswordVisualTransformation())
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
            Heading("Histórico")
            PillButton("Limpar \"continuar assistindo\"", { scope.launch { repo.clearHistory(); actions.toast("Histórico limpo") } })
        }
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
    Text(title, Modifier.padding(top = if (tv) 28.dp else 12.dp, bottom = 6.dp), fontSize = if (tv) 34.sp else 26.sp, fontWeight = FontWeight.ExtraBold)
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 24.dp, bottom = 10.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
}
