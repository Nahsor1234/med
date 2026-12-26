package com.example

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import android.text.TextWatcher
import android.text.Editable
import android.provider.MediaStore
import android.os.Looper
import android.os.Handler
import android.os.Build
import android.content.ContentValues
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.ImageView
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import android.widget.SeekBar
import android.widget.EditText
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.utils.DataStoreHelper

private const val NAME = "Blood"
const val VERSION = 9
private const val PREVIOUS = "previous_providers"

// Crimson theme
private val BACKGROUND = Color.parseColor("#0C0708")
private val CARD = Color.parseColor("#1A1012")
private val EDGE = Color.parseColor("#3A2025")
private val ACCENT = Color.parseColor("#C1121F")
private val WHITE = Color.parseColor("#FBEFF0")
private val GREY = Color.parseColor("#B8999D")
private val GREEN = Color.parseColor("#86EFAC")
private val RED = Color.parseColor("#FF6B4A")
private val AMBER = Color.parseColor("#FCD34D")
private val ACCENT_LIGHT = Color.parseColor("#FF9AA2")

private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

private fun Context.rounded(color: Int, radius: Int = 14) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
    if (color == CARD) setStroke(dp(1), EDGE)
}

private fun Context.label(value: CharSequence, size: Float, color: Int = WHITE, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

private fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

private fun LinearLayout.addSpaced(view: View, top: Int = 8) {
    addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(top) })
}

private class Action(val text: String, val primary: Boolean = false, val run: (Dialog) -> Unit)

/** Dark panel: title, scrolling content, buttons at the bottom. */
private fun screen(
    context: Context,
    title: String,
    content: View,
    actions: List<Action>,
    header: View? = null
): Dialog {
    val dialog = Dialog(context)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val panel = context.column().apply {
        background = context.rounded(BACKGROUND, 20)
        setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(14))
    }
    panel.addView(context.label(title, 22f, bold = true))
    header?.let { panel.addSpaced(it, 10) }
    // The scrolling part takes all the height left between header and buttons
    val scroll = ScrollView(context)
    scroll.addView(content)
    panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = context.dp(10) })

    val bar = LinearLayout(context).apply { gravity = Gravity.END }
    actions.forEach { action ->
        val button = context.label(action.text, 14f, bold = true).apply {
            gravity = Gravity.CENTER
            background = context.rounded(if (action.primary) ACCENT else CARD, 22)
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { action.run(dialog) }
        }
        bar.addView(button, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
    }
    panel.addSpaced(bar, 14)

    dialog.setContentView(panel)
    dialog.show()
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(
            (context.resources.displayMetrics.widthPixels * 0.98).toInt(),
            (context.resources.displayMetrics.heightPixels * 0.94).toInt()
        )
    }
    return dialog
}

private fun toast(context: Context, message: String) =
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()

private fun allProviderNames(): List<String> =
    APIHolder.allProviders.withLock { APIHolder.allProviders.toList() }
        .map { it.name }.filter { it != NAME }.distinct().sorted()

// App internals can change between CloudStream versions, so failures are logged
private fun selectedProviders(): List<String>? = try {
    DataStoreHelper.searchPreferenceProviders
} catch (e: Throwable) {
    BloodLog.add("Cannot read selected providers: ${e.javaClass.simpleName}")
    null
}

private fun toggleOnlyHere(context: Context) {
    val prefs = context.getSharedPreferences("blood", Context.MODE_PRIVATE)
    val selected = selectedProviders()
    try {
        if (selected == listOf(NAME)) {
            DataStoreHelper.searchPreferenceProviders =
                prefs.getStringSet(PREVIOUS, null)?.toList() ?: emptyList()
        } else {
            selected?.let { prefs.edit().putStringSet(PREVIOUS, it.toSet()).apply() }
            DataStoreHelper.searchPreferenceProviders = listOf(NAME)
        }
        BloodLog.add("Search screen selection changed")
        toast(context, "Done. Close and reopen CloudStream")
    } catch (e: Throwable) {
        BloodLog.add("Cannot change providers: ${e.javaClass.simpleName}: ${e.message}")
        toast(context, "Failed, see logs")
    }
}

private fun languageText(store: Store) = when {
    store.language == OFF -> "No preference"
    store.onlyLanguage -> "${store.language} only"
    else -> "${store.language} first"
}

private fun currentMatrix(store: Store, preset: Int = store.filterValue("preset", 0)) = filterMatrix(
    preset.coerceIn(0, FILTERS.lastIndex),
    store.filterValue("brightness", 0),
    store.filterValue("contrast", 100),
    store.filterValue("saturation", 100)
)

private fun Context.circle(symbol: String) = label(symbol, 18f).apply {
    gravity = Gravity.CENTER
    background = rounded(BACKGROUND, 22)
}

/** Icon, title and current value, with an arrow. */
private fun Context.item(icon: String, title: String, detail: String, color: Int = GREY, onClick: () -> Unit) =
    LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(CARD, 18)
        setPadding(dp(14), dp(15), dp(16), dp(15))
        addView(circle(icon), LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
        val text = column().apply {
            addView(label(title, 17f, bold = true))
            addView(label(detail, 14f, color))
        }
        addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        addView(label("\u203a", 22f, GREY))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

private fun LinearLayout.section(name: String) =
    addSpaced(context.label(name.uppercase(), 11.5f, ACCENT_LIGHT, true).apply { letterSpacing = 0.12f }, 16)

private fun Context.hero(onlyHere: Boolean, providers: String) = column().apply {
    background = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(ACCENT, Color.parseColor("#4A040A"))
    ).apply { cornerRadius = dp(20).toFloat() }
    setPadding(dp(18), dp(16), dp(18), dp(16))
    addView(label("One search. Every source.", 17f, bold = true))
    addView(label(providers, 13f, Color.parseColor("#FFE3E5")))
    addView(label(if (onlyHere) "\u25cf  Active on search screen" else "\u25cb  Other rows also show", 12.5f, bold = true).apply {
        setPadding(0, dp(8), 0, 0)
    })
}

fun showMenu(context: Context, store: Store) {
    val content = context.column()
    fun refresh() {
        content.removeAllViews()
        val names = allProviderNames()
        val on = "${names.count { it !in store.disabled }} of ${names.size} providers on"
        val onlyHere = selectedProviders() == listOf(NAME)
        content.addSpaced(context.hero(onlyHere, on), 0)

        content.section("Search")
        content.addSpaced(context.item(
            "\uD83C\uDFAF", "Search screen",
            if (onlyHere) "Only Blood. Tap to restore" else "Tap to use only Blood",
            if (onlyHere) GREEN else AMBER
        ) { toggleOnlyHere(context); refresh() })
        content.addSpaced(context.item("\uD83E\uDDE9", "Providers", on) {
            showProviders(context, store) { refresh() }
        })
        content.addSpaced(context.item("\u2728", "AI search",
            if (store.aiValue("key").isBlank()) "Not set up" else "${store.aiProvider}: type ai: in search",
            if (store.aiValue("key").isBlank()) AMBER else GREEN
        ) { showAi(context, store) { refresh() } })

        content.section("Playback")
        content.addSpaced(context.item("\uD83D\uDDE3", "Source language", languageText(store)) {
            showLanguage(context, store) { refresh() }
        })
        content.addSpaced(context.item("\uD83C\uDFA8", "Video colour filter",
            FILTERS[store.filterValue("preset", 0).coerceIn(0, FILTERS.lastIndex)]) {
            showFilter(context, store) { refresh() }
        })
        content.addSpaced(context.item("\u26A1", "Providers at once", "${store.concurrency} while finding sources") {
            showConcurrency(context, store) { refresh() }
        })

        content.section("Advanced")
        content.addSpaced(context.item("\u23F1", "Backup search wait", "${store.waitSeconds} seconds") {
            showWait(context, store) { refresh() }
        })
        content.addSpaced(context.item("\uD83D\uDCCB", "Logs", "Live, with filters, copy and save") {
            showLogs(context, store)
        })
    }
    refresh()
    screen(context, "Blood", content, listOf(Action("Close") { it.dismiss() }))
}

private fun showConcurrency(context: Context, store: Store, saved: () -> Unit) {
    val choices = listOf(5, 10, 15, 20).map { "$it providers" }
    choose(context, "Providers at once", choices, "${store.concurrency} providers") {
        store.concurrency = it.substringBefore(' ').toInt()
        saved()
    }
}

private fun Context.input(value: String, hint: String, secret: Boolean = false) = EditText(this).apply {
    setText(value)
    this.hint = hint
    setTextColor(WHITE)
    setHintTextColor(GREY)
    textSize = 14f
    background = rounded(CARD)
    setPadding(dp(14), dp(12), dp(14), dp(12))
    inputType = InputType.TYPE_CLASS_TEXT or
        if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
}

private fun showAi(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    lateinit var key: EditText
    lateinit var model: EditText
    lateinit var taste: EditText
    var url: EditText? = null
    fun keep() {
        store.setAiValue("key", key.text.toString())
        store.setAiValue("model", model.text.toString())
        url?.let { store.setAiValue("url", it.text.toString()) }
        store.aiTaste = taste.text.toString()
    }
    // Runs a request and reports the result on screen
    fun ask(block: suspend () -> Unit) {
        keep()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                BloodLog.add("AI ERROR ${e.message?.take(300)}")
                toast(context, "Failed: ${e.message?.take(160)}")
            }
        }
    }
    fun build() {
        content.removeAllViews()
        content.addSpaced(context.item("\uD83E\uDD16", "AI provider", store.aiProvider) {
            keep()
            choose(context, "AI provider", AI_PROVIDERS, store.aiProvider) {
                store.aiProvider = it
                build()
            }
        }, 0)
        content.section("API key (stays on this phone)")
        key = context.input(store.aiValue("key"), "Paste your ${store.aiProvider} key", true)
        content.addSpaced(key)
        url = null
        if (store.aiProvider == "Custom") {
            content.section("Address (OpenAI compatible)")
            url = context.input(store.aiValue("url"), "https://example.com/v1").also { content.addSpaced(it) }
        }
        content.section("Model")
        model = context.input(store.aiValue("model"), "Tap Choose model below")
        content.addSpaced(model)
        content.addSpaced(context.item("\uD83D\uDCE5", "Choose model", "Loads the current list") {
            toast(context, "Loading models...")
            ask {
                val models = Ai.models(store)
                check(models.isNotEmpty()) { "No models returned" }
                choose(context, "Model", models, store.aiValue("model")) {
                    model.setText(it)
                    keep()
                    build()
                }
            }
        })
        content.addSpaced(context.item("\uD83E\uDDE0", "Thinking", "${store.thinking} (for this model)") {
            keep()
            choose(context, "Thinking", THINKING_LEVELS, store.thinking) {
                store.thinking = it
                build()
            }
        })
        content.section("Your taste (optional)")
        taste = context.input(store.aiTaste, "e.g. romance and comedy anime, no horror")
        content.addSpaced(taste)
        content.section("Try it")
        val question = context.input("", "3 popular space movies")
        content.addSpaced(question)
        val answer = context.label("", 12.5f).apply {
            typeface = Typeface.MONOSPACE
            background = context.rounded(CARD)
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            visibility = View.GONE
        }
        content.addSpaced(context.item("\uD83E\uDDEA", "Test", "Shows the reply as it arrives") {
            answer.visibility = View.VISIBLE
            answer.setTextColor(WHITE)
            answer.text = "Asking ${store.aiProvider}...\n"
            var first = true
            var answering = false
            ask {
                try {
                    val request = question.text.toString().ifBlank { "3 popular space movies" }
                    val ideas = Ai.suggest(store, request, { thought ->
                        answer.post {
                            if (first) answer.text = "Thinking:\n"
                            first = false
                            answer.append(thought)
                        }
                    }) { piece ->
                        answer.post {
                            if (!answering && !first) answer.append("\n\nAnswer:\n")
                            answering = true
                            if (first) answer.text = ""
                            first = false
                            answer.append(piece)
                        }
                    }
                    answer.post { answer.append("\n\nWorks: ${ideas.size} titles read") }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    answer.setTextColor(RED)
                    answer.text = "${e.message?.take(500)}"
                    throw e
                }
            }
        })
        content.addSpaced(answer)
        content.addSpaced(context.label(
            "Then search: ai: romantic school anime like Toradora\nYour request and taste are sent to the provider you choose.",
            12.5f, GREY
        ), 12)
    }
    build()
    screen(context, "AI search", content, listOf(
        Action("Cancel") { it.dismiss() },
        Action("Save", true) {
            keep()
            it.dismiss()
            saved()
        }
    ))
}

private fun showFilter(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    val preview = FilterPreview(context)
    val picture = samplePicture()
    val thumbnails = ArrayList<Pair<Int, ImageView>>()
    fun draw() {
        preview.show(currentMatrix(store))
        thumbnails.forEach { (index, view) ->
            view.colorFilter = currentMatrix(store, index)?.let { ColorMatrixColorFilter(ColorMatrix(it)) }
        }
    }
    fun set(name: String, value: Int) {
        store.setFilterValue(name, value)
        VideoFilter.update(store)
        draw()
    }
    fun build() {
        content.removeAllViews()
        thumbnails.clear()
        val preset = store.filterValue("preset", 0)
        FILTERS.withIndex().chunked(3).forEach { row ->
            val line = LinearLayout(context)
            row.forEach { (index, name) ->
                val image = ImageView(context).apply {
                    setImageBitmap(picture)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                thumbnails.add(index to image)
                val tile = context.column().apply {
                    background = context.rounded(if (index == preset) ACCENT else CARD)
                    setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(6))
                    addView(image, LinearLayout.LayoutParams(-1, context.dp(56)))
                    addView(context.label(name, 11.5f, bold = index == preset).apply { gravity = Gravity.CENTER })
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        set("preset", index)
                        build()
                    }
                }
                line.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(6) })
            }
            content.addSpaced(line, 6)
        }
        draw()
        if (preset == 0) {
            content.addSpaced(context.label("Pick a filter to adjust it.", 13f, GREY), 14)
            return
        }
        listOf(
            listOf("Brightness", "brightness", -50, 50, 0),
            listOf("Contrast", "contrast", 50, 150, 100),
            listOf("Colour strength", "saturation", 0, 200, 100)
        ).forEach { spec ->
            val title = spec[0] as String
            val name = spec[1] as String
            val low = spec[2] as Int
            val value = store.filterValue(name, spec[4] as Int)
            val text = context.label("$title: $value", 14f, bold = true)
            content.addSpaced(text, 16)
            content.addSpaced(SeekBar(context).apply {
                max = (spec[3] as Int) - low
                progress = value - low
                progressTintList = ColorStateList.valueOf(ACCENT)
                thumbTintList = ColorStateList.valueOf(ACCENT)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        text.text = "$title: ${progress + low}"
                        set(name, progress + low)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            })
        }
        content.addSpaced(context.item("\u21BA", "Reset sliders", "Back to the preset's defaults") {
            set("brightness", 0)
            set("contrast", 100)
            set("saturation", 100)
            build()
        }, 12)
    }
    build()
    val top = context.column().apply {
        addView(preview, LinearLayout.LayoutParams(-1, context.dp(170)))
        addView(context.label("Sample picture. Drag the line to compare.", 12f, GREY))
    }
    screen(context, "Video colour filter", content, listOf(Action("Done", true) {
        it.dismiss()
        saved()
    }), top)
}

private fun showProviders(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    val boxes = allProviderNames().map { name ->
        val status = store.status(name)
        val color = when {
            status == null -> GREY
            status.startsWith(OK) -> GREEN
            status == SLOW -> AMBER
            else -> RED
        }
        val box = CheckBox(context).apply {
            isChecked = name !in store.disabled
            buttonTintList = ColorStateList.valueOf(ACCENT)
        }
        val text = context.column().apply {
            addView(context.label(name, 15f))
            addView(context.label(status ?: "Not searched yet", 12f, color))
        }
        val line = LinearLayout(context).apply {
            background = context.rounded(CARD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(8), context.dp(8), context.dp(12), context.dp(8))
            addView(box)
            addView(text)
            setOnClickListener { box.toggle() }
        }
        content.addSpaced(line, 6)
        name to box
    }
    screen(context, "Providers to search", content, listOf(
        Action("All") { boxes.forEach { it.second.isChecked = true } },
        Action("None") { boxes.forEach { it.second.isChecked = false } },
        Action("Cancel") { it.dismiss() },
        Action("Save", true) { dialog ->
            val off = boxes.filter { !it.second.isChecked }.map { it.first }.toSet()
            store.disabled = off
            BloodLog.add("Providers turned off: ${off.joinToString().ifEmpty { "none" }}")
            dialog.dismiss()
            saved()
        }
    ))
}

private fun choose(context: Context, title: String, choices: List<String>, current: String, pick: (String) -> Unit) {
    val content = context.column()
    var dialog: Dialog? = null
    choices.forEach { choice ->
        content.addSpaced(context.label(choice, 16f, bold = choice == current).apply {
            background = context.rounded(if (choice == current) ACCENT else CARD)
            setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                pick(choice)
                dialog?.dismiss()
            }
        }, 6)
    }
    dialog = screen(context, title, content, listOf(Action("Cancel") { it.dismiss() }))
}

private fun showLanguage(context: Context, store: Store, saved: () -> Unit) {
    val choices = LANGUAGES.keys.flatMap { listOf("$it only", "$it first") } + "No preference"
    choose(context, "Source language", choices, languageText(store)) { choice ->
        store.language = if (choice == "No preference") OFF else choice.substringBefore(' ')
        store.onlyLanguage = choice.endsWith(" only")
        BloodLog.add("Language set to $choice")
        saved()
    }
}

private fun showWait(context: Context, store: Store, saved: () -> Unit) {
    val choices = listOf(3, 5, 8, 15).map { "$it seconds" }
    choose(context, "Wait for results", choices, "${store.waitSeconds} seconds") {
        store.waitSeconds = it.substringBefore(' ').toInt()
        saved()
    }
}

/** Versions, device and settings: what is needed to find a fault. Never the API key. */
private fun diagnostics(context: Context, store: Store): String {
    val app = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    val providers = allProviderNames().joinToString("\n") { name ->
        "  $name: ${if (name in store.disabled) "off" else store.status(name) ?: "not searched"}"
    }
    return """
        |Blood $VERSION | CloudStream $app | Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}) | ${Build.MANUFACTURER} ${Build.MODEL}
        |Language: ${languageText(store)} | at once: ${store.concurrency} | wait: ${store.waitSeconds} s
        |AI: ${store.aiProvider}, model '${store.aiValue("model")}', key ${if (store.aiValue("key").isBlank()) "not set" else "set"}
        |Filter: ${FILTERS[store.filterValue("preset", 0).coerceIn(0, FILTERS.lastIndex)]}, brightness ${store.filterValue("brightness", 0)}, contrast ${store.filterValue("contrast", 100)}, colour ${store.filterValue("saturation", 100)}
        |Detailed logging: ${BloodLog.verbose} | app memory used: ${Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1_048_576 }} of ${Runtime.getRuntime().maxMemory() / 1_048_576} MB
        |Selected search providers: ${selectedProviders()?.joinToString() ?: "unknown"}
        |Providers:
    """.trimMargin() + "\n" + providers
}

private fun fullReport(context: Context, store: Store): String {
    val previous = BloodLog.previous()
    return diagnostics(context, store) +
        (if (previous.isBlank()) "" else "\n\n===== PREVIOUS APP RUN =====\n$previous") +
        "\n\n===== THIS RUN =====\n" + BloodLog.text()
}

/** Writes the whole log into the phone's Downloads folder. */
private fun saveLog(context: Context, store: Store) {
    if (Build.VERSION.SDK_INT < 29) {
        toast(context, "Saving needs Android 10 or newer, use Copy")
        return
    }
    try {
        val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "blood-log-$time.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("No file created")
        resolver.openOutputStream(uri)?.use { it.write(fullReport(context, store).toByteArray()) }
            ?: error("File not writable")
        toast(context, "Saved in Downloads: blood-log-$time.txt")
    } catch (e: Throwable) {
        BloodLog.error("Saving the log", e)
        toast(context, "Could not save, use Copy")
    }
}

private fun showLogs(context: Context, store: Store) {
    var filter = LOG_FILTERS.first()
    var shownChanges = -1

    val output = context.label("", 11.5f).apply {
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        background = context.rounded(CARD)
        setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(4))
    }
    val count = context.label("", 12f, GREY)
    val search = context.input("", "Find text, e.g. a provider name")
    val chips = context.column()

    fun render() {
        shownChanges = BloodLog.changes
        val (total, latest) = BloodLog.recent(filter, search.text.toString(), 300)
        // Newest first; only part is drawn so the screen stays quick
        val visible = latest.asReversed()
        count.text = "$total entries, newest first" +
            if (total > visible.size) " (showing up to ${visible.size}, Save file has more)" else ""
        val colored = SpannableStringBuilder()
        for (entry in visible) {
            if (colored.length > 150_000) break
            val message = entry.substringAfter("  ")
            val color = when {
                logLevel(message) == 'E' -> RED
                logLevel(message) == 'W' -> AMBER
                message.startsWith("AI") -> ACCENT_LIGHT
                message.startsWith("DONE") || message.startsWith("SOURCES") -> GREEN
                else -> WHITE
            }
            val start = colored.length
            colored.append(entry.take(if (message.startsWith("AI")) 20_000 else 3_000)).append("\n\n")
            colored.setSpan(ForegroundColorSpan(color), start, colored.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        output.text = if (visible.isEmpty()) "Nothing here yet." else colored
    }

    fun buildChips() {
        chips.removeAllViews()
        LOG_FILTERS.chunked(3).forEach { row ->
            val line = LinearLayout(context)
            row.forEach { name ->
                val chip = context.label(name, 12.5f, bold = name == filter).apply {
                    gravity = Gravity.CENTER
                    background = context.rounded(if (name == filter) ACCENT else CARD, 20)
                    setPadding(0, context.dp(7), 0, context.dp(7))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        filter = name
                        buildChips()
                        render()
                    }
                }
                line.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(6) })
            }
            chips.addSpaced(line, 6)
        }
    }
    buildChips()
    search.addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(s: Editable?) = render()
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    })
    render()

    fun detailText() = if (BloodLog.verbose) "Detailed logging: ON (tap to stop)" else "Detailed logging: off (tap to start)"
    val detail = context.label(detailText(), 12.5f, ACCENT_LIGHT, true).apply {
        gravity = Gravity.CENTER
        background = context.rounded(CARD, 20)
        setPadding(0, context.dp(7), 0, context.dp(7))
        isClickable = true
        isFocusable = true
    }
    detail.setOnClickListener {
        store.verbose = !store.verbose
        BloodLog.verbose = store.verbose
        detail.text = detailText()
        BloodLog.add("Detailed logging ${if (store.verbose) "on" else "off"}")
    }

    val top = context.column().apply {
        addSpaced(detail, 0)
        addView(chips)
        addSpaced(search)
        addSpaced(count, 6)
    }
    val dialog = screen(context, "Logs (live)", output, listOf(
        Action("Clear") {
            BloodLog.clear()
            render()
        },
        Action("Save file") { saveLog(context, store) },
        Action("Close") { it.dismiss() },
        Action("Copy", true) {
            val report = diagnostics(context, store) + "\n\nFilter: $filter\n" +
                newest(BloodLog.entries(filter, search.text.toString()).joinToString("\n"), 100_000)
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Blood logs", report))
            toast(context, "Logs copied")
        }
    ), top)

    // Redraw while new entries arrive
    val handler = Handler(Looper.getMainLooper())
    handler.post(object : Runnable {
        override fun run() {
            if (!dialog.isShowing) return
            if (shownChanges != BloodLog.changes) render()
            handler.postDelayed(this, 400)
        }
    })
}
