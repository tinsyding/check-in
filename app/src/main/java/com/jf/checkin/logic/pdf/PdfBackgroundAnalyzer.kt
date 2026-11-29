package com.jf.checkin.logic.pdf

import android.graphics.Bitmap
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 归一化 RGB（每个通道范围 0f..0.75f），用于 PDF /ColorDodge 去灰底参数。
 */
data class WhitenColor(
    val r: Float,
    val g: Float,
    val b: Float,
) {
    fun clamped(): WhitenColor = WhitenColor(
        r = r.coerceIn(0f, MAX_WHITEN),
        g = g.coerceIn(0f, MAX_WHITEN),
        b = b.coerceIn(0f, MAX_WHITEN),
    )

    val isActive: Boolean
        get() = r > 0f || g > 0f || b > 0f

    val maxChannel: Float
        get() = max(r, max(g, b))

    fun toHex(): String = rgbFractionToHex(r, g, b)

    companion object {
        const val MAX_WHITEN = 0.75f

        fun uniform(strength: Float): WhitenColor? {
            val clamped = strength.coerceIn(0f, MAX_WHITEN)
            return if (clamped > 0f) WhitenColor(clamped, clamped, clamped) else null
        }

        fun rgbFractionToHex(r: Float, g: Float, b: Float): String {
            val ri = (r * 255f).roundToInt().coerceIn(0, 255)
            val gi = (g * 255f).roundToInt().coerceIn(0, 255)
            val bi = (b * 255f).roundToInt().coerceIn(0, 255)
            return String.format("#%02X%02X%02X", ri, gi, bi)
        }
    }
}

/**
 * 原始像素空间（0..255）的 RGB 均值。
 */
data class Rgb255(
    val r: Float,
    val g: Float,
    val b: Float,
) {
    fun toHex(): String = WhitenColor.rgbFractionToHex(r / 255f, g / 255f, b / 255f)
}

data class PageBackgroundInfo(
    val isDark: Boolean,
    val dominantRgb: Rgb255?,
    val dominantDarkRatio: Float,
    val darkRatio: Float,
)

/**
 * 页面暗底识别与黑板背景色提取算法（与原 PDF 项目逻辑保持一致）。
 */
object PdfBackgroundAnalyzer {

    private class Bucket {
        var count: Int = 0
        var sumR: Long = 0
        var sumG: Long = 0
        var sumB: Long = 0
    }

    fun analyzeBitmap(bitmap: Bitmap): PageBackgroundInfo {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return PageBackgroundInfo(false, null, 0f, 0f)
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return analyzePixels(pixels, width, height)
    }

    /**
     * 纯像素数组分析（ARGB_8888），便于在 JVM 单元测试中直接验证。
     */
    fun analyzePixels(pixels: IntArray, width: Int, height: Int): PageBackgroundInfo {
        if (width <= 0 || height <= 0 || pixels.size < width * height) {
            return PageBackgroundInfo(false, null, 0f, 0f)
        }

        val step = max(1, floor(sqrt((width * height).toDouble() / 4000.0)).toInt())
        val buckets = HashMap<Int, Bucket>()
        var totalSampled = 0
        var darkPixels = 0

        val padX = if (width > 8) 2 else 0
        val padY = if (height > 8) 2 else 0

        var y = padY
        while (y < height - padY) {
            val rowOffset = y * width
            var x = padX
            while (x < width - padX) {
                totalSampled++
                val argb = pixels[rowOffset + x]
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF

                val lum = 0.299 * r + 0.587 * g + 0.114 * b
                if (lum < 115.0) {
                    darkPixels++
                }

                if (r <= 170 && g <= 170 && b <= 170) {
                    val kr = (r shr 2) shl 2
                    val kg = (g shr 2) shl 2
                    val kb = (b shr 2) shl 2
                    val key = (kr shl 16) or (kg shl 8) or kb
                    val bucket = buckets.getOrPut(key) { Bucket() }
                    bucket.count++
                    bucket.sumR += r
                    bucket.sumG += g
                    bucket.sumB += b
                }
                x += step
            }
            y += step
        }

        if (totalSampled == 0) {
            return PageBackgroundInfo(false, null, 0f, 0f)
        }

        var best: Bucket? = null
        for (bucket in buckets.values) {
            if (best == null || bucket.count > best.count) {
                best = bucket
            }
        }

        val darkRatio = darkPixels.toFloat() / totalSampled.toFloat()
        val dominantDarkRatio = if (best != null) best.count.toFloat() / totalSampled.toFloat() else 0f
        val isDark = darkRatio >= 0.45f || dominantDarkRatio >= 0.35f

        val dominantRgb = if (best != null && dominantDarkRatio >= 0.18f) {
            Rgb255(
                r = best.sumR.toFloat() / best.count.toFloat(),
                g = best.sumG.toFloat() / best.count.toFloat(),
                b = best.sumB.toFloat() / best.count.toFloat(),
            )
        } else {
            null
        }

        return PageBackgroundInfo(
            isDark = isDark,
            dominantRgb = dominantRgb,
            dominantDarkRatio = dominantDarkRatio,
            darkRatio = darkRatio,
        )
    }

    /**
     * 根据检测到的原始暗背景色（0..255）计算 /ColorDodge 漂白参数。
     * 若背景已接近纯黑（max <= 6）则返回 null，表示无需额外去灰底。
     */
    fun computeWhitenColor(avgRgb: Rgb255?): WhitenColor? {
        if (avgRgb == null || max(avgRgb.r, max(avgRgb.g, avgRgb.b)) <= 6f) {
            return null
        }
        // 叠加约 2% 容差，消除压缩噪点导致的边缘残留灰斑
        val margin = 5f / 255f
        return WhitenColor(
            r = min(0.55f, avgRgb.r / 255f + margin),
            g = min(0.55f, avgRgb.g / 255f + margin),
            b = min(0.55f, avgRgb.b / 255f + margin),
        )
    }

    /**
     * 对多页暗底主背景色取中位数，避免个别异常页拉偏结果。
     */
    fun medianRgb(samples: List<Rgb255>): Rgb255? {
        if (samples.isEmpty()) return null
        fun median(values: List<Float>): Float {
            val sorted = values.sorted()
            return sorted[sorted.size / 2]
        }
        return Rgb255(
            r = median(samples.map { it.r }),
            g = median(samples.map { it.g }),
            b = median(samples.map { it.b }),
        )
    }
}
