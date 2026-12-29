package com.dsaeveryday.app

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.concurrent.thread

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Fonts.load(this)
        // An app chosen in an older version, or before an update, may count as essential now.
        val store = Store.get(this)
        val allowed = store.blocked.filter { Lockable.canLock(this, it) }.toSet()
        if (allowed != store.blocked) store.blocked = allowed
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(Reminder.CHANNEL, "Daily reminder", NotificationManager.IMPORTANCE_HIGH)
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(Friends.CHANNEL, "Partner", NotificationManager.IMPORTANCE_HIGH)
        )
        if (store.endFreeCare()) Friends.tellFreeCareEnded(this)
        Reminder.schedule(this)
        LockService.start(this)
    }
}

object Reminder {
    const val CHANNEL = "reminder"
    /** Later than this and you'd be tired again, which is the problem being solved. */
    const val LATEST = 21 * 60

    fun schedule(ctx: Context) {
        val m = Store.get(ctx).reminder
        val now = ZonedDateTime.now()
        var at = now.with(LocalTime.of(m / 60, m % 60))
        if (!at.isAfter(now)) at = at.plusDays(1)
        val pi = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, ReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val time = at.toInstant().toEpochMilli()
        // Without the exact permission Android may deliver it up to an hour late.
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
    }
}

/** Fires once a day. Stays quiet if today is already done. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Reminder.schedule(ctx)
        val store = Store.get(ctx)
        if (!store.ready || store.onBreak()) return
        val pending = goAsync()
        thread {
            try {
                if (Sync.run(ctx) != null) notify(ctx, store)
            } finally {
                pending.finish()
            }
        }
    }

    private fun notify(ctx: Context, store: Store) {
        val s = store.state()
        val rules = store.rules
        val left = store.problems.count { it.slug !in s.solved }
        val today = rules.leftToday(s, Store.now())
        val next = rules.nextProblem(s)
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = android.app.Notification.Builder(ctx, Reminder.CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.sun))
            .setContentTitle(next?.let { "Today: ${it.title}" } ?: "Repeat one problem today")
            .setContentText("Solve $today to open your apps. $left of ${store.problems.size} still pending.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(1, n)
    }
}

class BootReceiver : BroadcastReceiver() {
    // App.onCreate has already set the alarm by the time this runs.
    override fun onReceive(ctx: Context, intent: Intent) {
        ProgressWidget.refresh(ctx)
        LockService.start(ctx)
        val store = Store.get(ctx)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && store.updating) {
            store.updating = false
            // Back to where the person was before the update. Phones that don't allow it just stay on the home screen.
            runCatching { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        // Up to version 2.0 the lock was an accessibility service, which has to be replaced by hand.
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && Store.get(ctx).ready && !LockService.isOn(ctx)) askForLock(ctx)
    }

    private fun askForLock(ctx: Context) {
        val open = PendingIntent.getActivity(ctx, 3, SetupActivity.lock(ctx), PendingIntent.FLAG_IMMUTABLE)
        val n = android.app.Notification.Builder(ctx, Reminder.CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(ctx.getColor(R.color.sun))
            .setContentTitle("Turn the app lock back on")
            .setContentText("It no longer needs accessibility access.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(3, n)
    }
}
