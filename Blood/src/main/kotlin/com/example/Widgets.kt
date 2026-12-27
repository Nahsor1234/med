// Colours and building blocks of the settings screens
package com.example

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

// Neutral greys, red only as the accent
internal val BACKGROUND = Color.parseColor("#101113")
internal val CARD = Color.parseColor("#1B1C1F")
internal val EDGE = Color.parseColor("#2E3035")
internal val ACCENT = Color.parseColor("#D32F3C")
internal val ACCENT_LIGHT = Color.parseColor("#FF7B84")
internal val WHITE = Color.parseColor("#F2F2F3")
internal val GREY = Color.parseColor("#9A9CA3")
internal val GREEN = Color.parseColor("#86EFAC")
internal val RED = Color.parseColor("#FF6B4A")
internal val AMBER = Color.parseColor("#FCD34D")

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

internal fun Context.rounded(color: Int, radius: Int = 14) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
    if (color == CARD) setStroke(dp(1), EDGE)
}

internal fun Context.label(value: CharSequence, size: Float, color: Int = WHITE, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

internal fun LinearLayout.addSpaced(view: View, top: Int = 8) {
    addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(top) })
}

internal class Action(val text: String, val primary: Boolean = false, val run: (Dialog) -> Unit)

/** Every page has the same size, so a sub-page takes the place of the one below it. */
internal fun pageSize(context: Context, dialog: Dialog) {
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(
            (context.resources.displayMetrics.widthPixels * 0.98).toInt(),
            (context.resources.displayMetrics.heightPixels * 0.94).toInt()
        )
    }
}

internal fun Context.pagePanel() = column().apply {
    background = rounded(BACKGROUND, 20)
    setPadding(dp(16), dp(12), dp(16), dp(12))
}

/** A round 44 dp button holding one symbol. */
internal fun Context.iconButton(symbol: String, description: String, onClick: () -> Unit) =
    label(symbol, 18f, bold = true).apply {
        gravity = Gravity.CENTER
        background = rounded(CARD, 22)
        contentDescription = description
        minWidth = dp(44)
        minHeight = dp(44)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

/** A sub-page: back arrow and title, scrolling content, buttons at the bottom if any. */
internal fun screen(
    context: Context,
    title: String,
    content: View,
    actions: List<Action>,
    header: View? = null
): Dialog {
    val dialog = Dialog(context)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val panel = context.pagePanel()
    val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    top.addView(context.iconButton("\u2190", "Back") { dialog.cancel() })
    top.addView(context.label(title, 20f, bold = true),
        LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = context.dp(12) })
    panel.addView(top)
    header?.let { panel.addSpaced(it, 10) }
    // The scrolling part takes all the height left between header and buttons
    val scroll = ScrollView(context)
    scroll.addView(content)
    panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = context.dp(10) })

    if (actions.isNotEmpty()) {
        val bar = LinearLayout(context).apply { gravity = Gravity.END }
        actions.forEach { action ->
            val button = context.label(action.text, 14f, bold = true).apply {
                gravity = Gravity.CENTER
                background = context.rounded(if (action.primary) ACCENT else CARD, 22)
                setPadding(context.dp(18), context.dp(11), context.dp(18), context.dp(11))
                isClickable = true
                isFocusable = true
                setOnClickListener { action.run(dialog) }
            }
            bar.addView(button, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
        }
        panel.addSpaced(bar, 12)
    }

    dialog.setContentView(panel)
    dialog.show()
    pageSize(context, dialog)
    return dialog
}

/** A compact dialog in the extension's theme, only as tall as its content. */
internal fun popup(context: Context, title: String, content: View, actions: List<Action>): Dialog {
    val dialog = Dialog(context)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val panel = context.column().apply {
        background = context.rounded(BACKGROUND, 20).apply { setStroke(context.dp(1), EDGE) }
        setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(12))
    }
    panel.addView(context.label(title, 18f, bold = true))
    val scroll = ScrollView(context)
    scroll.addView(content)
    panel.addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = context.dp(10) })
    val bar = LinearLayout(context).apply { gravity = Gravity.END }
    actions.forEach { action ->
        val button = context.label(action.text, 14f, bold = true).apply {
            background = context.rounded(if (action.primary) ACCENT else CARD, 22)
            setPadding(context.dp(16), context.dp(9), context.dp(16), context.dp(9))
            isClickable = true
            isFocusable = true
            setOnClickListener { action.run(dialog) }
        }
        bar.addView(button, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
    }
    panel.addSpaced(bar, 12)
    dialog.setContentView(panel)
    dialog.show()
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(minOf((context.resources.displayMetrics.widthPixels * 0.9).toInt(), context.dp(420)), -2)
    }
    return dialog
}

internal enum class Icon { SEARCH, PROVIDERS, AI, FILTERS, PALETTE, BOLT, HOME, CLOCK, LOGS, PIN }

/** Simple line icons drawn on a 24 x 24 grid. */
private class LineIcon(private val icon: Icon, tint: Int = ACCENT_LIGHT) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.STROKE
        strokeWidth = 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        fun line(vararg p: Float) {
            val path = Path()
            path.moveTo(p[0], p[1])
            for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1])
            canvas.drawPath(path, paint)
        }
        fun circle(x: Float, y: Float, r: Float) = canvas.drawCircle(x, y, r, paint)
        when (icon) {
            Icon.SEARCH -> { circle(10.5f, 10.5f, 6.5f); line(15.5f, 15.5f, 20f, 20f) }
            Icon.PROVIDERS -> for ((x, y) in listOf(4f to 4f, 14f to 4f, 4f to 14f, 14f to 14f))
                canvas.drawRoundRect(RectF(x, y, x + 6f, y + 6f), 1.5f, 1.5f, paint)
            Icon.AI -> {
                line(11f, 3f, 13f, 10f, 20f, 12f, 13f, 14f, 11f, 21f, 9f, 14f, 2f, 12f, 9f, 10f, 11f, 3f)
                circle(19f, 5f, 1.5f)
            }
            Icon.FILTERS -> {
                line(3f, 7f, 21f, 7f); line(6f, 12f, 18f, 12f); line(9f, 17f, 15f, 17f)
            }
            Icon.PALETTE -> {
                circle(12f, 12f, 9f); circle(8f, 9.5f, 1f); circle(12.5f, 7.5f, 1f); circle(16.5f, 10f, 1f)
                circle(14.5f, 15.5f, 2f)
            }
            Icon.BOLT -> line(13f, 2f, 5f, 14f, 11f, 14f, 10f, 22f, 19f, 10f, 13f, 10f, 13f, 2f)
            Icon.HOME -> { line(3f, 11f, 12f, 3f, 21f, 11f); line(6f, 9f, 6f, 21f, 18f, 21f, 18f, 9f) }
            Icon.CLOCK -> { circle(12f, 12f, 9f); line(12f, 7f, 12f, 12f, 16f, 14f) }
            Icon.LOGS -> {
                canvas.drawRoundRect(RectF(5f, 3f, 19f, 21f), 2f, 2f, paint)
                line(8.5f, 8f, 15.5f, 8f); line(8.5f, 12f, 15.5f, 12f); line(8.5f, 16f, 13f, 16f)
            }
            Icon.PIN -> { line(12f, 20f, 12f, 5f); line(6f, 11f, 12f, 5f, 18f, 11f); line(5f, 3f, 19f, 3f) }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun Context.iconView(icon: Icon, color: Int) = ImageView(this).apply { setImageDrawable(LineIcon(icon, color)) }

/** One row: title, current value and an arrow. Put several into a [group]. */
internal fun Context.item(title: String, detail: String, color: Int = GREY, icon: Icon? = null, onClick: () -> Unit) =
    LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(13), dp(14), dp(13))
        if (icon != null) {
            val image = ImageView(context).apply {
                setImageDrawable(LineIcon(icon))
                background = rounded(Color.parseColor("#2A2023"), 12)
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }
            addView(image, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) })
        }
        val text = column().apply {
            addView(label(title, 16.5f, bold = true))
            addView(label(detail, 13.5f, color))
        }
        addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        addView(label("\u203a", 22f, GREY))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

/** A named card whose rows are separated by lines. */
internal fun LinearLayout.group(name: String?, rows: List<View>) {
    if (name != null) {
        val header = LinearLayout(context).apply {
            addView(context.label(name, 14f, ACCENT_LIGHT, true), LinearLayout.LayoutParams(0, -2, 1f))
                    }
        addSpaced(header, 18)
    }
    val card = context.column().apply { background = context.rounded(CARD, 18) }
    rows.forEachIndexed { index, row ->
        if (index > 0) card.addView(View(context).apply { setBackgroundColor(EDGE) },
            LinearLayout.LayoutParams(-1, context.dp(1)))
        card.addView(row, LinearLayout.LayoutParams(-1, -2))
    }
    addSpaced(card, 8)
}

internal fun LinearLayout.section(name: String) =
    addSpaced(context.label(name, 14f, ACCENT_LIGHT, true), 18)

internal fun Context.input(value: String, hint: String, secret: Boolean = false, lines: Int = 1) =
    EditText(this).apply {
        this.hint = hint
        setTextColor(WHITE)
        setHintTextColor(GREY)
        textSize = 14f
        background = rounded(CARD)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        inputType = InputType.TYPE_CLASS_TEXT or when {
            secret -> InputType.TYPE_TEXT_VARIATION_PASSWORD
            lines > 1 -> InputType.TYPE_TEXT_FLAG_MULTI_LINE
            else -> InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        if (lines > 1) {
            minLines = lines
            gravity = Gravity.TOP
        }
        setText(value)
    }

internal fun choose(context: Context, title: String, choices: List<String>, current: String, pick: (String) -> Unit) {
    val content = context.column()
    var dialog: Dialog? = null
    val list = context.column()
    // Long lists, such as AI models, get a search box
    if (choices.size > 12) {
        val search = context.input("", "Search")
        content.addSpaced(search, 0)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val words = s.toString().trim().lowercase().split(Regex("\\s+"))
                choices.forEachIndexed { index, choice ->
                    val match = words.all { choice.lowercase().contains(it) }
                    list.getChildAt(index).visibility = if (match) View.VISIBLE else View.GONE
                }
            }
        })
    }
    content.addSpaced(list, 0)
    choices.forEach { choice ->
        list.addSpaced(context.label(choice, 16f, bold = choice == current).apply {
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
    dialog = popup(context, title, content, listOf(Action("Cancel") { it.dismiss() }))
}

/** A row with an on/off switch. The whole row can be tapped. */
internal fun Context.switchItem(title: String, detail: String, on: Boolean, icon: Icon? = null, flip: () -> Unit): View {
    val row = item(title, detail, GREY, icon, flip)
    row.removeViewAt(row.childCount - 1) // the arrow
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    row.addView(Switch(this).apply {
        isChecked = on
        isClickable = false
        isFocusable = false
        thumbTintList = ColorStateList(states, intArrayOf(ACCENT, GREY))
        trackTintList = ColorStateList(states, intArrayOf(ACCENT_LIGHT, EDGE))
    })
    return row
}
