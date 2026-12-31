package com.streamhub.iptv.core.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class LiveTest {
    private fun entry(name: String, grp: String = "Canais", tvg: String? = null) = LiveEntry(name, null, grp, "http://p.tv/$name", tvg)

    @Test fun `mesmo canal em varias qualidades vira um so, com o Full HD na frente`() {
        val l = Live.build(listOf(entry("GLOBO SP HD ¹"), entry("ESPN 4K"), entry("GLOBO SP FHD"), entry("BR - Globo SP [H265]"))) { _, _ -> emptyList() }
        assertEquals(listOf("GLOBO SP", "ESPN"), l.map { it.name })
        assertEquals(listOf("Full HD", "HD", "H.265"), l[0].variants.map { it.label })
        assertEquals(listOf(101, 102), l.map { it.number })
    }

    @Test fun `genero pelo nome do canal antes do grupo e adultos separados`() {
        val l = Live.build(listOf(entry("ESPN", "Canais | Filmes e Séries"), entry("Canal X", "Filmes"), entry("Qualquer", "ADULTOS +18"))) { _, _ -> emptyList() }
        assertEquals(listOf("Esportes", "Filmes", "Outros"), l.map { it.genre })
        assertEquals(listOf(false, false, true), l.map { it.adult })
    }

    private val xml = """<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE tv SYSTEM "xmltv.dtd"><tv>
        <channel id="GloboSP.br"><display-name>BR - Globo SP</display-name></channel><channel id="SporTV.br"><display-name>SporTV</display-name></channel>
        <programme start="20261231120000 -0300" stop="20261231130000 -0300" channel="GloboSP.br"><title>Jornal &amp; Cia</title><desc>Notícias.</desc><icon src="http://img/a.jpg"/></programme>
        <programme start="20261231100000 -0300" stop="20261231120000 -0300" channel="GloboSP.br"><title>Manhã</title></programme>
        <programme start="20261231150000 +0000" stop="20261231160000 +0000" channel="SporTV.br"><title>Jogo</title></programme></tv>"""

    @Test fun `le o guia com fuso, DTD e gzip e casa por codigo ou nome`() {
        val zip = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(xml.toByteArray()) } }.toByteArray()
        for (bytes in listOf(xml.toByteArray(), zip)) {
            val g = Xmltv.parse(bytes.inputStream(), 0, Long.MAX_VALUE)
            val l = g.find("globosp.br@HD", "?")
            assertEquals(listOf("Manhã", "Jornal & Cia"), l.map { it.title })
            assertEquals("http://img/a.jpg", l[1].image)
            assertEquals(l, g.find(null, "GLOBO SP FHD"))
            assertEquals(l[1].start, g.find(null, "SPORTV 1 HD")[0].start) // 12h em Brasília = 15h UTC
            assertTrue(g.find(null, "Outro canal").isEmpty())
        }
    }

    @Test fun `guia cortado no meio aproveita o que foi lido`() {
        val g = Xmltv.parse(xml.substring(0, xml.indexOf("<programme start=\"20261231150000")).toByteArray().inputStream(), 0, Long.MAX_VALUE)
        assertEquals(2, g.find("GloboSP.br", "").size)
    }

    @Test fun `programa no ar`() {
        val c = Live.build(listOf(entry("A"))) { _, _ -> listOf(Programme(10, 20, "x"), Programme(30, 40, "y")) }[0]
        assertEquals("x", c.at(15)?.title)
        assertNull(c.at(25))
        assertEquals("y", c.at(30)?.title)
    }

    @Test fun `busca por numero, nome sem acento e programa no ar`() {
        val c = Live.build(listOf(entry("Canção Nova HD"))) { _, _ -> listOf(Programme(10, 20, "Manhã Viva"), Programme(20, 30, "Terço")) }[0]
        fun ok(q: String, now: Long = 15) = c.matches(Catalog.fold(q), now)
        assertTrue(ok("cancao") && ok("NOVA") && ok("101") && ok("manha"))
        assertEquals(listOf(false, false, true), listOf(ok("10"), ok("terco"), ok("terço", 25)))
    }
}
