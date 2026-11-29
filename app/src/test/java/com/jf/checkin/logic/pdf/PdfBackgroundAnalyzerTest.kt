package com.jf.checkin.logic.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfBackgroundAnalyzerTest {

    private fun solidPixels(width: Int, height: Int, r: Int, g: Int, b: Int): IntArray {
        val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        return IntArray(width * height) { argb }
    }

    @Test
    fun detectsDarkBlackboardBackgroundAndComputesWhitenColor() {
        // 典型深绿灰黑板底色 RGB(32, 48, 40)
        val pixels = solidPixels(40, 40, 32, 48, 40)
        val info = PdfBackgroundAnalyzer.analyzePixels(pixels, 40, 40)

        assertTrue(info.isDark)
        assertNotNull(info.dominantRgb)
        assertEquals(32f, info.dominantRgb!!.r, 0.5f)
        assertEquals(48f, info.dominantRgb!!.g, 0.5f)
        assertEquals(40f, info.dominantRgb!!.b, 0.5f)

        val whiten = PdfBackgroundAnalyzer.computeWhitenColor(info.dominantRgb)
        assertNotNull(whiten)
        assertTrue(whiten!!.g > whiten.r)
        assertTrue(whiten.maxChannel <= 0.55f)
    }

    @Test
    fun pureWhitePageIsNotDark() {
        val pixels = solidPixels(40, 40, 255, 255, 255)
        val info = PdfBackgroundAnalyzer.analyzePixels(pixels, 40, 40)

        assertFalse(info.isDark)
        assertNull(info.dominantRgb)
    }

    @Test
    fun pureBlackBackgroundNeedsNoExtraWhiten() {
        val pixels = solidPixels(40, 40, 2, 2, 2)
        val info = PdfBackgroundAnalyzer.analyzePixels(pixels, 40, 40)

        assertTrue(info.isDark)
        assertNotNull(info.dominantRgb)
        assertNull(PdfBackgroundAnalyzer.computeWhitenColor(info.dominantRgb))
    }

    @Test
    fun medianRgbPicksMiddleChannelValues() {
        val median = PdfBackgroundAnalyzer.medianRgb(
            listOf(
                Rgb255(10f, 100f, 30f),
                Rgb255(40f, 20f, 50f),
                Rgb255(25f, 45f, 40f),
            )
        )
        assertNotNull(median)
        assertEquals(25f, median!!.r, 0.01f)
        assertEquals(45f, median.g, 0.01f)
        assertEquals(40f, median.b, 0.01f)
    }
}
