// Tints CloudStream's video surface. Unofficial: the player uses a TextureView.
package com.example

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.lagradost.cloudstream3.CommonActivity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import java.util.WeakHashMap

object VideoFilter : Application.ActivityLifecycleCallbacks {
    private val handler = Handler(Looper.getMainLooper())
    private var reported = ""

    // Checks again every second, in case the player appeared without a layout event
    private val recheck = object : Runnable {
        override fun run() {
            safely {
                current()?.let { if (watched[it] == null) watch(it) }
                if (paint != null) {
                    val count = watched.keys.toList().sumOf { apply(it.window.decorView) }
                    val state = "VIDEO filter on: ${watched.size} screens, $count video views"
                    if (state != reported) {
                        reported = state
                        BloodLog.add(state)
                    }
                }
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun current(): Activity? = try {
        CommonActivity.activity
    } catch (e: Throwable) {
        null
    }

    private var app: Application? = null
    private var paint: Paint? = null
    private val watched = WeakHashMap<Activity, ViewTreeObserver.OnGlobalLayoutListener>()
    // Only views we changed are ever reset
    private val painted = WeakHashMap<TextureView, Paint>()

    fun start(context: Context, store: Store) = safely {
        stop()
        app = (context.applicationContext as? Application)?.also { it.registerActivityLifecycleCallbacks(this) }
        update(store)
        ((context as? Activity) ?: current())?.let { watch(it) }
        handler.post(recheck)
    }

    fun stop() = safely {
        handler.removeCallbacks(recheck)
        reported = ""
        app?.unregisterActivityLifecycleCallbacks(this)
        app = null
        paint = null
        watched.keys.toList().forEach { unwatch(it) }
        painted.keys.toList().forEach { it.setLayerPaint(null) }
        painted.clear()
    }

    /** Call after a setting changes. */
    fun update(store: Store) = safely {
        val preset = store.filterValue("preset", 0).coerceIn(0, FILTERS.lastIndex)
        paint = filterMatrix(
            preset,
            store.filterValue("brightness", 0),
            store.filterValue("contrast", 100),
            store.filterValue("saturation", 100)
        )?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(it)) } }
        watched.keys.toList().forEach { apply(it.window.decorView) }
        BloodLog.add("VIDEO filter set to ${FILTERS[preset]}")
    }

    fun watch(activity: Activity) = safely {
        if (watched[activity] == null) {
            // A weak reference so the listener does not keep the screen alive
            val root = java.lang.ref.WeakReference(activity.window.decorView)
            val listener = ViewTreeObserver.OnGlobalLayoutListener { root.get()?.let { view -> safely { apply(view) } } }
            activity.window.decorView.viewTreeObserver.addOnGlobalLayoutListener(listener)
            watched[activity] = listener
        }
        apply(activity.window.decorView)
    }

    private fun unwatch(activity: Activity) {
        watched.remove(activity)?.let {
            activity.window.decorView.viewTreeObserver.removeOnGlobalLayoutListener(it)
        }
    }

    /** Paints every video view under [view] and returns how many there are. */
    private fun apply(view: View): Int {
        if (view is TextureView) {
            val wanted = paint
            if (wanted != null) {
                if (painted[view] !== wanted) {
                    view.setLayerPaint(wanted)
                    view.invalidate()
                    painted[view] = wanted
                    BloodLog.add("VIDEO filter applied to surface ${view.width}x${view.height}")
                }
            } else if (painted.remove(view) != null) {
                view.setLayerPaint(null)
                view.invalidate()
            }
            return 1
        }
        var count = 0
        if (view is ViewGroup) for (i in 0 until view.childCount) count += apply(view.getChildAt(i))
        return count
    }

    // A filter problem must never crash the app
    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            BloodLog.add("Video filter ERROR ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    override fun onActivityResumed(activity: Activity) = watch(activity)
    override fun onActivityDestroyed(activity: Activity) = safely { unwatch(activity) }
    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
}
