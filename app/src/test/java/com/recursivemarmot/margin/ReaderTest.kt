package com.recursivemarmot.margin

import org.junit.Assert.*
import org.junit.Test

class ReaderTest {
    @Test fun readingDefaultsAndOverrides() {
        assertFalse(continuousReading(null))
        assertFalse(continuousReading(0))
        assertTrue(continuousReading(1))
    }

    @Test fun singlePageFit() {
        assertEquals(1500 to 1940, pageSize(1200,1552,1200,2670,120))
        assertEquals(600 to 1200, pageSize(1000,2000,1600,1200,100))
        assertEquals(1200 to 1552, pageSize(1200,1552,1200,2670,0))
    }

    @Test fun trimProtectsEdgeMarks() {
        fun margin(mark: Int) = whiteMargin(100,100) { y,row ->
            row.fill(-1)
            if (y == 99 && mark >= 0) row[mark] = 0
        }
        assertEquals(8, margin(89))
        assertEquals(0, margin(0))
        assertEquals(0, margin(-1))
    }

    @Test fun pagesStraddlingViewport() {
        assertEquals(552, visibleHeight(-1000, 1552, 0, 2100))
        assertEquals(1544, visibleHeight(556, 1552, 0, 2100))
        assertEquals(0, visibleHeight(2200, 1552, 0, 2100))
    }

    private fun glyphs(text: String) = text.map { Glyph(it.toString(),0f,0f,1f,1f) }
    @Test fun longPressWordAndReverseDrag() {
        val chars = glyphs("A margin 安全")
        assertEquals("margin",wordAt(chars,4,4).joinToString("") { it.text })
        assertEquals("安全",wordAt(chars,10,9).joinToString("") { it.text })
        assertEquals("安",wordAt(chars,9,9).single().text)
    }
    @Test fun ocrFallback() {
        assertFalse(usable(glyphs("  \n")))
        assertFalse(usable(glyphs("A\uFFFD\uFFFD")))
        assertTrue(usable(glyphs("证券分析 2026")))
    }
    @Test fun textFlow() {
        assertEquals("第一章\n\n投资者应该怎样正确理解安全边际的含义？",
            reflow(glyphs("第一章\n投资者应该怎样正确理解安全\n边际的含义？")))
        assertEquals("An intelligent investor",reflow(glyphs("An intelligent\ninvestor")))
        assertEquals("A long-term investment",reflow(glyphs("A long-term invest-\nment")))
    }
}
