package com.dsaeveryday.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.TargetApi
import android.app.KeyguardManager
import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.animation.LinearInterpolator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The artwork as a live wallpaper, moving from its lock screen form to its home screen form on unlock.
 * It draws only during that movement or when progress changes, so it uses next to no battery.
 */
class LiveWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = ArtEngine()

    /** Everything is drawn on its own thread, so nothing else the app is doing can hold up a frame. */
    private inner class ArtEngine : Engine() {
        private val thread = HandlerThread("artwork", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        private val pen = Handler(thread.looper)
        private val keyguard = getSystemService(KeyguardManager::class.java)

        /** Guards the surface, which Android may take away at any moment. */
        private val surface = Any()
        private var usable = false
        @Volatile private var look: Artwork.Look? = null

        // Only touched on the drawing thread from here on.
        private var art: Artwork? = null
        private var motion: ValueAnimator? = null
        private var t = 1f
        /** The phone was locked, so the next look at the home screen starts from the lock screen form. */
        private var armed = false
        private var unlockedAt = 0L
        private var shown = false
        private var width = 0
        private var height = 0
        private var pieces = 0
        private val changed: () -> Unit = { pen.post(::update) }

        private val events = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, i: Intent) {
                if (i.action == Intent.ACTION_SCREEN_OFF) arm()
                else {
                    unlockedAt = SystemClock.elapsedRealtime()
                    if (shown && armed) start("broadcast")
                }
            }
        }

        private var checksLeft = 0

        /**
         * Android announces an unlock by itself. This only catches a phone that is slow to say so, right after the
         * lock screen lights up, and then stops to save battery.
         */
        private val watch = object : Runnable {
            override fun run() {
                if (!shown || !armed) return
                if (!keyguard.isKeyguardLocked) start("check") else if (--checksLeft > 0) pen.postDelayed(this, CHECK_MS)
            }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            registerReceiver(events, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }, null, pen)
            Wallpaper.listeners += changed
            if (!isPreview) Wallpaper.schedule(this@LiveWallpaper)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            synchronized(surface) { usable = true }
            pen.post {
                this.width = width
                this.height = height
                art = null
                update()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            synchronized(surface) { usable = false }
            super.onSurfaceDestroyed(holder)
        }

        /** Android shows the surface once this returns, so the picture has to be there by then. */
        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            val drawn = CountDownLatch(1)
            pen.post { frame(); drawn.countDown() }
            drawn.await(400, TimeUnit.MILLISECONDS)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            val preview = isPreview
            pen.post {
                shown = visible
                if (!visible) return@post
                when {
                    preview -> start("preview", 900)
                    keyguard.isKeyguardLocked -> arm()
                    // Unlocked a moment ago. If it opened into an app instead, coming home later stays still.
                    armed && (unlockedAt == 0L || SystemClock.elapsedRealtime() - unlockedAt < 3000) -> start("shown")
                    else -> { armed = false; if (motion?.isRunning != true) t = 1f }
                }
                frame()
                update()
            }
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            // Sent as the lock screen starts to leave, a moment before the unlock broadcast.
            if (action == "android.wallpaper.keyguardgoingaway") pen.post { if (shown && armed) start("command") }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        private fun arm() {
            motion?.cancel()
            armed = true
            unlockedAt = 0
            t = 0f
            frame()
            pen.removeCallbacks(watch)
            checksLeft = CHECKS
            if (shown) pen.postDelayed(watch, CHECK_MS)
        }

        private fun start(why: String, delay: Long = 0) {
            if (BuildConfig.DEBUG) Log.i("Pace", "started by $why, $checksLeft checks left")
            armed = false
            motion?.cancel()
            t = 0f
            motion = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Wallpaper.MOTION_MS
                startDelay = delay
                // Each piece eases on its own.
                interpolator = LinearInterpolator()
                addUpdateListener { t = it.animatedValue as Float; frame() }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationStart(a: Animator) { pace(true) }
                    override fun onAnimationEnd(a: Animator) { pace(false) }
                })
                start()
            }
        }

        /** Asks for the screen's fastest rate while moving, and lets it rest again afterwards. */
        private fun pace(fast: Boolean) {
            if (BuildConfig.DEBUG) Pace.report(fast)
            if (Build.VERSION.SDK_INT < 30) return
            synchronized(surface) {
                if (!usable) return
                val best = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.supportedModes?.maxOfOrNull { it.refreshRate } ?: return
                runCatching { surfaceHolder.surface.setFrameRate(if (fast) best else 0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
            }
        }

        private fun update() {
            if (width == 0) return
            val store = Store.get(this@LiveWallpaper)
            val count = store.rules.available().size
            val fresh = Wallpaper.look(store, Store.now())
            if (art != null && fresh == look && count == pieces) return
            if (art == null || count != pieces) art = Artwork(width, height, count)
            pieces = count
            look = fresh
            frame()
            if (Build.VERSION.SDK_INT >= 27) Handler(Looper.getMainLooper()).post { runCatching { notifyColorsChanged() } }
        }

        private fun frame() {
            val picture = art ?: return
            val now = look ?: return
            synchronized(surface) {
                if (!usable) return
                val began = System.nanoTime()
                val holder = surfaceHolder
                val c = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: return
                try { picture.draw(c, now, t) } finally { runCatching { holder.unlockCanvasAndPost(c) } }
                if (BuildConfig.DEBUG) Pace.frame(began)
            }
        }

        @TargetApi(27)
        override fun onComputeColors(): WallpaperColors? {
            val now = look ?: return null
            return WallpaperColors(Color.valueOf(if (now.done) now.style.met else now.style.open), Color.valueOf(now.style.hot), null)
        }

        override fun onDestroy() {
            synchronized(surface) { usable = false }
            Wallpaper.listeners -= changed
            runCatching { unregisterReceiver(events) }
            pen.removeCallbacksAndMessages(null)
            pen.post { motion?.cancel() }
            thread.quitSafely()
            super.onDestroy()
        }
    }

    private companion object {
        /** Four times a second for five seconds. */
        const val CHECK_MS = 250L
        const val CHECKS = 20
    }

    /** Test builds only: how evenly the last movement ran. */
    private object Pace {
        private val gaps = mutableListOf<Long>()
        private val work = mutableListOf<Long>()
        private var last = 0L

        fun frame(began: Long) {
            if (last > 0) gaps += (began - last) / 1000
            last = began
            work += (System.nanoTime() - began) / 1000
        }

        fun report(fresh: Boolean) {
            if (!fresh && gaps.isNotEmpty()) {
                val g = gaps.sorted()
                val w = work.sorted()
                Log.i("Pace", "${gaps.size} frames, gap us: median ${g[g.size / 2]} p95 ${g[g.size * 95 / 100]} worst ${g.last()}; draw us: median ${w[w.size / 2]} p95 ${w[w.size * 95 / 100]} worst ${w.last()}")
            }
            gaps.clear(); work.clear(); last = 0
        }
    }
}
