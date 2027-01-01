// The video filter settings screen
package com.example

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.view.Gravity
import android.view.MotionEvent
import android.widget.ImageView
import android.widget.LinearLayout
import com.lagradost.cloudstream3.app
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PICTURE_URL =
    "https://raw.githubusercontent.com/Nahsor1234/med/main/preview.jpg"
private const val PICTURE_FILE = "blood_preview_repo.jpg"

// The picture saved by version 14, used only if the chosen one cannot be loaded
private const val BACKUP_FILE = "blood_preview.jpg"

private fun decode(bytes: ByteArray): Bitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var sample = 1
    while (size.outWidth / (sample * 2) >= 1280) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun saved(file: File): Bitmap? = if (file.exists()) decode(file.readBytes()) else null

/** Downloads a picture and keeps it, or null if that fails. */
private suspend fun download(url: String, file: File): Bitmap? = try {
    val bytes = app.get(url).body.bytes()
    decode(bytes)?.also { file.writeBytes(bytes) }
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    BloodLog.add("Preview picture not loaded: ${e.javaClass.simpleName}")
    null
}

/** A popular anime picture from Kitsu, for when the chosen one cannot be loaded. */
private suspend fun popularPicture(file: File): Bitmap? = try {
    var picture = saved(file)
    if (picture == null) {
        for (entry in Database.row("kitsu", "series", "anime/kitsu-anime-popular").take(5)) {
            val url = Database.details(entry.source, entry.type, entry.id)?.background ?: continue
            picture = download(url, file) ?: continue
            break
        }
    }
    picture
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    BloodLog.add("Backup picture not loaded: ${e.javaClass.simpleName}")
    null
}

private suspend fun animePicture(context: Context): Bitmap? {
    val file = File(context.filesDir, PICTURE_FILE)
    return saved(file) ?: download(PICTURE_URL, file)
        ?: popularPicture(File(context.filesDir, BACKUP_FILE))
}

private const val RANDOM_FILE = "blood_preview_random.jpg"

/** A wide picture of a random popular anime, kept until changed again. */
private suspend fun randomPicture(context: Context): Bitmap? = try {
    val list = listOf("kitsu-anime-popular", "kitsu-anime-rating", "kitsu-anime-trending").random()
    var picture: Bitmap? = null
    for (entry in Database.row("kitsu", "series", "anime/$list").shuffled().take(4)) {
        val url = Database.details(entry.source, entry.type, entry.id)?.background ?: continue
        picture = download(url, File(context.filesDir, RANDOM_FILE)) ?: continue
        break
    }
    picture
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    BloodLog.add("Random picture not loaded: ${e.javaClass.simpleName}")
    null
}

private fun matrixFilter(look: Look) = filterMatrix(look)?.let { ColorMatrixColorFilter(ColorMatrix(it)) }

/** A small box with one text field. */
internal fun askText(
    context: Context, title: String, value: String, hint: String, lines: Int,
    button: String, done: (String) -> Boolean
) {
    val content = context.column()
    val field = context.input(value, hint, lines = lines)
    content.addSpaced(field)
    popup(context, title, content, listOf(
        Action("Cancel") { it.dismiss() },
        Action(button, true) { if (done(field.text.toString())) it.dismiss() }
    ))
}

private fun pasteReply(context: Context, apply: (Look) -> Unit) {
    askText(context, "Paste the AI reply", "", "{\"name\": ...}", 5, "Apply") { reply ->
        val look = parseLook(reply)
        if (look == null) toast(context, "No filter settings found in that text") else apply(look)
        look != null
    }
}

/** Copies the prompt for an outside AI and opens the box for its answer. */
private fun askOutside(context: Context, wanted: String, apply: (Look) -> Unit) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Blood filter prompt", askAiPrompt(wanted)))
    toast(context, "Prompt copied. Paste it into any AI, then paste the reply here")
    pasteReply(context, apply)
}

/** Uses the AI set up in Blood. Without one, or if it fails, falls back to copy and paste. */
private fun askAi(context: Context, store: Store, wanted: String, apply: (Look) -> Unit) {
    if (!HomeTopics.ready(store)) return askOutside(context, wanted, apply)
    var job: Job? = null
    val waiting = popup(
        context, "Ask AI", context.label("Asking ${store.aiProvider}\u2026", 14f, GREY),
        listOf(Action("Cancel") { job?.cancel(); it.dismiss() })
    )
    waiting.setOnCancelListener { job?.cancel() }
    job = CoroutineScope(Dispatchers.Main).launch {
        val look = try {
            parseLook(Ai.ask(store, "Reply with only the JSON that is asked for.", askAiPrompt(wanted)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            BloodLog.error("AI filter", e)
            null
        }
        waiting.dismiss()
        if (look == null) {
            toast(context, "The AI did not give a filter. Try another AI")
            askOutside(context, wanted, apply)
        } else {
            apply(look)
        }
    }
}

internal fun showFilter(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    val preview = FilterPreview(context)
    var picture: Bitmap? = null
    val thumbnails = ArrayList<Pair<Look, ImageView>>()

    fun draw() {
        preview.show(filterMatrix(store.look))
        enhance(preview, store.look)
    }
    fun use(look: Look, dragging: Boolean = false) {
        store.look = look
        VideoFilter.update(store, dragging)
        draw()
    }

    var section = "Presets"

    fun build() {
        content.removeAllViews()
        thumbnails.clear()
        val current = store.look

        content.addSpaced(context.chips(listOf("Presets", "Adjust", "My filters"), section) { section = it; build() }, 0)

        val tiles = if (section == "Presets") store.presets + store.savedLooks else if (section == "My filters") store.savedLooks else emptyList()
        if (section == "My filters" && tiles.isEmpty()) {
            content.addSpaced(context.label("No saved filters yet. Ask AI, or make one in Adjust.", 13f, GREY), 12)
        }
        tiles.chunked(3).forEach { row ->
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
                    val base = if (chosen) context.rounded(ACCENT, 14) else context.rounded(CARD, 14)
                    background = context.ripple(base, 14)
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

        content.addSpaced(context.label("In use: ${current.name}", 12.5f, GREY), 8)

        if (section == "Presets" && store.hiddenLooks.isNotEmpty()) content.group(null, listOf(
            context.item("Restore built-in filters", "Bring back the ones you deleted") {
                store.hiddenLooks = emptySet()
                build()
            }
        ))

        if (section == "Adjust") {
            // Moving a slider of a built-in filter starts a copy; the built-in stays as it is
            fun edited(change: (Look) -> Look): Look {
                val old = store.look
                val name = if (PRESETS.any { it.name == old.name }) EDITED else old.name
                return change(old).copy(name = name)
            }
            fun LinearLayout.row(
                name: String, hint: String, low: Int, high: Int, value: Int,
                format: (Int) -> String, change: (Look, Int) -> Look
            ) = sliderRow(name, hint, low, high, value, format,
                { v -> use(edited { change(it, v) }) },
                { _ -> content.post { build() } })

            val light = content.sliderCard("Light")
            light.row("Brightness", "The whole picture lighter or darker", -50, 50, current.brightness, ::signed) { look, v -> look.copy(brightness = v) }
            light.row("Contrast", "Difference between dark and light", 50, 150, current.contrast, { "$it%" }) { look, v -> look.copy(contrast = v) }
            if (canEnhance) {
                light.row("Gamma", "Middle tones; black and white stay", 50, 150, current.gamma, { "$it%" }) { look, v -> look.copy(gamma = v) }
                light.row("Shadows", "Detail in dark scenes", -50, 50, current.shadows, ::signed) { look, v -> look.copy(shadows = v) }
                light.row("Highlights", "Very bright areas", -50, 50, current.highlights, ::signed) { look, v -> look.copy(highlights = v) }
            }
            val colour = content.sliderCard("Colour")
            colour.row("Colour strength", "0% is black and white", 0, 200, current.saturation, { "$it%" }) { look, v -> look.copy(saturation = v) }
            colour.row("Warmth", "Left is blue, right is orange", -50, 50, current.warmth, ::signed) { look, v -> look.copy(warmth = v) }
            colour.row("Tint", "Left is pink, right is green", -50, 50, current.tint, ::signed) { look, v -> look.copy(tint = v) }
            if (canEnhance) {
                content.sliderCard("Detail").row("Sharpness", "Crisper edges", 0, 100, current.sharpness, { "$it%" }) { look, v -> look.copy(sharpness = v) }
            } else content.addSpaced(context.label("Gamma, shadows, highlights and sharpness need Android 13 or newer.", 12.5f, GREY), 14)
            content.group(null, listOf(context.item("Reset sliders", "Back to the original picture") {
                use(edited { Look(it.name) })
                build()
            }))
        }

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
        if (section == "Adjust") content.group(null, listOfNotNull(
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
            },
            PRESETS.firstOrNull { it.name == store.look.name && it.name != OFF }?.let { old ->
                context.item("Delete \"${old.name}\"", "Built-in. You can restore it in Presets") {
                    store.hiddenLooks = store.hiddenLooks + old.name
                    use(PRESETS.first())
                    build()
                }
            }
        ))
        fun applyFromAi(look: Look) {
            val list = store.savedLooks
            // A free name, so nothing the user saved is replaced
            val taken = (PRESETS + list).map { it.name.lowercase() } + EDITED.lowercase()
            var name = look.name
            var number = 2
            while (name.lowercase() in taken) name = "${look.name.take(20)} ${number++}"
            val added = look.copy(name = name)
            if (list.size >= MAX_SAVED_LOOKS) {
                toast(context, "Applied, not saved: you already have $MAX_SAVED_LOOKS filters. Delete one first")
            } else {
                store.savedLooks = list + added
                toast(context, "Saved and applied \"$name\"")
            }
            use(added)
            build()
        }
        if (section == "My filters") content.group("Ask AI", listOf(
            context.item("Ask AI", "Describe the look you want") {
                askText(context, "What look do you want?", "", "e.g. clearer dark scenes, natural skin", 3, "Ask") {
                    askAi(context, store, it, ::applyFromAi)
                    true
                }
            },
            context.item("Copy prompt", "For an AI outside Blood") {
                askText(context, "What look do you want?", "", "e.g. clearer dark scenes, natural skin", 3, "Copy") {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Blood filter prompt", askAiPrompt(it)))
                    toast(context, "Prompt copied. Paste it into any AI")
                    true
                }
            },
            context.item("Paste AI reply", "If you asked an AI outside Blood") {
                pasteReply(context, ::applyFromAi)
            }
        ))
    }

    build()
    val original = context.label("Hold to see original", 13f, bold = true).apply {
        gravity = Gravity.CENTER
        background = context.ripple(context.outlined(CONTROL, EDGE, 22), 22)
        setPadding(context.dp(10), context.dp(9), context.dp(10), context.dp(9))
        isClickable = true
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { preview.show(null); enhance(preview, null) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { view.performClick(); draw() }
            }
            true
        }
    }
    var changing: Job? = null
    fun showPicture(load: suspend () -> Bitmap?) {
        changing?.cancel()
        changing = CoroutineScope(Dispatchers.Main).launch {
            val loaded = withContext(Dispatchers.IO) { load() }
            if (loaded == null) {
                if (picture == null) preview.message = "Could not load the picture"
                else {
                    preview.setPicture(picture)
                    toast(context, "Could not load a new picture")
                }
                return@launch
            }
            picture = loaded
            preview.setPicture(loaded)
            thumbnails.forEach { it.second.setImageBitmap(loaded) }
        }
    }
    val buttons = LinearLayout(context).apply {
        fun button(text: String, click: () -> Unit) = context.label(text, 13f, bold = true).apply {
            gravity = Gravity.CENTER
            background = context.ripple(context.outlined(CONTROL, EDGE, 22), 22)
            setPadding(context.dp(10), context.dp(9), context.dp(10), context.dp(9))
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
        }
        addView(original, LinearLayout.LayoutParams(0, -2, 1.6f))
        addView(button("New picture") {
            // Hide the old picture while the new one downloads
            preview.message = "Loading a high quality picture\u2026 this may take a few seconds"
            preview.setPicture(null)
            showPicture { randomPicture(context.applicationContext) }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = context.dp(6) })
        addView(button("Default") {
            File(context.filesDir, RANDOM_FILE).delete()
            showPicture { animePicture(context.applicationContext) }
        }, LinearLayout.LayoutParams(0, -2, 0.8f).apply { marginStart = context.dp(6) })
    }
    val top = context.column().apply {
        // As wide as the page, in the 16:9 shape of the pictures
        val width = (context.resources.displayMetrics.widthPixels * 0.98).toInt() - context.dp(32)
        val height = minOf(width * 9 / 16, context.resources.displayMetrics.heightPixels * 2 / 5)
        addView(preview, LinearLayout.LayoutParams(-1, height))
        addSpaced(buttons, 6)
    }
    showPicture { saved(File(context.filesDir, RANDOM_FILE)) ?: animePicture(context.applicationContext) }
    val dialog: Dialog = screen(context, "Video filter", content, emptyList(), top)
    dialog.setOnDismissListener {
        changing?.cancel()
        saved()
    }
}
