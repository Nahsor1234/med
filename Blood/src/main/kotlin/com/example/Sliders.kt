// The cards of sliders on both Adjust pages
package com.example

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar

/** A titled card that holds [sliderRow]s. */
internal fun LinearLayout.sliderCard(title: String): LinearLayout {
    val context = context
    addSpaced(context.label(title, 14f, ACCENT_LIGHT, true), 16)
    val card = context.column().apply {
        background = context.rounded(CARD, 16)
        setPadding(context.dp(12), context.dp(4), context.dp(12), context.dp(10))
    }
    addSpaced(card, 6)
    return card
}

/**
 * Name and value on one line, what it does below, then the slider.
 * [moved] runs while dragging, [released] once at the end.
 */
internal fun LinearLayout.sliderRow(
    name: String, hint: String, low: Int, high: Int, value: Int,
    format: (Int) -> String, moved: (Int) -> Unit, released: (Int) -> Unit
) {
    val context: Context = context
    val amount = context.label(format(value), 14f, bold = true)
    val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    top.addView(context.label(name, 15f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
    top.addView(amount)
    addSpaced(top, 10)
    addSpaced(context.label(hint, 12f, GREY), 0)
    addSpaced(SeekBar(context).apply {
        max = high - low
        progress = value - low
        contentDescription = name
        progressTintList = ColorStateList.valueOf(ACCENT)
        thumbTintList = ColorStateList.valueOf(ACCENT)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                amount.text = format(progress + low)
                moved(progress + low)
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) = released(bar.progress + low)
        })
    }, 4)
}

/** "+5", "0", "-3" */
internal fun signed(value: Int) = if (value > 0) "+$value" else "$value"
