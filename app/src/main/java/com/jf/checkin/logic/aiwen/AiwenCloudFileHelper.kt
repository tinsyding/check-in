package com.jf.checkin.logic.aiwen

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * 爱问云个人云盘与微课本地文件工具：
 * - 解析 ContentResolver 中选定文件的展示名、大小与 MIME 类型；
 * - 管理 `cacheDir/aiwen_cloud_downloads/` 缓存文件；
 * - 按需将下载的文件转存到系统 `Download/爱问云云盘`（兼容 Android 8/9 与 10+）。
 */
object AiwenCloudFileHelper {

    const val DOWNLOAD_CACHE_DIR = "aiwen_cloud_downloads"
    const val DOWNLOAD_SUBDIR = "爱问云云盘"
    const val MINI_VIDEO_SUBDIR = "爱问云微课"

    private val ILLEGAL_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    data class PickedLocalFile(
        val uri: Uri,
        val displayName: String,
        val size: Long,
        val mimeType: String
    )

    data class DownloadedCloudFile(
        val file: File,
        val displayName: String,
        val mimeType: String,
        val isPdf: Boolean,
        val isVideo: Boolean = false,
        val subDir: String = DOWNLOAD_SUBDIR,
        val durationMs: Long = 0L
    )

    fun inspectPickedFile(resolver: ContentResolver, uri: Uri, fallbackName: String = "未命名文件"): PickedLocalFile {
        var name = ""
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx).orEmpty()
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
            }
        }
        if (size <= 0L) {
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) size = afd.length
                }
            }
        }
        if (size <= 0L) {
            // 兜底按流统计真实字节数，确保后续 OSS fixed-length / 分片上传准确
            resolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(16384)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    total += n
                }
                size = total
            }
        }
        val safeName = name.trim().ifEmpty { fallbackName }
        val mime = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: guessMimeType(safeName)
        return PickedLocalFile(uri = uri, displayName = safeName, size = size, mimeType = mime)
    }

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isEmpty() || ext == fileName.lowercase(Locale.ROOT)) {
            return "application/octet-stream"
        }
        return when (ext) {
            "pdf" -> "application/pdf"
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "mp3" -> "audio/mpeg"
            "zip" -> "application/zip"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    fun sanitizeFileName(rawName: String, fallback: String = "未命名文件"): String {
        val cleaned = ILLEGAL_CHARS.replace(rawName, "_").trim()
        return cleaned.ifEmpty { fallback }
    }

    fun normalizeMiniVideoName(rawTitle: String): String {
        val cleaned = sanitizeFileName(rawTitle, "微课视频")
        val dot = cleaned.lastIndexOf('.')
        val stem = if (dot > 0) cleaned.substring(0, dot) else cleaned
        return "${stem.ifBlank { "微课视频" }}.mp4"
    }

    fun createDownloadCacheFile(cacheDir: File, displayName: String): Pair<File, String> {
        val dir = File(cacheDir, DOWNLOAD_CACHE_DIR)
        if (!dir.exists()) dir.mkdirs()
        val safeName = sanitizeFileName(displayName)
        val dot = safeName.lastIndexOf('.')
        val stem = if (dot > 0) safeName.substring(0, dot) else safeName
        val ext = if (dot > 0) safeName.substring(dot) else ""
        var candidate = File(dir, safeName)
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$idx$ext")
            idx++
        }
        return candidate to safeName
    }

    fun clearDownloadCache(cacheDir: File) {
        File(cacheDir, DOWNLOAD_CACHE_DIR).listFiles()?.forEach { it.delete() }
    }

    fun saveToDownloads(context: Context, downloaded: DownloadedCloudFile): Result<String> = runCatching {
        if (!downloaded.file.exists()) throw IOException("下载文件不存在")
        val targetSubDir = downloaded.subDir.ifBlank { DOWNLOAD_SUBDIR }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, downloaded.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, downloaded.mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$targetSubDir"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法在下载目录创建文件")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    downloaded.file.inputStream().use { input -> input.copyTo(out) }
                } ?: throw IOException("无法写入下载目录文件")
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                if (resolver.update(uri, done, null, null) != 1) {
                    throw IOException("无法完成下载目录保存")
                }
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
            "Download/$targetSubDir/${downloaded.displayName}"
        } else {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val subDir = File(root, targetSubDir)
            if (!subDir.exists() && !subDir.mkdirs()) {
                throw IOException("无法创建下载目录")
            }
            val target = uniqueFile(subDir, downloaded.displayName)
            downloaded.file.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }

    private fun uniqueFile(dir: File, displayName: String): File {
        var candidate = File(dir, displayName)
        if (!candidate.exists()) return candidate
        val dot = displayName.lastIndexOf('.')
        val stem = if (dot > 0) displayName.substring(0, dot) else displayName
        val ext = if (dot > 0) displayName.substring(dot) else ""
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$idx$ext")
            idx++
        }
        return candidate
    }
}
