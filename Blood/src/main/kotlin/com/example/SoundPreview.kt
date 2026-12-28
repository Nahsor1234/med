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
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

private const val RATE = 44100
private const val SECONDS = 4
private const val PLAYS = 4

/** Four seconds of drums, bass, a voice-like sound and cymbals, in stereo. */
private fun sample(): ShortArray {
    val frames = RATE * SECONDS
    val out = ShortArray(frames * 2)
    val noise = Random(7)
    var last = 0.0
    val notes = doubleArrayOf(110.0, 110.0, 147.0, 131.0)
    for (i in 0 until frames) {
        val t = i.toDouble() / RATE
        val beat = t % 0.5
        val kick = sin(2 * PI * (55 * beat + 3 * (1 - exp(-beat * 30)))) * exp(-beat * 9)
        val bass = sin(2 * PI * notes[t.toInt() % 4] * t) * 0.5
        // Harmonics shaped a little like a vowel, spoken in short syllables
        val syllable = sin(PI * ((t * 4) % 1.0)).let { it * it }
        var voice = 0.0
        for (k in 1..16) {
            val hertz = 170.0 * k
            val weight = exp(-((hertz - 700) / 300).let { it * it }) + 0.6 * exp(-((hertz - 1900) / 500).let { it * it }) + 0.08
            voice += weight * sin(2 * PI * hertz * t) / 3
        }
        voice *= syllable * if (t < 2) 0.8 else 0.35 // quieter later, to hear "even out volume"
        val random = noise.nextDouble() * 2 - 1
        val hat = (random - last) * exp(-((t + 0.25) % 0.5) * 40)
        last = random
        val left = kick * 0.55 + bass * 0.3 + voice * 0.45 + hat * 0.22 + sin(2 * PI * 440 * t) * 0.05
        val right = kick * 0.55 + bass * 0.3 + voice * 0.45 + hat * 0.12 + sin(2 * PI * 659 * t) * 0.05
        out[i * 2] = (left.coerceIn(-1.0, 1.0) * 17000).toInt().toShort()
        out[i * 2 + 1] = (right.coerceIn(-1.0, 1.0) * 17000).toInt().toShort()
    }
    return out
}

/** Plays the sample with the same effects the player gets. Main thread only. */
internal class SoundPreview(private val changed: (Boolean) -> Unit) {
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
                val data = withContext(Dispatchers.Default) { sample() }
                val made = AudioTrack(
                    AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT, data.size * 2, AudioTrack.MODE_STATIC
                )
                track = made
                made.write(data, 0, data.size)
                made.setLoopPoints(0, data.size / 2, PLAYS - 1)
                use(look)
                made.play()
                // It ends by itself, so nothing keeps playing if the app is left
                handler.postDelayed(finish, SECONDS * PLAYS * 1000L)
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
    private val names = listOf("Deep bass", "Bass", "Voice", "Clarity", "Treble")

    init {
        background = context.rounded(CARD, 16)
    }

    fun show(look: SoundLook) {
        bands = look.bands
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val step = width / bands.size.toFloat()
        val middle = (height - 16 * density) / 2f
        val scale = (middle - 8 * density) / 10f
        fun x(i: Int) = step * i + step / 2
        fun y(i: Int) = middle - bands.getOrElse(i) { 0 } * scale
        paint.strokeWidth = density
        paint.color = EDGE
        canvas.drawLine(0f, middle, width.toFloat(), middle, paint)
        paint.color = ACCENT
        paint.strokeWidth = 3 * density
        for (i in 0 until bands.size - 1) canvas.drawLine(x(i), y(i), x(i + 1), y(i + 1), paint)
        for (i in bands.indices) canvas.drawCircle(x(i), y(i), 5 * density, paint)
        paint.color = GREY
        paint.textSize = 10 * density
        paint.textAlign = Paint.Align.CENTER
        for (i in bands.indices) canvas.drawText(names[i], x(i), height - 5 * density, paint)
    }
}
