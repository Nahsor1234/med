// Sound looks (no Android types)
package com.example

/** Centres of the five equaliser sliders. Phones with other bands get the nearest one. */
val BAND_HERTZ = listOf(60, 230, 910, 3600, 14000)

/** In Android's PresetReverb order, starting at 1. */
val ROOMS = listOf("Small room", "Medium room", "Large room", "Medium hall", "Large hall")

/** bands: -10..10 dB each. boost, surround, hall, even: 0..100. room: 1..5. */
data class SoundLook(
    val name: String,
    val bands: List<Int> = List(BAND_HERTZ.size) { 0 },
    val boost: Int = 0,
    val surround: Int = 0,
    val hall: Int = 0,
    val room: Int = 5,
    val even: Int = 0
) {
    val changesNothing get() = bands.all { it == 0 } && boost == 0 && surround == 0 && hall == 0 && even == 0

    fun clamped() = copy(
        bands = List(BAND_HERTZ.size) { (bands.getOrNull(it) ?: 0).coerceIn(-10, 10) },
        boost = boost.coerceIn(0, 100), surround = surround.coerceIn(0, 100), hall = hall.coerceIn(0, 100),
        room = room.coerceIn(1, ROOMS.size), even = even.coerceIn(0, 100)
    )

    /** Gain in dB of the slider closest to [hertz], by musical distance. */
    fun gainAt(hertz: Int): Int {
        val nearest = BAND_HERTZ.indices.minByOrNull {
            kotlin.math.abs(kotlin.math.ln(hertz.coerceAtLeast(1).toDouble() / BAND_HERTZ[it]))
        } ?: 0
        return bands.getOrNull(nearest) ?: 0
    }
}

val SOUND_PRESETS = listOf(
    SoundLook(OFF),
    SoundLook("Clear dialogue", listOf(-3, -2, 4, 5, 2)),
    SoundLook("Vocal", listOf(-4, -2, 5, 4, 0)),
    SoundLook("Cinema", listOf(4, 3, 1, 2, 3), boost = 30, surround = 40),
    SoundLook("Theatre", listOf(4, 2, 0, 2, 3), surround = 50, hall = 35, room = 4),
    SoundLook("Action", listOf(6, 4, 0, 2, 4), boost = 45, surround = 45),
    SoundLook("Anime", listOf(2, 1, 2, 4, 3), surround = 20),
    SoundLook("Music", listOf(3, 1, 0, 2, 3), surround = 20),
    SoundLook("Signature", listOf(5, 3, 1, 3, 4), boost = 20, surround = 25),
    SoundLook("Surround", listOf(0, 0, 0, 1, 2), surround = 80),
    SoundLook("Hall", surround = 30, hall = 60),
    SoundLook("Room", hall = 35, room = 2),
    SoundLook("Deep bass", listOf(6, 5, 0, 0, 0), boost = 60),
    SoundLook("Bright treble", listOf(0, 0, 0, 4, 6)),
    SoundLook("Soft", listOf(-2, -1, 0, -3, -4), even = 30),
    SoundLook("Night", listOf(-6, -4, 2, 2, -3), even = 70)
)
