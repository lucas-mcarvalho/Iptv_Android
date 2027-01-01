package com.streamhub.iptv.core.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelLogosTest {
    private fun file(name: String) = ChannelLogos.of(name)?.substringAfterLast('/')

    @Test fun `acha o logo com qualidade, pais, acento e numero no nome`() {
        assertEquals("sportv2-br.png", file("BR - SporTV 2 FHD ¹"))
        assertEquals("tele-cine-pipoca-br.png", file("TELECINE PIPOCA HD"))
        assertEquals("cancao-nova-tv-br.png", file("Canção Nova"))
        assertEquals("a-and-e-br.png", file("A&E [H265]"))
        assertEquals("espn-lam.png", file("ESPN 4K"))
    }

    @Test fun `afiliadas usam o logo da rede`() {
        assertEquals("globo-br.png", file("GLOBO SP FHD"))
        assertEquals("globo-br.png", file("TV Globo Rio de Janeiro"))
        assertEquals("sbt-br.png", file("SBT Interior"))
        assertEquals("premiere-br.png", file("Premiere 3 HD"))
    }

    @Test fun `canal parecido nao recebe o logo de outro`() {
        assertEquals("globo-news-br.png", file("Globo News"))
        assertEquals("record-news-br.png", file("Record News SD"))
        assertEquals("tnt-sports-lam.png", file("TNT Sports"))
        assertNull(file("Globo Internacional"))
        assertNull(file("Bandamax"))
        assertNull(file("Canal do Bairro"))
    }
}
