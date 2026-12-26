// Tints CloudStream's video. Unofficial.
// The app's player draws on a SurfaceView, which cannot be tinted. While a filter is on,
// the player is moved to a TextureView placed over it, and moved back when the filter is off.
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
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import com.lagradost.cloudstream3.CommonActivity
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

object VideoFilter : Application.ActivityLifecycleCallbacks {
    private const val SCAN_DELAY = 100L
    private val handler = Handler(Looper.getMainLooper())
    private var reported = ""
    private var lastError = ""
    private var app: Application? = null
    private var paint: Paint? = null
    private var active: Look? = null
    private var store: Store? = null

    private class Watch(val layout: ViewTreeObserver.OnGlobalLayoutListener, val draw: ViewTreeObserver.OnPreDrawListener)

    // What was changed in one player view. Only weak references, so a closed player can be freed.
    private class Swap(val texture: WeakReference<TextureView>, var player: WeakReference<Any>)

    private val watched = WeakHashMap<Activity, Watch>()
    private val swapped = WeakHashMap<ViewGroup, Swap>()
    private val painted = WeakHashMap<TextureView, Paint>()

    // Checks every second: a new video source can move the player back without a layout event
    private val recheck = object : Runnable {
        override fun run() {
            safely {
                current()?.let { if (watched[it] == null) watch(it) }
                val players = scanAll()
                if (paint != null) {
                    val state = "VIDEO filter on: ${watched.size} screens, $players players found"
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

    // Views may only be touched on the main thread; plugins can load on another one
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) safely(block) else handler.post { safely(block) }
    }

    fun start(context: Context, store: Store) = onMain {
        this@VideoFilter.store = store
        app = (context.applicationContext as? Application)?.also { it.registerActivityLifecycleCallbacks(this) }
        update(store)
        ((context as? Activity) ?: current())?.let { watch(it) }
        handler.post(recheck)
    }

    fun stop() = onMain {
        handler.removeCallbacks(recheck)
        reported = ""
        app?.unregisterActivityLifecycleCallbacks(this)
        app = null
        paint = null
        active = null
        store = null
        SoundFilter.release()
        scanAll()
        watched.keys.forEach { removeFilterButton(it.window.decorView) }
        watched.keys.toList().forEach { unwatch(it) }
    }

    /**
     * Call after a setting changes. While a slider is [dragging], views already filtered are only
     * repainted; a full scan and a log line follow when it is released.
     */
    fun update(store: Store, dragging: Boolean = false) = onMain {
        val look = store.look
        val wasOn = paint != null
        active = look
        paint = filterMatrix(look)?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(it)) } }
        // Switching the filter on or off moves the player, which needs the full scan
        if (dragging && wasOn == (paint != null)) {
            val views = swapped.values.mapNotNull { it.texture.get() } + painted.keys
            views.distinct().forEach { tint(it) }
            return@onMain
        }
        reported = ""
        scanAll()
        BloodLog.add("VIDEO filter set to ${look.name}")
    }

    private fun watch(activity: Activity) {
        if (watched[activity] != null) return
        // A weak reference so the listeners do not keep the screen alive
        val root = WeakReference(activity.window.decorView)
        // Many layout passes can follow each other, so they share one scan
        var queued = false
        val pass = Runnable {
            queued = false
            safely { root.get()?.let { scan(it) } }
        }
        val layout = ViewTreeObserver.OnGlobalLayoutListener {
            // Posted, because views must not be added during a layout pass
            if (!queued) queued = handler.postDelayed(pass, SCAN_DELAY)
        }
        val draw = ViewTreeObserver.OnPreDrawListener {
            if (swapped.isNotEmpty()) safely { swapped.entries.toList().forEach { follow(it.key, it.value) } }
            true
        }
        activity.window.decorView.viewTreeObserver.addOnGlobalLayoutListener(layout)
        activity.window.decorView.viewTreeObserver.addOnPreDrawListener(draw)
        watched[activity] = Watch(layout, draw)
    }

    private fun unwatch(activity: Activity) {
        watched.remove(activity)?.let {
            activity.window.decorView.viewTreeObserver.removeOnGlobalLayoutListener(it.layout)
            activity.window.decorView.viewTreeObserver.removeOnPreDrawListener(it.draw)
        }
    }

    private fun scanAll(): Int = watched.keys.toList().sumOf { scan(it.window.decorView) }

    private fun isPlayerView(view: View) = generateSequence<Class<*>>(view.javaClass) { it.superclass }
        .any { it.name == "androidx.media3.ui.PlayerView" }

    /** Handles every player under [view] and returns how many there are. */
    private fun scan(view: View): Int {
        if (view !is ViewGroup) return 0
        if (isPlayerView(view)) {
            safely { apply(view) }
            return 1
        }
        var count = 0
        for (i in 0 until view.childCount) count += scan(view.getChildAt(i))
        return count
    }

    // Method lookups are remembered, as some are needed before every frame
    private val methods = HashMap<Pair<Class<*>, String>, Method>()

    private fun method(type: Class<*>, name: String, vararg parameters: Class<*>): Method =
        methods.getOrPut(type to name) { type.getMethod(name, *parameters) }

    private fun call(target: Any, name: String): Any? = method(target.javaClass, name).invoke(target)

    private fun playerClass(player: Any) =
        Class.forName("androidx.media3.common.Player", false, player.javaClass.classLoader)

    // Through the public Player interface, as the player class itself may not be public
    private fun playerCall(player: Any, name: String, type: Class<*>, value: View) {
        method(playerClass(player), name, type).invoke(player, value)
    }

    private fun apply(playerView: ViewGroup) {
        store?.let { saved -> safely { addFilterButton(playerView, saved) } }
        safely { notePlaying(playerView) }
        safely { store?.let { saved -> call(playerView, "getPlayer")?.let { SoundFilter.follow(it, saved) } } }
        val surface = call(playerView, "getVideoSurfaceView") as? View ?: return
        // Already tintable: paint it directly
        if (surface is TextureView) {
            tint(surface)
            return
        }
        if (surface !is SurfaceView) return
        val player = call(playerView, "getPlayer")
        var swap = swapped[playerView]
        var texture = swap?.texture?.get()

        if (paint == null || player == null) {
            if (swap != null) restore(playerView, swap, surface, player)
            return
        }

        if (swap == null || texture == null) {
            val parent = surface.parent as? ViewGroup ?: return
            texture = TextureView(playerView.context)
            // Right above the video, below subtitles and controls
            parent.addView(texture, parent.indexOfChild(surface) + 1, FrameLayout.LayoutParams(-1, -1))
            swap = Swap(WeakReference(texture), WeakReference(Any()))
            swapped[playerView] = swap
        }
        // The player removes its listener from the TextureView when something moves it elsewhere
        if (swap.player.get() !== player || texture.surfaceTextureListener == null) {
            playerCall(player, "setVideoTextureView", TextureView::class.java, texture)
            swap.player = WeakReference(player)
            BloodLog.add("VIDEO filter: player moved to a tintable view")
        }
        tint(texture)
        follow(playerView, swap)
    }

    /** Tells [SameSource] which address is playing. */
    private fun notePlaying(playerView: ViewGroup) {
        val player = call(playerView, "getPlayer") ?: return
        val item = method(playerClass(player), "getCurrentMediaItem").invoke(player) ?: return
        val local = item.javaClass.getField("localConfiguration").get(item) ?: return
        SameSource.playing(local.javaClass.getField("uri").get(local).toString())
    }

    private fun tint(view: TextureView) {
        val wanted = paint
        if (painted[view] === wanted) return
        view.setLayerPaint(wanted)
        enhance(view, if (wanted == null) null else active)
        view.invalidate()
        if (wanted == null) painted.remove(view) else painted[view] = wanted
    }

    /** Zoom and move gestures act on the hidden surface, so they are copied. */
    private fun follow(playerView: ViewGroup, swap: Swap) {
        val texture = swap.texture.get() ?: return
        val surface = call(playerView, "getVideoSurfaceView") as? View ?: return
        if (texture.scaleX != surface.scaleX) texture.scaleX = surface.scaleX
        if (texture.scaleY != surface.scaleY) texture.scaleY = surface.scaleY
        if (texture.translationX != surface.translationX) texture.translationX = surface.translationX
        if (texture.translationY != surface.translationY) texture.translationY = surface.translationY
    }

    private fun restore(playerView: ViewGroup, swap: Swap, surface: SurfaceView, player: Any?) {
        swapped.remove(playerView)
        val texture = swap.texture.get() ?: return
        swap.player.get()?.takeIf { it.javaClass != Any::class.java && it !== player }?.let {
            safely { playerCall(it, "clearVideoTextureView", TextureView::class.java, texture) }
        }
        if (player != null) playerCall(player, "setVideoSurfaceView", SurfaceView::class.java, surface)
        painted.remove(texture)
        (texture.parent as? ViewGroup)?.removeView(texture)
        BloodLog.add("VIDEO filter: player moved back")
    }

    // A filter problem must never crash the app
    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            // Checks repeat every second, so the same problem is logged once
            val text = "VIDEO filter ERROR ${e.javaClass.simpleName}: ${e.cause?.message ?: e.message}"
            if (text != lastError) {
                lastError = text
                BloodLog.add(text)
            }
        }
    }

    override fun onActivityResumed(activity: Activity) = safely { watch(activity) }
    override fun onActivityDestroyed(activity: Activity) = safely { unwatch(activity) }
    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
}
