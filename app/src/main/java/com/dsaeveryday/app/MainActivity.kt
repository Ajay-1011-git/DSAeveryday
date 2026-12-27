package com.dsaeveryday.app

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var page: LinearLayout
    private val art = HeroArt()
    private var insetTop = 0
    private var insetBottom = 0
    private var checking = false
    private var message: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        if (store.ready && !store.locked()) art.mix = 1f
        page = column()
        page.onInsets { _, t, _, bottom ->
            if (t != insetTop || bottom != insetBottom) { insetTop = t; insetBottom = bottom; post(::render) }
        }
        setContentView(scrolling(page))
    }

    override fun onResume() {
        super.onResume()
        render()
        if (store.locked()) check()
    }

    private fun render() {
        val s = store.state()
        val rules = store.rules
        val now = Store.now()
        page.removeAllViews()
        page.addView(hero(s, rules, now))
        val body = column().apply { setPadding(dp(16), dp(8), dp(16), insetBottom + dp(24)) }
        page.addView(body)

        rules.nextProblem(s)?.let { p ->
            body.addView(card(
                text(if (rules.doneToday(s, now)) "Next problem" else "Today's problem", 14f, R.color.ash),
                text(p.title, 24f, face = Face.MEDIUM).top(4),
                badges(p).top(12),
                button("Open on LeetCode", primary = false) { openProblem(p.slug) }.top(20),
            ).apply {
                if (rules.canSkip(s)) addView(button("Skip for now", primary = false) { store.update(rules::skip); changed() }.top(8))
                val waiting = rules.skipped(s).size
                if (waiting > 0) {
                    addView(text("$waiting skipped. ${if (waiting == 1) "It comes" else "They come"} back after the rest of the list.", 14f, R.color.ash).top(16))
                    addView(button("Bring back skipped", primary = false) { store.update { it.copy(skipped = emptyList()) }; changed() }.top(10))
                }
            })
        }
        body.addView(progress(s, rules, now).top(12))
        if (store.ready) {
            body.addView(week(s, rules, now).top(12))
            body.addView(settings().top(12))
        }
    }

    private fun hero(s: State, rules: Rules, now: Long): View {
        val streak = rules.streak(s, now)
        val box = column().apply {
            background = art
            setPadding(dp(16), insetTop + dp(12), dp(16), dp(24))
            addView(navBar(if (streak > 0) "$streak-day streak" else null))
        }
        fun headline(big: String, small: String, size: Float = 40f) {
            box.addView(text(big, size).top(if (size > 50f) 150 else 120))
            box.addView(text(small, 16f, R.color.ash).top(8))
        }
        val done = rules.doneToday(s, now)
        val left = rules.leftToday(s, now)
        when {
            !store.ready -> {
                headline("Set up\nthe lock", "Enter your LeetCode username, so the app can see what you solve on your laptop. It never needs your password.")
                box.addView(button("Add LeetCode username") { askUsername() }.top(24))
            }
            !BlockerService.isOn(this) -> {
                headline("Turn on\nthe app lock", "Your apps aren't blocked yet. Find “DSA Everyday app lock” in Accessibility settings and switch it on.\n\nAndroid will warn that it can watch your screen. This app only sees which app is open, not what's in it.")
                box.addView(button("Open Accessibility settings") { startActivity(BlockerService.settingsIntent()) }.top(24))
                box.addView(button("The switch is greyed out", primary = false) { explainRestricted() }.top(8))
            }
            store.blocked.isEmpty() -> {
                headline("Nothing\nis locked", "Choose the social media apps to keep locked until you've solved today's problem.")
                box.addView(button("Choose apps") { startActivity(Intent(this, AppsActivity::class.java)) }.top(24))
            }
            done -> headline("Unlocked", "Your apps stay open until ${clock(store.dayStartHour * 60)}.", 56f)
            else -> {
                if (rules.passActive(s, now)) {
                    val end = Instant.ofEpochSecond(s.passUntil).atZone(ZoneId.systemDefault())
                    headline("On a pass", "Your apps lock again at ${clock(end.hour * 60 + end.minute)}. $left still to solve today.", 56f)
                } else headline("Locked", if (left == 1) "Solve 1 problem and your apps open." else "Solve $left problems and your apps open.", 56f)
                message?.let { box.addView(text(it, 15f).top(16)) }
                box.addView(button(if (checking) "Checking LeetCode…" else "Check LeetCode now") { check() }.apply { isEnabled = !checking }.top(24))
            }
        }
        if (store.ready && store.blocked.isNotEmpty()) {
            val apps = store.blocked.size
            val passes = rules.passesLeft(s, now)
            box.addView(meta("$apps social app${if (apps == 1) "" else "s"}", "$passes pass${if (passes == 1) "" else "es"} left").top(16))
        }
        art.animateTo(if (store.ready && done) 1f else 0f)
        return box
    }

    private fun progress(s: State, rules: Rules, now: Long): View {
        val total = store.problems.size
        val solved = store.problems.count { it.slug in s.solved }
        val card = card(
            line(
                text("$solved", 40f),
                text("of $total solved", 16f, R.color.ash).apply { setPadding(dp(10), dp(12), 0, 0) },
            ),
            KeyGrid(this, KeyGrid.keys(store, s), 15).apply { contentDescription = "$solved of $total problems solved" }.top(16),
            text(when {
                solved == total -> "Every key is lit. Repeat problems to stay sharp."
                rules.nextProblem(s) == null -> "The ${total - solved} left need LeetCode Premium. Until then, repeats keep your apps unlocking."
                else -> "One key per problem. The coral one is next."
            }, 14f, R.color.ash).top(14),
            meta(*listOfNotNull("${total - solved} pending", rules.finishDay(s, now)?.let { "finish ${it.pretty()}" }).toTypedArray()).top(8),
            button("See all problems", primary = false) { startActivity(Intent(this, ProblemsActivity::class.java)) }.top(20),
        )
        val widgets = AppWidgetManager.getInstance(this)
        val widget = ComponentName(this, ProgressWidget::class.java)
        if (store.ready && widgets.isRequestPinAppWidgetSupported && widgets.getAppWidgetIds(widget).isEmpty())
            card.addView(button("Add home screen widget", primary = false) { widgets.requestPinAppWidget(widget, null, null) }.top(8))
        return card
    }

    /** The last seven days as keys: lit when that day was solved. */
    private fun week(s: State, rules: Rules, now: Long): View {
        val today = rules.day(now)
        val keys = line()
        for (back in 6 downTo 0) {
            val d = today.minusDays(back.toLong())
            val done = d in s.doneDays
            val color = if (done) R.color.iron else if (back == 0) R.color.white else R.color.ash
            keys.addView(text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), 15f, color, Face.MEDIUM).apply {
                gravity = Gravity.CENTER
                background = if (done) KeyDrawable(context, getColor(R.color.mist), 8f, ring = 0)
                else KeyDrawable(context, getColor(R.color.obsidian), 8f, ring = if (back == 0) 0x99FFFFFF.toInt() else 0x26FFFFFF)
                contentDescription = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + if (done) ", solved" else ", not solved"
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { if (back > 0) marginEnd = dp(6) }
            })
        }
        return card(
            text("Last 7 days", 18f, face = Face.MEDIUM),
            keys.top(14),
            text("Missing one day is fine. Just never miss two in a row.", 14f, R.color.ash).top(14),
        )
    }

    private fun settings(): View {
        val notify = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val apps = store.blocked.size
        val premium = keyCheck("I have LeetCode Premium", store.hasPremium)
        premium.setOnClickListener { store.hasPremium = premium.isChecked; changed() }
        val rows = listOf(
            row("Blocked apps", if (apps == 0) "none yet" else "$apps") { startActivity(Intent(this, AppsActivity::class.java)) },
            row("Problems per day", "${store.goal}") { pickGoal() },
            row("Apps lock again at", clock(store.dayStartHour * 60)) { pickDayStart() },
            row("Daily reminder", if (notify) clock(store.reminder) else "off") { if (notify) pickReminder() else askNotifications() },
            row("LeetCode username", store.username) { if (store.mayRelax()) askUsername() else cantRelax() },
            line(
                text("I have LeetCode Premium").apply {
                    setPadding(0, dp(12), 0, dp(12))
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                premium.apply { translationX = dp(12).toFloat() },
            ).apply { minimumHeight = dp(56); setOnClickListener { premium.performClick() } },
        )
        return card().apply {
            setPadding(dp(20), dp(8), dp(20), dp(8))
            rows.forEachIndexed { i, r ->
                if (i > 0) addView(divider())
                addView(r, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        }
    }

    private fun check() {
        if (checking) return
        checking = true
        render()
        thread {
            val m = Sync.run(this)
            runOnUiThread { checking = false; message = m; if (!isDestroyed) render() }
        }
    }

    private fun askUsername() {
        panel("LeetCode username", "It's the last part of your profile link: leetcode.com/u/name") { dialog ->
            val input = input("Username").apply { setText(store.username) }
            val error = text("", 14f, R.color.white).apply {
                visibility = View.GONE
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            fun fail(why: String) { error.text = why; error.visibility = View.VISIBLE }
            lateinit var save: android.widget.Button
            save = button("Save") {
                val name = input.text.toString().trim().trimEnd('/').substringAfterLast('/')
                if (name.isEmpty()) return@button fail("Enter your username.")
                save.isEnabled = false
                save.text = "Checking…"
                thread {
                    val r = LeetCode.fetch(name)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        save.isEnabled = true
                        save.text = "Save"
                        when (r) {
                            Fetched.NoSuchUser -> fail("LeetCode has no user called $name.")
                            Fetched.Failed -> fail("Couldn't reach LeetCode. Check your internet and try again.")
                            is Fetched.Ok -> { dialog.dismiss(); saveUsername(name) }
                        }
                    }
                }
            }
            addView(input.top(18))
            addView(error.top(10))
            addView(save.top(14))
            addView(button("Cancel", primary = false) { dialog.dismiss() }.top(8))
            input.requestFocus()
        }
    }

    private fun saveUsername(name: String) {
        val firstTime = !store.ready
        store.username = name
        store.update { it.copy(lastProcessed = 0) }
        if (firstTime) {
            store.blocked = SocialApps.DEFAULT.filter { packageManager.getLaunchIntentForPackage(it) != null }.toSet()
            askNotifications()
        }
        check()
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        if (store.askedNotifications && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        else requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        store.askedNotifications = true
    }

    private fun explainRestricted(): Dialog =
        panel("Allow restricted settings", "Android limits apps that didn't come from the Play Store.\n\n1. Try to switch it on once in Accessibility settings.\n2. Come back and tap Open App info below.\n3. Tap ⋮ at the top right, then Allow restricted settings.\n4. Switch it on in Accessibility settings.") { dialog ->
            addView(button("Open App info") {
                dialog.dismiss()
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }.top(20))
            addView(button("Close", primary = false) { dialog.dismiss() }.top(8))
        }

    private fun pickGoal() {
        choose("Problems per day", "Start with 1. Go up once it feels easy.", listOf("1", "2", "3"), store.goal - 1) { i ->
            if (i + 1 < store.goal && !store.mayRelax()) cantRelax()
            else { store.goal = i + 1; changed() }
        }
    }

    private fun pickDayStart() {
        // Moving the hour can end today's lock early, so it always needs today done.
        if (!store.mayRelax()) return cantRelax()
        val hours = (4..9).toList()
        choose("Apps lock again at", null, hours.map { clock(it * 60) }, hours.indexOf(store.dayStartHour)) { i ->
            store.dayStartHour = hours[i]
            changed()
        }
    }

    private fun pickReminder() {
        TimePickerDialog(this, { _, h, m ->
            val t = h * 60 + m
            if (t > Reminder.LATEST || t < store.dayStartHour * 60)
                Toast.makeText(this, "Pick a time before 9 pm, while you still have energy.", Toast.LENGTH_LONG).show()
            else { store.reminder = t; Reminder.schedule(this); render() }
        }, store.reminder / 60, store.reminder % 60, false).show()
    }

    private fun changed() { ProgressWidget.refresh(this); render() }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) = render()
}
