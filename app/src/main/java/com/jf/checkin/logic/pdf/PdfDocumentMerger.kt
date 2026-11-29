package com.jf.checkin.logic.pdf

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 将一个或多个输入文件（PDF / 图片 / 混合）统一转换为工作 PDF 文件：
 * - 单个 PDF：零重编码直接透传，保留完整书签、超链接与元数据；
 * - 图片或多个文件：按自然文件名排序，自动校正图片 EXIF 方向并合并为标准 PDF。
 */
object PdfDocumentMerger {

    private const val A4_LONG_PT = 841.89f
    private const val MAX_IMAGE_EDGE_PX = 4096

    data class MergedResult(
        val file: File,
        val displayName: String,
        val size: Long,
        val sourceCount: Int,
    )

    private data class ResolvedInput(
        val uri: Uri,
        val name: String,
        val isPdf: Boolean,
        val isImage: Boolean,
    )

    fun buildWorkingPdf(
        context: Context,
        uris: List<Uri>,
        outputFile: File,
    ): MergedResult {
        val resolver = context.contentResolver
        val resolved = uris.mapNotNull { uri ->
            val name = queryDisplayName(resolver, uri) ?: "file"
            val mime = resolver.getType(uri).orEmpty().lowercase()
            val isPdf = isPdfFile(name, mime)
            val isImage = !isPdf && isImageFile(name, mime)
            if (isPdf || isImage) ResolvedInput(uri, name, isPdf, isImage) else null
        }

        if (resolved.isEmpty()) {
            throw IllegalArgumentException("请选择有效的 PDF 或图片文件")
        }

        // 单个 PDF：直接流式复制，保留原文档结构与书签
        if (resolved.size == 1 && resolved[0].isPdf) {
            val single = resolved[0]
            resolver.openInputStream(single.uri)?.use { input ->
                outputFile.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IOException("无法读取所选 PDF 文件")
            if (outputFile.length() <= 0L) {
                throw IOException("所选 PDF 文件为空")
            }
            return MergedResult(
                file = outputFile,
                displayName = single.name,
                size = outputFile.length(),
                sourceCount = 1,
            )
        }

        // 多文件按自然文件名排序（IMG_2.jpg 在 IMG_10.jpg 前）
        val ordered = if (resolved.size > 1) {
            resolved.sortedWith { a, b -> naturalCompare(a.name, b.name) }
        } else {
            resolved
        }

        val openedSourceDocs = mutableListOf<PDDocument>()
        val tempPdfFiles = mutableListOf<File>()
        val merger = PDFMergerUtility()

        try {
            PDDocument().use { mergedDoc ->
                for ((idx, item) in ordered.withIndex()) {
                    if (item.isPdf) {
                        val tmpPdf = File(outputFile.parentFile, "merge_src_$idx.pdf")
                        tempPdfFiles.add(tmpPdf)
                        resolver.openInputStream(item.uri)?.use { input ->
                            tmpPdf.outputStream().use { out -> input.copyTo(out) }
                        } ?: throw IOException("无法读取文件：${item.name}")

                        val srcDoc = PDDocument.load(tmpPdf, MemoryUsageSetting.setupTempFileOnly())
                        if (srcDoc.isEncrypted) {
                            srcDoc.isAllSecurityToBeRemoved = true
                        }
                        openedSourceDocs.add(srcDoc)
                        merger.appendDocument(mergedDoc, srcDoc)
                    } else if (item.isImage) {
                        embedImageUriAsPage(resolver, mergedDoc, item.uri)
                    }
                }

                if (mergedDoc.numberOfPages <= 0) {
                    throw IOException("未能从所选文件中读取到有效页面")
                }
                mergedDoc.save(outputFile)
            }
        } finally {
            openedSourceDocs.forEach { runCatching { it.close() } }
            tempPdfFiles.forEach { runCatching { it.delete() } }
        }

        val firstBase = ordered[0].name.replace(Regex("\\.[^.]+$"), "").ifBlank { "images" }
        val displayName = if (ordered.size == 1) {
            "$firstBase.pdf"
        } else {
            "$firstBase 等 ${ordered.size} 个文件.pdf"
        }

        return MergedResult(
            file = outputFile,
            displayName = displayName,
            size = outputFile.length(),
            sourceCount = ordered.size,
        )
    }

    private fun embedImageUriAsPage(
        resolver: ContentResolver,
        doc: PDDocument,
        uri: Uri,
    ) {
        val orientation = readExifOrientation(resolver, uri)

        // 先读取尺寸计算安全采样率，防止超大照片 OOM
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) {
            throw IOException("无法解码图片")
        }

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > MAX_IMAGE_EDGE_PX) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IOException("无法解码图片")

        val oriented = applyExifOrientation(decoded, orientation)
        if (oriented !== decoded) {
            decoded.recycle()
        }

        // 在纯白底上合成（处理 PNG/WebP 透明通道）再编码为高质量 JPEG
        val flattened = if (oriented.hasAlpha()) {
            Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888).also { bg ->
                val canvas = Canvas(bg)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(oriented, 0f, 0f, null)
                oriented.recycle()
            }
        } else {
            oriented
        }

        val imgWidth = flattened.width
        val imgHeight = flattened.height
        val jpegBytes = ByteArrayOutputStream().use { out ->
            flattened.compress(Bitmap.CompressFormat.JPEG, 94, out)
            flattened.recycle()
            out.toByteArray()
        }

        val (pageW, pageH) = computeImagePageSize(imgWidth, imgHeight)
        val pdImage = JPEGFactory.createFromByteArray(doc, jpegBytes)
        val page = PDPage(PDRectangle(pageW, pageH))
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
            cs.drawImage(pdImage, 0f, 0f, pageW, pageH)
        }
    }

    private fun readExifOrientation(resolver: ContentResolver, uri: Uri): Int {
        return runCatching {
            resolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else {
                    null
                }
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    internal fun isPdfFile(name: String, mimeType: String): Boolean {
        return mimeType == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)
    }

    internal fun isImageFile(name: String, mimeType: String): Boolean {
        if (mimeType.startsWith("image/")) return true
        val lower = name.lowercase()
        return lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") ||
            lower.endsWith(".png") ||
            lower.endsWith(".webp") ||
            lower.endsWith(".gif") ||
            lower.endsWith(".bmp") ||
            lower.endsWith(".heic") ||
            lower.endsWith(".heif")
    }

    /**
     * 按 A4 比例（长边 841.89 pt）计算图片对应的 PDF 物理页面尺寸，保持原纵横比不裁切。
     */
    internal fun computeImagePageSize(imgWidth: Int, imgHeight: Int): Pair<Float, Float> {
        val w = max(1, imgWidth).toFloat()
        val h = max(1, imgHeight).toFloat()
        val scale = A4_LONG_PT / max(w, h)
        val outW = ((w * scale) * 100f).roundToInt() / 100f
        val outH = ((h * scale) * 100f).roundToInt() / 100f
        return outW to outH
    }

    /**
     * 自然文件名排序比较器（不区分大小写，数字片段按数值大小比较，如 IMG_2 < IMG_10）。
     */
    internal fun naturalCompare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val lenA = a.length
        val lenB = b.length

        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]
            if (ca.isDigit() && cb.isDigit()) {
                var endA = ia
                while (endA < lenA && a[endA].isDigit()) endA++
                var endB = ib
                while (endB < lenB && b[endB].isDigit()) endB++

                val numA = a.substring(ia, endA).trimStart('0')
                val numB = b.substring(ib, endB).trimStart('0')
                if (numA.length != numB.length) {
                    return numA.length - numB.length
                }
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp

                val rawLenDiff = (endA - ia) - (endB - ib)
                if (rawLenDiff != 0) return rawLenDiff

                ia = endA
                ib = endB
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                ia++
                ib++
            }
        }
        return (lenA - ia) - (lenB - ib)
    }
}
