package com.dsaeveryday.app

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings

/** The phone settings the lock depends on. */
enum class Access {
    /** Lets the lock screen open by itself. Nothing is ever drawn over another app. Android 9 and older don't ask for it. */
    SHOW,
    /** Tells which app is open. */
    SEE;

    fun isOn(ctx: Context): Boolean = when (this) {
        SHOW -> Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(ctx)
        SEE -> {
            val ops = ctx.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    /** The page with the switch. Some phones go straight to ours, others show the list of apps. */
    fun settings(ctx: Context): Intent =
        Intent(if (this == SHOW) Settings.ACTION_MANAGE_OVERLAY_PERMISSION else Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

    companion object {
        /** SHOW comes first: with it, the app can bring people back from the page for the second one. */
        fun missing(ctx: Context) = entries.firstOrNull { !it.isOn(ctx) }
    }
}

/** Follows which app is in front, from the phone's own record of apps opening and closing. */
class Front {
    var pkg: String? = null
        private set
    private var screen: String? = null

    /** Safe to call twice with the same stretch of events. */
    fun opened(pkg: String, screen: String?) { this.pkg = pkg; this.screen = screen }
    fun left(pkg: String, screen: String?) { if (pkg == this.pkg && screen == this.screen) { this.pkg = null; this.screen = null } }
}

/**
 * Covers blocked apps with [LockActivity]. It looks at the front app a few times a second while something is locked,
 * rarely once the day is done, and never while the screen is off. It deliberately isn't an accessibility service:
 * payment apps such as Google Pay refuse to work while one from outside the Play Store is on.
 */
class LockService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val front = Front()
    private var readUntil = 0L
    private var coveredAt = 0L
    private var locked = true
    private var lockedCheckedAt = 0L

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) return handler.removeCallbacksAndMessages(null)
            Wallpaper.onScreenOn(this@LockService)
            tick()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Refused only when Android restarts the service by itself at a bad moment. The next start brings it back.
        if (runCatching { showNotification() }.isFailure) return stopSelf()
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
        listening = true
    }
    private var listening = false

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        lockedCheckedAt = 0
        if (listening) tick()
        return START_STICKY
    }

    private fun tick() {
        handler.removeCallbacksAndMessages(null)
        if (!getSystemService(PowerManager::class.java).isInteractive) return
        val waiting = SetupActivity.waitingFor
        if (waiting != null && waiting.isOn(this)) {
            // Just switched on from the walkthrough: come straight back to it.
            SetupActivity.waitingFor = null
            startActivity(SetupActivity.back(this))
        }
        if (Access.missing(this) != null) return if (SetupActivity.waitingFor != null) again(FAST_MS) else stopSelf()
        val now = SystemClock.elapsedRealtime()
        val store = Store.get(this)
        Friends.poll(this, now)
        Update.poll(this)
        if (lockedCheckedAt == 0L || now - lockedCheckedAt >= SLOW_MS) { locked = store.locked(); lockedCheckedAt = now }
        if (locked) {
            readEvents()
            val pkg = front.pkg
            // Checked here as well as in the picker, so an essential app can never be covered.
            if (pkg == null || pkg !in store.blocked || !Lockable.canLock(this, pkg)) coveredAt = 0
            // The lock screen takes a moment to appear. Asking again too soon would restart it.
            else if (coveredAt == 0L || now - coveredAt > 2_000) {
                locked = store.locked()
                if (locked) { coveredAt = now; startActivity(LockActivity.intent(this, pkg)) }
            }
        }
        again(if (locked || SetupActivity.waitingFor != null) FAST_MS else SLOW_MS)
    }

    private fun again(ms: Long) { handler.postDelayed(::tick, ms) }

    private fun readEvents() {
        val now = System.currentTimeMillis()
        // Starts a little early, because an event can be written down just after the moment it carries.
        // The first look goes further back, to find an app that is already open.
        val from = if (readUntil == 0L || readUntil > now) now - 2 * 60 * 60_000L else readUntil - 2_000
        readUntil = now
        val events = runCatching { getSystemService(UsageStatsManager::class.java).queryEvents(from, now + 1_000) }.getOrNull() ?: return
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) when (e.eventType) {
            OPENED -> front.opened(e.packageName, e.className)
            LEFT -> front.left(e.packageName, e.className)
        }
    }

    private fun showNotification() {
        // The lowest importance: no sound, no icon at the top, just a line at the bottom of the shade.
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "App lock", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) }
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("App lock is on")
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, n)
    }

    override fun onBind(i: Intent?) = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (listening) unregisterReceiver(screen)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "lock"
        private const val ID = 2
        private const val FAST_MS = 350L
        private const val SLOW_MS = 5_000L
        // Called MOVE_TO_FOREGROUND and MOVE_TO_BACKGROUND before Android 10, with the same numbers.
        private const val OPENED = 1
        private const val LEFT = 2

        fun isOn(ctx: Context) = Access.missing(ctx) == null

        /** Safe to call at any time. Does nothing until the phone settings allow it. */
        fun start(ctx: Context) {
            if (isOn(ctx) || SetupActivity.waitingFor != null) runCatching { ctx.startForegroundService(Intent(ctx, LockService::class.java)) }
        }
    }
}
