package com.dsaeveryday.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** Choose which apps stay locked until today's problem is solved. */
class AppsActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val store = Store.get(this)
        val blockedBefore = store.blocked
        val page = column(20)
        page.addView(text("Blocked apps", 28f, bold = true))
        page.addView(text("These stay locked each day until you've solved your problem. Add your browser too if you use social media there.", 15f, R.color.muted).top(this, 6))

        val apps = packageManager.queryIntentActivities(launcher(), 0)
            .map { it.activityInfo }.distinctBy { it.packageName }
            .filter { it.packageName !in neverBlock() }
            .map { it to it.applicationInfo.loadLabel(packageManager).toString() }
            .sortedWith(compareBy({ it.first.packageName !in blockedBefore && it.first.packageName !in SOCIAL }, { it.second.lowercase() }))

        for ((info, name) in apps) {
            val pkg = info.packageName
            val box = CheckBox(this).apply {
                isChecked = pkg in blockedBefore
                contentDescription = "Block $name"
                minHeight = dp(48)
                minWidth = dp(48)
            }
            box.setOnClickListener {
                // Apps added during this visit can be removed again, in case of a wrong tap.
                if (box.isChecked) store.blocked += pkg
                else if (store.mayRelax() || pkg !in blockedBefore) store.blocked -= pkg
                else { box.isChecked = true; cantRelax() }
            }
            page.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                addView(ImageView(context).apply { setImageDrawable(info.loadIcon(packageManager)) }, LinearLayout.LayoutParams(dp(36), dp(36)))
                addView(text(name).apply { setPadding(dp(14), 0, dp(8), 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(box)
                setOnClickListener { box.performClick() }
            })
        }
        setInsetContent(ScrollView(this).apply { addView(page) })
    }

    private fun launcher() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    /** Blocking these could leave the phone unusable, or stop you from making a call. */
    private fun neverBlock(): Set<String> {
        val home = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        val phone = packageManager.queryIntentActivities(Intent(Intent.ACTION_DIAL), 0)
        return (home + phone).map { it.activityInfo.packageName }.toSet() + packageName + "com.android.settings"
    }

    companion object {
        /** Chosen for you at setup when installed. YouTube is left out because the NeetCode videos are there. */
        val SOCIAL = setOf(
            "com.instagram.android", "com.facebook.katana", "com.facebook.lite", "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill", "com.snapchat.android", "com.twitter.android", "com.reddit.frontpage",
            "com.instagram.barcelona", "com.pinterest", "com.tumblr", "com.bereal.ft", "tv.twitch.android.app",
        )
    }
}
