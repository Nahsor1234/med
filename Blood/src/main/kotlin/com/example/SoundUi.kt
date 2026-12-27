// The sound filter screen
package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.os.Build
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The section buttons shared by both filter screens. */
internal fun Context.chips(names: List<String>, chosen: String, pick: (String) -> Unit) = LinearLayout(this).apply {
    names.forEach { name ->
        val chip = context.label(name, 13.5f, bold = name == chosen).apply {
            gravity = Gravity.CENTER
            background = context.rounded(if (name == chosen) ACCENT else CARD, 20)
            setPadding(0, context.dp(10), 0, context.dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { pick(name) }
        }
        addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.dp(6) })
    }
}

/** One full-width choice; red when in use. */
internal fun Context.choiceRow(name: String, chosen: Boolean, pick: () -> Unit) =
    label(name, 15f, bold = chosen).apply {
        background = rounded(if (chosen) ACCENT else CARD)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        isClickable = true
        isFocusable = true
        setOnClickListener { pick() }
    }

internal fun showSound(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    var section = "Presets"
    var job: Job? = null

    fun use(look: SoundLook) {
        store.soundLook = look
        SoundFilter.update(store)
    }

    fun build() {
        content.removeAllViews()
        val current = store.soundLook
        val mine = store.savedSounds.firstOrNull { it.name == current.name }
        val builtIn = SOUND_PRESETS.any { it.name == current.name }
        content.addSpaced(context.chips(listOf("Presets", "Adjust", "My sounds"), section) { section = it; build() }, 0)
        content.addSpaced(context.label("In use: ${current.name}", 12.5f, GREY), 8)

        fun tiles(looks: List<SoundLook>) = looks.forEach { look ->
            content.addSpaced(context.choiceRow(look.name, look.name == current.name) { use(look); build() }, 6)
        }

        /** Saves [look] under a name; [replace] is the saved one it takes the place of. */
        fun save(look: SoundLook, name: String, replace: String?): Boolean {
            val clean = name.trim().take(24)
            val others = store.savedSounds.filter { it.name != replace }
            val taken = (SOUND_PRESETS + others).any { it.name.equals(clean, true) } || clean.equals(EDITED, true)
            when {
                clean.isEmpty() -> toast(context, "Give the sound a name")
                taken -> toast(context, "That name is already used")
                replace == null && others.size >= MAX_SAVED_LOOKS -> toast(context, "At most $MAX_SAVED_LOOKS saved sounds")
                else -> {
                    val added = look.copy(name = clean)
                    val list = store.savedSounds
                    store.savedSounds = if (replace == null) list + added else list.map { if (it.name == replace) added else it }
                    use(added)
                    build()
                    return true
                }
            }
            return false
        }

        /** An AI's answer is applied and saved under a free name. */
        fun fromAi(look: SoundLook) {
            val taken = (SOUND_PRESETS + store.savedSounds).map { it.name.lowercase() } + EDITED.lowercase()
            var name = look.name
            var number = 2
            while (name.lowercase() in taken) name = "${look.name.take(20)} ${number++}"
            if (!save(look, name, null)) { use(look.copy(name = EDITED)); build() }
            else toast(context, "Saved and applied \"$name\"")
        }

        fun paste() = askText(context, "Paste the AI reply", "", "{\"name\": ...}", 5, "Apply") { reply ->
            val look = parseSound(reply)
            if (look == null) toast(context, "No sound settings found in that text") else fromAi(look)
            look != null
        }

        fun copy(wanted: String) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Blood sound prompt", askSoundPrompt(wanted)))
            toast(context, "Prompt copied. Paste it into any AI")
        }

        fun askAi(wanted: String) {
            if (!HomeTopics.ready(store)) { copy(wanted); paste(); return }
            val waiting = popup(
                context, "Ask AI", context.label("Asking ${store.aiProvider}\u2026", 14f, GREY),
                listOf(Action("Cancel") { job?.cancel(); it.dismiss() })
            )
            waiting.setOnCancelListener { job?.cancel() }
            job = CoroutineScope(Dispatchers.Main).launch {
                val look = try {
                    parseSound(Ai.ask(store, "Reply with only the JSON that is asked for.", askSoundPrompt(wanted)))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    BloodLog.error("AI sound", e)
                    null
                }
                waiting.dismiss()
                if (look == null) {
                    toast(context, "The AI did not give a sound filter. Try another AI")
                    copy(wanted)
                    paste()
                } else fromAi(look)
            }
        }

        when (section) {
            "Presets" -> {
                tiles(SOUND_PRESETS + store.savedSounds)
                content.addSpaced(context.label("You hear the change while a video plays.", 12.5f, GREY), 12)
            }
            "My sounds" -> {
                if (store.savedSounds.isEmpty()) content.addSpaced(context.label("No saved sounds yet.", 13f, GREY), 12)
                tiles(store.savedSounds)
                content.group("Ask AI", listOf(
                    context.item("Ask AI", "Describe the sound you want") {
                        askText(context, "What sound do you want?", "", "e.g. louder voices, softer music", 3, "Ask") {
                            askAi(it)
                            true
                        }
                    },
                    context.item("Copy prompt", "For an AI outside Blood") {
                        askText(context, "What sound do you want?", "", "e.g. louder voices, softer music", 3, "Copy") {
                            copy(it)
                            true
                        }
                    },
                    context.item("Paste AI reply", "Applies and saves it") { paste() }
                ))
            }
            else -> if (builtIn) {
                content.addSpaced(context.label("Built-in sounds cannot be changed.", 13f, GREY), 12)
                content.group(null, listOf(context.item("Make a new one from ${current.name}", "Unlocks the sliders") {
                    use(current.copy(name = EDITED))
                    build()
                }))
            } else {
                fun slider(title: String, low: Int, high: Int, value: Int, change: (SoundLook, Int) -> SoundLook) {
                    val text = context.label("$title: $value", 14f, bold = true)
                    content.addSpaced(text, 14)
                    content.addSpaced(SeekBar(context).apply {
                        max = high - low
                        progress = value - low
                        progressTintList = ColorStateList.valueOf(ACCENT)
                        thumbTintList = ColorStateList.valueOf(ACCENT)
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                                if (fromUser) text.text = "$title: ${progress + low}"
                            }
                            override fun onStartTrackingTouch(bar: SeekBar) {}
                            // Effects are rebuilt once, on release
                            override fun onStopTrackingTouch(bar: SeekBar) {
                                use(change(store.soundLook, bar.progress + low))
                            }
                        })
                    })
                }
                content.section("Equaliser")
                listOf("60 Hz (deep bass)", "230 Hz (bass)", "910 Hz (voice)", "3.6 kHz (clarity)", "14 kHz (treble)")
                    .forEachIndexed { index, name ->
                        slider(name, -10, 10, current.bands.getOrElse(index) { 0 }) { look, v ->
                            look.copy(bands = look.bands.toMutableList().also { it[index] = v })
                        }
                    }
                content.section("Effects")
                slider("Bass boost", 0, 100, current.boost) { look, v -> look.copy(boost = v) }
                slider("Surround", 0, 100, current.surround) { look, v -> look.copy(surround = v) }
                slider("Echo", 0, 100, current.hall) { look, v -> look.copy(hall = v) }
                content.group(null, listOf(context.item("Echo type", ROOMS[current.room - 1]) {
                    choose(context, "Echo type", ROOMS, ROOMS[current.room - 1]) {
                        use(store.soundLook.copy(room = ROOMS.indexOf(it) + 1))
                        build()
                    }
                }))
                if (Build.VERSION.SDK_INT >= 28) slider("Even out volume", 0, 100, current.even) { look, v -> look.copy(even = v) }
                content.group(null, listOfNotNull(
                    context.item("Save as new", "Keep the sliders under a name") {
                        askText(context, "Save sound", "", "My sound", 1, "Save") { save(store.soundLook, it, null) }
                    },
                    mine?.let { old ->
                        context.item("Update", "Save the changes to \"${old.name}\"") { save(store.soundLook, old.name, old.name) }
                    },
                    mine?.let { old ->
                        context.item("Rename", old.name) {
                            askText(context, "Rename sound", old.name, "New name", 1, "Save") { save(store.soundLook, it, old.name) }
                        }
                    },
                    mine?.let { old ->
                        context.item("Delete", old.name) {
                            store.savedSounds = store.savedSounds.filter { it.name != old.name }
                            use(SOUND_PRESETS.first())
                            build()
                        }
                    }
                ))
            }
        }
    }
    build()
    screen(context, "Sound filter", content, emptyList()).setOnDismissListener {
        job?.cancel()
        saved()
    }
}
