// Preview for the video filter: left is the original, right is filtered
package com.example

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

class FilterPreview(context: Context) : View(context) {
    private var picture: Bitmap? = null

    /** Shown while there is no picture. */
    var message = "Loading picture\u2026"
        set(value) {
            field = value
            invalidate()
        }
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val filtered = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint().apply { color = Color.WHITE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(6f, 0f, 0f, Color.BLACK)
    }
    private var split = 0.5f

    fun setPicture(bitmap: Bitmap?) {
        picture = bitmap
        invalidate()
    }

    /** The middle part of the picture that fits this view without stretching. */
    private fun crop(image: Bitmap): Rect {
        if (width == 0 || height == 0) return Rect(0, 0, image.width, image.height)
        val w = minOf(image.width, image.height * width / height).coerceAtLeast(1)
        val h = minOf(image.height, image.width * height / width).coerceAtLeast(1)
        val x = (image.width - w) / 2
        val y = (image.height - h) / 2
        return Rect(x, y, x + w, y + h)
    }

    fun show(matrix: FloatArray?) {
        filtered.colorFilter = matrix?.let { ColorMatrixColorFilter(ColorMatrix(it)) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val image = picture
        if (image == null) {
            text.textSize = 13 * resources.displayMetrics.density
            text.textAlign = Paint.Align.CENTER
            canvas.drawText(message, width / 2f, height / 2f, text)
            return
        }
        val edge = width * split
        val whole = Rect(0, 0, width, height)
        val part = crop(image)
        canvas.drawBitmap(image, part, whole, plain)
        canvas.save()
        canvas.clipRect(edge, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(image, part, whole, filtered)
        canvas.restore()
        val density = resources.displayMetrics.density
        canvas.drawRect(edge - density, 0f, edge + density, height.toFloat(), line)
        canvas.drawCircle(edge, height / 2f, 9 * density, line)
        text.textSize = 12 * density
        text.textAlign = Paint.Align.LEFT
        canvas.drawText("Before", 10 * density, 20 * density, text)
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText("After", width - 10 * density, 20 * density, text)
    }

    // Drag to compare
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        if (width > 0) split = (event.x / width).coerceIn(0f, 1f)
        invalidate()
        return true
    }
}
