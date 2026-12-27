package com.dsaeveryday.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

/** Decides what may be locked: any app the owner picks, except the ones needed to get through the day. */
object Lockable {
    /** Locked from the start when installed. */
    val DEFAULT = setOf(
        "com.instagram.android", "com.instagram.lite", "com.instagram.barcelona",
        "com.google.android.youtube",
        "com.facebook.katana", "com.facebook.lite",
        "com.zhiliaoapp.musically", "com.zhiliaoapp.musically.go", "com.ss.android.ugc.trill",
        "com.snapchat.android", "com.twitter.android", "com.twitter.android.lite", "com.reddit.frontpage",
        "com.pinterest", "com.tumblr", "com.bereal.ft", "xyz.blueskyweb.app", "org.joinmastodon.android",
        "in.mohalla.sharechat", "in.mohalla.video", "com.eterno.shortvideos", "com.next.innovation.takatak",
    )

    /** Offered but left off, because they are useful too. */
    private val OPTIONAL = setOf("com.discord", "com.linkedin.android", "tv.twitch.android.app", "com.quora.android")

    /** Calls, messages and rides. Messaging apps often call themselves "social", but people need them to reach you. */
    private val ESSENTIAL = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
        "org.thoughtcrime.securesms", "com.facebook.orca", "com.facebook.mlite", "com.google.android.apps.messaging",
        "com.google.android.apps.tachyon", "com.google.android.contacts", "com.google.android.gm", "com.truecaller",
        "com.samsung.android.messaging", "com.samsung.android.dialer", "com.samsung.android.app.contacts",
        "com.android.stk", "com.ubercab", "com.olacabs.customer", "com.rapido.passenger", "com.viber.voip", "jp.naver.line.android", "com.tencent.mm", "com.skype.raider", "com.microsoft.teams", "com.Slack",
    )

    /** Social media, listed first. Everything else is added by hand. */
    fun suggested(ctx: Context, pkg: String): Boolean = pkg in DEFAULT || pkg in OPTIONAL ||
        info(ctx, pkg)?.let { it.category == ApplicationInfo.CATEGORY_SOCIAL && it.flags and ApplicationInfo.FLAG_SYSTEM == 0 } == true && canLock(ctx, pkg)

    fun canLock(ctx: Context, pkg: String): Boolean {
        if (pkg in ESSENTIAL || pkg == ctx.packageName) return false
        if (pkg in DEFAULT || pkg in OPTIONAL) return true
        val info = info(ctx, pkg) ?: return false
        if (info.category == ApplicationInfo.CATEGORY_GAME) return true
        return !soundsEssential(pkg, info.loadLabel(ctx.packageManager).toString()) &&
            NEEDED.none { handles(ctx, pkg, it) } &&
            ctx.getSystemService(InputMethodManager::class.java).enabledInputMethodList.none { it.packageName == pkg }
    }

    /** What an app does says more than its name: these cover the phone's own apps on any brand. */
    private val NEEDED by lazy {
        listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            Intent(Settings.ACTION_SETTINGS),
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")),
            Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")),
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=a")),
        )
    }

    private val WORDS = Regex("""(^|[^a-z])([a-z]*bank[a-z]*|[a-z]*wallet|[a-z]*authenticator|[a-z]*pay|upi|emergency|safety|sos|health|medical|hospital|ambulance)([^a-z]|$)""")

    /** Banks, codes and health apps can't be recognised by what they open, so their names are checked. */
    fun soundsEssential(pkg: String, label: String) = WORDS.containsMatchIn(pkg.lowercase()) || WORDS.containsMatchIn(label.lowercase())

    private fun info(ctx: Context, pkg: String) =
        try { ctx.packageManager.getApplicationInfo(pkg, 0) } catch (e: Exception) { null }

    private fun handles(ctx: Context, pkg: String, i: Intent) =
        ctx.packageManager.queryIntentActivities(Intent(i).setPackage(pkg), 0).isNotEmpty()
}
