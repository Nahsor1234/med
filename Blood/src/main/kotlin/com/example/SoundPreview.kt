// Lets the sound filter be heard and seen in settings, with a made-up sample
package com.example

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PLAYS = 2

/** Plays the sample with the same effects the player gets. Main thread only. */
internal class SoundPreview(private val context: Context, private val changed: (Boolean) -> Unit) {
    private var loop: ShortArray? = null
    private var track: AudioTrack? = null
    private var effects: List<AudioEffect> = emptyList()
    private var echo = 0f
    private var job: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private val finish = Runnable { stop() }
    var playing = false
        private set

    @Suppress("DEPRECATION")
    fun play(look: SoundLook) {
        stop()
        playing = true
        changed(true)
        job = CoroutineScope(Dispatchers.Main).launch {
            try {
                // Built once per visit to the page
                val data = loop ?: withContext(Dispatchers.IO) { testLoop(loadVoice(context)) }.also { loop = it }
                val made = AudioTrack(
                    AudioManager.STREAM_MUSIC, LOOP_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT, data.size * 2, AudioTrack.MODE_STATIC
                )
                track = made
                made.write(data, 0, data.size)
                made.setLoopPoints(0, data.size / 2, PLAYS - 1)
                use(look)
                made.play()
                // It ends by itself, so nothing keeps playing if the app is left
                handler.postDelayed(finish, LOOP_SECONDS * PLAYS * 1000L)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                BloodLog.error("Sound preview", e)
                stop()
            }
        }
    }

    fun use(look: SoundLook) {
        val current = track ?: return
        clear()
        if (look.changesNothing) return
        effects = soundEffects(current.audioSessionId, look) { effect, level ->
            current.attachAuxEffect(effect)
            current.setAuxEffectSendLevel(level)
            echo = level
        }
    }

    /** False plays the sample without the filter. */
    fun filtered(on: Boolean) {
        effects.forEach { runCatching { it.enabled = on } }
        runCatching { track?.setAuxEffectSendLevel(if (on) echo else 0f) }
    }

    private fun clear() {
        runCatching { track?.setAuxEffectSendLevel(0f) }
        effects.forEach { runCatching { it.release() } }
        effects = emptyList()
        echo = 0f
    }

    fun stop() {
        job?.cancel()
        handler.removeCallbacks(finish)
        clear()
        track?.let { runCatching { it.release() } }
        track = null
        if (playing) {
            playing = false
            changed(false)
        }
    }
}

/** The equaliser drawn as a line: higher means louder. */
internal class CurveView(context: Context) : View(context) {
    private var bands = List(BAND_HERTZ.size) { 0 }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPath = android.graphics.Path()
    private val names = listOf("Deep bass", "Bass", "Voice", "Clarity", "Treble")

    init {
        background = context.rounded(CARD_INSET, 18)
    }

    fun show(look: SoundLook) {
        bands = look.bands
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val density = resources.displayMetrics.density
        val step = width / bands.size.toFloat()
        val middle = (height - 18 * density) / 2f
        val scale = (middle - 10 * density) / 10f
        fun x(i: Int) = step * i + step / 2
        fun y(i: Int) = middle - bands.getOrElse(i) { 0 } * scale
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = EDGE
        canvas.drawLine(10 * density, middle, width - 10 * density, middle, paint)

        // Soft translucent crimson area between baseline and EQ curve
        fillPath.reset()
        fillPath.moveTo(x(0), middle)
        for (i in bands.indices) fillPath.lineTo(x(i), y(i))
        fillPath.lineTo(x(bands.lastIndex), middle)
        fillPath.close()
        paint.style = Paint.Style.FILL
        paint.color = alphaColor(ACCENT, 48)
        canvas.drawPath(fillPath, paint)

        paint.style = Paint.Style.STROKE
        paint.color = ACCENT_LIGHT
        paint.strokeWidth = 2.6f * density
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0 until bands.size - 1) canvas.drawLine(x(i), y(i), x(i + 1), y(i + 1), paint)

        paint.style = Paint.Style.FILL
        for (i in bands.indices) {
            paint.color = alphaColor(ACCENT, 90)
            canvas.drawCircle(x(i), y(i), 8 * density, paint)
            paint.color = ACCENT_LIGHT
            canvas.drawCircle(x(i), y(i), 4.2f * density, paint)
        }
        paint.color = GREY
        paint.textSize = 10 * density
        paint.textAlign = Paint.Align.CENTER
        for (i in bands.indices) canvas.drawText(names[i], x(i), height - 6 * density, paint)
    }
}
