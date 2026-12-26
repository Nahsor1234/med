// Sample picture for the colour filter: left is the original, right is filtered
package com.example

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

private const val W = 640
private const val H = 360

/** A drawn scene with sky, skin, plants, pure colours and black to white. */
fun samplePicture(): Bitmap {
    val bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun colour(value: String) = paint.apply { shader = null; color = Color.parseColor(value) }
    fun gradient(top: Float, bottom: Float, vararg colours: String) = paint.apply {
        color = Color.BLACK
        shader = LinearGradient(0f, top, 0f, bottom, colours.map { Color.parseColor(it) }.toIntArray(), null, Shader.TileMode.CLAMP)
    }

    canvas.drawRect(0f, 0f, W.toFloat(), 300f, gradient(0f, 300f, "#24408E", "#6FA8DC", "#F6B26B"))
    canvas.drawCircle(500f, 90f, 42f, colour("#FFE599"))
    fun hill(colour: String, y: Float, peak: Float) {
        val path = Path().apply {
            moveTo(0f, y)
            quadTo(W * 0.3f, peak, W * 0.62f, y)
            quadTo(W * 0.82f, peak + 40f, W.toFloat(), y - 20f)
            lineTo(W.toFloat(), 300f)
            lineTo(0f, 300f)
            close()
        }
        canvas.drawPath(path, colour(colour))
    }
    hill("#38761D", 240f, 120f)
    hill("#6AA84F", 280f, 190f)
    // A person, to judge skin tones
    canvas.drawCircle(320f, 290f, 70f, colour("#C0392B"))
    canvas.drawCircle(320f, 190f, 58f, colour("#3B2417"))
    canvas.drawCircle(320f, 205f, 48f, colour("#E8B08A"))
    canvas.drawCircle(303f, 198f, 6f, colour("#222222"))
    canvas.drawCircle(337f, 198f, 6f, colour("#222222"))

    listOf("#FF0000", "#FF9900", "#FFFF00", "#00FF00", "#00FFFF", "#0000FF", "#FF00FF", "#FFFFFF")
        .forEachIndexed { i, c -> canvas.drawRect(i * 80f, 300f, (i + 1) * 80f, 330f, colour(c)) }
    for (i in 0..15) {
        val grey = i * 17
        paint.shader = null
        paint.color = Color.rgb(grey, grey, grey)
        canvas.drawRect(i * 40f, 330f, (i + 1) * 40f, H.toFloat(), paint)
    }
    return bitmap
}

class FilterPreview(context: Context) : View(context) {
    private var picture = samplePicture()
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val filtered = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint().apply { color = Color.WHITE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(6f, 0f, 0f, Color.BLACK)
    }
    private var split = 0.5f

    fun setPicture(bitmap: Bitmap) {
        picture = bitmap
        invalidate()
    }

    /** The middle part of the picture that fits this view without stretching. */
    private fun crop(): Rect {
        if (width == 0 || height == 0) return Rect(0, 0, picture.width, picture.height)
        val w = minOf(picture.width, picture.height * width / height)
        val h = minOf(picture.height, picture.width * height / width)
        val x = (picture.width - w) / 2
        val y = (picture.height - h) / 2
        return Rect(x, y, x + w, y + h)
    }

    fun show(matrix: FloatArray?) {
        filtered.colorFilter = matrix?.let { ColorMatrixColorFilter(ColorMatrix(it)) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val edge = width * split
        val whole = Rect(0, 0, width, height)
        val part = crop()
        canvas.drawBitmap(picture, part, whole, plain)
        canvas.save()
        canvas.clipRect(edge, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(picture, part, whole, filtered)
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
