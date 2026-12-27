package com.dsaeveryday.app

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/** Watches which app comes to the front and covers blocked ones with [LockActivity]. */
class BlockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var front: String? = null

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) = Wallpaper.onScreenOn(this@BlockerService)
    }

    override fun onServiceConnected() {
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
        // Just switched on from the walkthrough: come straight back to it.
        if (SetupActivity.waitingForLock) startActivity(SetupActivity.back(this))
    }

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
        if (pkg !in store.blocked || !Lockable.canLock(this, pkg)) return
        if (store.locked()) startActivity(LockActivity.intent(this, pkg))
        // Allowed for now: look again, in case a pass runs out or a new day starts while it is open.
        else handler.postDelayed(::check, RECHECK_MS)
    }

    private fun keyboard() =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenOn) }
        super.onDestroy()
    }

    companion object {
        private const val RECHECK_MS = 5_000L

        fun isOn(ctx: Context): Boolean {
            val on = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, BlockerService::class.java)
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Opens the list of services. The extras scroll to ours and highlight it on phones that support that. */
        fun settingsIntent(ctx: Context): Intent {
            val me = ComponentName(ctx, BlockerService::class.java).flattenToString()
            return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(":settings:fragment_args_key", me)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", me) })
        }
    }
}
