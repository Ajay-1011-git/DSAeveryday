package com.dsaeveryday.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlin.concurrent.thread

class ProgressWidget : AppWidgetProvider() {
    /** Runs about every 30 minutes, so the widget notices problems solved on the laptop. */
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(ctx)
        if (!Store.get(ctx).locked()) return
        val pending = goAsync()
        thread { try { Sync.run(ctx) } finally { pending.finish() } }
    }

    companion object {
        fun refresh(ctx: Context) {
            val store = Store.get(ctx)
            val s = store.state()
            val now = Store.now()
            val rules = store.rules
            val total = store.problems.size
            val solved = store.problems.count { it.slug in s.solved }
            val done = rules.doneToday(s, now)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setTextViewText(R.id.widget_status, when {
                !store.ready -> "Tap to set up"
                done -> "Unlocked for today"
                else -> "Locked: ${rules.leftToday(s, now)} to solve"
            })
            v.setTextColor(R.id.widget_status, ctx.getColor(if (done || !store.ready) R.color.accent else R.color.locked))
            v.setTextViewText(R.id.widget_problem, rules.nextProblem(s)?.let { (if (done) "Next: " else "") + it.title } ?: "Repeat any problem")
            v.setProgressBar(R.id.widget_bar, total, solved, false)
            v.setTextViewText(R.id.widget_count, "$solved of $total solved, ${total - solved} left")
            v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(
                ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            AppWidgetManager.getInstance(ctx).updateAppWidget(ComponentName(ctx, ProgressWidget::class.java), v)
        }
    }
}
