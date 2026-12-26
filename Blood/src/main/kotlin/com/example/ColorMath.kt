// Video looks and their colour matrix (no Android types)
package com.example

/**
 * brightness -50..50, contrast 50..150, saturation 0..200, warmth -50..50,
 * tint -50..50 (magenta to green). Android 13+ only: sharpness 0..100,
 * gamma 50..150 (100 = unchanged, higher is brighter), shadows and highlights -50..50.
 */
data class Look(
    val name: String,
    val brightness: Int = 0,
    val contrast: Int = 100,
    val saturation: Int = 100,
    val warmth: Int = 0,
    val tint: Int = 0,
    val sharpness: Int = 0,
    val gamma: Int = 100,
    val shadows: Int = 0,
    val highlights: Int = 0
) {
    val changesNothing get() = copy(name = "") == Look("")

    fun clamped() = copy(
        brightness = brightness.coerceIn(-50, 50),
        contrast = contrast.coerceIn(50, 150),
        saturation = saturation.coerceIn(0, 200),
        warmth = warmth.coerceIn(-50, 50),
        tint = tint.coerceIn(-50, 50),
        sharpness = sharpness.coerceIn(0, 100),
        gamma = gamma.coerceIn(50, 150),
        shadows = shadows.coerceIn(-50, 50),
        highlights = highlights.coerceIn(-50, 50)
    )
}

const val EDITED = "My edit" // sliders moved, not saved yet

val PRESETS = listOf(
    Look(OFF),
    Look("Clear", brightness = 2, contrast = 112, saturation = 108, sharpness = 30),
    Look("Cinema", brightness = -3, contrast = 110, saturation = 90, warmth = 8),
    Look("Anime", contrast = 106, saturation = 130, sharpness = 40),
    Look("Bright", brightness = 18, contrast = 92, saturation = 105),
    Look("Vivid", contrast = 108, saturation = 135),
    Look("Warm", warmth = 25),
    Look("Cool", warmth = -25),
    Look("Black & white", saturation = 0),
    Look("Sharp", contrast = 105, sharpness = 65),
    Look("HDR style", contrast = 112, saturation = 112, sharpness = 20, shadows = 25, highlights = -20),
    Look("Dark scenes", brightness = 6, gamma = 125, shadows = 30),
    Look("Soft", contrast = 93, saturation = 96, highlights = -15),
    Look("Night comfort", brightness = -8, contrast = 95, warmth = 30),
    Look("Retro", brightness = 4, contrast = 92, saturation = 70, warmth = 22)
)

/** The look that matches settings from version 10 or older. Night no longer exists. */
fun oldLook(preset: Int, brightness: Int, contrast: Int, saturation: Int): Look {
    val name = listOf(OFF, "Warm", "Cool", "Vivid", "Night", "Black & white").getOrNull(preset) ?: OFF
    val base = PRESETS.firstOrNull { it.name == name } ?: return PRESETS.first()
    if (base.name == OFF || (brightness == 0 && contrast == 100 && saturation == 100)) return base
    return base.copy(
        name = EDITED,
        brightness = base.brightness + brightness,
        contrast = base.contrast * contrast / 100,
        saturation = base.saturation * saturation / 100
    ).clamped()
}

fun filterMatrix(look: Look): FloatArray? {
    if (look.changesNothing) return null
    val strong = look.contrast / 100f
    val colour = look.saturation / 100f
    val gains = floatArrayOf(1f + look.warmth * 0.004f, 1f + look.tint * 0.004f, 1f - look.warmth * 0.004f)
    val weights = floatArrayOf(0.213f, 0.715f, 0.072f)
    val shift = 127.5f * (1f - strong) + look.brightness
    val matrix = FloatArray(20)
    for (row in 0..2) {
        for (column in 0..2) {
            val mixed = weights[column] * (1f - colour) + if (row == column) colour else 0f
            matrix[row * 5 + column] = mixed * strong * gains[row]
        }
        matrix[row * 5 + 4] = shift * gains[row]
    }
    matrix[18] = 1f
    return matrix
}
