// The 4x5 colour matrix for the video filter (no Android types)
package com.example

val FILTERS = listOf("Off", "Warm", "Cool", "Vivid", "Night", "Black & white")

/** brightness -50..50, contrast 50..150, saturation 0..200 (0, 100, 100 = unchanged) */
fun filterMatrix(preset: Int, brightness: Int, contrast: Int, saturation: Int): FloatArray? {
    if (preset == 0) return null
    var red = 1f
    var green = 1f
    var blue = 1f
    var light = brightness.toFloat()
    var strong = contrast / 100f
    var colour = saturation / 100f
    when (FILTERS[preset]) {
        "Warm" -> { red = 1.08f; blue = 0.88f }
        "Cool" -> { red = 0.90f; blue = 1.10f }
        "Vivid" -> { colour *= 1.35f; strong *= 1.08f }
        "Night" -> { green = 0.92f; blue = 0.70f; light -= 8f }
        "Black & white" -> colour = 0f
    }
    val gains = floatArrayOf(red, green, blue)
    val weights = floatArrayOf(0.213f, 0.715f, 0.072f)
    val shift = 127.5f * (1f - strong) + light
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
