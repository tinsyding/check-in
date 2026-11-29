package com.jf.checkin.logic.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 线程安全的 Android PdfRenderer 封装，提供缩略图懒加载缓存与快速低分采样。
 */
class PdfThumbnailRenderer private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) : Closeable {

    val pageCount: Int = renderer.pageCount

    private val mutex = Mutex()
    @Volatile
    private var closed = false

    // 按字节大小限制缓存（约 16 MB），避免几百页 PDF 占用过多内存
    private val thumbnailCache = object : LruCache<Int, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    suspend fun getThumbnail(pageIndex: Int, maxWidth: Int = 360): Bitmap? {
        if (closed || pageIndex !in 0 until pageCount) return null
        thumbnailCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return it }

        return renderPage(pageIndex, maxWidth)?.also { bmp ->
            if (!closed) {
                thumbnailCache.put(pageIndex, bmp)
            }
        }
    }

    /**
     * 用于后台暗底/背景色分析的快速采样（优先复用已缓存缩略图，否则按小尺寸离屏渲染，不写入主缓存）。
     */
    suspend fun samplePage(pageIndex: Int, maxWidth: Int = 80): Bitmap? {
        if (closed || pageIndex !in 0 until pageCount) return null
        thumbnailCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return it }
        return renderPage(pageIndex, maxWidth)
    }

    private suspend fun renderPage(pageIndex: Int, maxWidth: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (closed || pageIndex !in 0 until pageCount) return@withLock null
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        val srcW = max(1, page.width)
                        val srcH = max(1, page.height)
                        val scale = min(maxWidth.toFloat() / srcW.toFloat(), 2f)
                        val targetW = max(1, (srcW * scale).roundToInt())
                        val targetH = max(1, (srcH * scale).roundToInt())

                        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }.getOrNull()
            }
        }

    override fun close() {
        closed = true
        thumbnailCache.evictAll()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }

    companion object {
        fun open(file: File): PdfThumbnailRenderer {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(pfd)
            } catch (t: Throwable) {
                runCatching { pfd.close() }
                throw t
            }
            return PdfThumbnailRenderer(pfd, renderer)
        }
    }
}
