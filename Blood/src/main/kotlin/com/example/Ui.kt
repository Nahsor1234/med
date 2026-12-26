package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import kotlin.concurrent.thread
import android.text.TextWatcher
import android.text.Editable
import android.provider.MediaStore
import android.os.Looper
import android.os.Handler
import android.os.Build
import android.content.ContentValues
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import android.widget.ProgressBar
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.utils.DataStoreHelper

private const val NAME = "Blood"
const val VERSION = 18
private const val PREVIOUS = "previous_providers"

internal fun toast(context: Context, message: String) =
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()

private fun allProviderNames(): List<String> =
    APIHolder.allProviders.withLock { APIHolder.allProviders.toList() }
        .map { it.name }.filter { it != NAME && it != OLD_NAME }.distinct().sorted()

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
    store.language == OFF -> "Any language"
    store.onlyLanguage -> "${store.language} only"
    else -> "${store.language} first"
}

private fun filterSummary(store: Store) = listOfNotNull(
    languageText(store),
    store.minQuality.takeIf { it > 0 }?.let { "${it}p and up" },
    "no CAM".takeIf { store.hideCam },
    "no torrents".takeIf { store.hideTorrents }
).joinToString(" \u00b7 ")

/** Top box: how the providers are doing and what is switched on. */
private fun Context.hero(store: Store, names: List<String>, onlyHere: Boolean, open: () -> Unit) = column().apply {
    val on = names.filter { it !in store.disabled }
    val statuses = on.map { store.status(it) }
    val working = statuses.count { it?.startsWith(OK) == true }
    val slow = statuses.count { it == SLOW }
    val broken = statuses.count { it == FAILED }
    val ai = store.aiValue("key").isNotBlank()

    background = rounded(CARD, 20)
    setPadding(dp(18), dp(16), dp(18), dp(16))
    addView(label("${on.size} of ${names.size} providers on", 19f, bold = true))
    val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = on.size.coerceAtLeast(1)
        progress = working
        progressTintList = ColorStateList.valueOf(ACCENT)
        progressBackgroundTintList = ColorStateList.valueOf(EDGE)
    }
    addSpaced(bar, 6)
    val health = SpannableStringBuilder()
    fun part(text: String, color: Int) {
        if (health.isNotEmpty()) health.append("   ")
        val start = health.length
        health.append(text)
        health.setSpan(ForegroundColorSpan(color), start, health.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    part("$working working", GREEN)
    part("$slow slow", AMBER)
    part("$broken failed", RED)
    val unknown = on.size - working - slow - broken
    if (unknown > 0) part("$unknown not tried", GREY)
    addSpaced(label(health, 13f), 4)
    addSpaced(label("AI ${if (ai) "ready" else "not set up"} \u00b7 ${store.rows.size} Home rows", 13f, GREY), 10)
    addSpaced(label("Sources: ${filterSummary(store)}", 13f, GREY), 2)
    addSpaced(label(
        if (onlyHere) "\u25cf  Only Blood on the search screen" else "\u25cb  Other search rows also show",
        12.5f, if (onlyHere) GREEN else AMBER, true
    ), 10)
    isClickable = true
    isFocusable = true
    setOnClickListener { open() }
}

fun showMenu(context: Context, store: Store) {
    val content = context.column()
    fun refresh() {
        content.removeAllViews()
        val names = allProviderNames()
        val onlyHere = selectedProviders() == listOf(NAME)
        content.addSpaced(context.hero(store, names, onlyHere) { showProviders(context, store) { refresh() } }, 0)

        val aiReady = store.aiValue("key").isNotBlank()
        content.group("Search", listOf(
            context.item(
                "Search screen", if (onlyHere) "Only Blood. Tap to restore" else "Tap to use only Blood",
                if (onlyHere) GREEN else AMBER, Icon.SEARCH
            ) { toggleOnlyHere(context); refresh() },
            context.item("Blood on top", if (store.pinTop) "Pinned above other results" else "Not pinned", GREY, Icon.PIN) {
                store.pinTop = !store.pinTop
                pinBlood(store.pinTop)
                refresh()
            },
            context.item("Providers", "${names.count { it !in store.disabled }} of ${names.size} on", GREY, Icon.PROVIDERS) {
                showProviders(context, store) { refresh() }
            },
            context.item(
                "AI search", if (aiReady) "${store.aiProvider}: type ai: in search" else "Not set up",
                if (aiReady) GREEN else AMBER, Icon.AI
            ) { showAi(context, store) { refresh() } }
        ))
        content.group("Home", listOf(
            context.item("Home rows", "${store.rows.size} rows: add, remove, reorder", GREY, Icon.HOME) {
                showHomeRows(context, store) { refresh() }
            }
        ))
        content.group("Playback", listOf(
            context.item("Filters", filterSummary(store), GREY, Icon.FILTERS) { showFilters(context, store) { refresh() } },
            context.item(
                "Video filter", store.look.name,
                GREY, Icon.PALETTE
            ) { showFilter(context, store) { refresh() } },
            context.item("Providers at once", "${store.concurrency} while finding sources", GREY, Icon.BOLT) {
                showConcurrency(context, store) { refresh() }
            }
        ))
        content.group("Advanced", listOf(
            context.item("Backup search wait", "${store.waitSeconds} seconds", GREY, Icon.CLOCK) {
                showWait(context, store) { refresh() }
            },
            context.item("Logs", "Live, with filters, copy and save", GREY, Icon.LOGS) { showLogs(context, store) }
        ))
    }
    refresh()
    screen(context, "Blood", content, listOf(Action("Close") { it.dismiss() }))
}

private fun showFilters(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    fun build() {
        content.removeAllViews()
        fun quality(value: Int) = if (value == 0) "Any" else "${value}p and up"
        content.group(null, listOf(
            context.item("Language", languageText(store)) { showLanguage(context, store) { build() } },
            context.item("Minimum quality", quality(store.minQuality)) {
                val values = listOf(0, 480, 720, 1080, 2160)
                choose(context, "Minimum quality", values.map { quality(it) }, quality(store.minQuality)) { pick ->
                    store.minQuality = values.first { quality(it) == pick }
                    build()
                }
            },
            context.item("Camera copies", if (store.hideCam) "Hidden" else "Shown") {
                store.hideCam = !store.hideCam
                build()
            },
            context.item("Torrent links", if (store.hideTorrents) "Hidden" else "Shown") {
                store.hideTorrents = !store.hideTorrents
                build()
            },
            context.item("Links per provider", "At most ${store.perProvider}") {
                choose(context, "Links per provider", listOf("5", "10", "15", "30"), "${store.perProvider}") {
                    store.perProvider = it.toInt()
                    build()
                }
            }
        ))
        content.addSpaced(context.label("Links whose quality is unknown are always shown.", 12.5f, GREY), 12)
    }
    build()
    screen(context, "Filters", content, listOf(Action("Done", true) {
        it.dismiss()
        saved()
    }))
}

internal fun reloadHome() {
    try {
        MainActivity.reloadHomeEvent.invoke(true)
    } catch (e: Throwable) {
        BloodLog.add("Cannot reload Home: ${e.javaClass.simpleName}")
    }
}

private fun showConcurrency(context: Context, store: Store, saved: () -> Unit) {
    val choices = listOf(5, 10, 15, 20).map { "$it providers" }
    choose(context, "Providers at once", choices, "${store.concurrency} providers") {
        store.concurrency = it.substringBefore(' ').toInt()
        saved()
    }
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
        content.group(null, listOf(context.item("AI provider", store.aiProvider) {
            keep()
            choose(context, "AI provider", AI_PROVIDERS, store.aiProvider) {
                store.aiProvider = it
                build()
            }
        }))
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
        content.group(null, listOf(context.item("Choose model", "Loads the current list") {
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
        }))
        content.group("Thinking (for this model)", listOf(SEARCH to "For AI search", HOME to "For Home topics").map { (use, text) ->
            context.item(text, store.thinking(use)) {
                keep()
                choose(context, text, THINKING_LEVELS, store.thinking(use)) {
                    store.setThinking(use, it)
                    build()
                }
            }
        })
        content.section("Your instructions for search (optional)")
        taste = context.input(store.aiTaste, "e.g. I like romance and comedy anime, no horror", lines = 4)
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
        content.group(null, listOf(context.item("Test", "Shows the reply as it arrives") {
            answer.visibility = View.VISIBLE
            answer.setTextColor(WHITE)
            answer.text = "Asking ${store.aiProvider}...\n"
            var first = true
            var answering = false
            ask {
                try {
                    val request = question.text.toString().ifBlank { "3 popular space movies" }
                    val ideas = Ai.suggest(store, request, onThought = { thought ->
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
        }))
        content.addSpaced(answer)
        content.addSpaced(context.label(
            "Then search: ai: romantic school anime like Toradora\nYour request and instructions are sent to the provider you choose.",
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

private fun showLanguage(context: Context, store: Store, saved: () -> Unit) {
    val choices = LANGUAGES.keys.flatMap { listOf("$it only", "$it first") } + "Any language"
    choose(context, "Source language", choices, languageText(store)) { choice ->
        store.language = if (choice == "Any language") OFF else choice.substringBefore(' ')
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
        |Sources: ${filterSummary(store)} | per provider: ${store.perProvider} | at once: ${store.concurrency} | wait: ${store.waitSeconds} s
        |AI: ${store.aiProvider}, model '${store.aiValue("model")}', key ${if (store.aiValue("key").isBlank()) "not set" else "set"}
        |Filter: ${store.look}
        |Detailed logging: ${BloodLog.verbose} | app memory used: ${Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1_048_576 }} of ${Runtime.getRuntime().maxMemory() / 1_048_576} MB
        |Selected search providers: ${selectedProviders()?.joinToString() ?: "unknown"}
        |Providers:
    """.trimMargin() + "\n" + providers
}

private fun fullReport(header: String): String {
    val previous = BloodLog.previous()
    return header +
        (if (previous.isBlank()) "" else "\n\n===== PREVIOUS APP RUN =====\n$previous") +
        "\n\n===== THIS RUN =====\n" + BloodLog.text()
}

/** Writes the whole log into the phone's Downloads folder. */
private fun saveLog(context: Context, store: Store) {
    if (Build.VERSION.SDK_INT < 29) {
        toast(context, "Saving needs Android 10 or newer, use Copy")
        return
    }
    // Settings and app internals are read here; the large log is read and written in the background
    val header = diagnostics(context, store)
    val app = context.applicationContext
    val main = Handler(Looper.getMainLooper())
    thread(name = "blood-save-log") {
        val message = try {
            val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "blood-log-$time.txt")
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            }
            val resolver = app.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("No file created")
            resolver.openOutputStream(uri)?.use { it.write(fullReport(header).toByteArray()) }
                ?: error("File not writable")
            "Saved in Downloads: blood-log-$time.txt"
        } catch (e: Throwable) {
            BloodLog.error("Saving the log", e)
            "Could not save, use Copy"
        }
        main.post { toast(app, message) }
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
