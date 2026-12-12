package com.jf.checkin.logic.aiwen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * 将 [UpimeTimeline.PlaybackState] 当前帧状态高质量绘制到 Android [Canvas] / [Bitmap]。
 */
class UpimeCanvasRenderer(
    private val outWidth: Int,
    private val outHeight: Int,
    private val images: Map<String, Bitmap>
) {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val reusablePath = Path()
    private val reusableRect = RectF()
    private val dashEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)

    fun render(state: UpimeTimeline.PlaybackState, target: Bitmap) {
        val canvas = Canvas(target)
        val page = state.currentPage()

        val viewLeft: Float
        val viewTop: Float
        val viewW: Float
        val viewH: Float
        val zr = page.viewRect
        if (zr != null && zr.width > 16f && zr.height > 16f) {
            viewLeft = zr.left
            viewTop = zr.top
            viewW = zr.width
            viewH = zr.height
        } else {
            viewLeft = 0f
            viewTop = page.scrollY
            viewW = state.viewportWidth
            viewH = state.viewportHeight
        }

        // 1. 填充底色
        canvas.drawColor(page.bgColorArgb)

        // 2. 映射到逻辑画布坐标系
        canvas.save()
        val scaleX = outWidth.toFloat() / viewW.coerceAtLeast(1f)
        val scaleY = outHeight.toFloat() / viewH.coerceAtLeast(1f)
        canvas.scale(scaleX, scaleY)
        canvas.translate(-viewLeft, -viewTop)

        // 3. 背景纸纹理（方格 / 横线 / 圆点 / 四线三格）
        drawBackgroundPaper(canvas, page.bgPaper, page.bgColorArgb, viewLeft, viewTop, viewW, viewH)

        // 4. 按 zIndex 稳定排序绘制元素
        val sorted = page.elements.values.sortedBy { it.zIndex }
        for (ele in sorted) {
            when (ele) {
                is UpimeTimeline.ImageElement -> drawImage(canvas, ele)
                is UpimeTimeline.StrokeElement -> drawStroke(canvas, ele, page.bgColorArgb)
                is UpimeTimeline.ShapeElement -> drawShape(canvas, ele)
                is UpimeTimeline.TextElement -> drawText(canvas, ele)
            }
        }

        // 5. 激光笔红点（若有）
        page.activeLaser?.let { laser ->
            fillPaint.color = 0x55FF2A2A
            canvas.drawCircle(laser.x, laser.y, 14f, fillPaint)
            fillPaint.color = 0xFFFF2A2A.toInt()
            canvas.drawCircle(laser.x, laser.y, 6f, fillPaint)
        }

        canvas.restore()
    }

    private fun drawBackgroundPaper(
        canvas: Canvas,
        paperAddr: String,
        bgArgb: Int,
        viewLeft: Float,
        viewTop: Float,
        viewW: Float,
        viewH: Float
    ) {
        val name = paperAddr.substringAfterLast('/').lowercase()
        if (name.isEmpty() || name.contains("blank") || name.contains("whiteboard") || name.contains("blackboard")) {
            return
        }
        val isDark = isDarkColor(bgArgb)
        val lineColor = if (isDark) 0x33FFFFFF else 0xFFDCE4EC.toInt()
        paperPaint.color = lineColor
        paperPaint.strokeWidth = 1f
        paperPaint.style = Paint.Style.STROKE

        val right = viewLeft + viewW
        val bottom = viewTop + viewH

        when {
            name.contains("square") -> {
                val step = 40f
                var x = floor(viewLeft / step) * step
                while (x <= right) {
                    canvas.drawLine(x, viewTop, x, bottom, paperPaint)
                    x += step
                }
                var y = floor(viewTop / step) * step
                while (y <= bottom) {
                    canvas.drawLine(viewLeft, y, right, y, paperPaint)
                    y += step
                }
            }
            name.contains("line") -> {
                val step = 48f
                var y = floor(viewTop / step) * step
                while (y <= bottom) {
                    canvas.drawLine(viewLeft, y, right, y, paperPaint)
                    y += step
                }
            }
            name.contains("dot") -> {
                val step = 40f
                paperPaint.style = Paint.Style.FILL
                var y = floor(viewTop / step) * step
                while (y <= bottom) {
                    var x = floor(viewLeft / step) * step
                    while (x <= right) {
                        canvas.drawCircle(x, y, 1.5f, paperPaint)
                        x += step
                    }
                    y += step
                }
            }
            name.contains("english") -> {
                val group = 96f
                val sub = 16f
                var y = floor(viewTop / group) * group
                while (y <= bottom) {
                    for (i in 0..3) {
                        paperPaint.color = if (i == 2) 0x44E06060 else lineColor
                        canvas.drawLine(viewLeft, y + i * sub, right, y + i * sub, paperPaint)
                    }
                    y += group
                }
            }
        }
    }

    private fun drawImage(canvas: Canvas, ele: UpimeTimeline.ImageElement) {
        val bmp = images[ele.addr] ?: images[ele.addr.substringAfterLast('/')] ?: return
        if (ele.width <= 0f || ele.height <= 0f) return
        canvas.save()
        if (ele.rotateDeg != 0f) {
            canvas.rotate(ele.rotateDeg, ele.x + ele.width / 2f, ele.y + ele.height / 2f)
        }
        reusableRect.set(ele.x, ele.y, ele.x + ele.width, ele.y + ele.height)
        canvas.drawBitmap(bmp, null, reusableRect, bitmapPaint)
        canvas.restore()
    }

    private fun drawStroke(canvas: Canvas, ele: UpimeTimeline.StrokeElement, bgArgb: Int) {
        val pts = ele.points
        val count = pts.size / 2
        if (count <= 0) return

        val color = if (ele.isEraser) bgArgb else ele.argb
        canvas.save()
        if (ele.offsetX != 0f || ele.offsetY != 0f) {
            canvas.translate(ele.offsetX, ele.offsetY)
        }

        if (count == 1) {
            fillPaint.color = color
            canvas.drawCircle(pts[0], pts[1], ele.strokeWidth / 2f, fillPaint)
            canvas.restore()
            return
        }

        reusablePath.reset()
        reusablePath.moveTo(pts[0], pts[1])
        if (count == 2) {
            reusablePath.lineTo(pts[2], pts[3])
        } else {
            var prevX = pts[0]
            var prevY = pts[1]
            for (i in 1 until count) {
                val x = pts[i * 2]
                val y = pts[i * 2 + 1]
                val midX = (prevX + x) * 0.5f
                val midY = (prevY + y) * 0.5f
                reusablePath.quadTo(prevX, prevY, midX, midY)
                prevX = x
                prevY = y
            }
            reusablePath.lineTo(prevX, prevY)
        }

        strokePaint.color = color
        strokePaint.strokeWidth = ele.strokeWidth
        strokePaint.pathEffect = if (ele.strokeStyle == 1) dashEffect else null
        canvas.drawPath(reusablePath, strokePaint)
        canvas.restore()
    }

    private fun drawShape(canvas: Canvas, ele: UpimeTimeline.ShapeElement) {
        strokePaint.color = ele.argb
        strokePaint.strokeWidth = ele.strokeWidth
        strokePaint.pathEffect = if (ele.strokeStyle == 1 || ele.shapeType == UpimeTimeline.CMD_DASHED_LINE_GRAPH) {
            dashEffect
        } else {
            null
        }

        canvas.save()
        when (ele.shapeType) {
            UpimeTimeline.CMD_LINE_GRAPH,
            UpimeTimeline.CMD_DASHED_LINE_GRAPH -> {
                if (ele.points.size >= 4) {
                    canvas.drawLine(ele.points[0], ele.points[1], ele.points[2], ele.points[3], strokePaint)
                }
            }
            UpimeTimeline.CMD_ARROW_LINE -> {
                if (ele.points.size >= 4) {
                    val x1 = ele.points[0]
                    val y1 = ele.points[1]
                    val x2 = ele.points[2]
                    val y2 = ele.points[3]
                    canvas.drawLine(x1, y1, x2, y2, strokePaint)
                    val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                    val headLen = (ele.strokeWidth * 4.5f).coerceIn(12f, 28f)
                    val a1 = angle - Math.PI / 6.0
                    val a2 = angle + Math.PI / 6.0
                    strokePaint.pathEffect = null
                    canvas.drawLine(
                        x2, y2,
                        (x2 - headLen * cos(a1)).toFloat(),
                        (y2 - headLen * sin(a1)).toFloat(),
                        strokePaint
                    )
                    canvas.drawLine(
                        x2, y2,
                        (x2 - headLen * cos(a2)).toFloat(),
                        (y2 - headLen * sin(a2)).toFloat(),
                        strokePaint
                    )
                }
            }
            UpimeTimeline.CMD_TRIANGLE -> {
                if (ele.points.size >= 6) {
                    reusablePath.reset()
                    reusablePath.moveTo(ele.points[0], ele.points[1])
                    var i = 2
                    while (i + 1 < ele.points.size) {
                        reusablePath.lineTo(ele.points[i], ele.points[i + 1])
                        i += 2
                    }
                    reusablePath.close()
                    canvas.drawPath(reusablePath, strokePaint)
                }
            }
            UpimeTimeline.CMD_RECT,
            UpimeTimeline.CMD_SQUARE -> {
                if (ele.rotateDeg != 0f) {
                    canvas.rotate(ele.rotateDeg, ele.x + ele.width / 2f, ele.y + ele.height / 2f)
                }
                reusableRect.set(ele.x, ele.y, ele.x + ele.width, ele.y + ele.height)
                canvas.drawRect(reusableRect, strokePaint)
            }
            UpimeTimeline.CMD_ELLIPSE,
            UpimeTimeline.CMD_CIRCLE -> {
                if (ele.rotateDeg != 0f) {
                    canvas.rotate(ele.rotateDeg, ele.x + ele.width / 2f, ele.y + ele.height / 2f)
                }
                reusableRect.set(ele.x, ele.y, ele.x + ele.width, ele.y + ele.height)
                canvas.drawOval(reusableRect, strokePaint)
            }
            UpimeTimeline.CMD_PARALLELOGRAM -> {
                if (ele.rotateDeg != 0f) {
                    canvas.rotate(ele.rotateDeg, ele.x + ele.width / 2f, ele.y + ele.height / 2f)
                }
                val skew = ele.width * 0.2f
                reusablePath.reset()
                reusablePath.moveTo(ele.x + skew, ele.y)
                reusablePath.lineTo(ele.x + ele.width, ele.y)
                reusablePath.lineTo(ele.x + ele.width - skew, ele.y + ele.height)
                reusablePath.lineTo(ele.x, ele.y + ele.height)
                reusablePath.close()
                canvas.drawPath(reusablePath, strokePaint)
            }
            UpimeTimeline.CMD_ARC,
            UpimeTimeline.CMD_SECTOR -> {
                if (ele.points.size >= 4) {
                    reusablePath.reset()
                    reusablePath.moveTo(ele.points[0], ele.points[1])
                    var i = 2
                    while (i + 1 < ele.points.size) {
                        reusablePath.lineTo(ele.points[i], ele.points[i + 1])
                        i += 2
                    }
                    if (ele.shapeType == UpimeTimeline.CMD_SECTOR) reusablePath.close()
                    canvas.drawPath(reusablePath, strokePaint)
                }
            }
        }
        canvas.restore()
    }

    private fun drawText(canvas: Canvas, ele: UpimeTimeline.TextElement) {
        if (ele.text.isEmpty()) return
        textPaint.color = ele.argb
        textPaint.textSize = ele.fontSize.coerceIn(10f, 120f)
        val boxWidth = ele.width.toInt().coerceAtLeast(64)
        val layout = StaticLayout.Builder.obtain(ele.text, 0, ele.text.length, textPaint, boxWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
        canvas.save()
        if (ele.rotateDeg != 0f) {
            canvas.rotate(ele.rotateDeg, ele.x + ele.width / 2f, ele.y + ele.height / 2f)
        }
        canvas.translate(ele.x, ele.y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun isDarkColor(argb: Int): Boolean {
        val r = Color.red(argb)
        val g = Color.green(argb)
        val b = Color.blue(argb)
        val luminance = 0.299 * r + 0.587 * g + 0.114 * b
        return luminance < 128.0
    }
}
