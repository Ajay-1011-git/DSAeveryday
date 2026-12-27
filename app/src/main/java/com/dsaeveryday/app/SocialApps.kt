package com.dsaeveryday.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Telephony

/** Decides what may ever be locked: social media only, never something you need to get through the day. */
object SocialApps {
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

    /** Messaging apps often call themselves "social", but people need them to reach you. */
    private val ESSENTIAL = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
        "org.thoughtcrime.securesms", "com.facebook.orca", "com.facebook.mlite", "com.google.android.apps.messaging",
        "com.google.android.apps.tachyon", "com.google.android.contacts", "com.google.android.gm", "com.truecaller",
        "com.viber.voip", "jp.naver.line.android", "com.tencent.mm", "com.skype.raider", "com.microsoft.teams", "com.Slack",
    )

    fun canLock(ctx: Context, pkg: String): Boolean {
        if (pkg in ESSENTIAL || pkg == ctx.packageName) return false
        if (pkg in DEFAULT || pkg in OPTIONAL) return true
        val info = try { ctx.packageManager.getApplicationInfo(pkg, 0) } catch (e: Exception) { return false }
        // Anything else has to call itself social media, not come with the phone, and not handle calls, texts or the home screen.
        return info.category == ApplicationInfo.CATEGORY_SOCIAL &&
            info.flags and ApplicationInfo.FLAG_SYSTEM == 0 &&
            pkg != Telephony.Sms.getDefaultSmsPackage(ctx) &&
            !handles(ctx, pkg, Intent(Intent.ACTION_DIAL)) &&
            !handles(ctx, pkg, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
    }

    private fun handles(ctx: Context, pkg: String, i: Intent) =
        ctx.packageManager.queryIntentActivities(i, 0).any { it.activityInfo.packageName == pkg }
}
