package com.streamhub.iptv.core.player

import android.content.SharedPreferences

private val XTREAM_TS = Regex("^(https?://[^/?#]+/(?:live/)?[^/?#]+/[^/?#]+/\\d+)(?:\\.ts)?$")

/** Versão HLS de um canal de painel Xtream (/usuario/senha/123[.ts] ou /live/…); `null` se o endereço não é desse tipo. */
internal fun hlsUrl(url: String): String? = XTREAM_TS.matchEntire(url)?.let { "${it.groupValues[1]}.m3u8" }

/** Pontos de um servidor depois que um canal abriu: 2 ou mais = começar pelo HLS. Um canal ruim sozinho não muda nada. */
internal fun nextScore(score: Int, hls: Boolean) = (score + if (hls) 1 else -1).coerceIn(0, 3)

/** Lembra, por servidor, se os canais abrem melhor em HLS ou em TS. */
internal class LiveFormats(private val prefs: SharedPreferences) {
    private fun host(url: String) = url.substringAfter("://").substringBefore('/')
    private fun score(url: String) = prefs.getInt(host(url), 0)

    fun hlsFirst(url: String) = score(url) >= 2

    /** Anota o formato que funcionou; `true` se a preferência do servidor mudou. */
    fun worked(url: String, hls: Boolean): Boolean {
        val before = hlsFirst(url)
        prefs.edit().putInt(host(url), nextScore(score(url), hls)).apply()
        return before != hlsFirst(url)
    }
}
