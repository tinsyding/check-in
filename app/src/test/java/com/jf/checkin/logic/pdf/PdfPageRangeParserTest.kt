package com.jf.checkin.logic.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PdfPageRangeParserTest {

    @Test
    fun parsesSingleAndRangesWithMixedSeparators() {
        val result = PdfPageRangeParser.parse("1-3, 5，8~10、12", 15)
        assertNull(result.error)
        assertEquals(setOf(0, 1, 2, 4, 7, 8, 9, 11), result.pages)
    }

    @Test
    fun swapsReversedRange() {
        val result = PdfPageRangeParser.parse("5-3", 10)
        assertNull(result.error)
        assertEquals(setOf(2, 3, 4), result.pages)
    }

    @Test
    fun blankInputReturnsEmptyWithoutError() {
        val result = PdfPageRangeParser.parse("   ", 10)
        assertNull(result.error)
        assertEquals(emptySet<Int>(), result.pages)
    }

    @Test
    fun outOfRangeReturnsError() {
        val result = PdfPageRangeParser.parse("1-11", 10)
        assertNotNull(result.error)
        assertEquals(emptySet<Int>(), result.pages)
    }

    @Test
    fun invalidTokenReturnsError() {
        val result = PdfPageRangeParser.parse("1, abc", 10)
        assertNotNull(result.error)
        assertEquals(emptySet<Int>(), result.pages)
    }
}
