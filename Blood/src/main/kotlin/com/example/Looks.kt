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
    .put("gamma", gamma).put("shadows", shadows).put("highlights", highlights)

fun lookFrom(o: JSONObject) = Look(
    o.optString("name").trim().take(24).ifEmpty { EDITED },
    o.optInt("brightness", 0), o.optInt("contrast", 100), o.optInt("saturation", 100),
    o.optInt("warmth", 0), o.optInt("tint", 0), o.optInt("sharpness", 0),
    o.optInt("gamma", 100), o.optInt("shadows", 0), o.optInt("highlights", 0)
).clamped()

/** Reads a pasted AI reply, also when it has text or code fences around the JSON. */
fun parseLook(text: String): Look? {
    val json = Regex("\\{[^{}]*\\}").find(text)?.value ?: return null
    val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val keys = listOf("brightness", "contrast", "saturation", "warmth", "tint", "sharpness", "gamma", "shadows", "highlights")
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
- gamma: 50 to 150, 100 = unchanged. Higher brightens mid tones; black and white stay.
- shadows: -50 to 50, 0 = unchanged. Positive lifts dark areas; too much shows noise.
- highlights: -50 to 50, 0 = unchanged. Negative softens bright areas.

Only these exist: there is no noise removal.
Keep skin tones natural unless I ask for a stylised look. Prefer small changes.
Reply with only this JSON, no other text:
{"name": "short name", "brightness": 0, "contrast": 100, "saturation": 100, "warmth": 0, "tint": 0, "sharpness": 0, "gamma": 100, "shadows": 0, "highlights": 0}
""".trimIndent()

// Black and white stay fixed for gamma, shadows and highlights
private const val ENHANCE = """
uniform shader image;
uniform float sharp;
uniform float power;
uniform float shadows;
uniform float highlights;
half4 main(float2 p) {
    half4 c = image.eval(p);
    half3 rgb = c.rgb;
    if (sharp > 0.0) {
        half4 around = image.eval(p + float2(1.5, 0)) + image.eval(p - float2(1.5, 0))
            + image.eval(p + float2(0, 1.5)) + image.eval(p - float2(0, 1.5));
        rgb += (c.rgb * 4.0 - around.rgb) * sharp;
    }
    rgb = pow(clamp(rgb / max(c.a, 0.001), 0.0, 1.0), half3(power));
    float l = dot(rgb, half3(0.213, 0.715, 0.072));
    rgb += shadows * l * (1.0 - l) * (1.0 - l) + highlights * l * l * (1.0 - l);
    return half4(clamp(rgb, 0.0, 1.0) * c.a, c.a);
}
"""

/** Sharpness, gamma, shadows and highlights need a shader. */
val canEnhance get() = Build.VERSION.SDK_INT >= 33

/** Experimental. Null removes the effect. Does nothing below Android 13; a failure is logged. */
fun enhance(view: View, look: Look?) {
    if (Build.VERSION.SDK_INT < 33) return
    try {
        val needed = look != null &&
            (look.sharpness > 0 || look.gamma != 100 || look.shadows != 0 || look.highlights != 0)
        view.setRenderEffect(
            if (!needed || look == null) null else RenderEffect.createRuntimeShaderEffect(
                RuntimeShader(ENHANCE).apply {
                    setFloatUniform("sharp", look.sharpness / 250f)
                    setFloatUniform("power", 100f / look.gamma)
                    setFloatUniform("shadows", look.shadows / 50f)
                    setFloatUniform("highlights", look.highlights / 50f)
                }, "image"
            )
        )
    } catch (e: Throwable) {
        BloodLog.error("VIDEO enhance", e)
    }
}
