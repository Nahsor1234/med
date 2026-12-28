// Android audio effects on the player's sound. Unofficial, and support differs between phones.
package com.example

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

fun SoundLook.json(): JSONObject = JSONObject().put("name", name).put("bands", JSONArray(bands))
    .put("boost", boost).put("surround", surround).put("hall", hall).put("room", room).put("even", even)

fun soundFrom(o: JSONObject): SoundLook {
    // Sounds saved by version 20 have bass, voice and treble instead of bands
    val saved = o.optJSONArray("bands")
    val bass = o.optInt("bass")
    val voice = o.optInt("voice")
    val bands = if (saved != null) List(saved.length()) { saved.optInt(it) }
    else listOf(bass, bass, voice, voice, o.optInt("treble"))
    return SoundLook(
        o.optString("name").trim().take(24).ifEmpty { EDITED }, bands,
        o.optInt("boost"), o.optInt("surround"), o.optInt("hall"), o.optInt("room", 5), o.optInt("even")
    ).clamped()
}

fun parseSound(text: String): SoundLook? {
    val json = Regex("\\{[^{}]*\\}").find(text)?.value ?: return null
    val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
    if (listOf("bands", "boost", "surround", "hall", "even").none { o.has(it) }) return null
    val look = soundFrom(o)
    return if (SOUND_PRESETS.any { it.name.equals(look.name, true) }) look.copy(name = "${look.name} 2") else look
}

fun askSoundPrompt(wanted: String) = """
You are setting up a sound filter for an Android video player.
The sound I want: ${wanted.trim().ifEmpty { "clear speech and a fuller sound for films" }}

Settings you control (integers only):
- bands: five equaliser gains in dB, -10 to 10, for 60 Hz, 230 Hz, 910 Hz, 3.6 kHz and 14 kHz.
- boost: 0 to 100, extra bass boost.
- surround: 0 to 100, wider sound on headphones.
- hall: 0 to 100, amount of echo. 0 for normal viewing.
- room: 1 to 5, echo type: small room, medium room, large room, medium hall, large hall.
- even: 0 to 100, brings quiet and loud parts closer (Android 9 or newer).

Prefer small changes, as large boosts distort. Only these settings exist.
Reply with only this JSON, no other text:
{"name": "short name", "bands": [0, 0, 0, 0, 0], "boost": 0, "surround": 0, "hall": 0, "room": 5, "even": 0}
""".trimIndent()

/** Creates and switches on the effects of [look] for one audio session. */
internal fun soundEffects(id: Int, look: SoundLook, sendEcho: (Int, Float) -> Unit): List<AudioEffect> {
    val effects = ArrayList<AudioEffect>()

    // One effect a phone does not support must not stop the others
    fun add(what: String, make: () -> AudioEffect) {
        try {
            effects.add(make().also { it.enabled = true })
        } catch (e: Throwable) {
            BloodLog.add("SOUND $what not available: ${e.javaClass.simpleName}")
        }
    }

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
            it.preset = look.room.toShort()
            sendEcho(it.id, look.hall / 100f)
        }
    }
    if (look.even > 0 && Build.VERSION.SDK_INT >= 28) add("volume evening") { evening(id, look.even) }
    return effects
}

/** A compressor: loud parts are turned down and everything is raised a little. */
@android.annotation.TargetApi(28)
private fun evening(id: Int, amount: Int): AudioEffect {
    val config = DynamicsProcessing.Config.Builder(
        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, false, 0, true, 1, false, 0, true
    ).build()
    return DynamicsProcessing(0, id, config).also {
        it.setMbcBandAllChannelsTo(0, DynamicsProcessing.MbcBand(
            true, 20000f, 10f, 150f, 1f + amount / 25f, -30f, 6f, -90f, 1f, 0f, amount / 12f
        ))
    }
}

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

        effects.addAll(soundEffects(id, look) { effect, level ->
            sendTo(current, effect, level)
            usesAux = true
        })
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
}
