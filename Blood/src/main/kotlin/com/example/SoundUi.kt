// The sound filter screen
package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The section buttons shared by both filter screens. */
internal fun Context.chips(names: List<String>, chosen: String, pick: (String) -> Unit) = LinearLayout(this).apply {
    names.forEachIndexed { index, name ->
        val active = name == chosen
        val chip = context.label(name, 13.5f, if (active) WHITE else GREY, active).apply {
            gravity = Gravity.CENTER
            val base = if (active) context.rounded(ACCENT, 22) else context.outlined(CONTROL, EDGE, 22)
            background = context.ripple(base, 22)
            setPadding(0, context.dp(10), 0, context.dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { pick(name) }
        }
        addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
            if (index < names.lastIndex) marginEnd = context.dp(6)
        })
    }
}

/** One full-width choice; crimson gradient when in use. */
internal fun Context.choiceRow(name: String, chosen: Boolean, pick: () -> Unit) =
    label(name, 15f, WHITE, bold = chosen).apply {
        val base = if (chosen) rounded(ACCENT, 16) else rounded(CARD, 16)
        background = ripple(base, 16)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        isClickable = true
        isFocusable = true
        setOnClickListener { pick() }
    }

internal fun showSound(context: Context, store: Store, saved: () -> Unit) {
    val content = context.column()
    var section = "Presets"
    var job: Job? = null
    val curve = CurveView(context)
    val play = context.label("\u25b6 Play sample", 13f, bold = true)
    val preview = SoundPreview(context.applicationContext) { on -> play.text = if (on) "\u25a0 Stop" else "\u25b6 Play sample" }

    fun use(look: SoundLook) {
        store.soundLook = look
        SoundFilter.update(store)
        preview.use(look)
        curve.show(look)
    }

    fun build() {
        content.removeAllViews()
        val current = store.soundLook
        val mine = store.savedSounds.firstOrNull { it.name == current.name }
        curve.show(current)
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
                tiles(store.soundPresets + store.savedSounds)
                if (store.hiddenSounds.isNotEmpty()) content.group(null, listOf(
                    context.item("Restore built-in sounds", "Bring back the ones you deleted") {
                        store.hiddenSounds = emptySet()
                        build()
                    }
                ))
                content.addSpaced(context.label("Play the sample, then tap a sound to compare.", 12.5f, GREY), 12)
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
            else -> {
                // Moving a slider of a built-in sound starts a copy; the built-in stays as it is
                fun edited(change: (SoundLook) -> SoundLook): SoundLook {
                    val old = store.soundLook
                    val name = if (SOUND_PRESETS.any { it.name == old.name }) EDITED else old.name
                    return change(old).copy(name = name)
                }
                fun LinearLayout.row(
                    name: String, hint: String, low: Int, high: Int, value: Int,
                    format: (Int) -> String, change: (SoundLook, Int) -> SoundLook
                ) = sliderRow(name, hint, low, high, value, format,
                    { v -> curve.show(change(store.soundLook, v)) },
                    { v -> use(edited { change(it, v) }); content.post { build() } })

                val tone = content.sliderCard("Tone (equaliser)")
                listOf(
                    "Deep bass" to "60 Hz \u00b7 drums, explosions", "Bass" to "230 Hz \u00b7 warmth and body",
                    "Voice" to "910 Hz \u00b7 people talking", "Clarity" to "3.6 kHz \u00b7 makes words clear",
                    "Treble" to "14 kHz \u00b7 sparkle and hiss"
                ).forEachIndexed { index, (name, hint) ->
                    tone.row(name, hint, -10, 10, current.bands.getOrElse(index) { 0 }, { "${signed(it)} dB" }) { look, v ->
                        look.copy(bands = look.bands.toMutableList().also { it[index] = v })
                    }
                }
                val space = content.sliderCard("Effects")
                space.row("Bass boost", "Extra thump", 0, 100, current.boost, { "$it%" }) { look, v -> look.copy(boost = v) }
                space.row("Surround", "Wider sound, best on headphones", 0, 100, current.surround, { "$it%" }) { look, v ->
                    look.copy(surround = v)
                }
                space.row("Echo", "Sound bouncing around a room", 0, 100, current.hall, { "$it%" }) { look, v ->
                    look.copy(hall = v)
                }
                if (Build.VERSION.SDK_INT >= 28) space.row(
                    "Even out volume", "Quiet and loud parts come closer", 0, 100, current.even, { "$it%" }
                ) { look, v -> look.copy(even = v) }
                content.group(null, listOf(
                    context.item("Echo type", ROOMS[current.room - 1]) {
                        choose(context, "Echo type", ROOMS, ROOMS[current.room - 1]) { picked ->
                            use(edited { it.copy(room = ROOMS.indexOf(picked) + 1) })
                            build()
                        }
                    },
                    context.item("Reset sliders", "Everything back to zero") {
                        use(edited { SoundLook(it.name) })
                        build()
                    }
                ))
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
                    },
                    SOUND_PRESETS.firstOrNull { it.name == current.name && it.name != OFF }?.let { old ->
                        context.item("Delete \"${old.name}\"", "Built-in. You can restore it in Presets") {
                            store.hiddenSounds = store.hiddenSounds + old.name
                            use(SOUND_PRESETS.first())
                            build()
                        }
                    }
                ))
            }
        }
    }
    fun button(view: android.widget.TextView) = view.apply {
        gravity = Gravity.CENTER
        background = context.ripple(context.outlined(CONTROL, EDGE, 22), 22)
        setPadding(context.dp(10), context.dp(10), context.dp(10), context.dp(10))
        isClickable = true
        isFocusable = true
    }
    button(play).setOnClickListener { if (preview.playing) preview.stop() else preview.play(store.soundLook) }
    val original = button(context.label("Hold for original", 13f, bold = true))
    original.setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> preview.filtered(false)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { view.performClick(); preview.filtered(true) }
        }
        true
    }
    val top = context.column().apply {
        addView(curve, LinearLayout.LayoutParams(-1, context.dp(110)))
        addSpaced(LinearLayout(context).apply {
            addView(play, LinearLayout.LayoutParams(0, -2, 1f))
            addView(original, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = context.dp(6) })
        }, 6)
    }
    build()
    screen(context, "Sound filter", content, emptyList(), top).setOnDismissListener {
        preview.stop()
        job?.cancel()
        saved()
    }
}
