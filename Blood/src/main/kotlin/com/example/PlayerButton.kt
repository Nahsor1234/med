// A "Filter" button on the player's top bar, with a small side panel. Unofficial.
package com.example

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ScrollView

private const val TAG = "blood_filter_button"

fun addFilterButton(playerView: ViewGroup, store: Store) {
    val context = playerView.context
    val id = context.resources.getIdentifier("player_top_holder", "id", context.packageName)
    val bar = (if (id == 0) null else playerView.findViewById<View>(id)) as? FrameLayout ?: return
    if (bar.findViewWithTag<View>(TAG) != null) return
    val button = context.label("Filter", 14f, bold = true).apply {
        tag = TAG
        background = context.rounded(Color.parseColor("#99000000"), 22)
        setPadding(context.dp(16), context.dp(9), context.dp(16), context.dp(9))
        isClickable = true
        isFocusable = true
        setOnClickListener { showPlayerFilters(context, store) }
    }
    val place = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)
    place.topMargin = context.dp(20)
    place.marginEnd = context.dp(20)
    bar.addView(button, place)
}

fun removeFilterButton(root: View) {
    val button = root.findViewWithTag<View>(TAG) ?: return
    (button.parent as? ViewGroup)?.removeView(button)
}

/** Stays open and leaves the video undimmed, so filters can be compared. */
private fun showPlayerFilters(context: Context, store: Store) {
    val dialog = Dialog(context)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val content = context.column().apply {
        background = context.rounded(Color.parseColor("#E6101113"), 16)
        setPadding(context.dp(10), context.dp(10), context.dp(10), context.dp(10))
    }
    fun build() {
        content.removeAllViews()
        val current = store.look
        (PRESETS + store.savedLooks).forEach { look ->
            val chosen = look.name == current.name
            content.addSpaced(context.label(look.name, 15f, bold = chosen).apply {
                background = context.rounded(if (chosen) ACCENT else CARD)
                setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    store.look = look
                    VideoFilter.update(store)
                    build()
                }
            }, 4)
        }
    }
    build()
    dialog.setContentView(ScrollView(context).apply { addView(content) })
    dialog.show()
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setGravity(Gravity.END)
        setLayout(context.dp(210), -2)
    }
}
