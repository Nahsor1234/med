// Tints CloudStream's video surface. Unofficial: the player uses a TextureView.
package com.example

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import java.util.WeakHashMap

object VideoFilter : Application.ActivityLifecycleCallbacks {
    private var app: Application? = null
    private var paint: Paint? = null
    private val watched = WeakHashMap<Activity, ViewTreeObserver.OnGlobalLayoutListener>()
    // Only views we changed are ever reset
    private val painted = WeakHashMap<TextureView, Paint>()

    fun start(context: Context, store: Store) = safely {
        stop()
        app = (context.applicationContext as? Application)?.also { it.registerActivityLifecycleCallbacks(this) }
        update(store)
        (context as? Activity)?.let { watch(it) }
    }

    fun stop() = safely {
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

    private fun apply(view: View) {
        if (view is TextureView) {
            val wanted = paint
            if (wanted != null) {
                if (painted[view] !== wanted) {
                    view.setLayerPaint(wanted)
                    painted[view] = wanted
                    StrictLog.add("VIDEO filter applied to surface ${view.width}x${view.height}")
                }
            } else if (painted.remove(view) != null) view.setLayerPaint(null)
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) apply(view.getChildAt(i))
        }
    }

    // A filter problem must never crash the app
    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            StrictLog.add("Video filter ERROR ${e.javaClass.simpleName}: ${e.message}")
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
