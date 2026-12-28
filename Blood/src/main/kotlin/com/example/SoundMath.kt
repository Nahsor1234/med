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
    SoundLook("Clear dialogue", listOf(-8, -5, 7, 9, 1)),
    SoundLook("Vocal", listOf(-9, -6, 9, 6, -2)),
    SoundLook("Cinema", listOf(8, 4, -3, 3, 7), boost = 55, surround = 70),
    SoundLook("Theatre", listOf(7, 3, -2, 2, 5), surround = 70, hall = 55, room = 4),
    SoundLook("Action", listOf(10, 6, -4, 4, 6), boost = 70, surround = 60),
    SoundLook("Anime", listOf(3, -2, 3, 8, 7), surround = 40),
    SoundLook("Music", listOf(7, 3, -3, 3, 6), surround = 45),
    SoundLook("Signature", listOf(9, 4, -4, 5, 8), boost = 40, surround = 50),
    SoundLook("Surround", listOf(2, 0, -3, 3, 5), surround = 100),
    SoundLook("Hall", surround = 60, hall = 100),
    SoundLook("Room", hall = 80, room = 2),
    SoundLook("Deep bass", listOf(10, 8, -3, -2, 0), boost = 90),
    SoundLook("Bright treble", listOf(-5, -4, 0, 7, 10)),
    SoundLook("Soft", listOf(-2, -1, 0, -7, -10), even = 40),
    SoundLook("Night", listOf(-10, -8, 3, 3, -5), even = 90)
)
