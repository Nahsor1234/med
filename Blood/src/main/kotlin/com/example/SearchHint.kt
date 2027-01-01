// While Blood searches: a small label over the search screen, then back to the top so its row is seen.
// CloudStream adds a late row above the view. It has no API for this, so the list is found by its id
// (CloudStream 4.9.1). If the screen is different, nothing happens.
package com.example

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import com.lagradost.cloudstream3.CommonActivity

private val main = Handler(Looper.getMainLooper())

internal class SearchHint {
    private var list: RecyclerView? = null
    private var label: View? = null
    private var scrolled = false

    private val watcher = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_DRAGGING) scrolled = true
        }
    }

    // The label hides when the user leaves the search screen
    private val follow = object : Runnable {
        override fun run() {
            label?.visibility = if (list?.isShown == true) View.VISIBLE else View.GONE
            main.postDelayed(this, 300)
        }
    }

    private fun start() {
        current?.remove()
        current = this
        val activity = CommonActivity.activity ?: return
        val id = activity.resources.getIdentifier("search_master_recycler", "id", activity.packageName)
        val found = (if (id != 0) activity.findViewById<View>(id) as? RecyclerView else null) ?: return
        val root = activity.findViewById<View>(android.R.id.content) as? ViewGroup ?: return
        list = found
        found.addOnScrollListener(watcher)
        val view = android.widget.LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = activity.outlined(android.graphics.Color.parseColor("#E60D121C"), alphaColor(ACCENT_LIGHT, 120), 999)
            setPadding(activity.dp(16), activity.dp(9), activity.dp(16), activity.dp(9))
            addView(activity.label("\u25cf", 10f, ACCENT_LIGHT, true))
            addView(activity.label("Blood is searching\u2026", 13f, WHITE, true),
                android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginStart = activity.dp(7) })
        }
        root.addView(view, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            .apply { bottomMargin = activity.dp(96) })
        label = view
        follow.run()
    }

    private fun remove() {
        main.removeCallbacks(follow)
        label?.let { (it.parent as? ViewGroup)?.removeView(it) }
        label = null
        list?.removeOnScrollListener(watcher)
    }

    private fun done(completed: Boolean) {
        // A newer search has taken over
        if (current !== this) return
        main.removeCallbacks(follow)
        label?.let { (it.parent as? ViewGroup)?.removeView(it) }
        label = null
        val found = list ?: return
        if (!completed) return remove()
        // CloudStream adds the row a moment after search() returns
        for (delay in longArrayOf(100, 400, 1000)) main.postDelayed({
            if (current === this && !scrolled && found.isShown) found.scrollToPosition(0)
        }, delay)
        main.postDelayed({ remove() }, 1100)
    }

    companion object {
        private var current: SearchHint? = null

        suspend fun <T> during(search: suspend () -> T): T {
            val hint = SearchHint()
            main.post { runCatching { hint.start() } }
            var completed = false
            try {
                return search().also { completed = true }
            } finally {
                main.post { runCatching { hint.done(completed) } }
            }
        }
    }
}
