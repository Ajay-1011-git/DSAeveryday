package com.dsaeveryday.app

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/** Watches which app comes to the front and covers blocked ones with [LockActivity]. */
class BlockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var front: String? = null

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        // The keyboard and notification shade open on top of an app without leaving it.
        if (pkg == "com.android.systemui" || pkg == "android" || pkg == keyboard()) return
        front = pkg
        check()
    }

    private fun check() {
        handler.removeCallbacksAndMessages(null)
        val pkg = front ?: return
        val store = Store.get(this)
        // Checked here as well as in the picker, so an essential app can never be covered.
        if (pkg !in store.blocked || !SocialApps.canLock(this, pkg)) return
        if (store.locked()) startActivity(LockActivity.intent(this, pkg))
        // Allowed for now: look again, in case a pass runs out or a new day starts while it is open.
        else handler.postDelayed(::check, RECHECK_MS)
    }

    private fun keyboard() =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val RECHECK_MS = 5_000L

        fun isOn(ctx: Context): Boolean {
            val on = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, BlockerService::class.java)
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        fun settingsIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }
}
