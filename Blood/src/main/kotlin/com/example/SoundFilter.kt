// Android audio effects on the player's sound. Unofficial, and support differs between phones.
package com.example

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import org.json.JSONObject
import java.lang.ref.WeakReference

fun SoundLook.json(): JSONObject = JSONObject().put("name", name).put("bass", bass).put("voice", voice)
    .put("treble", treble).put("boost", boost).put("surround", surround).put("hall", hall)

fun soundFrom(o: JSONObject) = SoundLook(
    o.optString("name").trim().take(24).ifEmpty { EDITED },
    o.optInt("bass"), o.optInt("voice"), o.optInt("treble"),
    o.optInt("boost"), o.optInt("surround"), o.optInt("hall")
).clamped()

fun parseSound(text: String): SoundLook? {
    val json = Regex("\\{[^{}]*\\}").find(text)?.value ?: return null
    val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
    if (listOf("bass", "voice", "treble", "boost", "surround", "hall").none { !o.optDouble(it).isNaN() }) return null
    return soundFrom(o)
}

fun askSoundPrompt(wanted: String) = """
You are setting up a sound filter for an Android video player.
The sound I want: ${wanted.trim().ifEmpty { "clear speech and a fuller sound for films" }}

Settings you control (integers only):
- bass: -10 to 10 dB, below 250 Hz.
- voice: -10 to 10 dB, 250 Hz to 4 kHz, where speech is.
- treble: -10 to 10 dB, above 4 kHz.
- boost: 0 to 100, extra bass boost.
- surround: 0 to 100, wider sound on headphones.
- hall: 0 to 100, echo of a large hall. 0 for normal viewing.

Prefer small changes, as large boosts distort. Only these settings exist.
Reply with only this JSON, no other text:
{"name": "short name", "bass": 0, "voice": 0, "treble": 0, "boost": 0, "surround": 0, "hall": 0}
""".trimIndent()

/** Follows the playing audio session. All calls are made on the main thread. */
object SoundFilter {
    private val effects = ArrayList<AudioEffect>()
    private var session = 0
    private var applied: SoundLook? = null
    private var player = WeakReference<Any>(null)
    private var usesAux = false

    fun follow(current: Any, store: Store) {
        val api = exoPlayer(current)
        val id = api.getMethod("getAudioSessionId").invoke(current) as Int
        val look = store.soundLook
        if (id <= 0 || (id == session && look == applied && player.get() === current)) return
        release()
        session = id
        applied = look
        player = WeakReference(current)
        if (look.changesNothing) return

        add("equaliser") {
            Equalizer(0, id).also { equaliser ->
                val range = equaliser.bandLevelRange
                for (band in 0 until equaliser.numberOfBands) {
                    val hertz = equaliser.getCenterFreq(band.toShort()) / 1000
                    val level = (look.gainAt(hertz) * 100).coerceIn(range[0].toInt(), range[1].toInt())
                    equaliser.setBandLevel(band.toShort(), level.toShort())
                }
            }
        }
        if (look.boost > 0) add("bass boost") {
            BassBoost(0, id).also { it.setStrength((look.boost * 10).toShort()) }
        }
        if (look.surround > 0) add("surround") {
            Virtualizer(0, id).also { it.setStrength((look.surround * 10).toShort()) }
        }
        if (look.hall > 0) add("hall") {
            // An echo is an "auxiliary" effect: the player sends part of its sound to it
            PresetReverb(1, 0).also {
                it.preset = PresetReverb.PRESET_LARGEHALL
                sendTo(current, it.id, look.hall / 100f)
                usesAux = true
            }
        }
        BloodLog.add("SOUND filter ${look.name}: ${effects.size} effects on")
    }

    /** Call after the setting changes. */
    fun update(store: Store) {
        applied = null
        try {
            player.get()?.let { follow(it, store) }
        } catch (e: Throwable) {
            BloodLog.error("SOUND filter", e)
        }
    }

    fun release() {
        effects.forEach { runCatching { it.release() } }
        effects.clear()
        if (usesAux) player.get()?.let { runCatching { sendTo(it, 0, 0f) } }
        usesAux = false
        session = 0
        applied = null
    }

    private fun exoPlayer(target: Any) =
        Class.forName("androidx.media3.exoplayer.ExoPlayer", false, target.javaClass.classLoader)

    private fun sendTo(target: Any, effect: Int, level: Float) {
        val info = Class.forName("androidx.media3.common.AuxEffectInfo", false, target.javaClass.classLoader)
        val value = info.getConstructor(Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
            .newInstance(effect, level)
        exoPlayer(target).getMethod("setAuxEffectInfo", info).invoke(target, value)
    }

    // One effect a phone does not support must not stop the others
    private fun add(what: String, make: () -> AudioEffect) {
        try {
            effects.add(make().also { it.enabled = true })
        } catch (e: Throwable) {
            BloodLog.add("SOUND $what not available: ${e.javaClass.simpleName}")
        }
    }
}
