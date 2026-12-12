package com.jf.checkin.logic.aiwen

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.jf.checkin.data.remote.AiwenClassroomClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * 爱问云课堂板书 PDF 构建与导出工具。
 *
 * - 先导出至应用缓存目录 `cacheDir/aiwen_board_exports/`，避免未处理的黑底板书污染系统下载目录；
 * - 用户可在结果弹窗中按需一键送入「PDF 无损反色」、调用系统分享，或保存到系统 `Download/爱问云板书`。
 */
object AiwenBoardPdfBuilder {

    const val EXPORT_CACHE_DIR = "aiwen_board_exports"
    const val DOWNLOAD_SUBDIR = "爱问云板书"

    private val IMAGE_PATH_REGEX = Regex("(?i).+\\.(png|jpe?g|gif|bmp)(\\?.*)?")
    private val ILLEGAL_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    data class BoardTypeSelection(
        val normalBoard: Boolean = true,
        val smallBoard: Boolean = true,
        val coursewareNotes: Boolean = true
    ) {
        val hasAny: Boolean get() = normalBoard || smallBoard || coursewareNotes

        fun includes(kind: Int): Boolean = when (kind) {
            0 -> normalBoard
            1 -> smallBoard
            2 -> coursewareNotes
            else -> false
        }
    }

    data class BoardPage(
        val kind: Int,
        val group: Int,
        val index: Int,
        val time: Long,
        val path: String
    )

    data class ExportedBoardPdf(
        val file: File,
        val displayName: String,
        val lessonTitle: String
    )

    internal fun sortPages(pages: List<BoardPage>, sortByType: Boolean): List<BoardPage> {
        return if (sortByType) {
            pages.sortedWith(
                compareBy<BoardPage>({ it.kind }, { it.group }, { it.index }, { it.time })
            )
        } else {
            pages.sortedBy { it.time }
        }
    }

    fun extractPages(
        data: JSONObject,
        sortByType: Boolean,
        types: BoardTypeSelection
    ): List<BoardPage> {
        val rawPages = ArrayList<BoardPage>()

        fun addIfImage(kind: Int, group: Int, index: Int, time: Long, path: String) {
            if (IMAGE_PATH_REGEX.matches(path)) {
                rawPages.add(BoardPage(kind, group, index, time, path))
            }
        }

        val commands = data.optJSONArray("cmds") ?: JSONArray()
        for (i in 0 until commands.length()) {
            val c = commands.optJSONArray(i) ?: continue
            if (c.optInt(1) == 215) {
                addIfImage(0, 0, i, c.optLong(7), c.optString(6))
            }
        }

        val coursewares = data.optJSONArray("coursewares") ?: JSONArray()
        for (i in 0 until coursewares.length()) {
            val cw = coursewares.optJSONObject(i) ?: continue
            val notes = cw.optJSONArray("bs") ?: JSONArray()
            for (j in 0 until notes.length()) {
                val note = notes.optJSONObject(j) ?: continue
                addIfImage(2, i, note.optInt("pageno", j), note.optLong("BsTime"), note.optString("path"))
            }
        }

        val smallBoards = data.optJSONArray("smallboards") ?: JSONArray()
        for (i in 0 until smallBoards.length()) {
            val obj = smallBoards.optJSONObject(i) ?: continue
            val entries = obj.optJSONArray("bs")
            if (entries != null && entries.length() > 0 && entries.optJSONObject(0) != null) {
                for (j in 0 until entries.length()) {
                    val entry = entries.optJSONObject(j) ?: continue
                    addIfImage(1, i, j, entry.optLong("BsTime"), entry.optString("path"))
                }
                continue
            }
            val time = obj.optLong("BsTime", obj.optLong("time"))
            val keys = obj.keys()
            while (keys.hasNext()) {
                when (val v = obj.opt(keys.next())) {
                    is String -> addIfImage(1, i, 0, time, v)
                    is JSONArray -> {
                        for (j in 0 until v.length()) {
                            addIfImage(1, i, j, time, v.optString(j))
                        }
                    }
                }
            }
        }

        if (rawPages.isEmpty()) throw AiwenClassroomClient.Problem("没有可导出的板书")

        val filtered = rawPages.filter { types.includes(it.kind) }
        if (filtered.isEmpty()) throw AiwenClassroomClient.Problem("没有所选类型的板书")

        val sorted = sortPages(filtered, sortByType)

        val prefix = data.optString("pathprefix").replace(Regex("/+$"), "")
        return sorted.map { page ->
            if (!page.path.startsWith("https://") && prefix.isNotEmpty()) {
                page.copy(path = "$prefix/${page.path.replaceFirst(Regex("^/+"), "")}")
            } else {
                page
            }
        }
    }

    fun sanitizePdfBaseName(title: String): String {
        var name = ILLEGAL_NAME_CHARS.replace(title, "_").trim()
        if (name.isEmpty()) name = "课堂板书"
        if (name.length > 62) name = name.substring(0, 62)
        return name
    }

    fun createCacheFile(cacheDir: File, title: String): Pair<File, String> {
        val dir = File(cacheDir, EXPORT_CACHE_DIR)
        if (!dir.exists()) dir.mkdirs()
        val base = sanitizePdfBaseName(title)
        val displayName = "$base.pdf"
        var candidate = File(dir, displayName)
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$suffix.pdf")
            suffix++
        }
        return candidate to displayName
    }

    fun clearExportCache(cacheDir: File) {
        File(cacheDir, EXPORT_CACHE_DIR).listFiles()?.forEach { it.delete() }
    }

    fun writePdfToCache(
        cacheDir: File,
        lessonTitle: String,
        boardData: JSONObject,
        sortByType: Boolean,
        types: BoardTypeSelection,
        onProgress: (String) -> Unit,
        downloadFn: (String) -> ByteArray = AiwenClassroomClient::download
    ): ExportedBoardPdf {
        val pages = extractPages(boardData, sortByType, types)
        val (file, displayName) = createCacheFile(cacheDir, lessonTitle)
        var success = false
        try {
            BufferedOutputStream(FileOutputStream(file)).use { out ->
                val writer = StreamingPdfWriter(out)
                writer.render(pages, onProgress, downloadFn)
            }
            success = true
            return ExportedBoardPdf(file = file, displayName = displayName, lessonTitle = lessonTitle)
        } finally {
            if (!success) file.delete()
        }
    }

    private class StreamingPdfWriter(private val out: OutputStream) {
        private val offsets = ArrayList<Long>()
        private var position = 0L

        private fun writeAscii(text: String) {
            val bytes = text.toByteArray(StandardCharsets.US_ASCII)
            out.write(bytes)
            position += bytes.size
        }

        private fun writeObject(body: String) {
            offsets.add(position)
            writeAscii("${offsets.size} 0 obj\n$body")
        }

        private fun appendImagePage(rawData: ByteArray, pageNumber: Int) {
            var data = rawData
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, opts)
            var w = opts.outWidth
            var h = opts.outHeight
            if (w < 1 || h < 1) throw AiwenClassroomClient.Problem("第 $pageNumber 页图片无效")

            if (opts.outMimeType != "image/jpeg") {
                opts.inJustDecodeBounds = false
                opts.inSampleSize = 1
                while (w.toLong() * h / opts.inSampleSize / opts.inSampleSize > 10_000_000L) {
                    opts.inSampleSize *= 2
                }
                opts.inMutable = true
                val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, opts)
                    ?: throw AiwenClassroomClient.Problem("第 $pageNumber 页无法解码")
                try {
                    w = bitmap.width
                    h = bitmap.height
                    if (bitmap.hasAlpha()) {
                        Canvas(bitmap).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
                    }
                    val encoded = ByteArrayOutputStream()
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, encoded)) {
                        throw AiwenClassroomClient.Problem("图片转换失败")
                    }
                    data = encoded.toByteArray()
                } finally {
                    bitmap.recycle()
                }
            }

            val scale = minOf(1.0, 14400.0 / maxOf(w, h))
            val width = maxOf(1, (w * scale).toInt())
            val height = maxOf(1, (h * scale).toInt())
            val id = offsets.size + 1

            writeObject(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $width $height] " +
                    "/Resources << /XObject << /I ${id + 1} 0 R >> >> /Contents ${id + 2} 0 R >>\nendobj\n"
            )
            writeObject(
                "<< /Type /XObject /Subtype /Image /Width $w /Height $h " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${data.size} >>\nstream\n"
            )
            out.write(data)
            position += data.size
            writeAscii("\nendstream\nendobj\n")

            val draw = "q $width 0 0 $height 0 0 cm /I Do Q\n"
            writeObject("<< /Length ${draw.length} >>\nstream\n${draw}endstream\nendobj\n")
        }

        fun render(
            pages: List<BoardPage>,
            onProgress: (String) -> Unit,
            downloadFn: (String) -> ByteArray
        ) {
            writeAscii("%PDF-1.4\n")
            writeObject("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
            val kids = StringBuilder()
            for (i in pages.indices) {
                kids.append(i * 3 + 3).append(" 0 R ")
            }
            writeObject("<< /Type /Pages /Count ${pages.size} /Kids [$kids] >>\nendobj\n")
            for (i in pages.indices) {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                onProgress("第 ${i + 1} / ${pages.size} 页")
                appendImagePage(downloadFn(pages[i].path), i + 1)
            }
            val xrefStart = position
            val size = offsets.size + 1
            writeAscii("xref\n0 $size\n0000000000 65535 f \n")
            for (offset in offsets) {
                writeAscii(String.format(Locale.ROOT, "%010d 00000 n \n", offset))
            }
            writeAscii("trailer\n<< /Size $size /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
        }
    }

    /**
     * 按需将缓存中的板书 PDF 转存到系统 `Download/爱问云板书` 目录（兼容 Android 8/9 与 10+）。
     */
    fun savePdfToDownloads(context: Context, pdf: ExportedBoardPdf): Result<String> = runCatching {
        if (!pdf.file.exists()) throw IOException("导出的板书文件不存在")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, pdf.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法在下载目录创建文件")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    pdf.file.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IOException("无法写入下载目录文件")
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                if (resolver.update(uri, done, null, null) != 1) {
                    throw IOException("无法完成下载目录文件保存")
                }
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
            "Download/$DOWNLOAD_SUBDIR/${pdf.displayName}"
        } else {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val subDir = File(root, DOWNLOAD_SUBDIR)
            if (!subDir.exists() && !subDir.mkdirs()) {
                throw IOException("无法创建下载目录")
            }
            val target = uniqueFile(subDir, pdf.displayName)
            pdf.file.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }

    private fun uniqueFile(dir: File, displayName: String): File {
        var candidate = File(dir, displayName)
        if (!candidate.exists()) return candidate
        val stem = displayName.removeSuffix(".pdf")
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$index.pdf")
            index++
        }
        return candidate
    }
}
