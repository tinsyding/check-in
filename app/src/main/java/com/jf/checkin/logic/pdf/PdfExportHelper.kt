package com.jf.checkin.logic.pdf

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import java.io.File
import java.io.IOException
import kotlin.math.max

/**
 * 构造与 PDF `/Difference` 反色 + `/ColorDodge(r, g, b)` 数学完全等价的 Compose ColorFilter。
 *
 * 推导：
 * - 反色：C1 = 1 - C
 * - ColorDodge：C2 = min(1, C1 / (1 - c)) = min(1, k * (1 - C)) = min(1, -k * C + k)
 *   其中 k = 1 / max(0.25, 1 - c)，ColorMatrix 偏移项对应 [0..255] 即 255 * k。
 */
fun buildInvertPreviewColorFilter(whitenColor: WhitenColor?): ColorFilter {
    val kr = if (whitenColor != null) 1f / max(0.25f, 1f - whitenColor.r) else 1f
    val kg = if (whitenColor != null) 1f / max(0.25f, 1f - whitenColor.g) else 1f
    val kb = if (whitenColor != null) 1f / max(0.25f, 1f - whitenColor.b) else 1f

    val matrix = ColorMatrix(
        floatArrayOf(
            -kr, 0f, 0f, 0f, 255f * kr,
            0f, -kg, 0f, 0f, 255f * kg,
            0f, 0f, -kb, 0f, 255f * kb,
            0f, 0f, 0f, 1f, 0f,
        )
    )
    return ColorFilter.colorMatrix(matrix)
}

/**
 * 生成导出 PDF 文件名：保留原文件名并追加 `_inverted.pdf`。
 */
fun buildInvertedPdfFileName(origName: String): String {
    val base = origName.trim()
        .removeSuffix(".pdf")
        .removeSuffix(".PDF")
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .ifBlank { "document" }
    return "${base}_inverted.pdf"
}

/**
 * 将缓存目录中生成的 PDF 保存到系统“下载 (Downloads)”目录。
 * 返回成功提示路径描述。
 */
fun savePdfToDownloads(context: Context, sourceFile: File, displayName: String): Result<String> =
    runCatching {
        if (!sourceFile.exists()) {
            throw IOException("导出文件不存在")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法在下载目录创建文件")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IOException("无法写入下载目录文件")
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
            "Downloads/$displayName"
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS
            )
            if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
                throw IOException("无法访问下载目录")
            }
            val target = uniqueFile(downloadsDir, displayName)
            sourceFile.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }

private fun uniqueFile(dir: File, fileName: String): File {
    var candidate = File(dir, fileName)
    if (!candidate.exists()) return candidate
    val stem = fileName.removeSuffix(".pdf")
    var idx = 1
    while (candidate.exists()) {
        candidate = File(dir, "${stem}_$idx.pdf")
        idx++
    }
    return candidate
}
