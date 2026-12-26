package com.example

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.utils.DataStoreHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Last 500 log lines, kept in memory until the app is closed. */
object StrictLog {
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        lines.addLast("$time  $message")
        while (lines.size > 500) lines.removeFirst()
        Log.i("StrictSearch", message)
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")
}

private const val NAME = "Strict Search"
private const val PREVIOUS = "previous_providers"

fun showSettings(context: Context, store: Store) {
    val language = store.language +
        if (store.language == OFF) "" else if (store.onlyLanguage) " only" else " first"
    val items = arrayOf("Logs and search selection", "Providers on/off", "Language: $language")
    AlertDialog.Builder(context)
        .setTitle("Strict Search")
        .setItems(items) { _, which ->
            when (which) {
                0 -> showLogs(context)
                1 -> showProviders(context, store)
                else -> showLanguage(context, store)
            }
        }
        .setNegativeButton("Close", null)
        .show()
}

private fun showProviders(context: Context, store: Store) {
    val names = APIHolder.allProviders.withLock { APIHolder.allProviders.toList() }
        .map { it.name }.filter { it != NAME }.distinct().sorted().toTypedArray()
    val off = store.disabled.toMutableSet()
    val checked = BooleanArray(names.size) { names[it] !in off }
    AlertDialog.Builder(context)
        .setTitle("Providers to search")
        .setMultiChoiceItems(names, checked) { _, index, on ->
            if (on) off.remove(names[index]) else off.add(names[index])
        }
        .setPositiveButton("Save") { _, _ ->
            store.disabled = off
            StrictLog.add("Providers turned off: ${off.joinToString().ifEmpty { "none" }}")
        }
        .setNegativeButton("Cancel", null)
        .show()
}

private fun showLanguage(context: Context, store: Store) {
    val choices = LANGUAGES.keys.flatMap { listOf("$it only", "$it first") } + OFF
    AlertDialog.Builder(context)
        .setTitle("Source language")
        .setItems(choices.toTypedArray()) { _, index ->
            val choice = choices[index]
            store.language = choice.substringBefore(' ')
            store.onlyLanguage = choice.endsWith(" only")
            StrictLog.add("Language set to $choice")
        }
        .setNegativeButton("Cancel", null)
        .show()
}

fun showLogs(context: Context) {
    val prefs = context.getSharedPreferences("strict_search", Context.MODE_PRIVATE)
    // App internals can change between CloudStream versions, so failures are logged
    val selected: List<String>? = try {
        DataStoreHelper.searchPreferenceProviders
    } catch (e: Throwable) {
        StrictLog.add("Cannot read selected providers: ${e.javaClass.simpleName}")
        null
    }
    val onlyStrict = selected == listOf(NAME)
    val report = "Selected search providers: " +
        (selected?.joinToString() ?: "unknown") + "\n\n" + StrictLog.text()

    val padding = (16 * context.resources.displayMetrics.density).toInt()
    val view = TextView(context).apply {
        text = report
        textSize = 12f
        setTextIsSelectable(true)
        setPadding(padding, padding, padding, padding)
    }

    AlertDialog.Builder(context)
        .setTitle("Strict Search logs")
        .setView(ScrollView(context).apply { addView(view) })
        .setPositiveButton("Copy") { _, _ ->
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Strict Search logs", report))
            Toast.makeText(context, "Logs copied", Toast.LENGTH_SHORT).show()
        }
        .setNeutralButton(if (onlyStrict) "Restore providers" else "Search only here") { _, _ ->
            try {
                if (onlyStrict) {
                    DataStoreHelper.searchPreferenceProviders =
                        prefs.getStringSet(PREVIOUS, null)?.toList() ?: emptyList()
                } else {
                    selected?.let { prefs.edit().putStringSet(PREVIOUS, it.toSet()).apply() }
                    DataStoreHelper.searchPreferenceProviders = listOf(NAME)
                }
                StrictLog.add("Provider selection changed")
                Toast.makeText(context, "Done. Close and reopen CloudStream", Toast.LENGTH_LONG)
                    .show()
            } catch (e: Throwable) {
                StrictLog.add("Cannot change providers: ${e.javaClass.simpleName}: ${e.message}")
                Toast.makeText(context, "Failed, see logs", Toast.LENGTH_LONG).show()
            }
        }
        .setNegativeButton("Close", null)
        .show()
}
