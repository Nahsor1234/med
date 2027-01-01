// Finds extensions in the repositories added to CloudStream and installs the ticked ones
package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.plugins.PluginWrapper
import com.lagradost.cloudstream3.plugins.RepositoryManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private const val SHOWN = 60

/** Installable extensions that are not installed yet. Repositories that fail are skipped. */
private suspend fun available(): List<PluginWrapper> = coroutineScope {
    val repositories = (RepositoryManager.getRepositories().toList() +
        RepositoryManager.PREBUILT_REPOSITORIES.toList()).distinctBy { it.url }
    val installed = PluginManager.getPluginsOnline().map { it.internalName }.toSet()
    val atOnce = Semaphore(8)
    repositories.map { repository ->
        async(Dispatchers.IO) {
            atOnce.withPermit {
                try {
                    withTimeoutOrNull(20_000) { RepositoryManager.getRepoPlugins(repository) }.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    BloodLog.add("Repository not read: ${repository.name}")
                    emptyList<PluginWrapper>()
                }
            }
        }
    }.awaitAll().flatten()
        .filter { it.plugin.status != 0 && it.plugin.internalName !in installed }
        .sortedByDescending { it.plugin.version }
        .distinctBy { it.plugin.internalName }
        .sortedBy { it.plugin.name.lowercase() }
}

private suspend fun install(activity: Activity, chosen: List<PluginWrapper>): Int {
    var done = 0
    for (item in chosen) {
        val ok = try {
            PluginManager.downloadPlugin(
                activity, item.plugin.url, item.plugin.fileHash, item.plugin.internalName,
                item.repositoryData.url, true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            BloodLog.error("Installing ${item.plugin.name}", e)
            false
        }
        BloodLog.add("Extension ${item.plugin.name} from ${item.repositoryData.name}: ${if (ok) "installed" else "failed"}")
        if (ok) done++
    }
    return done
}

internal fun showExtensions(context: Context, saved: () -> Unit) {
    val content = context.column()
    val filters = context.column()
    val list = context.column()
    val status = context.label("Reading your repositories\u2026", 13f, GREY)
    val search = context.input("", "Search extensions")
    val clear = context.label("Clear ticks", 13f, ACCENT_LIGHT, true).apply {
        setPadding(context.dp(12), context.dp(6), 0, context.dp(6))
        isClickable = true
        isFocusable = true
    }
    val ticked = LinkedHashMap<String, PluginWrapper>()
    var all = emptyList<PluginWrapper>()
    var kind = ALL_KINDS
    var language: String? = null
    var repository: String? = null
    var job: Job? = null
    var installing = false

    fun languageName(code: String?): String =
        if (code.isNullOrBlank()) "Not stated"
        else Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }

    var count = 0
    fun showCount() {
        val shown = if (count > SHOWN) "$count found, showing $SHOWN" else "$count found"
        status.text = if (ticked.isEmpty()) shown else "$shown \u00b7 ${ticked.size} ticked"
        clear.visibility = if (ticked.isEmpty()) View.GONE else View.VISIBLE
    }

    fun show() {
        list.removeAllViews()
        val text = search.text.toString().trim()
        val found = all.filter {
            (text.isEmpty() || it.plugin.name.contains(text, true) || it.repositoryData.name.contains(text, true)) &&
                hasKind(it.plugin.tvTypes, kind) &&
                (language == null || languageName(it.plugin.language) == language) &&
                (repository == null || it.repositoryData.name == repository)
        }
        count = found.size
        showCount()
        if (found.isEmpty() && all.isNotEmpty()) {
            list.addSpaced(context.label("Nothing matches. Change the filters.", 13f, GREY), 12)
        }
        found.take(SHOWN).forEach { item ->
            val box = CheckBox(context).apply {
                isChecked = item.plugin.internalName in ticked
                buttonTintList = ColorStateList.valueOf(ACCENT)
                setOnCheckedChangeListener { _, on ->
                    if (on) ticked[item.plugin.internalName] = item else ticked.remove(item.plugin.internalName)
                    showCount()
                }
            }
            val types = item.plugin.tvTypes.orEmpty()
            val about = listOf(
                types.filter { it != "NSFW" }.take(3).joinToString(", "),
                languageName(item.plugin.language),
                if ("NSFW" in types) "18+" else ""
            ).filter { it.isNotEmpty() }.joinToString(" \u00b7 ")
            val words = context.column().apply {
                addView(context.label(item.plugin.name, 15f, bold = true))
                addView(context.label(about, 12.5f, WHITE))
                addView(context.label(item.repositoryData.name, 12f, GREY))
            }
            list.addSpaced(LinearLayout(context).apply {
                background = context.ripple(context.rounded(CARD, 16), 16)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(8), context.dp(9), context.dp(12), context.dp(9))
                addView(box)
                addView(words)
                setOnClickListener { box.toggle() }
            }, 6)
        }
    }

    fun buildFilters() {
        filters.removeAllViews()
        // Two rows of three, so the names fit on a phone
        EXTENSION_KINDS.keys.chunked(3).forEach { row ->
            filters.addSpaced(context.chips(row, kind) { kind = it; buildFilters(); show() }, 6)
        }
        fun picker(title: String, chosen: String?, choices: () -> List<String>, pick: (String?) -> Unit) =
            context.label("${chosen ?: title} \u25be", 13f, if (chosen != null) WHITE else GREY, bold = chosen != null).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                val base = if (chosen != null) context.rounded(ACCENT, 22) else context.outlined(CONTROL, EDGE, 22)
                background = context.ripple(base, 22)
                setPadding(context.dp(10), context.dp(10), context.dp(10), context.dp(10))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val every = "Any ${title.lowercase()}"
                    choose(context, title, listOf(every) + choices(), chosen ?: every) {
                        pick(if (it == every) null else it)
                        buildFilters()
                        show()
                    }
                }
            }
        filters.addSpaced(LinearLayout(context).apply {
            addView(picker("Language", language, { all.map { languageName(it.plugin.language) }.distinct().sorted() }) {
                language = it
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(picker("Repository", repository, { all.map { it.repositoryData.name }.distinct().sorted() }) {
                repository = it
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = context.dp(6) })
        }, 6)
    }

    clear.setOnClickListener {
        ticked.clear()
        show()
    }

    fun load() {
        job?.cancel()
        status.text = "Reading your repositories\u2026"
        job = CoroutineScope(Dispatchers.Main).launch {
            try {
                all = available()
                show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                BloodLog.error("Finding extensions", e)
                status.text = "This CloudStream version does not allow this. Use Settings, Extensions."
            }
        }
    }

    val help = context.column()
    help.addSpaced(context.label(
        "Want more sources? Add MegaRepo:\n" +
            "1. CloudStream Settings \u2192 Extensions \u2192 Add repository.\n" +
            "2. Type megarepo and add it.\n" +
            "3. Install MegaProvider (there, or in this list), then close and reopen CloudStream. It adds the other repositories.\n" +
            "4. Come back here and tick the sources you want.\n" +
            "MegaProvider re-adds repositories at every start, so uninstall it after step 3. " +
            "These are other people's extensions; install only what you need.",
        13f, GREY
    ), 0)
    help.group(null, listOf(context.item("Copy \"megarepo\"", "Paste it in Add repository") {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("repository", "megarepo"))
        toast(context, "Copied")
    }))
    buildFilters()
    content.addSpaced(search, 0)
    content.addSpaced(filters, 4)
    content.addSpaced(LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        addView(clear)
    }, 8)
    content.addSpaced(list, 0)
    content.group(null, listOf(context.item("Need more sources?", "How to add MegaRepo") {
        // In its own window: text added below this row would open off the screen
        (help.parent as? ViewGroup)?.removeView(help)
        popup(context, "Need more sources?", help, listOf(Action("Close", true) { it.dismiss() }))
    }))
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = show()
    })

    screen(context, "Find extensions", content, listOf(Action("Install ticked", true) {
        val activity = (context as? Activity) ?: CommonActivity.activity
        val chosen = ticked.values.toList()
        when {
            installing -> toast(context, "Still installing")
            chosen.isEmpty() -> toast(context, "Tick an extension first")
            activity == null -> toast(context, "Cannot install from here")
            else -> popup(
                context, "Install ${chosen.size}?",
                context.label(
                    "This downloads and runs code from:\n" +
                        chosen.joinToString("\n") { "${it.plugin.name} (${it.repositoryData.name})" }, 14f, GREY
                ),
                listOf(Action("Cancel") { it.dismiss() }, Action("Install", true) {
                    it.dismiss()
                    installing = true
                    toast(context, "Installing\u2026")
                    // Not tied to the page: closing it must not leave a half-finished install
                    CoroutineScope(Dispatchers.Main).launch {
                        val done = withContext(Dispatchers.IO) { install(activity, chosen) }
                        installing = false
                        ticked.clear()
                        toast(context, "Installed $done of ${chosen.size}")
                        load()
                    }
                })
            )
        }
    })).setOnDismissListener {
        job?.cancel()
        saved()
    }
    load()
}
