package com.streamhub.iptv.core.catalog

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/** `byId`: programas em ordem, pelo id do canal. `names`: nome simplificado ([ChannelName.key]) → id. */
class Guide(val byId: Map<String, List<Programme>>, val names: Map<String, String>) {
    /** Programação pelo `tvg-id` da lista ou, sem ele, pelo nome. Vazio se o guia não conhece o canal. */
    fun find(tvgId: String?, name: String): List<Programme> {
        if (!tvgId.isNullOrBlank()) byId[Xmltv.id(tvgId)]?.let { return it }
        val k = ChannelName.key(name)
        val at = names[k] ?: if (k.length > 3 && k.endsWith("1") && !k[k.length - 2].isDigit()) names[k.dropLast(1)] else null // "SPORTV 1" = "SporTV"
        return at?.let { byId[it] } ?: emptyList()
    }

    companion object { val EMPTY = Guide(emptyMap(), emptyMap()) }
}

/** Leitor de guias XMLTV (.xml ou .xml.gz), em fluxo: só guarda a janela pedida. */
object Xmltv {
    private const val MAX_BYTES = 400L * 1024 * 1024
    private const val MAX_DESC = 320
    private val COUNTRY = Regex("\\.[a-z]{2}$")
    private val SPACES = Regex("\\s+")

    /** "GloboSP.br@SD" → "globosp.br". */
    fun id(raw: String) = raw.trim().substringBefore('@').lowercase()

    /** "20261230003000 +0000" → época em ms; -1 se não der para ler. Sem fuso, vale UTC. */
    fun time(raw: String?): Long {
        val p = raw?.trim()?.split(SPACES, 2) ?: return -1
        val d = p[0].filter { it.isDigit() }
        if (d.length < 12) return -1
        fun n(a: Int, b: Int) = d.substring(a, b).toInt()
        val c = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.clear()
        c.set(n(0, 4), n(4, 6) - 1, n(6, 8), n(8, 10), n(10, 12), if (d.length >= 14) n(12, 14) else 0)
        val zone = p.getOrNull(1)?.takeIf { Regex("[+-]\\d{4}").matches(it) }
        val offset = if (zone == null) 0 else (zone.substring(1, 3).toInt() * 60 + zone.substring(3).toInt()) * if (zone[0] == '-') -1 else 1
        return c.timeInMillis - offset * 60_000L
    }

    fun parse(raw: InputStream, from: Long, to: Long): Guide {
        val input = BufferedInputStream(raw, 64 * 1024)
        input.mark(4)
        val gz = input.read() == 0x1f && input.read() == 0x8b
        input.reset()
        val h = Handler(from, to)
        try {
            SAXParserFactory.newInstance().newSAXParser().parse(InputSource(Capped(if (gz) GZIPInputStream(input, 64 * 1024) else input)), h)
        } catch (e: SAXException) {
            if (h.byId.isEmpty()) throw IOException("o arquivo não é um guia XMLTV válido") // cortado no meio: o que já foi lido serve
        }
        h.aliases.forEach { (k, v) -> if (k !in h.names) h.names[k] = v }
        h.names.values.retainAll { it in h.byId }
        h.byId.values.forEach { l -> l.sortBy { it.start } }
        return Guide(h.byId, h.names)
    }

    private class Handler(val from: Long, val to: Long) : DefaultHandler() {
        val byId = HashMap<String, MutableList<Programme>>()
        val names = HashMap<String, String>()
        val aliases = HashMap<String, String>()
        private var channel: String? = null
        private var keep = false
        private var start = 0L
        private var stop = 0L
        private var image: String? = null
        private val fields = HashMap<String, String>()
        private var text: StringBuilder? = null

        // nunca busca DTD ou entidades de fora
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        private fun tag(local: String?, q: String?) = (if (local.isNullOrEmpty()) q else local) ?: ""

        override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
            when (tag(local, q)) {
                "channel" -> {
                    channel = a.getValue("id")
                    channel?.let { names.putIfMissing(ChannelName.key(it.replace(COUNTRY, "")), id(it)) }
                }
                "display-name" -> text = StringBuilder()
                "programme" -> {
                    start = time(a.getValue("start")); stop = time(a.getValue("stop")); channel = a.getValue("channel")
                    keep = channel != null && start > 0 && stop > start && stop > from && start < to
                    image = null
                    fields.clear()
                }
                "title", "sub-title", "desc", "category" -> if (keep) text = StringBuilder()
                "icon" -> if (keep && image == null) image = a.getValue("src")?.takeIf { it.startsWith("http") }
            }
        }

        override fun characters(ch: CharArray, s: Int, n: Int) { text?.append(ch, s, n) }

        override fun endElement(uri: String?, local: String?, q: String?) {
            val t = tag(local, q)
            when (t) {
                "display-name" -> {
                    val at = channel?.let { id(it) }
                    val k = ChannelName.key(text.toString().trim())
                    if (at != null && k.isNotEmpty()) {
                        names.putIfMissing(k, at)
                        // "Globo Brasil" também é "Globo"; "RecordTV SP" também é "Record SP"
                        if (k.endsWith("brasil") && k.length > 8) { aliases.putIfMissing(k.dropLast(6), at); aliases.putIfMissing(k.dropLast(6).replace("tv", ""), at) }
                        if ("tv" in k && k.length > 6) aliases.putIfMissing(k.replaceFirst("tv", ""), at)
                    }
                    text = null
                }
                "title", "sub-title", "desc", "category" -> {
                    text?.let { sb -> sb.toString().replace(SPACES, " ").trim().takeIf { it.isNotEmpty() }?.let { fields.putIfMissing(t, it) } }
                    text = null
                }
                "programme" -> {
                    val title = fields["title"]
                    if (keep && title != null) byId.getOrPut(id(channel!!)) { ArrayList() }.add(
                        Programme(start, stop, title, fields["sub-title"], fields["desc"]?.let { if (it.length > MAX_DESC) it.take(MAX_DESC).trim() + "…" else it }, image, fields["category"]),
                    )
                    keep = false
                    channel = null
                }
                "channel" -> channel = null
            }
        }

        private fun HashMap<String, String>.putIfMissing(k: String, v: String) { if (k !in this) put(k, v) }
    }

    /** Um .gz pequeno pode descomprimir em gigabytes: para no limite. */
    private class Capped(inner: InputStream) : FilterInputStream(inner) {
        private var left = MAX_BYTES
        override fun read(): Int = super.read().also { if (it >= 0) take(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) take(it) }
        private fun take(n: Int) { left -= n; if (left < 0) throw IOException("guia grande demais") }
    }
}
