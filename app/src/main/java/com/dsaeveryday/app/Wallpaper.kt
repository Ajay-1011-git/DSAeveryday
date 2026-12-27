package com.dsaeveryday.app

import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.WindowManager
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.concurrent.thread

/** Keeps the lock and home screen artwork in step with progress. */
object Wallpaper {
    private const val JOB = 7
    private val painter = Executors.newSingleThreadExecutor()

    const val MOTION_MS = 1300L

    /** Live wallpapers on screen, told whenever something may have changed. */
    val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    /** What the artwork shows right now, or as it would look with [solved] problems done. */
    fun look(store: Store, now: Long, solved: Int? = null, style: Style = store.style): Artwork.Look {
        val rules = store.rules
        val s = store.state()
        val able = rules.available()
        val count = solved ?: able.count { it.slug in s.solved }
        val done = rules.doneToday(s, now)
        return Artwork.Look(style, count, if (done) 0 else rules.leftToday(s, now).coerceAtMost(able.size - count), done)
    }

    /** True when our live wallpaper is on the home screen. */
    fun live(ctx: Context) = WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName == ctx.packageName

    /** True when the live wallpaper also covers the lock screen, so no separate picture is needed there. */
    private fun liveOnLock(ctx: Context): Boolean {
        val m = WallpaperManager.getInstance(ctx)
        if (android.os.Build.VERSION.SDK_INT >= 34) m.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.let { return it.packageName == ctx.packageName }
        return live(ctx) && m.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0
    }

    /** Repaints only when something changed, off the main thread. Safe to call often. */
    fun refresh(ctx: Context): Future<*>? {
        val app = ctx.applicationContext
        listeners.forEach { it() }
        val store = Store.get(app)
        if (!store.wallpaperOn) return null
        return painter.submit { runCatching { paint(app, store) } }
    }

    private fun paint(ctx: Context, store: Store) {
        if (!store.wallpaperOn || liveOnLock(ctx)) return
        val wallpapers = WallpaperManager.getInstance(ctx)
        // The owner picked another lock screen picture: leave theirs alone and stop.
        if (store.wallpaperId > 0 && wallpapers.getWallpaperId(WallpaperManager.FLAG_LOCK) != store.wallpaperId) return turnOff(ctx)
        val look = look(store, Store.now())
        val pieces = store.rules.available().size
        val key = "$look of $pieces"
        if (store.wallpaperId > 0 && key == store.wallpaperKey) return
        val (w, h) = screenSize(ctx)
        val bitmap = Artwork(w, h, pieces).still(look, 0f)
        store.wallpaperId = wallpapers.setBitmap(bitmap, null, false, WallpaperManager.FLAG_LOCK)
        store.wallpaperKey = key
        bitmap.recycle()
    }

    /** Android's own screen for choosing a live wallpaper; only the owner can confirm it there. */
    fun picker(ctx: Context) = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
        .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(ctx, LiveWallpaper::class.java))

    fun turnOn(ctx: Context): Future<*>? {
        val store = Store.get(ctx)
        store.wallpaperId = 0
        store.wallpaperKey = ""
        store.wallpaperOn = true
        schedule(ctx)
        return refresh(ctx)
    }

    /** Leaves the last picture in place; it just stops changing. */
    fun turnOff(ctx: Context) {
        Store.get(ctx).wallpaperOn = false
        if (!live(ctx)) ctx.getSystemService(JobScheduler::class.java).cancel(JOB)
    }

    fun schedule(ctx: Context) {
        ctx.getSystemService(JobScheduler::class.java).schedule(
            JobInfo.Builder(JOB, ComponentName(ctx, WallpaperJob::class.java)).setPeriodic(30 * 60_000L).setPersisted(true).build()
        )
    }

    /** Called when the screen turns on, so a problem solved on the laptop shows up as you pick up the phone. */
    fun onScreenOn(ctx: Context) {
        val store = Store.get(ctx)
        if (!store.wallpaperOn && listeners.isEmpty()) return
        val now = Store.now()
        if (store.locked() && now - store.wallpaperChecked > 2 * 60) {
            store.wallpaperChecked = now
            thread { Sync.run(ctx); refresh(ctx) }
        } else refresh(ctx)
    }

    fun screenSize(ctx: Context): Pair<Int, Int> {
        val m = ctx.getSystemService(WindowManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 30) m.maximumWindowMetrics.bounds.let { return minOf(it.width(), it.height()) to maxOf(it.width(), it.height()) }
        val p = android.graphics.Point()
        @Suppress("DEPRECATION") m.defaultDisplay.getRealSize(p)
        return minOf(p.x, p.y) to maxOf(p.x, p.y)
    }
}

/** Checks now and then even if the phone isn't picked up, so the picture is right the moment it is. */
class WallpaperJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            val store = Store.get(this)
            if (store.locked()) Sync.run(this)
            Wallpaper.refresh(this)?.get()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
