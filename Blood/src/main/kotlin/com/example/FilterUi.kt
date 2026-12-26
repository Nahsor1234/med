// The video filter settings screen
package com.example

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.view.Gravity
import android.view.MotionEvent
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import com.lagradost.cloudstream3.app
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A wide picture of a currently popular movie, or null when offline. */
private suspend fun moviePicture(): Bitmap? = try {
    val first = Database.row("cinemeta", "movie", "movie/top").firstOrNull()
    val url = first?.let { Database.details(it.source, it.type, it.id)?.background }
    url?.let {
        val bytes = app.get(it).body.bytes()
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        var sample = 1
        while (size.outWidth / (sample * 2) >= 640) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    BloodLog.add("Preview picture not loaded: ${e.javaClass.simpleName}")
    null
}

private fun matrixFilter(look: Look) = filterMatrix(look)?.let { ColorMatrixColorFilter(ColorMatrix(it)) }

/** A small box with one text field. */
private fun askText(
    context: Context, title: String, value: String, hint: String, lines: Int,
    button: String, done: (String) -> Boolean
) {
    val content = context.column()
    val field = context.input(value, hint, lines = lines)
    content.addSpaced(field)
    screen(context, title, content, listOf(
        Action("Cancel") { it.dismiss() },
        Action(button, true) { if (done(field.text.toString())) it.dismiss() }
    ))
}

internal fun showFilter(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    val preview = FilterPreview(context)
    var picture = samplePicture()
    val thumbnails = ArrayList<Pair<Look, ImageView>>()

    fun draw() {
        preview.show(filterMatrix(store.look))
        sharpen(preview, store.look.sharpness)
    }
    fun use(look: Look) {
        store.look = look
        VideoFilter.update(store)
        draw()
    }

    fun build() {
        content.removeAllViews()
        thumbnails.clear()
        val current = store.look

        (PRESETS + store.savedLooks).chunked(3).forEach { row ->
            val line = LinearLayout(context)
            row.forEach { look ->
                val chosen = look.name == current.name
                val image = ImageView(context).apply {
                    setImageBitmap(picture)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    colorFilter = matrixFilter(look)
                }
                thumbnails.add(look to image)
                val tile = context.column().apply {
                    background = context.rounded(if (chosen) ACCENT else CARD)
                    setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(6))
                    addView(image, LinearLayout.LayoutParams(-1, context.dp(56)))
                    addView(context.label(look.name, 11.5f, bold = chosen).apply { gravity = Gravity.CENTER })
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { use(look); build() }
                }
                line.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(6) })
            }
            // Keep tiles the same width in a short last row
            repeat(3 - row.size) { line.addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            content.addSpaced(line, 6)
        }
        draw()

        fun slider(title: String, low: Int, high: Int, value: Int, change: (Look, Int) -> Look) {
            val text = context.label("$title: $value", 14f, bold = true)
            content.addSpaced(text, 14)
            content.addSpaced(SeekBar(context).apply {
                max = high - low
                progress = value - low
                progressTintList = ColorStateList.valueOf(ACCENT)
                thumbTintList = ColorStateList.valueOf(ACCENT)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        text.text = "$title: ${progress + low}"
                        // A built-in filter is never changed; a saved one keeps its name until "Save"
                        val old = store.look
                        val name = if (PRESETS.any { it.name == old.name }) EDITED else old.name
                        use(change(old, progress + low).copy(name = name))
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) { content.post { build() } }
                })
            })
        }
        slider("Brightness", -50, 50, current.brightness) { look, v -> look.copy(brightness = v) }
        slider("Contrast", 50, 150, current.contrast) { look, v -> look.copy(contrast = v) }
        slider("Colour strength", 0, 200, current.saturation) { look, v -> look.copy(saturation = v) }
        slider("Warmth", -50, 50, current.warmth) { look, v -> look.copy(warmth = v) }
        slider("Tint", -50, 50, current.tint) { look, v -> look.copy(tint = v) }
        if (canSharpen) slider("Sharpness (experimental)", 0, 100, current.sharpness) { look, v -> look.copy(sharpness = v) }
        else content.addSpaced(context.label("Sharpness needs Android 13 or newer.", 12.5f, GREY), 14)

        val mine = store.savedLooks.firstOrNull { it.name == store.look.name }
        fun save(name: String, replace: String?): Boolean {
            val clean = name.trim().take(24)
            val others = store.savedLooks.filter { it.name != replace }
            val taken = (PRESETS + others).any { it.name.equals(clean, true) } || clean.equals(EDITED, true)
            when {
                clean.isEmpty() -> toast(context, "Give the filter a name")
                taken -> toast(context, "That name is already used")
                replace == null && others.size >= MAX_SAVED_LOOKS -> toast(context, "At most $MAX_SAVED_LOOKS saved filters")
                else -> {
                    val look = store.look.copy(name = clean)
                    val list = store.savedLooks
                    store.savedLooks = if (replace == null) list + look else list.map { if (it.name == replace) look else it }
                    use(look)
                    build()
                    return true
                }
            }
            return false
        }
        content.group("My filters", listOfNotNull(
            context.item("Save as new", "Keep the current sliders under a name") {
                val name = store.look.name.takeIf { n -> n != EDITED && PRESETS.none { it.name == n } && mine == null }
                askText(context, "Save filter", name.orEmpty(), "My filter", 1, "Save") { save(it, null) }
            },
            mine?.let { old ->
                context.item("Update \"${old.name}\"", "Replace it with the current sliders") {
                    save(old.name, old.name)
                }
            },
            mine?.let { old ->
                context.item("Rename \"${old.name}\"", "Change its name") {
                    askText(context, "Rename filter", old.name, "New name", 1, "Save") { save(it, old.name) }
                }
            },
            mine?.let { old ->
                context.item("Delete \"${old.name}\"", "Removes it from your filters") {
                    store.savedLooks = store.savedLooks.filter { it.name != old.name }
                    use(PRESETS.first())
                    build()
                }
            }
        ))
        content.group("Ask AI", listOf(
            context.item("1. Copy prompt", "Describe the look, then give the prompt to any AI") {
                askText(context, "What look do you want?", "", "e.g. clearer dark scenes, natural skin", 3, "Copy") {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Blood filter prompt", askAiPrompt(it)))
                    toast(context, "Prompt copied. Paste it into any AI")
                    true
                }
            },
            context.item("2. Paste AI reply", "Applies the filter. Then use Save as new") {
                askText(context, "Paste the AI reply", "", "{\"name\": ...}", 6, "Apply") { reply ->
                    val look = parseLook(reply)
                    if (look == null) toast(context, "No filter settings found in that text")
                    else {
                        val used = store.savedLooks.any { it.name.equals(look.name, true) }
                        use(if (used) look.copy(name = "${look.name.take(20)} new") else look)
                        build()
                    }
                    look != null
                }
            }
        ))
    }

    build()
    val original = context.label("Hold to see original", 13f, bold = true).apply {
        gravity = Gravity.CENTER
        background = context.rounded(CARD)
        setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
        isClickable = true
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { preview.show(null); sharpen(preview, 0) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { view.performClick(); draw() }
            }
            true
        }
    }
    val top = context.column().apply {
        addView(preview, LinearLayout.LayoutParams(-1, context.dp(180)))
        addSpaced(original, 6)
    }
    val job: Job = CoroutineScope(Dispatchers.Main).launch {
        val loaded = withContext(Dispatchers.IO) { moviePicture() } ?: return@launch
        picture = loaded
        preview.setPicture(loaded)
        thumbnails.forEach { it.second.setImageBitmap(loaded) }
    }
    val dialog: Dialog = screen(context, "Video filter", content, listOf(Action("Done", true) { it.dismiss() }), top)
    dialog.setOnDismissListener {
        job.cancel()
        saved()
    }
}
