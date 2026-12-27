package com.dsaeveryday.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.concurrent.thread

/**
 * Choose which apps stay locked until today's goal is met. Social media is suggested here;
 * a second page, opened with [ADD], lists every other app on the phone.
 */
class AppsActivity : Activity() {
    private lateinit var store: Store
    private lateinit var body: LinearLayout
    private var entries: List<AppEntry>? = null
    private var shown: Set<String>? = null
    private val adding get() = intent.getBooleanExtra(ADD, false)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        if (!adding) beginChanges(store)
        val page = column()
        page.addView(titleBar(if (adding) "Add an app" else "Blocked apps"))
        page.addView(text(
            if (adding) "Tick whatever pulls you away from solving. Once you go back to the main screen, you can only untick it after meeting today's goal."
            else "Ticked apps stay locked each day until you've met your daily goal.", 15f, R.color.ash,
        ).top(16))
        body = column()
        page.addView(body)
        body.addView(text("Finding your apps…", 15f, R.color.ash).top(24))
        page.onInsets { l, t, r, bottom -> setPadding(l + dp(16), t + dp(12), r + dp(16), bottom + dp(24)) }
        setContentView(scrolling(page))
        // A phone can have hundreds of apps, and their icons are slow to load.
        thread {
            val found = findApps()
            runOnUiThread { if (!isDestroyed) { entries = found; fill(found) } }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from the second page with other apps ticked.
        if (!adding && shown != store.blocked) entries?.let(::fill)
    }

    private fun fill(all: List<AppEntry>) {
        val blocked = store.blocked
        shown = blocked
        body.removeAllViews()
        if (adding) return fillAdding(all, blocked)
        val social = all.filter { it.social }.sortedBy { it.pkg !in blocked && it.pkg !in Lockable.DEFAULT }
        val added = all.filter { !it.social && it.pkg in blocked }
        if (social.isNotEmpty()) section("Social media", social, blocked)
        if (added.isNotEmpty()) section("Added by you", added, blocked)
        if (social.isEmpty() && added.isEmpty()) body.addView(text("No social media apps found on this phone.", 16f).top(24))
        body.addView(button("Add another app", primary = false) {
            startActivity(adding(this))
        }.top(20))
        body.addView(text("Calls, messages, maps, payments and other essentials always work.", 14f, R.color.ash).top(16))
    }

    private fun fillAdding(all: List<AppEntry>, blocked: Set<String>) {
        val search = input("Search apps")
        body.addView(search.top(16))
        val (open, essential) = all.filter { !it.social }.partition { it.lockable }
        val groups = listOfNotNull(
            open.takeIf { it.isNotEmpty() }?.let { section(null, it, blocked) },
            essential.takeIf { it.isNotEmpty() }?.let { section("Always open", it, blocked, "You need these to get through the day, so they can't be locked.") },
        )
        val none = text("No app matches that search.", 15f, R.color.ash).apply { visibility = View.GONE }
        body.addView(none.top(24))
        search.onType { q ->
            groups.forEach { (view, rows) ->
                rows.forEach { (row, name) -> row.show(q in name) }
                view.show(rows.any { (_, name) -> q in name })
            }
            none.show(groups.none { it.first.visibility == View.VISIBLE })
        }
    }

    /** Adds a titled card and returns it with its rows, so they can be searched. */
    private fun section(title: String?, apps: List<AppEntry>, blocked: Set<String>, note: String? = null): Pair<View, List<Pair<View, String>>> {
        val card = card().apply { setPadding(dp(16), dp(6), dp(6), dp(6)) }
        val rows = apps.map { app -> appRow(app, app.pkg in blocked) { if (!adding) shown = store.blocked }.also { card.addView(it) } to app.name.lowercase() }
        val group = column().apply {
            if (title != null) addView(text(title, 18f, face = Face.MEDIUM).apply { setPadding(dp(4), 0, dp(4), 0) })
            if (note != null) addView(text(note, 14f, R.color.ash).apply { setPadding(dp(4), 0, dp(4), 0) }.top(4))
            addView(card.top(if (title == null) 0 else 10))
        }
        body.addView(group.top(if (title == null) 16 else 28))
        return group to rows
    }

    companion object {
        private const val ADD = "add"
        /** What was blocked when this visit began, shared by every page that changes it. */
        private var blockedBefore: Set<String>? = null

        fun beginChanges(store: Store) { blockedBefore = store.blocked }

        /** Apps added during this visit can be removed again, in case of a wrong tap. */
        fun mayRemove(store: Store, pkg: String) = store.mayRelax() || pkg !in (blockedBefore ?: store.blocked)

        fun adding(ctx: Context) = Intent(ctx, AppsActivity::class.java).putExtra(ADD, true)
    }
}

class AppEntry(val pkg: String, val name: String, val icon: Drawable, val social: Boolean, val lockable: Boolean)

/** Every app that can be opened. Slow, because of the icons: call it off the main thread. */
fun Context.findApps(): List<AppEntry> =
    packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo }.distinctBy { it.packageName }.filter { it.packageName != packageName }
        .map {
            val lockable = Lockable.canLock(this, it.packageName)
            AppEntry(it.packageName, it.applicationInfo.loadLabel(packageManager).toString(), it.loadIcon(packageManager),
                lockable && Lockable.suggested(this, it.packageName), lockable)
        }.sortedBy { it.name.lowercase() }

fun Activity.appRow(app: AppEntry, on: Boolean, changed: () -> Unit) = line(
    ImageView(this).apply {
        setImageDrawable(app.icon)
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        if (!app.lockable) alpha = 0.5f
    },
    text(app.name, color = if (app.lockable) R.color.white else R.color.ash).apply {
        setPadding(dp(14), dp(8), dp(8), dp(8))
        layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        if (app.lockable) importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    },
).apply {
    minimumHeight = dp(60)
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    if (!app.lockable) return@apply
    val store = Store.get(context)
    val box = keyCheck("Block ${app.name}", on)
    box.setOnClickListener {
        if (box.isChecked) store.blocked += app.pkg
        else if (AppsActivity.mayRemove(store, app.pkg)) store.blocked -= app.pkg
        else { box.isChecked = true; cantRelax() }
        changed()
    }
    addView(box)
    setOnClickListener { box.performClick() }
}
