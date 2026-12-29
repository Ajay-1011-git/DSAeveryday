package com.dsaeveryday.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.TextView
import kotlin.concurrent.thread

/** Asks before updating, on a full page like the lock screen. */
class UpdateActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var yes: Button
    private lateinit var no: Button
    /** Gone to the phone's settings to allow updates. */
    private var allowing = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val latest = Update.ready(this) ?: return finish()
        allowing = b?.getBoolean("allowing") ?: false
        val store = Store.get(this)
        val page = column().apply { gravity = Gravity.BOTTOM }
        val headline = text("Version ${latest.name}\nis ready", 40f)
        page.addView(headline)
        page.addView(text(latest.news, 16f, R.color.mist).top(12))
        status = text("", 15f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        page.addView(status.top(20))
        yes = button("Update now") { start() }
        page.addView(yes.top(16))
        no = button("Later", primary = false) { later() }
        page.addView(no.top(8))
        page.onInsets { l, t, r, bottom ->
            setPadding(l + dp(16), t + dp(64), r + dp(16), bottom + dp(16))
            background = HeroArt(Wallpaper.look(store, Store.now()), store.rules.available().size, t + dp(8)).also { it.above(headline, dp(16)) }
        }
        setContentView(scrolling(page))
        rest()
        Update.listener = ::heard
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("allowing", allowing)
    }

    override fun onResume() {
        super.onResume()
        if (!allowing) return
        allowing = false
        if (Update.allowed(this)) start() else rest()
    }

    override fun onDestroy() {
        if (isFinishing) Update.listener = null
        super.onDestroy()
    }

    /** Waiting for an answer. */
    private fun rest(why: String? = null) {
        status.text = why ?: if (Update.allowed(this)) "It takes a few seconds. Your progress and settings stay."
            else "Your phone asks once whether DSA Everyday may install its own updates. Turn the switch on, then come back here."
        yes.isEnabled = true
        no.isEnabled = true
        yes.text = if (Update.allowed(this)) "Update now" else "Allow updates"
    }

    private fun start() {
        if (!Update.allowed(this)) {
            allowing = true
            // A few phones don't open the page for one app, only the whole list.
            val page = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            runCatching { startActivity(Intent(page).setData(Uri.parse("package:$packageName"))) }.recoverCatching { startActivity(page) }
            return
        }
        yes.isEnabled = false
        no.isEnabled = false
        yes.text = "Updating…"
        status.text = "The app closes for a moment and opens again by itself."
        thread {
            try { Update.install(applicationContext) } catch (e: Exception) {
                android.util.Log.w("Update", e)
                runOnUiThread { if (!isDestroyed) rest("That didn't work. Try again in a few minutes.") }
            }
        }
    }

    private fun heard(result: Int, ask: Intent?) {
        if (isDestroyed) return
        when (result) {
            // Android wants to ask as well, usually only the first time.
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (ask != null) startActivity(ask)
            PackageInstaller.STATUS_SUCCESS -> {}
            PackageInstaller.STATUS_FAILURE_ABORTED -> rest()
            PackageInstaller.STATUS_FAILURE_BLOCKED -> rest("Your phone blocked the update. On a Samsung, turn off Auto Blocker in Settings, or install it from the download link.")
            PackageInstaller.STATUS_FAILURE_STORAGE -> rest("There isn't enough free space on your phone.")
            else -> rest("Your phone didn't accept the update. You can still install it from the download link.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = later()

    private fun later() {
        if (!no.isEnabled) return
        Update.later(this)
        finish()
    }

    companion object {
        /** Asks if there is something to ask about, at most once a day. */
        fun offer(from: Activity) { if (Update.due(from) != null) from.startActivity(Intent(from, UpdateActivity::class.java)) }
    }
}
