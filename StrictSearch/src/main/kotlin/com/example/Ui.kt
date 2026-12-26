package com.example

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.utils.DataStoreHelper

private const val NAME = "Strict Search"
private const val PREVIOUS = "previous_providers"

private val BACKGROUND = Color.parseColor("#14161C")
private val CARD = Color.parseColor("#20232D")
private val ACCENT = Color.parseColor("#4B5BF0")
private val WHITE = Color.parseColor("#F2F3F7")
private val GREY = Color.parseColor("#9AA0B0")
private val GREEN = Color.parseColor("#4ADE80")
private val RED = Color.parseColor("#F87171")
private val AMBER = Color.parseColor("#FBBF24")

private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

private fun Context.rounded(color: Int, radius: Int = 14) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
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

private fun Context.row(title: String, detail: String, detailColor: Int = GREY, onClick: () -> Unit) =
    column().apply {
        background = rounded(CARD)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(label(title, 16f, bold = true))
        addView(label(detail, 13f, detailColor))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

private class Action(val text: String, val primary: Boolean = false, val run: (Dialog) -> Unit)

/** Dark panel: title, scrolling content, buttons at the bottom. */
private fun screen(context: Context, title: String, content: View, actions: List<Action>): Dialog {
    val dialog = Dialog(context)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val panel = context.column().apply {
        background = context.rounded(BACKGROUND, 20)
        setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(14))
    }
    panel.addView(context.label(title, 22f, bold = true))
    val maxHeight = (context.resources.displayMetrics.heightPixels * 0.62).toInt()
    val scroll = object : ScrollView(context) {
        override fun onMeasure(width: Int, height: Int) =
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
    }
    scroll.addView(content)
    panel.addSpaced(scroll, 10)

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
        setLayout((context.resources.displayMetrics.widthPixels * 0.94).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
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
    StrictLog.add("Cannot read selected providers: ${e.javaClass.simpleName}")
    null
}

private fun toggleOnlyHere(context: Context) {
    val prefs = context.getSharedPreferences("strict_search", Context.MODE_PRIVATE)
    val selected = selectedProviders()
    try {
        if (selected == listOf(NAME)) {
            DataStoreHelper.searchPreferenceProviders =
                prefs.getStringSet(PREVIOUS, null)?.toList() ?: emptyList()
        } else {
            selected?.let { prefs.edit().putStringSet(PREVIOUS, it.toSet()).apply() }
            DataStoreHelper.searchPreferenceProviders = listOf(NAME)
        }
        StrictLog.add("Search screen selection changed")
        toast(context, "Done. Close and reopen CloudStream")
    } catch (e: Throwable) {
        StrictLog.add("Cannot change providers: ${e.javaClass.simpleName}: ${e.message}")
        toast(context, "Failed, see logs")
    }
}

private fun languageText(store: Store) = when {
    store.language == OFF -> "No preference"
    store.onlyLanguage -> "${store.language} only"
    else -> "${store.language} first"
}

fun showMenu(context: Context, store: Store) {
    val content = context.column()
    fun refresh() {
        content.removeAllViews()
        val names = allProviderNames()
        val on = names.count { it !in store.disabled }
        val onlyHere = selectedProviders() == listOf(NAME)

        content.addSpaced(
            context.row(
                "Search screen",
                if (onlyHere) "Only Strict Search. Tap to restore your providers"
                else "Other rows also show. Tap to use only Strict Search",
                if (onlyHere) GREEN else AMBER
            ) { toggleOnlyHere(context); refresh() }
        )
        content.addSpaced(context.row("Providers to search", "$on of ${names.size} on") {
            showProviders(context, store) { refresh() }
        })
        content.addSpaced(context.row("Source language", languageText(store)) {
            showLanguage(context, store) { refresh() }
        })
        content.addSpaced(context.row("Wait for results", "${store.waitSeconds} seconds") {
            showWait(context, store) { refresh() }
        })
        content.addSpaced(context.row("Logs", "See what happened in the last search") {
            showLogs(context, store)
        })
    }
    refresh()
    screen(context, "Strict Search", content, listOf(Action("Close") { it.dismiss() }))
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
            StrictLog.add("Providers turned off: ${off.joinToString().ifEmpty { "none" }}")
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
        StrictLog.add("Language set to $choice")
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

private fun showLogs(context: Context, store: Store) {
    val names = allProviderNames().filter { it !in store.disabled }
    val statuses = names.mapNotNull { store.status(it) }
    val report = "Selected search providers: " +
        (selectedProviders()?.joinToString() ?: "unknown") + "\n\n" + StrictLog.text()

    val summary = LinearLayout(context)
    listOf(
        Triple("Working", statuses.count { it.startsWith(OK) }, GREEN),
        Triple("Failed", statuses.count { it == FAILED }, RED),
        Triple("Too slow", statuses.count { it == SLOW }, AMBER)
    ).forEach { (name, count, color) ->
        val box = context.column().apply {
            background = context.rounded(CARD)
            gravity = Gravity.CENTER
            setPadding(0, context.dp(8), 0, context.dp(8))
            addView(context.label("$count", 20f, color, true).apply { gravity = Gravity.CENTER })
            addView(context.label(name, 12f, GREY).apply { gravity = Gravity.CENTER })
        }
        summary.addView(box, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(6) })
    }

    val colored = SpannableStringBuilder()
    StrictLog.text().ifEmpty { "No logs yet. Search for something first." }.lines().forEach { line ->
        val color = when {
            "ERROR" in line || "Cannot" in line -> RED
            "TIMEOUT" in line -> AMBER
            "SEARCH" in line || "DONE" in line || "OPEN" in line || "SOURCES" in line -> GREEN
            else -> WHITE
        }
        val start = colored.length
        colored.append(line).append("\n\n")
        colored.setSpan(ForegroundColorSpan(color), start, colored.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    val content = context.column()
    content.addSpaced(summary, 0)
    content.addSpaced(context.label(colored, 12f).apply {
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        background = context.rounded(CARD)
        setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(4))
    }, 10)

    screen(context, "Logs", content, listOf(
        Action("Clear") {
            StrictLog.clear()
            it.dismiss()
        },
        Action("Close") { it.dismiss() },
        Action("Copy", true) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Strict Search logs", report))
            toast(context, "Logs copied")
        }
    ))
}
