// Saved filters, sharpening, and the text exchanged with an outside AI
package com.example

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import org.json.JSONObject

const val MAX_SAVED_LOOKS = 20

fun Look.json(): JSONObject = JSONObject().put("name", name).put("brightness", brightness)
    .put("contrast", contrast).put("saturation", saturation).put("warmth", warmth)
    .put("tint", tint).put("sharpness", sharpness)

fun lookFrom(o: JSONObject) = Look(
    o.optString("name").trim().take(24).ifEmpty { EDITED },
    o.optInt("brightness", 0), o.optInt("contrast", 100), o.optInt("saturation", 100),
    o.optInt("warmth", 0), o.optInt("tint", 0), o.optInt("sharpness", 0)
).clamped()

/** Reads a pasted AI reply, also when it has text or code fences around the JSON. */
fun parseLook(text: String): Look? {
    val json = Regex("\\{[^{}]*\\}").find(text)?.value ?: return null
    val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val keys = listOf("brightness", "contrast", "saturation", "warmth", "tint", "sharpness")
    if (keys.none { !o.optDouble(it).isNaN() }) return null
    val look = lookFrom(o)
    // A pasted name must not look like a built-in filter
    return if (PRESETS.any { it.name.equals(look.name, true) }) look.copy(name = "${look.name} 2") else look
}

fun askAiPrompt(wanted: String) = """
You are setting up a video colour filter for an Android video player.
The look I want: ${wanted.trim().ifEmpty { "better picture quality for normal viewing" }}

Settings you control (integers only):
- brightness: -50 to 50, 0 = unchanged. Added to every pixel; more than +-20 washes out or crushes.
- contrast: 50 to 150, 100 = unchanged. Scales around mid grey.
- saturation: 0 to 200, 100 = unchanged, 0 = black and white.
- warmth: -50 to 50, 0 = unchanged. Positive boosts red and lowers blue.
- tint: -50 to 50, 0 = unchanged. Positive = greener, negative = more magenta.
- sharpness: 0 to 100, 0 = off. Too much makes halos and noise.

Only these exist: there is no gamma, separate shadow or highlight control, or noise removal.
Keep skin tones natural unless I ask for a stylised look. Prefer small changes.
Reply with only this JSON, no other text:
{"name": "short name", "brightness": 0, "contrast": 100, "saturation": 100, "warmth": 0, "tint": 0, "sharpness": 0}
""".trimIndent()

private const val SHARPEN = """
uniform shader image;
uniform float amount;
half4 main(float2 p) {
    half4 c = image.eval(p);
    half4 around = image.eval(p + float2(1.5, 0)) + image.eval(p - float2(1.5, 0))
        + image.eval(p + float2(0, 1.5)) + image.eval(p - float2(0, 1.5));
    half3 sharp = clamp(c.rgb + (c.rgb * 4.0 - around.rgb) * amount, 0.0, c.a);
    return half4(sharp, c.a);
}
"""

val canSharpen get() = Build.VERSION.SDK_INT >= 33

/** Experimental. Does nothing below Android 13; a failure is logged, not thrown. */
fun sharpen(view: View, sharpness: Int) {
    if (Build.VERSION.SDK_INT < 33) return
    try {
        view.setRenderEffect(
            if (sharpness <= 0) null else RenderEffect.createRuntimeShaderEffect(
                RuntimeShader(SHARPEN).apply { setFloatUniform("amount", sharpness / 250f) }, "image"
            )
        )
    } catch (e: Throwable) {
        BloodLog.error("VIDEO sharpness", e)
    }
}
