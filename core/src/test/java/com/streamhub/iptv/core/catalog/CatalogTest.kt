package com.streamhub.iptv.core.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogTest {
    private fun e(name: String, group: String, url: String) = M3uEntry(name, null, group, url)

    @Test
    fun classifiesXtreamPaths() {
        assertEquals(Kind.MOVIE, Catalog.classify(e("Duna (2021)", "FILMES | FICÇÃO", "http://p.tv/movie/u/p/10.mp4")))
        assertEquals(Kind.SERIES, Catalog.classify(e("Dark S01 E01", "SÉRIES | NETFLIX", "http://p.tv/series/u/p/11.mkv")))
        assertEquals(Kind.LIVE, Catalog.classify(e("Globo SP", "CANAIS | ABERTOS", "http://p.tv/u/p/12")))
    }

    @Test
    fun classifiesGenericLists() {
        assertEquals(Kind.MOVIE, Catalog.classify(e("Filme X", "Lançamentos", "https://cdn.x/filme.mkv")))
        assertEquals(Kind.SERIES, Catalog.classify(e("Show S02E05", "Variados", "https://cdn.x/ep.mp4")))
        assertEquals(Kind.SERIES, Catalog.classify(e("Episódio 3", "Novelas", "https://cdn.x/ep3.mp4")))
        assertEquals(Kind.LIVE, Catalog.classify(e("Canal Filmes 24h", "Filmes", "https://cdn.x/live/index.m3u8")))
    }

    @Test
    fun parsesEpisodeNames() {
        assertEquals(EpisodeRef("Breaking Bad", 1, 2), Catalog.parseEpisode("Breaking Bad S01E02"))
        assertEquals(EpisodeRef("A Casa do Dragão", 2, 10), Catalog.parseEpisode("A Casa do Dragão - S02 E10"))
        assertEquals(EpisodeRef("Chaves", 1, 7), Catalog.parseEpisode("Chaves T01E07"))
        assertEquals(EpisodeRef("Friends", 3, 14), Catalog.parseEpisode("Friends 3x14"))
        assertEquals(EpisodeRef("A Promessa - Yemin [L]", 1, 57), Catalog.parseEpisode("A Promessa - Yemin [L] S01E57"))
        assertNull(Catalog.parseEpisode("Supernatural"))
        assertNull(Catalog.parseEpisode("S01E01"))
    }

    @Test
    fun yearsAndTitles() {
        assertEquals(2020, Catalog.year("Filme (2020)"))
        assertEquals("Filme", Catalog.cleanTitle("Filme (2020)"))
        assertEquals("a-casa-do-dragao", Catalog.key("A Casa do Dragão"))
        assertEquals("acao", Catalog.fold("AÇÃO"))
    }

    @Test
    fun readsVersionMarks() {
        assertEquals(Tags("Busca no Deserto", "Legendado", listOf()), Catalog.tags("Busca no Deserto [L]"))
        assertEquals(Tags("Davi Nasce Um Rei", null, listOf("4K", "Dolby Vision", "HDR")), Catalog.tags("Davi Nasce Um Rei 4K [DV][HDR]"))
        assertEquals(Tags("Renfield", null, listOf("4K")), Catalog.tags("Renfield 4K [Hybrid]"))
        assertEquals(Tags("Captain Marvel", "Legendado", listOf()), Catalog.tags("Captain Marvel Legendado"))
        assertEquals(Tags("Kara Para Ask", "Dublado · Espanhol", listOf()), Catalog.tags("Kara Para Ask [DUB] [ESPANHOL]"))
        assertEquals(Tags("Duna", null, listOf()), Catalog.tags("Duna (2021)"))
        assertEquals(Tags("Cam Girls - Garotas da Web", null, listOf()), Catalog.tags("Cam Girls - Garotas da Web"))
        assertEquals(Tags("Filme (Versão Estendida)", null, listOf()), Catalog.tags("Filme (Versão Estendida)"))
    }

    @Test
    fun readsM3uStreaming() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-name="A" tvg-logo="http://img/a.png" group-title="FILMES | Ação",Filme A (2020)
            http://p.tv/movie/u/p/1.mp4
            #EXTINF:-1 group-title="XXX Adultos",Proibido
            http://p.tv/movie/u/p/2.mp4
            #EXTINF:-1 tvg-logo="" group-title="",Sem grupo
            http://p.tv/u/p/3
        """.trimIndent()
        val out = mutableListOf<M3uEntry>()
        M3uReader.read(text.reader().buffered()) { out += it }
        assertEquals(
            listOf(
                M3uEntry("Filme A (2020)", "http://img/a.png", "FILMES | Ação", "http://p.tv/movie/u/p/1.mp4"),
                M3uEntry("Sem grupo", null, "Outros", "http://p.tv/u/p/3"),
            ),
            out,
        )
    }
}
