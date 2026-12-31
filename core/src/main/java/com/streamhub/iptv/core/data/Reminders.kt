package com.streamhub.iptv.core.data

import android.content.SharedPreferences
import com.streamhub.iptv.core.catalog.LiveChannel
import com.streamhub.iptv.core.catalog.Programme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun hm(t: Long): String = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date(t))

data class Reminder(val channel: String, val genre: String, val number: Int, val title: String, val start: Long, val stop: Long, val early: Boolean, val done: Boolean = false) {
    val key get() = "$channel|$start"
}

/** Lembretes de programas; o aviso aparece na tela (inclusive no player) enquanto o app estiver aberto. */
class Reminders(private val prefs: SharedPreferences, scope: CoroutineScope) {
    private val _list = MutableStateFlow(read())
    val list: StateFlow<List<Reminder>> = _list
    private val _due = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val due: SharedFlow<String> = _due

    init {
        scope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val hit = _list.value.filter { !it.done && now >= it.start - (if (it.early) 5 * 60_000 else 0) && now < it.stop }
                if (hit.isNotEmpty()) {
                    save(_list.value.map { if (it in hit) it.copy(done = true) else it }.filter { it.stop > now })
                    hit.forEach { _due.tryEmit(if (now >= it.start) "${it.title} começou em ${it.channel}" else "${it.title} começa às ${hm(it.start)} em ${it.channel}") }
                }
                delay(10_000)
            }
        }
    }

    fun has(c: LiveChannel, p: Programme) = _list.value.any { it.key == "${c.name}|${p.start}" }

    /** Cria ou remove; devolve `true` se criou. */
    fun toggle(c: LiveChannel, p: Programme, early: Boolean): Boolean {
        val r = Reminder(c.name, c.genre, c.number, p.title, p.start, p.stop, early)
        val on = !has(c, p)
        save(if (on) (_list.value + r).sortedBy { it.start } else _list.value.filter { it.key != r.key })
        return on
    }

    fun remove(r: Reminder) = save(_list.value.filter { it.key != r.key })

    private fun save(l: List<Reminder>) {
        _list.value = l
        prefs.edit().putString("reminders", JSONArray(l.map {
            JSONObject().put("c", it.channel).put("g", it.genre).put("n", it.number).put("t", it.title).put("s", it.start).put("e", it.stop).put("early", it.early).put("done", it.done)
        }).toString()).apply()
    }

    private fun read(): List<Reminder> = runCatching {
        val a = JSONArray(prefs.getString("reminders", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Reminder(it.getString("c"), it.getString("g"), it.getInt("n"), it.getString("t"), it.getLong("s"), it.getLong("e"), it.getBoolean("early"), it.getBoolean("done"))
        }.filter { it.stop > System.currentTimeMillis() }
    }.getOrDefault(emptyList())
}
