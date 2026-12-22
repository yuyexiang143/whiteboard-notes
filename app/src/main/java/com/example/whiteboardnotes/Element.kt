package com.example.whiteboardnotes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset

/** 色板颜色（ARGB）。 */
val PALETTE_COLORS = listOf(
    0xFF000000.toInt(), // 黑
    0xFF9E9E9E.toInt(), // 灰
    0xFFE53935.toInt(), // 红
    0xFFFB8C00.toInt(), // 橙
    0xFFFDD835.toInt(), // 黄
    0xFF43A047.toInt(), // 绿
    0xFF00ACC1.toInt(), // 青
    0xFF1E88E5.toInt(), // 蓝
    0xFF8E24AA.toInt(), // 紫
    0xFFD81B60.toInt(), // 粉
)

/** 画笔粗细（像素）。 */
val BRUSH_SIZES = listOf(2f, 4f, 8f, 16f, 32f)

/** 白板上的一个内容元素。坐标均为世界坐标（像素）。 */
sealed interface Element {
    /** 一笔：从按下到抬起之间的连续像素点。 */
    data class Stroke(val points: List<Offset>, val color: Int, val width: Float) : Element

    /** 文字块，(x, y) 为文字外框左上角。 */
    data class TextElement(
        val text: String,
        val x: Float,
        val y: Float,
        val color: Int,
        val fontSize: Float,
    ) : Element

    /** 粘贴的图片块，(x, y) 为左上角，大小为世界坐标像素。 */
    data class PasteElement(
        val imageId: String,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
    ) : Element
}

/** 把元素画到任意 android.graphics.Canvas 上（屏幕绘制与框选截图共用）。 */
object BoardRenderer {
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }
    private val path = Path()

    fun drawStroke(canvas: Canvas, stroke: Element.Stroke) {
        if (stroke.points.isEmpty()) return
        if (stroke.points.size == 1) {
            val p = stroke.points[0]
            dotPaint.color = stroke.color
            canvas.drawCircle(p.x, p.y, stroke.width / 2f, dotPaint)
            return
        }
        path.reset()
        path.moveTo(stroke.points[0].x, stroke.points[0].y)
        for (i in 1 until stroke.points.size) {
            path.lineTo(stroke.points[i].x, stroke.points[i].y)
        }
        strokePaint.color = stroke.color
        strokePaint.strokeWidth = stroke.width
        canvas.drawPath(path, strokePaint)
    }

    fun drawText(canvas: Canvas, text: Element.TextElement) {
        textPaint.color = text.color
        textPaint.textSize = text.fontSize
        val fm = textPaint.fontMetrics
        val baseline = text.y - fm.ascent
        canvas.drawText(text.text, text.x, baseline, textPaint)
    }

    fun drawPaste(canvas: Canvas, bitmap: Bitmap, x: Float, y: Float, width: Float, height: Float) {
        canvas.drawBitmap(bitmap, null, RectF(x, y, x + width, y + height), bitmapPaint)
    }

    fun drawElements(canvas: Canvas, elements: List<Element>, bitmaps: Map<String, Bitmap>) {
        for (e in elements) {
            when (e) {
                is Element.Stroke -> drawStroke(canvas, e)
                is Element.TextElement -> drawText(canvas, e)
                is Element.PasteElement -> bitmaps[e.imageId]?.let {
                    drawPaste(canvas, it, e.x, e.y, e.width, e.height)
                }
            }
        }
    }

    /** 返回 (宽度, 高度)，基于默认字体度量。 */
    fun measureText(text: String, fontSize: Float): Pair<Float, Float> {
        textPaint.textSize = fontSize
        val fm = textPaint.fontMetrics
        return textPaint.measureText(text) to (fm.descent - fm.ascent)
    }
}
