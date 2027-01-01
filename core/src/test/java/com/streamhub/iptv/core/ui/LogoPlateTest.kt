package com.streamhub.iptv.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LogoPlateTest {
    private val clear = 0
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val red = 0xFFE03020.toInt()

    @Test fun `fundo contrasta com o logo`() {
        assertEquals(LogoPlate.LIGHT, LogoPlate.of(intArrayOf(clear, black, black, red), lightTheme = false))
        assertEquals(LogoPlate.DARK, LogoPlate.of(intArrayOf(clear, white, white, red), lightTheme = true))
    }

    @Test fun `logo colorido segue o tema e logo sem transparencia usa a propria borda`() {
        assertEquals(LogoPlate.DARK, LogoPlate.of(intArrayOf(clear, red, red), lightTheme = false))
        assertEquals(LogoPlate.LIGHT, LogoPlate.of(intArrayOf(clear, red, red), lightTheme = true))
        assertEquals(white, LogoPlate.of(intArrayOf(white, black, red), lightTheme = false))
    }
}
