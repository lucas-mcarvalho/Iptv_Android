package com.streamhub.iptv.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private val json = """[
      {"tag_name":"v2.0","prerelease":true,"assets":[{"name":"StreamHubIPTV-TV-2.0.apk","browser_download_url":"x","size":1}]},
      {"tag_name":"v1.10","body":"Novidades","assets":[{"name":"StreamHubIPTV-Celular-1.10.apk","browser_download_url":"c","size":3},{"name":"StreamHubIPTV-TV-1.10.apk","browser_download_url":"t","size":2}]},
      {"tag_name":"v1.9","assets":[{"name":"StreamHubIPTV-TV-1.9.apk","browser_download_url":"velho","size":1}]},
      {"tag_name":"v1.11","assets":[]}]"""

    @Test fun `escolhe a release mais nova com o APK do aparelho`() {
        assertEquals(AppRelease("1.10", "Novidades", "t", 2), AppUpdater.fromApi(json, "TV"))
        assertEquals("c", AppUpdater.fromApi(json, "Celular")?.apkUrl)
        assertNull(AppUpdater.fromApi("[]", "TV"))
    }

    @Test fun `compara versoes por numero, nao por texto`() {
        assertTrue(AppUpdater.isNewer("1.10", "1.9"))
        assertFalse(AppUpdater.isNewer("1.3", "1.3"))
        assertFalse(AppUpdater.isNewer("1.2.9", "1.3"))
        assertFalse(AppUpdater.isNewer("", "1.3"))
    }

    @Test fun `sem a API usa o feed de releases`() {
        val xml = """<entry><link rel="alternate" type="text/html" href="https://github.com/a/b/releases/tag/v1.4"/></entry><entry><link href="https://github.com/a/b/releases/tag/v1.3"/></entry>"""
        assertEquals("https://github.com/a/b/releases/download/v1.4/StreamHubIPTV-TV-1.4.apk", AppUpdater.fromFeed(xml, "a/b", "TV")?.apkUrl)
    }
}
