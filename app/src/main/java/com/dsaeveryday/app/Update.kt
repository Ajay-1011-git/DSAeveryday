package com.dsaeveryday.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** What latest.txt says about the newest version: its number, name, the SHA-256 of the file, and what's new. */
data class Latest(val code: Int, val name: String, val sha: String, val news: String) {
    fun write() = "$code\n$name\n$sha\n$news\n"

    companion object {
        /** Null for anything that isn't exactly what the build writes, such as a provider's error page. */
        fun read(text: String?): Latest? {
            val l = text?.trim()?.lines()?.map { it.trim() } ?: return null
            if (l.size < 4) return null
            val code = l[0].toIntOrNull() ?: return null
            if (!l[1].matches(Regex("[0-9.]{1,10}")) || !l[2].matches(Regex("[0-9a-f]{64}"))) return null
            return Latest(code, l[1], l[2], l.drop(3).joinToString(" "))
        }
    }
}

/**
 * Brings new versions from GitHub. The file is fetched ahead of time, so saying yes takes seconds. Android itself
 * refuses any file that isn't signed with the same key as this app.
 */
object Update {
    private const val EVERY = 6 * 60 * 60_000L
    private const val LARGEST = 20_000_000
    private val busy = AtomicBoolean()

    private fun file(ctx: Context) = File(ctx.filesDir, "update.apk")

    /** A newer version that is downloaded and waiting for a yes. */
    fun ready(ctx: Context): Latest? =
        Latest.read(Store.get(ctx).update)?.takeIf { it.code > BuildConfig.VERSION_CODE && file(ctx).exists() }

    /** The same, unless the answer was "later" today. */
    fun due(ctx: Context): Latest? {
        val store = Store.get(ctx)
        return ready(ctx)?.takeIf { store.updateLater != today() }
    }

    fun later(ctx: Context) { Store.get(ctx).updateLater = today() }
    private fun today() = java.time.LocalDate.now().toEpochDay()

    /** Told after every look, whoever started it, so an open page can ask straight away. */
    @Volatile var looked: (() -> Unit)? = null

    /** Cheap to call often. Looks every six hours, or after [every] milliseconds. */
    fun poll(ctx: Context, every: Long = EVERY) {
        val store = Store.get(ctx)
        val now = System.currentTimeMillis()
        // The second half covers a clock that was set back.
        if (now - store.updateChecked in 0 until every || !busy.compareAndSet(false, true)) return
        store.updateChecked = now
        thread {
            try { fetch(ctx) } catch (e: Exception) { android.util.Log.w("Update", e) } finally { busy.set(false) }
            looked?.invoke()
        }
    }

    private fun fetch(ctx: Context) {
        val store = Store.get(ctx)
        val latest = Latest.read(String(get("latest.txt"))) ?: return
        if (latest.code <= BuildConfig.VERSION_CODE) {
            // Left over from the update that brought this version.
            file(ctx).delete()
            store.update = ""
            return
        }
        if (latest == ready(ctx)) return
        val apk = get("DSA-Everyday.apk")
        // For a few minutes after a release GitHub may still hand out the old file. The next look gets the new one.
        if (sha(apk) != latest.sha) throw IOException("The file doesn't match latest.txt")
        val part = File(ctx.filesDir, "update.part")
        part.writeBytes(apk)
        if (!part.renameTo(file(ctx))) throw IOException("Couldn't keep the file")
        store.update = latest.write()
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /**
     * GitHub's API answers at once but allows a limited number of requests per network, so the file server steps in after
     * that. Not the other way round: that server hands out old files for minutes after a release, and some networks
     * can't reach part of it, which takes long to find out.
     */
    private fun get(name: String): ByteArray =
        try { read(BuildConfig.UPDATE_URL + name) } catch (e: IOException) { read(BuildConfig.UPDATE_URL_2 + name) }

    private fun read(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            // For each address the server has, one after the other.
            c.connectTimeout = 4_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/vnd.github.raw")
            if (c.responseCode != 200) throw IOException("${c.responseCode} for $url")
            if (c.contentLength > LARGEST) throw IOException("Too large")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    // Installing

    /** Android asks each person once whether this app may install updates. */
    fun allowed(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    /** Where the page hears how it went. After a success the app is closed instead, and [BootReceiver] opens it again. */
    var listener: ((status: Int, ask: Intent?) -> Unit)? = null

    /** Blocking: call it off the main thread. */
    fun install(ctx: Context) {
        val latest = ready(ctx) ?: throw IOException("Nothing to install")
        val apk = file(ctx).readBytes()
        if (sha(apk) != latest.sha) {
            file(ctx).delete()
            Store.get(ctx).updateChecked = 0
            throw IOException("The file is damaged")
        }
        val installer = ctx.packageManager.packageInstaller
        // Left behind by a try that was interrupted.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        params.setSize(apk.size.toLong())
        // The page has just asked, so Android needn't ask a second time where it allows that.
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        installer.openSession(installer.createSession(params)).use { s ->
            s.openWrite("app", 0, apk.size.toLong()).use { it.write(apk); s.fsync(it) }
            val result = Intent(ctx, UpdateReceiver::class.java)
            // Android fills in the result, so it has to be allowed to change it.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            Store.get(ctx).updating = true
            s.commit(PendingIntent.getBroadcast(ctx, 6, result, flags).intentSender)
        }
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status > PackageInstaller.STATUS_SUCCESS) Store.get(ctx).updating = false
        @Suppress("DEPRECATION")
        Update.listener?.invoke(status, i.getParcelableExtra(Intent.EXTRA_INTENT))
    }
}
