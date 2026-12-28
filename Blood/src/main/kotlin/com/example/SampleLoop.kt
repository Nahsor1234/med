// The 20 second test loop for the sound filter: generated here, plus one downloaded voice clip
package com.example

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.lagradost.cloudstream3.app
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

internal const val LOOP_RATE = 44100
internal const val LOOP_SECONDS = 20
private const val VOICE_URL = "https://raw.githubusercontent.com/Nahsor1234/med/main/voice.mp3"
private const val VOICE_FILE = "blood_voice.mp3"

/** Stereo mix in floating point. pan: -1 left, 1 right. */
private class Mix {
    val left = FloatArray(LOOP_RATE * LOOP_SECONDS)
    val right = FloatArray(LOOP_RATE * LOOP_SECONDS)
    private val noise = Random(7)

    fun add(start: Double, sound: FloatArray, pan: Double, gain: Double) {
        val first = (start * LOOP_RATE).toInt()
        val l = (gain * minOf(1.0, 1 - pan)).toFloat()
        val r = (gain * minOf(1.0, 1 + pan)).toFloat()
        for (i in 0 until minOf(sound.size, left.size - first)) {
            left[first + i] += sound[i] * l
            right[first + i] += sound[i] * r
        }
    }

    private fun make(seconds: Double, at: (Double) -> Double) =
        FloatArray((seconds * LOOP_RATE).toInt()) { at(it.toDouble() / LOOP_RATE).toFloat() }

    fun kick() = make(0.45) { t -> sin(2 * PI * (52 * t + 3 * (1 - exp(-t * 30)))) * exp(-t * 7) }

    /** Noise with most of the low part removed, for cymbals. */
    fun hat(seconds: Double = 0.08, fade: Double = 60.0): FloatArray {
        var a = noise.nextDouble() * 2 - 1
        var b = noise.nextDouble() * 2 - 1
        return make(seconds) { t ->
            val c = noise.nextDouble() * 2 - 1
            val high = (c - 2 * b + a) / 3
            a = b
            b = c
            high * exp(-t * fade)
        }
    }

    fun burst(seconds: Double, fade: Double) = make(seconds) { t -> (noise.nextDouble() * 2 - 1) * exp(-t * fade) }

    fun tone(hertz: Double, seconds: Double, fade: Double, vararg harmonics: Double): FloatArray {
        val weights = if (harmonics.isEmpty()) doubleArrayOf(1.0, 0.4, 0.2) else harmonics
        return make(seconds) { t ->
            var sum = 0.0
            for (k in weights.indices) sum += weights[k] * sin(2 * PI * hertz * (k + 1) * t)
            sum * minOf(1.0, t * 200) * exp(-t * fade) * minOf(1.0, (seconds - t) * 100)
        }
    }

    fun groove(from: Double, to: Double, gain: Double) {
        val bass = doubleArrayOf(55.0, 55.0, 73.4, 65.4)
        val low = doubleArrayOf(220.0, 220.0, 293.7, 261.6)
        val high = doubleArrayOf(329.6, 329.6, 440.0, 392.0)
        var n = 0
        while (from + n * 2.0 / 3 < to - 0.01) {
            val s = from + n * 2.0 / 3
            val c = (n / 2) % 4
            add(s, kick(), 0.0, 0.55 * gain)
            add(s + 1.0 / 3, hat(), if (n % 2 == 1) 0.6 else -0.6, 0.3 * gain)
            add(s, tone(bass[c], 0.62, 2.0, 1.0, 0.5, 0.15), 0.0, 0.3 * gain)
            add(s, tone(low[c] * 2, 0.6, 4.0), -0.9, 0.11 * gain)
            add(s + 1.0 / 3, tone(high[c] * 2, 0.4, 6.0), 0.9, 0.11 * gain)
            if (n % 2 == 1) add(s, burst(0.15, 28.0), 0.0, 0.2 * gain)
            n++
        }
    }
}

/** [voice] is mono at [LOOP_RATE], or null to leave the spoken part out. Returns stereo 16-bit. */
internal fun testLoop(voice: FloatArray?): ShortArray {
    val mix = Mix()
    mix.groove(0.0, 6.0, 1.0)
    // Quiet part: a soft pad and the voice
    listOf(220.0 to -0.7, 261.6 to 0.0, 329.6 to 0.7).forEach { (hertz, pan) ->
        mix.add(6.0, mix.tone(hertz, 5.8, 0.15, 1.0, 0.2), pan, 0.025)
    }
    for (s in 6..10 step 2) mix.add(s.toDouble(), mix.tone(55.0, 1.6, 1.0), 0.0, 0.08)
    if (voice != null) {
        val loudest = voice.maxOfOrNull { abs(it) }?.takeIf { it > 0 } ?: 1f
        mix.add(6.2, voice, 0.0, 0.3 / loudest)
    }
    // Loud hit, full band and bells from side to side
    mix.add(12.0, mix.kick(), 0.0, 0.9)
    mix.add(12.0, mix.hat(1.2, 4.0), 0.0, 0.5)
    mix.groove(12.0, 17.3, 1.15)
    val bells = doubleArrayOf(1760.0, 2093.0, 2637.0, 3136.0)
    for (i in 0 until 10) mix.add(12.3 + i * 0.5, mix.tone(bells[i % 4], 0.5, 6.0, 1.0, 0.3), if (i % 2 == 1) -1.0 else 1.0, 0.1)
    // One dry clap, then silence to hear the echo
    mix.add(18.0, mix.burst(0.1, 45.0), 0.0, 0.6)

    var peak = 0f
    for (i in mix.left.indices) peak = maxOf(peak, abs(mix.left[i]), abs(mix.right[i]))
    val scale = 0.75f * 32767 / maxOf(peak, 0.001f)
    return ShortArray(mix.left.size * 2) {
        val side = if (it % 2 == 0) mix.left else mix.right
        (side[it / 2] * scale).toInt().toShort()
    }
}

/** Turns the MP3 into mono samples at [LOOP_RATE]. */
private fun decode(file: File): FloatArray {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(file.absolutePath)
        var format = extractor.getTrackFormat(0)
        extractor.selectTrack(0)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: "audio/mpeg")
        codec = decoder
        decoder.configure(format, null, null, 0)
        decoder.start()
        val bytes = ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        val deadline = System.currentTimeMillis() + 5000
        while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
            check(System.currentTimeMillis() < deadline) { "Decoding took too long" }
            if (!inputDone) {
                val index = decoder.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val out = decoder.dequeueOutputBuffer(info, 10_000)
            if (out >= 0) {
                val chunk = ByteArray(info.size)
                decoder.getOutputBuffer(out)!!.apply { position(info.offset) }.get(chunk)
                bytes.write(chunk)
                decoder.releaseOutputBuffer(out, false)
            } else if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                format = decoder.outputFormat
            }
        }
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val pcm = java.nio.ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer()
        val frames = pcm.limit() / channels
        check(frames > 1) { "The clip is empty" }
        // Straight-line resampling is enough for a short test clip
        return FloatArray((frames.toLong() * LOOP_RATE / rate).toInt()) {
            val at = it.toDouble() * rate / LOOP_RATE
            val i = at.toInt().coerceAtMost(frames - 2)
            val part = (at - i).toFloat()
            (pcm.get(i * channels) * (1 - part) + pcm.get((i + 1) * channels) * part) / 32768f
        }
    } finally {
        runCatching { codec?.stop() }
        codec?.release()
        extractor.release()
    }
}

/** The spoken line, downloaded once. Null when offline or unreadable. */
internal suspend fun loadVoice(context: Context): FloatArray? {
    val file = File(context.filesDir, VOICE_FILE)
    return try {
        if (!file.exists()) {
            val response = app.get(VOICE_URL)
            check(response.isSuccessful) { "HTTP ${response.code}" }
            file.writeBytes(response.body.bytes())
        }
        decode(file)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        BloodLog.add("Sample voice not loaded: ${e.message}")
        file.delete() // try the download again next time
        null
    }
}
