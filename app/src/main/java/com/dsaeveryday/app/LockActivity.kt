package com.dsaeveryday.app

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

/** Shown on top of a blocked app. Checks LeetCode by itself and opens the app if today is done. */
class LockActivity : Activity() {
    private lateinit var headline: TextView
    private lateinit var subline: TextView
    private lateinit var status: TextView
    /** Everything that stops making sense the moment it unlocks. */
    private lateinit var whileLocked: LinearLayout
    private lateinit var checkButton: Button
    private var art: HeroArt? = null
    private var target = ""
    private var checking = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        show(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        show(i)
    }

    private fun show(i: Intent) {
        target = i.getStringExtra(TARGET) ?: ""
        val store = Store.get(this)
        val s = store.state()
        val rules = store.rules
        val now = Store.now()
        val left = rules.leftToday(s, now)
        val page = column().apply { gravity = Gravity.BOTTOM }
        icon()?.let { page.addView(it) }
        headline = text("${appName()} is locked", 40f)
        page.addView(headline.top(20))
        subline = text(if (rules.goalFor(s, rules.day(now)) > store.goal) "Solve $left to unlock it for today. One of today's is for your trip." else if (left == 1) "Solve 1 problem to unlock it for today." else "Solve $left problems to unlock it for today.", 16f, R.color.mist)
        subline.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        page.addView(subline.top(8))
        whileLocked = column()
        page.addView(whileLocked)
        whileLocked.addView(problemWindow(store).top(24))

        status = text("", 15f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        whileLocked.addView(status.top(20))
        checkButton = button("I solved it, check again") { check() }
        whileLocked.addView(checkButton.top(12))

        val passes = rules.passesLeft(s, now)
        if (passes > 0) whileLocked.addView(button("Emergency pass for ${Rules.PASS_MINUTES} minutes", primary = false) {
            store.update { rules.usePass(it, Store.now()) }
            openTarget()
        }.top(8))
        whileLocked.addView(button("Close", primary = false) { goHome() }.top(8))
        whileLocked.addView(meta(if (passes == 0) "no passes left this week" else "$passes pass${if (passes == 1) "" else "es"} left this week").apply { gravity = Gravity.CENTER; setTextColor(getColor(R.color.mist)) }.top(16))

        // Quiet, so it isn't a tempting way out, but there on the day it's needed.
        whileLocked.addView(text("Need a few days off?", 14f, R.color.mist).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            paint.isUnderlineText = true
            setOnClickListener { startActivity(Intent(context, BreakActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)); finish() }
        }.top(4))

        page.onInsets { l, t, r, b ->
            setPadding(l + dp(16), t + dp(64), r + dp(16), b + dp(16))
            art = HeroArt(Wallpaper.look(store, now), rules.available().size, t + dp(8)).also { it.above(headline, dp(16)) }
            background = art
        }
        setContentView(scrolling(page))
        check()
        UpdateActivity.offer(this)
    }

    /** Laid out like a command window with today's problem as the selected line. */
    private fun problemWindow(store: Store): LinearLayout = card().apply {
        val s = store.state()
        val rules = store.rules
        val p = rules.nextProblem(s)
        val total = store.problems.size
        val solved = store.problems.count { it.slug in s.solved }
        setPadding(dp(8), dp(8), dp(8), dp(8))
        addView(line(
            text("Today", 14f, R.color.ash).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) },
            text("$solved/$total solved", 12f, R.color.ash, Face.MONO),
        ).apply { setPadding(dp(12), dp(6), dp(12), dp(12)) })
        addView(line(
            column().apply {
                addView(text(p?.title ?: "Repeat any problem on your list", 20f, R.color.canvas, Face.MEDIUM))
                if (p != null) addView(text("${p.difficulty}, ${p.category}", 14f, R.color.canvas).top(2))
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            },
        ).apply {
            if (p != null) addView(text("#${p.id}", 12f, R.color.canvas, Face.MONO))
            background = KeyDrawable(context, store.style.hot, 10f, ring = 0)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        })
        val note = if (p == null) "Repeats count now that you've solved everything available" else "${total - solved} problem${if (total - solved == 1) "" else "s"} still pending"
        addView(line(
            text(note, 14f, R.color.ash).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) },
        ).apply {
            setPadding(dp(12), dp(8), dp(4), dp(4))
            minimumHeight = dp(56)
            if (rules.canSkip(s)) addView(button("Skip", primary = false) {
                store.update(rules::skip)
                ProgressWidget.refresh(context)
                whileLocked.removeViewAt(0)
                whileLocked.addView(problemWindow(store).top(24), 0)
            }.apply {
                contentDescription = "Skip this problem for now"
                minHeight = dp(48); minimumHeight = dp(48)
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            })
        })
    }

    private fun check() {
        if (checking) return
        checking = true
        checkButton.isEnabled = false
        status.text = "Checking LeetCode…"
        thread {
            val message = Sync.run(this)
            runOnUiThread {
                checking = false
                if (isDestroyed) return@runOnUiThread
                checkButton.isEnabled = true
                if (message != null) status.text = message else celebrate()
            }
        }
    }

    /** The background turns green for a moment before the app opens. */
    private fun celebrate() {
        headline.text = "Unlocked"
        subline.text = if (Store.get(this).onBreak()) "Your apps are open. Nothing to solve today." else "Solved. Your apps are open for today."
        // Invisible, not gone, so the headline stays put. Nothing left to tap, so no pass is wasted.
        whileLocked.visibility = View.INVISIBLE
        art?.animateTo(1f, 500)
        val animated = ValueAnimator.areAnimatorsEnabled()
        headline.postDelayed({
            if (isDestroyed || isFinishing) return@postDelayed
            if (hasWindowFocus()) openTarget() else finish()
        }, if (animated) 900 else 0)
    }

    private fun openTarget() {
        packageManager.getLaunchIntentForPackage(target)?.let { startActivity(it) }
        finish()
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    /** Back must not land on the blocked app underneath. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goHome()

    private fun appName() = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(target, 0)).toString()
    } catch (e: Exception) { "This app" }

    private fun icon() = try {
        ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(target))
            background = KeyDrawable(context, getColor(R.color.obsidian), 36f)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
        }
    } catch (e: Exception) { null }

    companion object {
        private const val TARGET = "target"
        fun intent(ctx: Context, pkg: String): Intent = Intent(ctx, LockActivity::class.java)
            .putExtra(TARGET, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
