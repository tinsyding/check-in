package com.jf.checkin.logic.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSBoolean
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 兼容模式（静态图像扁平化）输出质量预设。
 */
enum class CompatQuality(val label: String, val dpi: Int) {
    STANDARD("标准", 200),
    HD("高清", 300),
    ULTRA("超清", 450),
    EXTREME("极致", 600),
}

/**
 * 无损矢量 PDF 反色核心引擎（基于 PDFBox COS 对象层级原地修改），
 * 同时支持“兼容模式”拍照式高分静态图重新封装。
 *
 * 无损矢量原理：
 * 不进行光栅化，完整保留原页面所有矢量文字、图片、书签目录和超链接。
 * 对选中的页面原地执行叠加：
 *   1. 底层：覆盖整个 MediaBox 的纯白矩形（补齐 PDF 默认透明背景）
 *   2. 中间层：将原页面内容流封装为 Form XObject（隔离图形状态，防止污染）
 *   3. 顶层：设置 ExtGState 混合模式为 /Difference，覆盖纯白矩形（|Cb - 1| = 1 - Cb）
 *   4. 增强层（可选）：开启去灰底后，叠加 /ColorDodge 矩形将浅灰/偏色背景漂白为纯白
 */
object PdfInverterEngine {

    private const val MAX_COMPAT_EDGE_PX = 4096f
    private const val MAX_COMPAT_AREA_PX = 16_000_000f

    data class Options(
        val selectedPages: Set<Int>,
        val whitenColor: WhitenColor? = null,
        val pageOrder: List<Int>? = null,
    )

    data class FlattenOptions(
        val selectedPages: Set<Int>,
        val whitenColor: WhitenColor? = null,
        val pageOrder: List<Int>? = null,
        val dpi: Int = CompatQuality.HD.dpi,
        val jpegQuality: Int = 93,
    )

    private val NAME_GROUP = COSName.getPDFName("Group")
    private val NAME_S = COSName.getPDFName("S")
    private val NAME_TRANSPARENCY = COSName.getPDFName("Transparency")
    private val NAME_CS = COSName.getPDFName("CS")
    private val NAME_DEVICE_RGB = COSName.getPDFName("DeviceRGB")
    private val NAME_I = COSName.getPDFName("I")
    private val NAME_K = COSName.getPDFName("K")
    private val NAME_EXT_G_STATE = COSName.getPDFName("ExtGState")
    private val NAME_BM = COSName.getPDFName("BM")
    private val NAME_DIFFERENCE = COSName.getPDFName("Difference")
    private val NAME_COLOR_DODGE = COSName.getPDFName("ColorDodge")
    private val NAME_FORM_TYPE = COSName.getPDFName("FormType")
    private val NAME_FM_ORIG = COSName.getPDFName("FmOrig")
    private val NAME_GS_INV = COSName.getPDFName("GSInv")
    private val NAME_GS_DODGE = COSName.getPDFName("GSDodge")

    /**
     * 对输入 PDF 的指定页码执行无损矢量反色、可选去灰底增强及可选页面重排，输出到目标文件。
     */
    fun invert(
        inputFile: File,
        outputFile: File,
        options: Options,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ) {
        val whitenRgb = options.whitenColor?.clamped()?.takeIf { it.isActive }

        PDDocument.load(inputFile, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            if (doc.isEncrypted) {
                doc.isAllSecurityToBeRemoved = true
            }

            val pageCount = doc.numberOfPages
            val validSelected = options.selectedPages.filterTo(linkedSetOf()) { it in 0 until pageCount }
            val needReorder = isCustomPageOrder(options.pageOrder, pageCount)

            if (validSelected.isEmpty() && !needReorder) {
                doc.save(outputFile)
                return
            }

            val allPages = List(pageCount) { idx -> doc.getPage(idx) }

            val gsInvDict = if (validSelected.isNotEmpty()) {
                COSDictionary().apply {
                    setItem(COSName.TYPE, NAME_EXT_G_STATE)
                    setItem(NAME_BM, NAME_DIFFERENCE)
                }
            } else {
                null
            }

            val gsDodgeDict = if (validSelected.isNotEmpty() && whitenRgb != null) {
                COSDictionary().apply {
                    setItem(COSName.TYPE, NAME_EXT_G_STATE)
                    setItem(NAME_BM, NAME_COLOR_DODGE)
                }
            } else {
                null
            }

            var processed = 0
            val totalSelected = validSelected.size

            for (i in 0 until pageCount) {
                if (i !in validSelected) continue

                val page = allPages[i]
                invertSinglePage(
                    page = page,
                    gsInvDict = gsInvDict!!,
                    gsDodgeDict = gsDodgeDict,
                    whitenRgb = whitenRgb,
                )

                processed++
                onProgress?.invoke(processed, totalSelected)
            }

            if (needReorder) {
                val order = options.pageOrder!!
                for (page in allPages) {
                    materializeInheritedPageProps(page.cosObject)
                }
                for (page in allPages) {
                    doc.pages.remove(page)
                }
                for (origIdx in order) {
                    doc.pages.add(allPages[origIdx])
                }
            }

            doc.save(outputFile)
        }
    }

    private fun invertSinglePage(
        page: PDPage,
        gsInvDict: COSDictionary,
        gsDodgeDict: COSDictionary?,
        whitenRgb: WhitenColor?,
    ) {
        val pageDict = page.cosObject
        val mediaBox = page.mediaBox
        val x = mediaBox.lowerLeftX
        val y = mediaBox.lowerLeftY
        val width = mediaBox.width
        val height = mediaBox.height
        val x1 = x + width
        val y1 = y + height

        // 1. 提取原页面内容流并封装为 Form XObject
        val originalBytes = readPageContentBytes(page)
        val origResources = lookupInherited(pageDict, COSName.RESOURCES) ?: COSDictionary()

        val formStream = createFlateStream(originalBytes).apply {
            setItem(COSName.TYPE, COSName.XOBJECT)
            setItem(COSName.SUBTYPE, COSName.FORM)
            setItem(NAME_FORM_TYPE, COSInteger.ONE)
            setItem(
                COSName.BBOX,
                COSArray().apply {
                    add(COSFloat(x))
                    add(COSFloat(y))
                    add(COSFloat(x1))
                    add(COSFloat(y1))
                },
            )
            setItem(COSName.RESOURCES, origResources)
            setItem(NAME_GROUP, createTransparencyGroup())
        }

        // 2. 为页面设置 RGB 透明组与新的独立资源字典（避免与原资源命名冲突）
        pageDict.setItem(NAME_GROUP, createTransparencyGroup())

        val xObjectMap = COSDictionary().apply {
            setItem(NAME_FM_ORIG, formStream)
        }
        val extGStateMap = COSDictionary().apply {
            setItem(NAME_GS_INV, gsInvDict)
            if (gsDodgeDict != null) {
                setItem(NAME_GS_DODGE, gsDodgeDict)
            }
        }
        val newResources = COSDictionary().apply {
            setItem(COSName.XOBJECT, xObjectMap)
            setItem(NAME_EXT_G_STATE, extGStateMap)
        }
        pageDict.setItem(COSName.RESOURCES, newResources)

        // 3. 构造绘制指令流：纯白底 -> 原页面 Form -> /Difference 纯白遮罩 [-> /ColorDodge 去灰底]
        val rect = "${fmtNum(x)} ${fmtNum(y)} ${fmtNum(width)} ${fmtNum(height)} re"
        val bgOps = "q\n1 1 1 rg\n$rect\nf\nQ\n"
        val fgOps = "q\n/FmOrig Do\nQ\n"
        val overlayOps = "q\n/GSInv gs\n1 1 1 rg\n$rect\nf\nQ\n"

        val contentArray = COSArray().apply {
            add(createFlateStream(bgOps.toByteArray(Charsets.US_ASCII)))
            add(createFlateStream(fgOps.toByteArray(Charsets.US_ASCII)))
            add(createFlateStream(overlayOps.toByteArray(Charsets.US_ASCII)))
        }

        if (whitenRgb != null && gsDodgeDict != null) {
            val dodgeOps =
                "q\n/GSDodge gs\n${fmtNum(whitenRgb.r)} ${fmtNum(whitenRgb.g)} ${fmtNum(whitenRgb.b)} rg\n$rect\nf\nQ\n"
            contentArray.add(createFlateStream(dodgeOps.toByteArray(Charsets.US_ASCII)))
        }

        pageDict.setItem(COSName.CONTENTS, contentArray)
    }

    private fun createTransparencyGroup(): COSDictionary = COSDictionary().apply {
        setItem(COSName.TYPE, NAME_GROUP)
        setItem(NAME_S, NAME_TRANSPARENCY)
        setItem(NAME_CS, NAME_DEVICE_RGB)
        setItem(NAME_I, COSBoolean.FALSE)
        setItem(NAME_K, COSBoolean.FALSE)
    }

    private fun createFlateStream(bytes: ByteArray): COSStream {
        val stream = COSStream()
        stream.createOutputStream(COSName.FLATE_DECODE).use { out ->
            out.write(bytes)
        }
        return stream
    }

    private fun readPageContentBytes(page: PDPage): ByteArray {
        val out = ByteArrayOutputStream()
        val iter = page.contentStreams
        var first = true
        while (iter.hasNext()) {
            val pdStream = iter.next()
            val bytes = pdStream.createInputStream().use { it.readBytes() }
            if (!first) {
                out.write('\n'.code)
            }
            out.write(bytes)
            first = false
        }
        return out.toByteArray()
    }

    private fun lookupInherited(pageDict: COSDictionary, key: COSName): COSBase? {
        var current: COSDictionary? = pageDict
        val visited = HashSet<COSDictionary>()
        while (current != null && visited.add(current)) {
            val direct = current.getItem(key)
            if (direct != null) {
                return direct
            }
            val parent = current.getDictionaryObject(COSName.PARENT)
            current = parent as? COSDictionary
        }
        return null
    }

    private fun materializeInheritedPageProps(pageDict: COSDictionary) {
        val keys = listOf(COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE)
        for (key in keys) {
            if (pageDict.getItem(key) == null) {
                val inherited = lookupInherited(pageDict, key)
                if (inherited != null) {
                    pageDict.setItem(key, inherited)
                }
            }
        }
    }

    internal fun isCustomPageOrder(pageOrder: List<Int>?, totalPages: Int): Boolean {
        if (pageOrder == null || pageOrder.size != totalPages) return false
        val seen = BooleanArray(totalPages)
        var changed = false
        for (i in 0 until totalPages) {
            val idx = pageOrder[i]
            if (idx !in 0 until totalPages || seen[idx]) return false
            seen[idx] = true
            if (idx != i) changed = true
        }
        return changed
    }

    internal fun fmtNum(n: Float): String {
        if (!n.isFinite()) return "0"
        val bd = BigDecimal.valueOf(n.toDouble())
            .setScale(4, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
    }

    /**
     * 对 ARGB_8888 像素数组原地执行与 PDF `/Difference` + `/ColorDodge` 完全等价的变换。
     * 使用 256 项查表法（LUT），高分辨率画布也能在数毫秒内完成。
     */
    fun applyInvertAndWhitenPixels(pixels: IntArray, whitenColor: WhitenColor?) {
        val clamped = whitenColor?.clamped()?.takeIf { it.isActive }
        val lutR = buildChannelLut(clamped?.r ?: 0f)
        val lutG = buildChannelLut(clamped?.g ?: 0f)
        val lutB = buildChannelLut(clamped?.b ?: 0f)

        for (i in pixels.indices) {
            val argb = pixels[i]
            val a = argb and 0xFF000000.toInt()
            val r = lutR[(argb ushr 16) and 0xFF]
            val g = lutG[(argb ushr 8) and 0xFF]
            val b = lutB[argb and 0xFF]
            pixels[i] = a or (r shl 16) or (g shl 8) or b
        }
    }

    private fun buildChannelLut(w: Float): IntArray {
        val lut = IntArray(256)
        val denom = if (w > 0f) max(0.25f, 1f - w) else 1f
        for (v in 0..255) {
            val inv = 255 - v
            lut[v] = if (w > 0f) {
                min(255, (inv.toFloat() / denom).roundToInt())
            } else {
                inv
            }
        }
        return lut
    }

    /**
     * 兼容模式（拍照式扁平化封装）：
     * 逐页按目标 DPI 高分辨率渲染为静态图，应用等价反色与去灰底后编码为高质量 JPEG，
     * 再按原页面物理尺寸（72 DPI PostScript pt）重新封装为标准 PDF，100% 兼容各类打印店驱动与老旧阅读器。
     */
    fun exportFlattened(
        inputFile: File,
        outputFile: File,
        options: FlattenOptions,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ) {
        val whitenRgb = options.whitenColor?.clamped()?.takeIf { it.isActive }
        val dpi = options.dpi.coerceIn(72, 600)
        val jpegQuality = options.jpegQuality.coerceIn(50, 98)

        ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { pdfRenderer ->
                val totalPages = pdfRenderer.pageCount
                val order = if (isCustomPageOrder(options.pageOrder, totalPages)) {
                    options.pageOrder!!
                } else {
                    List(totalPages) { it }
                }

                PDDocument().use { outDoc ->
                    for ((pos, origIdx) in order.withIndex()) {
                        val (pageWidthPt, pageHeightPt, jpegBytes) = pdfRenderer.openPage(origIdx).use { page ->
                            val baseW = max(1, page.width).toFloat()
                            val baseH = max(1, page.height).toFloat()

                            // 按目标 DPI 计算渲染倍率，同时受限于移动端单边与总像素安全上限防止 OOM
                            val desiredScale = dpi.toFloat() / 72f
                            val maxEdge = max(baseW, baseH)
                            val baseArea = max(1f, baseW * baseH)
                            val scale = min(
                                desiredScale,
                                min(
                                    MAX_COMPAT_EDGE_PX / maxEdge,
                                    sqrt(MAX_COMPAT_AREA_PX / baseArea),
                                ),
                            )
                            val targetW = max(1, (baseW * scale).roundToInt())
                            val targetH = max(1, (baseH * scale).roundToInt())

                            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                                if (origIdx in options.selectedPages) {
                                    val pixels = IntArray(targetW * targetH)
                                    bitmap.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                                    applyInvertAndWhitenPixels(pixels, whitenRgb)
                                    bitmap.setPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                                }

                                val bytes = ByteArrayOutputStream().use { out ->
                                    bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                                    out.toByteArray()
                                }
                                Triple(baseW, baseH, bytes)
                            } finally {
                                bitmap.recycle()
                            }
                        }

                        val pdImage = JPEGFactory.createFromByteArray(outDoc, jpegBytes)
                        val outPage = PDPage(PDRectangle(pageWidthPt, pageHeightPt))
                        outDoc.addPage(outPage)
                        PDPageContentStream(outDoc, outPage).use { cs ->
                            cs.drawImage(pdImage, 0f, 0f, pageWidthPt, pageHeightPt)
                        }

                        onProgress?.invoke(pos + 1, order.size)
                    }

                    outDoc.save(outputFile)
                }
            }
        }
    }
}
