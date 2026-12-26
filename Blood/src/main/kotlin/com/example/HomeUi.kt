// The Home rows screen: add, remove, reorder
package com.example

import android.content.Context
import android.os.Handler
import android.os.Looper

private const val MAX_TOPICS = 8
private const val OWN_TOPIC = "My own AI topic"

internal fun showHomeRows(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    var changed = false

    fun title(key: String) = BUILT_IN_ROWS[key] ?: key.removePrefix("ai|")

    fun status(topic: Topic): String {
        val picks = store.picks(topic)
            ?: return if (HomeTopics.hasFailed(topic)) "AI, failed, see logs" else "AI, not loaded yet"
        val minutes = (System.currentTimeMillis() - picks.time) / 60_000
        val age = if (minutes < 60) "$minutes min" else "${minutes / 60} h"
        return "AI, ${picks.entries.size} titles, updated $age ago"
    }

    fun remove(key: String) {
        val rows = store.rows
        if (rows.size <= 1) return toast(context, "Keep at least one row")
        if (key.startsWith("ai|")) {
            val name = key.removePrefix("ai|")
            store.topics = store.topics.filter { it.name != name }
            store.removePicks(name)
        }
        store.rows = rows - key
        changed = true
    }

    fun build() {
        content.removeAllViews()
        fun rowMenu(key: String) {
            val topic = store.topics.firstOrNull { topicKey(it.name) == key }
            val choices = listOfNotNull("Move up", "Move down", "Edit".takeIf { topic != null }, "Remove")
            choose(context, title(key), choices, "") { pick ->
                val rows = store.rows.toMutableList()
                val at = rows.indexOf(key)
                when (pick) {
                    "Move up", "Move down" -> {
                        val to = at + if (pick == "Move up") -1 else 1
                        if (at >= 0 && to in rows.indices) {
                            rows.add(to, rows.removeAt(at))
                            store.rows = rows
                            changed = true
                        }
                    }
                    "Edit" -> editTopic(context, store, topic, topic?.name == RECOMMENDED) { changed = true; build() }
                    "Remove" -> remove(key)
                }
                build()
            }
        }

        content.group("Rows, in Home order", store.rows.map { key ->
            val topic = store.topics.firstOrNull { topicKey(it.name) == key }
            context.item(title(key), topic?.let { status(it) } ?: "Ready-made") { rowMenu(key) }
        })

        content.group("Change", listOf(
            context.item("Add row", "Trending, top, genres or AI") {
                val rows = store.rows
                val choices = listOfNotNull(RECOMMENDED.takeIf { topicKey(it) !in rows }, OWN_TOPIC) +
                    BUILT_IN_ROWS.filterKeys { it !in rows }.values
                choose(context, "Add row", choices, "") { pick ->
                    val key = BUILT_IN_ROWS.entries.firstOrNull { it.value == pick }?.key
                    when {
                        key != null -> { store.rows = store.rows + key; changed = true }
                        store.topics.size >= MAX_TOPICS -> toast(context, "At most $MAX_TOPICS AI rows")
                        pick == RECOMMENDED -> {
                            val topic = Topic(RECOMMENDED, "")
                            val order = store.rows
                            store.topics = store.topics + topic
                            store.rows = order + topicKey(RECOMMENDED)
                            changed = true
                            HomeTopics.refresh(store, topic, true)
                            if (!HomeTopics.ready(store)) toast(context, "Set up AI search to fill this row")
                        }
                        else -> editTopic(context, store, null, false) { changed = true; build() }
                    }
                    build()
                }
            },
            context.item(
                "Send watch history to AI",
                if (store.sendHistory) "On: recent Continue Watching titles go to ${store.aiProvider}"
                else "Off: nothing about what you watch is sent"
            ) {
                store.sendHistory = !store.sendHistory
                // Picks made with the old choice are dropped and asked again
                store.topics.firstOrNull { it.name == RECOMMENDED }?.let {
                    store.removePicks(it.name)
                    HomeTopics.refresh(store, it, true)
                }
                changed = true
                build()
            },
            context.item("Refresh AI rows", "Asks the AI again and reloads Home") {
                val topics = store.topics
                if (topics.isEmpty()) toast(context, "There are no AI rows")
                else if (!HomeTopics.ready(store)) toast(context, "Set up AI search first")
                else {
                    toast(context, "Asking the AI...")
                    var left = topics.size
                    var good = 0
                    topics.forEach { topic ->
                        HomeTopics.refresh(store, topic, true) { ok ->
                            Handler(Looper.getMainLooper()).post {
                                if (ok) good++
                                if (--left == 0) {
                                    toast(context, "$good of ${topics.size} rows updated")
                                    build()
                                    reloadHome()
                                }
                            }
                        }
                    }
                }
            }
        ))
        content.addSpaced(context.label(
            "AI rows update once a day. Your taste from AI search settings is used by $RECOMMENDED.", 12.5f, GREY
        ), 12)
    }
    build()
    screen(context, "Home rows", content, listOf(Action("Done", true) {
        it.dismiss()
        saved()
        if (changed) reloadHome()
    }))
}

private fun editTopic(context: Context, store: Store, old: Topic?, fixedName: Boolean, saved: () -> Unit) {
    val content = context.column()
    val name = context.input(old?.name.orEmpty(), "Korean revenge thrillers")
    if (!fixedName) {
        content.section("Name of the row")
        content.addSpaced(name)
    }
    content.section("Your instructions for the AI (optional)")
    val prompt = context.input(old?.prompt.orEmpty(), "e.g. only after 2015, high rating, with Hindi dub", lines = 4)
    content.addSpaced(prompt)
    screen(context, if (old == null) "Add AI row" else "Edit ${old.name}", content, listOf(
        Action("Cancel") { it.dismiss() },
        Action("Save", true) { dialog ->
            val topic = Topic(name.text.toString().trim(), prompt.text.toString().trim())
            val others = store.topics.map { it.name }.filter { it != old?.name }
            val reserved = BUILT_IN_ROWS.values + if (fixedName) emptyList() else listOf(RECOMMENDED)
            when {
                topic.name.isEmpty() -> toast(context, "Give the row a name")
                (others + reserved).any { it.equals(topic.name, ignoreCase = true) } ->
                    toast(context, "That name is already used")
                else -> {
                    val order = store.rows
                    store.topics = if (old == null) store.topics + topic
                    else store.topics.map { if (it.name == old.name) topic else it }
                    // A renamed row keeps its place
                    store.rows = if (old == null) order + topicKey(topic.name)
                    else order.map { if (it == topicKey(old.name)) topicKey(topic.name) else it }
                    if (old != null && old.name != topic.name) store.removePicks(old.name)
                    // Changed or never loaded: ask now, even if it failed a moment ago
                    HomeTopics.refresh(store, topic, store.picks(topic) == null)
                    dialog.dismiss()
                    saved()
                }
            }
        }
    ))
}
