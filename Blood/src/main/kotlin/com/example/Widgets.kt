// Colours and building blocks of the settings screens
package com.example

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

// Dark navy-slate glass palette with Blood's red accents
internal val BACKGROUND = Color.parseColor("#0B0F17")
internal val CARD = Color.parseColor("#CC141B27")
internal val CARD_INSET = Color.parseColor("#B8101622")
internal val CONTROL = Color.parseColor("#CC1B2434")
internal val EDGE = Color.parseColor("#384A63")
internal val DIVIDER = Color.parseColor("#1F2B3D")
internal val ACCENT = Color.parseColor("#D32F3C")
internal val ACCENT_DARK = Color.parseColor("#A61E29")
internal val ACCENT_LIGHT = Color.parseColor("#FF7B84")
internal val WHITE = Color.parseColor("#F3F6FA")
internal val GREY = Color.parseColor("#98A4B8")
internal val GREEN = Color.parseColor("#34D399")
internal val RED = Color.parseColor("#FF6B6B")
internal val AMBER = Color.parseColor("#FBBF24")
internal val BLUE = Color.parseColor("#60A5FA")

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

internal fun alphaColor(color: Int, alpha: Int) =
    Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

internal fun Context.rounded(color: Int, radius: Int = 14) = GradientDrawable().apply {
    cornerRadius = dp(radius).toFloat()
    when (color) {
        ACCENT -> {
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(Color.parseColor("#E03A47"), ACCENT_DARK)
            setStroke(dp(1), alphaColor(ACCENT_LIGHT, 95))
        }
        CARD -> {
            setColor(CARD)
            setStroke(dp(1), EDGE)
        }
        CARD_INSET -> {
            setColor(CARD_INSET)
            setStroke(dp(1), alphaColor(EDGE, 180))
        }
        else -> setColor(color)
    }
}

internal fun Context.outlined(fill: Int, stroke: Int, radius: Int = 999) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    setStroke(dp(1), stroke)
}

internal fun Context.ripple(base: Drawable, radius: Int = 16): Drawable {
    val mask = GradientDrawable().apply {
        setColor(Color.WHITE)
        cornerRadius = dp(radius).toFloat()
    }
    return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#2AFFFFFF")), base, mask)
}

/** Layered dark navy panel with subtle crimson and cool-slate aurora glows and a soft glass rim. */
private class AuroraPanelDrawable(private val radiusPx: Float, private val strokePx: Float) : Drawable() {
    private val rect = RectF()
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val redGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coolGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        val inset = strokePx / 2f
        rect.set(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset)
        val w = bounds.width().toFloat().coerceAtLeast(1f)
        val h = bounds.height().toFloat().coerceAtLeast(1f)

        basePaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(Color.parseColor("#181D2B"), Color.parseColor("#0D111A"), Color.parseColor("#090C13")),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        redGlowPaint.shader = RadialGradient(
            rect.left + w * 0.16f, rect.top + h * 0.04f, maxOf(w, h) * 0.72f,
            intArrayOf(Color.parseColor("#54D32F3C"), Color.parseColor("#1E8C1B26"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        coolGlowPaint.shader = RadialGradient(
            rect.right - w * 0.08f, rect.top + h * 0.16f, maxOf(w, h) * 0.58f,
            intArrayOf(Color.parseColor("#2E3B82F6"), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        rimPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(Color.parseColor("#52FFFFFF"), Color.parseColor("#334A6382"), Color.parseColor("#243A4B63")),
            floatArrayOf(0f, 0.4f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (rect.isEmpty) return
        canvas.drawRoundRect(rect, radiusPx, radiusPx, basePaint)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, redGlowPaint)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, coolGlowPaint)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, rimPaint)
    }

    override fun setAlpha(alpha: Int) {
        basePaint.alpha = alpha
        redGlowPaint.alpha = alpha
        coolGlowPaint.alpha = alpha
        rimPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        basePaint.colorFilter = colorFilter
        redGlowPaint.colorFilter = colorFilter
        coolGlowPaint.colorFilter = colorFilter
        rimPaint.colorFilter = colorFilter
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun Context.glassPanel(radius: Int = 26): Drawable =
    AuroraPanelDrawable(dp(radius).toFloat(), dp(1).toFloat())

/** Translucent outlined pill badge, matching the screenshot's status tags. */
internal fun Context.pillBadge(text: String, tint: Int, size: Float = 11.5f) = label(text, size, tint, true).apply {
    gravity = Gravity.CENTER
    background = outlined(alphaColor(tint, 34), alphaColor(tint, 115), 999)
    setPadding(dp(11), dp(5), dp(11), dp(5))
    maxLines = 1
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

private fun applyDialogWindow(dialog: Dialog, width: Int, height: Int) {
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(width, height)
        setDimAmount(0.68f)
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attributes = attributes.apply { blurBehindRadius = 24 }
            }
        }
    }
}

/** Every page has the same size, so a sub-page takes the place of the one below it. */
internal fun pageSize(context: Context, dialog: Dialog) {
    applyDialogWindow(
        dialog,
        (context.resources.displayMetrics.widthPixels * 0.96).toInt(),
        (context.resources.displayMetrics.heightPixels * 0.92).toInt()
    )
}

internal fun Context.pagePanel() = column().apply {
    background = glassPanel(26)
    setPadding(dp(16), dp(14), dp(16), dp(14))
}

/** A round 42 dp glass button holding one symbol. */
internal fun Context.iconButton(symbol: String, description: String, onClick: () -> Unit) =
    label(symbol, 17f, WHITE, true).apply {
        gravity = Gravity.CENTER
        background = ripple(outlined(CONTROL, EDGE, 21), 21)
        contentDescription = description
        minWidth = dp(42)
        minHeight = dp(42)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

internal fun Context.actionButton(action: Action, dialog: Dialog) = label(action.text, 14f, WHITE, true).apply {
    gravity = Gravity.CENTER
    val base = if (action.primary) rounded(ACCENT, 24) else outlined(CONTROL, EDGE, 24)
    background = ripple(base, 24)
    setPadding(dp(18), dp(11), dp(18), dp(11))
    isClickable = true
    isFocusable = true
    setOnClickListener { action.run(dialog) }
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
    val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
    scroll.addView(content)
    panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = context.dp(10) })

    if (actions.isNotEmpty()) {
        val bar = LinearLayout(context).apply { gravity = Gravity.END }
        actions.forEach { action ->
            bar.addView(context.actionButton(action, dialog),
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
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
        background = context.glassPanel(24)
        setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(14))
    }
    panel.addView(context.label(title, 18.5f, bold = true))
    val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
    scroll.addView(content)
    panel.addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = context.dp(10) })
    val bar = LinearLayout(context).apply { gravity = Gravity.END }
    actions.forEach { action ->
        bar.addView(context.actionButton(action, dialog),
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
    }
    panel.addSpaced(bar, 14)
    dialog.setContentView(panel)
    dialog.show()
    applyDialogWindow(dialog, minOf((context.resources.displayMetrics.widthPixels * 0.92).toInt(), context.dp(420)), -2)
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
        background = ripple(ColorDrawable(Color.TRANSPARENT), 14)
        setPadding(dp(14), dp(13), dp(14), dp(13))
        if (icon != null) {
            val image = ImageView(context).apply {
                setImageDrawable(LineIcon(icon, ACCENT_LIGHT))
                background = outlined(alphaColor(ACCENT, 34), alphaColor(ACCENT, 90), 12)
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }
            addView(image, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(14) })
        }
        val text = column().apply {
            addView(label(title, 16f, bold = true))
            addView(label(detail, 13f, color))
        }
        addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        addView(label("\u203a", 22f, GREY))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

/** A named frosted card whose rows are separated by subtle inset lines. */
internal fun LinearLayout.group(name: String?, rows: List<View>) {
    if (name != null) {
        val header = LinearLayout(context).apply {
            addView(context.label(name, 13.5f, ACCENT_LIGHT, true), LinearLayout.LayoutParams(0, -2, 1f))
        }
        addSpaced(header, 18)
    }
    val card = context.column().apply { background = context.rounded(CARD, 20) }
    rows.forEachIndexed { index, row ->
        if (index > 0) card.addView(
            View(context).apply { setBackgroundColor(DIVIDER) },
            LinearLayout.LayoutParams(-1, context.dp(1)).apply {
                marginStart = context.dp(14)
                marginEnd = context.dp(14)
            }
        )
        card.addView(row, LinearLayout.LayoutParams(-1, -2))
    }
    addSpaced(card, 8)
}

internal fun LinearLayout.section(name: String) =
    addSpaced(context.label(name, 13.5f, ACCENT_LIGHT, true), 18)

internal fun Context.input(value: String, hint: String, secret: Boolean = false, lines: Int = 1) =
    EditText(this).apply {
        this.hint = hint
        setTextColor(WHITE)
        setHintTextColor(GREY)
        textSize = 14f
        background = rounded(CARD_INSET, 14)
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
        val selected = choice == current
        list.addSpaced(context.label(choice, 15.5f, bold = selected).apply {
            background = context.ripple(context.rounded(if (selected) ACCENT else CARD, 16), 16)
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
        thumbTintList = ColorStateList(states, intArrayOf(WHITE, GREY))
        trackTintList = ColorStateList(states, intArrayOf(ACCENT, EDGE))
    })
    return row
}
