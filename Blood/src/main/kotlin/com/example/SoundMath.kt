// Sound looks (no Android types)
package com.example

/** bass, voice, treble: -10..10 dB. boost, surround, hall: 0..100. */
data class SoundLook(
    val name: String,
    val bass: Int = 0,
    val voice: Int = 0,
    val treble: Int = 0,
    val boost: Int = 0,
    val surround: Int = 0,
    val hall: Int = 0
) {
    val changesNothing get() = copy(name = "") == SoundLook("")

    fun clamped() = copy(
        bass = bass.coerceIn(-10, 10), voice = voice.coerceIn(-10, 10), treble = treble.coerceIn(-10, 10),
        boost = boost.coerceIn(0, 100), surround = surround.coerceIn(0, 100), hall = hall.coerceIn(0, 100)
    )

    /** Equaliser gain in dB for a band centred on [hertz]. */
    fun gainAt(hertz: Int) = if (hertz < 250) bass else if (hertz <= 4000) voice else treble
}

val SOUND_PRESETS = listOf(
    SoundLook(OFF),
    SoundLook("Clear dialogue", bass = -3, voice = 5, treble = 2),
    SoundLook("Cinema", bass = 4, voice = 1, treble = 3, boost = 30, surround = 40),
    SoundLook("Surround", treble = 2, surround = 80),
    SoundLook("Hall", surround = 30, hall = 60),
    SoundLook("Signature", bass = 5, voice = 1, treble = 4, boost = 20, surround = 25),
    SoundLook("Deep bass", bass = 6, boost = 60),
    SoundLook("Night", bass = -6, voice = 3, treble = -3)
)
