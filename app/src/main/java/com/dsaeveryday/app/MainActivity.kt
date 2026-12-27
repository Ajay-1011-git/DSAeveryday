package com.dsaeveryday.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var store: Store
    private var checking = false
    private var message: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
    }

    override fun onResume() {
        super.onResume()
        render()
        if (store.locked()) check()
    }

    private fun render() {
        val scroll = (window.decorView.findViewWithTag<ScrollView>("scroll"))?.scrollY ?: 0
        val s = store.state()
        val rules = store.rules
        val now = Store.now()
        val page = column(20)

        // Setup comes first until it is finished.
        val blockerOn = BlockerService.isOn(this)
        val notify = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        when {
            !store.ready -> page.addView(card(
                text("Set up the lock", 24f, bold = true),
                text("Enter your LeetCode username, so the app can see what you solve on your laptop. It never needs your password.", 15f, R.color.muted).top(this, 6),
                button("Add LeetCode username") { askUsername() }.top(this, 16),
            ))
            !blockerOn -> page.addView(card(
                text("Turn on the app lock", 24f, bold = true),
                text("Your apps aren't blocked yet. Find “DSA Everyday app lock” in Accessibility settings and switch it on.\n\nAndroid will warn that it can watch your screen. This app only sees which app is open, not what's in it.", 15f, R.color.muted).top(this, 6),
                button("Open Accessibility settings") { startActivity(BlockerService.settingsIntent()) }.top(this, 16),
                button("The switch is greyed out", primary = false) { explainRestricted() }.top(this, 10),
            ))
            else -> {
                val done = rules.doneToday(s, now)
                val left = rules.leftToday(s, now)
                val card = card(
                    text(if (done) "Unlocked for today" else "Locked", 30f, if (done) R.color.accent else R.color.locked, bold = true),
                    text(when {
                        done -> "Your apps stay open until ${hour(store.dayStartHour)}."
                        rules.passActive(s, now) -> "An emergency pass is running. $left still to solve today."
                        left == 1 -> "Solve 1 problem and your apps open."
                        else -> "Solve $left problems and your apps open."
                    }, 16f, R.color.muted).top(this, 4),
                )
                if (!done) {
                    message?.let { card.addView(text(it, 15f).top(this, 12)) }
                    card.addView(button(if (checking) "Checking LeetCode…" else "Check LeetCode now") { check() }
                        .apply { isEnabled = !checking }.top(this, 16))
                }
                page.addView(card)
            }
        }

        rules.nextProblem(s)?.let { p ->
            page.addView(card(
                text(if (rules.doneToday(s, now)) "Next problem" else "Today's problem", 14f, R.color.muted),
                text(p.title, 21f, bold = true).top(this, 2),
                text("${p.difficulty}, ${p.category}", 14f, R.color.muted).top(this, 2),
                button("Open on LeetCode", primary = false) { openProblem(p.slug) }.top(this, 14),
            ).top(this, 14))
        }

        val total = store.problems.size
        val solved = store.problems.count { it.slug in s.solved }
        val progress = card(
            text("$solved of $total solved", 21f, bold = true),
            ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                progressDrawable = getDrawable(R.drawable.progress)
                max = total
                progress = solved
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(10)).apply { topMargin = dp(12); bottomMargin = dp(12) }
            },
            text("${total - solved} still pending." + (rules.finishDay(s, now)?.let { " At ${store.goal} a day you finish on ${it.pretty()}." } ?: "")),
        )
        rules.streak(s, now).let { n ->
            if (n > 0) progress.addView(text("$n ${if (n == 1) "day" else "days"} solved without missing two in a row.", 15f, R.color.muted).top(this, 6))
        }
        progress.addView(button("See all problems", primary = false) { startActivity(Intent(this, ProblemsActivity::class.java)) }.top(this, 14))
        val widgets = AppWidgetManager.getInstance(this)
        val widget = ComponentName(this, ProgressWidget::class.java)
        if (store.ready && widgets.isRequestPinAppWidgetSupported && widgets.getAppWidgetIds(widget).isEmpty())
            progress.addView(button("Add home screen widget", primary = false) { widgets.requestPinAppWidget(widget, null, null) }.top(this, 10))
        page.addView(progress.top(this, 14))

        if (store.ready) page.addView(card(
            row("Blocked apps", store.blocked.size.let { if (it == 0) "None chosen yet" else if (it == 1) "1 app" else "$it apps" }) {
                startActivity(Intent(this, AppsActivity::class.java))
            },
            row("Problems per day", "${store.goal}") { pickGoal() },
            row("Apps lock again at", hour(store.dayStartHour)) { pickDayStart() },
            row("Daily reminder", if (notify) clock(store.reminder) else "Off. Tap to allow notifications") {
                if (notify) pickReminder() else askNotifications()
            },
            row("LeetCode username", store.username) { if (store.mayRelax()) askUsername() else cantRelax() },
            Switch(this).apply {
                text = "I have LeetCode Premium"
                textSize = 16f
                setTextColor(getColor(R.color.ink))
                minHeight = dp(56)
                isChecked = store.hasPremium
                setOnCheckedChangeListener { _, on -> store.hasPremium = on; ProgressWidget.refresh(this@MainActivity); render() }
            },
        ).top(this, 14))

        setInsetContent(ScrollView(this).apply {
            tag = "scroll"
            addView(page)
            post { scrollTo(0, scroll) }
        })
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
        val input = EditText(this).apply {
            hint = "e.g. the name in leetcode.com/u/name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(store.username)
        }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        val dialog = AlertDialog.Builder(this).setTitle("LeetCode username").setView(box)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.show()
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        // Set here rather than in the builder so the dialog stays open when the name is wrong.
        save.setOnClickListener {
            val name = input.text.toString().trim().trimEnd('/').substringAfterLast('/')
            if (name.isEmpty()) { input.error = "Enter your username"; return@setOnClickListener }
            save.isEnabled = false
            thread {
                val r = LeetCode.fetch(name)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    save.isEnabled = true
                    when (r) {
                        Fetched.NoSuchUser -> input.error = "LeetCode has no user with this name"
                        Fetched.Failed -> input.error = "Couldn't reach LeetCode. Try again."
                        is Fetched.Ok -> { dialog.dismiss(); saveUsername(name) }
                    }
                }
            }
        }
    }

    private fun saveUsername(name: String) {
        val firstTime = !store.ready
        store.username = name
        store.update { it.copy(lastProcessed = 0) }
        if (firstTime) {
            store.blocked = AppsActivity.SOCIAL.filter { packageManager.getLaunchIntentForPackage(it) != null }.toSet()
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

    private fun explainRestricted() {
        AlertDialog.Builder(this)
            .setTitle("Allow restricted settings")
            .setMessage("Android limits apps that didn't come from the Play Store.\n\n1. Try to switch it on once in Accessibility settings.\n2. Come back and tap App info below.\n3. Tap ⋮ at the top right, then Allow restricted settings.\n4. Switch it on in Accessibility settings.")
            .setPositiveButton("App info") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun pickGoal() {
        AlertDialog.Builder(this).setTitle("Problems per day")
            .setSingleChoiceItems(arrayOf("1", "2", "3"), store.goal - 1) { d, i ->
                d.dismiss()
                if (i + 1 < store.goal && !store.mayRelax()) cantRelax()
                else { store.goal = i + 1; changed() }
            }.show()
    }

    private fun pickDayStart() {
        // Moving the hour can end today's lock early, so it always needs today done.
        if (!store.mayRelax()) return cantRelax()
        val hours = (4..10).toList()
        AlertDialog.Builder(this).setTitle("Apps lock again at")
            .setSingleChoiceItems(hours.map { hour(it) }.toTypedArray(), hours.indexOf(store.dayStartHour)) { d, i ->
                d.dismiss()
                store.dayStartHour = hours[i]
                changed()
            }.show()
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

    private fun hour(h: Int) = clock(h * 60)
    private fun clock(m: Int) = "%d:%02d %s".format((m / 60 + 11) % 12 + 1, m % 60, if (m < 720) "am" else "pm")
}
