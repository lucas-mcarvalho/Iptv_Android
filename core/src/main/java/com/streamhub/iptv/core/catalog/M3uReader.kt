package com.streamhub.iptv.core.catalog

import java.io.BufferedReader

/**
 * Lê a lista M3U linha a linha (listas de centenas de MB não cabem na memória de uma TV). Itens sem endereço http(s) e
 * grupos adultos ("xxx") ficam de fora.
 */
object M3uReader {
    /** Valor de `nome="..."` na linha #EXTINF (busca direta: algumas linhas trazem logos embutidos enormes). */
    private fun attr(line: String, name: String): String? {
        var i = line.indexOf("$name=\"")
        if (i < 0) i = line.indexOf("$name=\"", ignoreCase = true)
        if (i < 0) return null
        val start = i + name.length + 2
        val end = line.indexOf('"', start)
        return if (end < 0) null else line.substring(start, end)
    }

    fun read(reader: BufferedReader, onEntry: (M3uEntry) -> Unit) {
        var name: String? = null
        var logo: String? = null
        var group: String? = null
        while (true) {
            val raw = reader.readLine() ?: break
            if (raw.isEmpty()) continue
            if (raw.startsWith("#EXTINF")) {
                logo = attr(raw, "tvg-logo")?.ifBlank { null }
                group = attr(raw, "group-title")
                val comma = raw.lastIndexOf(',')
                name = if (comma >= 0) raw.substring(comma + 1).trim() else ""
            } else if (raw[0] != '#' && name != null) {
                val line = raw.trim()
                val adult = group?.contains("xxx", ignoreCase = true) == true
                if (!adult && (line.startsWith("http://") || line.startsWith("https://"))) {
                    onEntry(M3uEntry(name.ifBlank { "Canal sem nome" }, logo, group?.ifBlank { null } ?: "Outros", line))
                }
                name = null
            }
        }
    }
}
