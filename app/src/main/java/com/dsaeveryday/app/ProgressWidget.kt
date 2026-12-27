package com.dsaeveryday.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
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

    /** Resized: draw it again at the new size. */
    override fun onAppWidgetOptionsChanged(ctx: Context, manager: AppWidgetManager, id: Int, options: Bundle) = show(ctx, manager, id)

    companion object {
        /** Updates everything outside the app: the wallpaper and every widget. */
        fun refresh(ctx: Context) {
            Wallpaper.refresh(ctx)
            val manager = AppWidgetManager.getInstance(ctx)
            manager.getAppWidgetIds(ComponentName(ctx, ProgressWidget::class.java)).forEach { show(ctx, manager, it) }
        }

        private fun show(ctx: Context, manager: AppWidgetManager, id: Int) {
            val o = manager.getAppWidgetOptions(id)
            val unit = ctx.resources.displayMetrics.density
            // Upright phones report the narrow width and the tall height.
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 340
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 170
            val store = Store.get(ctx)
            val words = words(store)
            val card = WidgetCard(ctx, (w.coerceIn(100, 600) * unit).toInt(), (h.coerceIn(80, 600) * unit).toInt())
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setImageViewBitmap(R.id.widget_card, card.draw(Wallpaper.look(store, Store.now()), store.rules.available().size, words))
            v.setContentDescription(R.id.widget_card, "${words.big} ${words.label}. ${words.problem}. ${words.count}")
            v.setOnClickPendingIntent(R.id.widget_card, PendingIntent.getActivity(
                ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(id, v)
        }

        private fun words(store: Store): WidgetCard.Words {
            val s = store.state()
            val now = Store.now()
            val rules = store.rules
            val total = store.problems.size
            val left = store.problems.count { it.slug !in s.solved }
            val next = rules.nextProblem(s)?.title ?: "Repeat any problem"
            val count = "$left of $total left"
            return when {
                !store.ready -> WidgetCard.Words("Hello", "Tap to set up", "", count)
                rules.doneToday(s, now) -> WidgetCard.Words("Done", "for today", "Next: $next", count)
                rules.breakToday(s, now) != null -> WidgetCard.Words("Off", "until ${rules.breakToday(s, now)!!.to.plusDays(1).short()}", "Next: $next", count)
                else -> WidgetCard.Words("${rules.leftToday(s, now)}", "to solve today", next, count)
            }
        }
    }
}
