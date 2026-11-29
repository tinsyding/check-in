package com.jf.checkin.logic.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfInverterEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createSamplePdf(pageWidths: List<Float>): File {
        val file = tempFolder.newFile("sample_${System.nanoTime()}.pdf")
        PDDocument().use { doc ->
            for (w in pageWidths) {
                doc.addPage(PDPage(PDRectangle(w, 400f)))
            }
            doc.save(file)
        }
        return file
    }

    @Test
    fun invertsOnlySelectedPagesWithDifferenceAndOptionalColorDodge() {
        val input = createSamplePdf(listOf(300f, 320f, 340f))
        val output = tempFolder.newFile("out_invert.pdf")
        val progressEvents = mutableListOf<Pair<Int, Int>>()

        PdfInverterEngine.invert(
            inputFile = input,
            outputFile = output,
            options = PdfInverterEngine.Options(
                selectedPages = setOf(0, 2),
                whitenColor = WhitenColor(0.2f, 0.25f, 0.22f),
            ),
        ) { done, total ->
            progressEvents.add(done to total)
        }

        assertEquals(listOf(1 to 2, 2 to 2), progressEvents)

        PDDocument.load(output).use { doc ->
            assertEquals(3, doc.numberOfPages)

            // 第 0 页与第 2 页被封装为 Form XObject 并注入 Difference + ColorDodge
            for (idx in listOf(0, 2)) {
                val pageDict = doc.getPage(idx).cosObject
                val group = pageDict.getDictionaryObject(COSName.getPDFName("Group")) as? COSDictionary
                assertNotNull(group)
                assertEquals(COSName.getPDFName("Transparency"), group!!.getDictionaryObject(COSName.getPDFName("S")))
                assertEquals(COSName.getPDFName("DeviceRGB"), group.getDictionaryObject(COSName.getPDFName("CS")))

                val resources = pageDict.getDictionaryObject(COSName.RESOURCES) as? COSDictionary
                assertNotNull(resources)
                val xObjects = resources!!.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
                assertNotNull(xObjects?.getDictionaryObject(COSName.getPDFName("FmOrig")))

                val extGState = resources.getDictionaryObject(COSName.getPDFName("ExtGState")) as? COSDictionary
                val gsInv = extGState?.getDictionaryObject(COSName.getPDFName("GSInv")) as? COSDictionary
                val gsDodge = extGState?.getDictionaryObject(COSName.getPDFName("GSDodge")) as? COSDictionary
                assertEquals(COSName.getPDFName("Difference"), gsInv?.getDictionaryObject(COSName.getPDFName("BM")))
                assertEquals(COSName.getPDFName("ColorDodge"), gsDodge?.getDictionaryObject(COSName.getPDFName("BM")))

                val contents = pageDict.getDictionaryObject(COSName.CONTENTS) as? COSArray
                assertNotNull(contents)
                assertEquals(4, contents!!.size())
            }

            // 第 1 页未选中，保持原样
            val untouchedDict = doc.getPage(1).cosObject
            assertNull(untouchedDict.getDictionaryObject(COSName.getPDFName("Group")))
        }
    }

    @Test
    fun reordersPagesAccurately() {
        val input = createSamplePdf(listOf(200f, 300f, 400f))
        val output = tempFolder.newFile("out_reorder.pdf")

        PdfInverterEngine.invert(
            inputFile = input,
            outputFile = output,
            options = PdfInverterEngine.Options(
                selectedPages = setOf(2),
                pageOrder = listOf(2, 0, 1),
            ),
        )

        PDDocument.load(output).use { doc ->
            assertEquals(3, doc.numberOfPages)
            assertEquals(400f, doc.getPage(0).mediaBox.width, 0.1f)
            assertEquals(200f, doc.getPage(1).mediaBox.width, 0.1f)
            assertEquals(300f, doc.getPage(2).mediaBox.width, 0.1f)

            // 原第 2 页现在位于位置 0，且应已被反色（3 个内容流：无 ColorDodge）
            val contents = doc.getPage(0).cosObject.getDictionaryObject(COSName.CONTENTS) as? COSArray
            assertNotNull(contents)
            assertEquals(3, contents!!.size())
        }
    }

    @Test
    fun outputFileNameAppendsInvertedSuffix() {
        assertEquals("lecture_inverted.pdf", buildInvertedPdfFileName("lecture.pdf"))
        assertEquals("board_inverted.pdf", buildInvertedPdfFileName("board.PDF"))
        assertTrue(buildInvertedPdfFileName("   ").endsWith("_inverted.pdf"))
    }

    @Test
    fun lutInvertAndWhitenMatchesDifferenceAndColorDodgeFormula() {
        val pixels = intArrayOf(
            0xFF000000.toInt(), // 纯黑 -> 反色纯白
            0xFFFFFFFF.toInt(), // 纯白 -> 反色纯黑（ColorDodge 不变淡）
            0xFF333333.toInt(), // 约 20% 灰底 (51) -> 反色 204，配合 whiten=0.20 漂白为 255
        )
        PdfInverterEngine.applyInvertAndWhitenPixels(pixels, WhitenColor(0.20f, 0.20f, 0.20f))

        assertEquals(0xFFFFFFFF.toInt(), pixels[0])
        assertEquals(0xFF000000.toInt(), pixels[1])
        assertEquals(0xFFFFFFFF.toInt(), pixels[2])
    }
}
