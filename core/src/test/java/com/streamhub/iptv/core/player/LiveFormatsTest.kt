package com.streamhub.iptv.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveFormatsTest {
    @Test fun canalXtreamTemVersaoHls() {
        assertEquals("http://a.b:80/u/p/12.m3u8", hlsUrl("http://a.b:80/u/p/12.ts"))
        assertEquals("http://a.b/live/u/p/12.m3u8", hlsUrl("http://a.b/live/u/p/12"))
    }

    @Test fun outrosEnderecosFicamComoEstao() {
        assertNull(hlsUrl("http://a.b/u/p/12.m3u8"))
        assertNull(hlsUrl("http://a.b/movie/u/p/12.mp4"))
        assertNull(hlsUrl("stalker://x/1?t=itv"))
    }

    @Test fun soMudaDepoisDeDoisCanais() {
        val one = nextScore(0, hls = true)
        assertEquals(1, one)
        assertEquals("um TS que abre bem desfaz", 0, nextScore(one, hls = false))
        assertEquals(2, nextScore(one, hls = true))
        assertEquals(3, nextScore(3, hls = true))
        assertEquals(0, nextScore(0, hls = false))
    }
}
