package com.dsaeveryday.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

/** Shown on top of a blocked app. Checks LeetCode by itself and opens the app if today is done. */
class LockActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var checkButton: Button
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
        val total = store.problems.size
        val solved = store.problems.count { it.slug in s.solved }

        val page = column(24).apply { gravity = Gravity.CENTER_VERTICAL }
        page.addView(text("${appName(target)} is locked", 30f, bold = true))
        page.addView(text(if (left == 1) "Solve 1 problem to unlock it for today." else "Solve $left problems to unlock it for today.", 17f, R.color.muted).top(this, 6))

        val next = rules.nextProblem(s)
        val card = card()
        if (next != null) {
            card.addView(text(next.title, 20f, bold = true))
            card.addView(text("${next.difficulty}, ${next.category}", 14f, R.color.muted).top(this, 2))
        } else card.addView(text("Repeat any NeetCode problem", 20f, bold = true))
        card.addView(text("$solved of $total solved, ${total - solved} still pending", 14f, R.color.locked).top(this, 10))
        page.addView(card.top(this, 24))

        status = text("", 15f, R.color.muted).top(this, 20)
        page.addView(status)
        checkButton = button("I solved it, check again") { check() }.top(this, 12)
        page.addView(checkButton)

        val passes = rules.passesLeft(s, now)
        if (passes > 0) page.addView(button("Emergency: open for ${Rules.PASS_MINUTES} minutes ($passes left this week)", primary = false) {
            store.update { rules.usePass(it, Store.now()) }
            openTarget()
        }.top(this, 10)) else page.addView(text("No emergency passes left this week.", 14f, R.color.muted).top(this, 14))
        page.addView(button("Close", primary = false) { goHome() }.top(this, 10))

        setInsetContent(ScrollView(this).apply { isFillViewport = true; addView(page) })
        check()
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
                if (message != null) status.text = message
                else if (hasWindowFocus()) openTarget()
                else finish()
            }
        }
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

    private fun appName(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { "This app" }

    companion object {
        private const val TARGET = "target"
        fun intent(ctx: Context, pkg: String): Intent = Intent(ctx, LockActivity::class.java)
            .putExtra(TARGET, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
