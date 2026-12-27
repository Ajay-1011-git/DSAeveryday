package com.dsaeveryday.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout

/** Choose which apps stay locked until today's problem is solved. */
class AppsActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val store = Store.get(this)
        val blockedBefore = store.blocked
        val page = column()
        page.addView(titleBar("Blocked apps"))
        page.addView(text("Ticked apps stay locked each day until you've solved your problem. Only social media is listed. Calls, messages, maps, payments and everything else always work.", 15f, R.color.ash).top(16))
        val apps = packageManager.queryIntentActivities(launcher(), 0)
            .map { it.activityInfo }.distinctBy { it.packageName }
            .filter { SocialApps.canLock(this, it.packageName) }
            .map { it to it.applicationInfo.loadLabel(packageManager).toString() }
            .sortedWith(compareBy({ it.first.packageName !in blockedBefore && it.first.packageName !in SocialApps.DEFAULT }, { it.second.lowercase() }))

        val card = card().apply { setPadding(dp(16), dp(6), dp(6), dp(6)) }
        for ((info, name) in apps) {
            val pkg = info.packageName
            val box = keyCheck("Block $name", pkg in blockedBefore)
            box.setOnClickListener {
                // Apps added during this visit can be removed again, in case of a wrong tap.
                if (box.isChecked) store.blocked += pkg
                else if (store.mayRelax() || pkg !in blockedBefore) store.blocked -= pkg
                else { box.isChecked = true; cantRelax() }
            }
            val row = line(
                ImageView(this).apply {
                    setImageDrawable(info.loadIcon(packageManager))
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                },
                text(name).apply {
                    setPadding(dp(14), 0, dp(8), 0)
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                box,
            ).apply {
                minimumHeight = dp(60)
                setOnClickListener { box.performClick() }
            }
            card.addView(row)
        }
        if (apps.isEmpty()) page.addView(text("No social media apps found on this phone. Install one and it will show up here.", 16f).top(24))
        else page.addView(card.top(20))

        page.onInsets { l, t, r, bottom -> setPadding(l + dp(16), t + dp(12), r + dp(16), bottom + dp(24)) }
        setContentView(scrolling(page))
    }

    private fun launcher() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
}
