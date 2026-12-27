// Finds extensions in the repositories added to CloudStream and installs the ticked ones
package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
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
    val list = context.column()
    val status = context.label("Reading your repositories\u2026", 13f, GREY)
    val search = context.input("", "Search extensions")
    val ticked = LinkedHashMap<String, PluginWrapper>()
    var all = emptyList<PluginWrapper>()
    var job: Job? = null
    var installing = false

    fun show() {
        list.removeAllViews()
        val text = search.text.toString().trim()
        val found = all.filter {
            text.isEmpty() || it.plugin.name.contains(text, true) || it.repositoryData.name.contains(text, true)
        }
        status.text = if (found.size > SHOWN) "${found.size} found, showing $SHOWN. Search to narrow down."
        else "${found.size} extensions not installed yet"
        found.take(SHOWN).forEach { item ->
            val box = CheckBox(context).apply {
                isChecked = item.plugin.internalName in ticked
                buttonTintList = ColorStateList.valueOf(ACCENT)
                setOnCheckedChangeListener { _, on ->
                    if (on) ticked[item.plugin.internalName] = item else ticked.remove(item.plugin.internalName)
                }
            }
            val adult = if (item.plugin.tvTypes.orEmpty().contains("NSFW")) " \u00b7 18+" else ""
            val words = context.column().apply {
                addView(context.label(item.plugin.name, 15f, bold = true))
                addView(context.label(
                    "${item.repositoryData.name} \u00b7 ${item.plugin.language ?: "?"}$adult", 12f, GREY
                ))
            }
            list.addSpaced(LinearLayout(context).apply {
                background = context.rounded(CARD)
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(context.dp(8), context.dp(8), context.dp(12), context.dp(8))
                addView(box)
                addView(words)
                setOnClickListener { box.toggle() }
            }, 6)
        }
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

    content.addSpaced(context.label(
        "Want more sources? Add MegaRepo:\n" +
            "1. CloudStream Settings \u2192 Extensions \u2192 Add repository.\n" +
            "2. Type megarepo and add it.\n" +
            "3. Install MegaProvider (there or below), then close and reopen CloudStream. It adds the other repositories.\n" +
            "4. Come back here and tick the sources you want.\n" +
            "MegaProvider re-adds repositories at every start, so uninstall it after step 3. " +
            "These are other people's extensions; install only what you need.",
        13f, GREY
    ), 0)
    content.group(null, listOf(context.item("Copy \"megarepo\"", "Paste it in Add repository") {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("repository", "megarepo"))
        toast(context, "Copied")
    }))
    content.addSpaced(search, 14)
    content.addSpaced(status, 8)
    content.addSpaced(list, 0)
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
