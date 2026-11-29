package com.jf.checkin.logic.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfDocumentMergerTest {

    @Test
    fun naturalSortOrdersNumericSuffixesCorrectly() {
        val input = listOf("IMG_10.jpg", "IMG_2.jpg", "img_1.jpg", "IMG_20.jpg", "IMG_3.jpg")
        val sorted = input.sortedWith { a, b -> PdfDocumentMerger.naturalCompare(a, b) }
        assertEquals(
            listOf("img_1.jpg", "IMG_2.jpg", "IMG_3.jpg", "IMG_10.jpg", "IMG_20.jpg"),
            sorted,
        )
    }

    @Test
    fun computeImagePageSizeScalesLongEdgeToA4() {
        val (pw, ph) = PdfDocumentMerger.computeImagePageSize(1000, 2000)
        assertEquals(420.95f, pw, 0.05f)
        assertEquals(841.89f, ph, 0.05f)

        val (lw, lh) = PdfDocumentMerger.computeImagePageSize(1600, 900)
        assertEquals(841.89f, lw, 0.05f)
        assertEquals(473.56f, lh, 0.05f)
    }

    @Test
    fun detectsPdfAndImageTypesByExtensionOrMime() {
        assertTrue(PdfDocumentMerger.isPdfFile("notes.PDF", ""))
        assertTrue(PdfDocumentMerger.isPdfFile("doc", "application/pdf"))
        assertFalse(PdfDocumentMerger.isPdfFile("photo.jpg", "image/jpeg"))

        assertTrue(PdfDocumentMerger.isImageFile("board.webp", ""))
        assertTrue(PdfDocumentMerger.isImageFile("shot", "image/png"))
        assertFalse(PdfDocumentMerger.isImageFile("archive.zip", "application/zip"))
    }
}
