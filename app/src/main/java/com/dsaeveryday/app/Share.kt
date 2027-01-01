package com.dsaeveryday.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.Gravity
import android.view.View
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Links a browser to this phone. Both use the same anonymous account, and keep one copy of everything in [Shared] online.
 * The account is handed over once, locked with a code that only the person sees.
 */
object Share {
    const val MINUTES = 10
    private val random = java.security.SecureRandom()

    /** Makes a code for the browser. Blocking, as everything here. */
    fun code(ctx: Context): String {
        val store = Store.get(ctx)
        val me = store.account ?: Cloud.signUp().also { store.account = it }
        try {
            if (!store.sharing) { store.agreed(null, 0); store.browserLinked = false; store.sharing = true }
            store.linkMade = System.currentTimeMillis()
            sync(ctx)
            val code = Friends.newCode()
            val iv = ByteArray(12).also(random::nextBytes)
            val locked = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(hash("key$code"), "AES"), GCMParameterSpec(128, iv))
                iv + doFinal(JSONObject().put("id", me.id).put("refresh", me.refresh).toString().toByteArray())
            }
            Cloud.put(me, "links/${place(code)}", JSONObject().put("box", Base64.getEncoder().encodeToString(locked)).put("at", Friends.NOW).toString())
            return code
        } catch (e: Cloud.Refused) {
            if (!store.browserLinked) store.sharing = false
            // The project's newest rules aren't published yet.
            throw Friends.Problem("Linking isn't ready yet. Try again later.")
        }
    }

    /** Whether [code] is still there to be used. */
    fun waiting(ctx: Context, code: String): Boolean = try {
        Cloud.get(Store.get(ctx).account!!, "links/${place(code)}"); true
    } catch (e: Cloud.Refused) { false }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
    /** Where it lies online says nothing about the code itself. */
    private fun place(code: String) = hash("place$code").joinToString("") { "%02x".format(it) }

    fun unlink(ctx: Context) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        Cloud.put(me, "shared/${me.id}", "null")
        stop(store)
    }

    fun stop(store: Store) {
        store.sharing = false
        store.browserLinked = false
        store.agreed(null, 0)
    }

    /** Brings phone and browser to the same point. Whoever saves second starts over with the other's changes. */
    @Synchronized
    fun sync(ctx: Context) {
        val store = Store.get(ctx)
        val me = store.account ?: return
        if (!store.sharing) return
        store.dirty = false
        for (attempt in 1..5) {
            val base = store.sharedBase
            val rev = Cloud.get(me, "shared/${me.id}/rev").trim()
            if (rev == "null") {
                // Gone after it was there: the browser has unlinked itself.
                if (base != null) return stop(store)
                val first = store.shared()
                save(store, me, first, System.currentTimeMillis())
                return
            }
            val theirs: Shared
            var number = rev.toLong()
            if (base != null && number == store.sharedRev) {
                if (store.shared() == base) return expire(ctx, store)
                theirs = base
            } else {
                val o = JSONObject(Cloud.get(me, "shared/${me.id}"))
                number = o.getLong("rev")
                theirs = Shared.read(o.getString("data"))
            }
            val merged = store.adopt { if (base == null) it else Shared.merge(theirs, it, base) }
            if (merged != theirs || base == null) try {
                save(store, me, merged, number + 1)
            } catch (e: Cloud.Refused) {
                if (attempt == 5) throw e
                continue
            } else store.agreed(merged, number)
            if (merged != base) ProgressWidget.refresh(ctx)
            return
        }
    }

    private fun save(store: Store, me: Cloud.Account, s: Shared, rev: Long) {
        Cloud.put(me, "shared/${me.id}", JSONObject().put("rev", rev).put("data", s.write()).toString())
        store.agreed(s, rev)
    }

    /** A code nobody used leaves nothing behind. */
    private fun expire(ctx: Context, store: Store) {
        if (!store.browserLinked && System.currentTimeMillis() - store.linkMade > (MINUTES + 5) * 60_000L) unlink(ctx)
    }
}

/** From the "Browser" line in the settings. */
fun Activity.linkBrowser(done: () -> Unit) {
    val store = Store.get(this)
    if (store.browserLinked) {
        panel("Your browser is linked", "It shares your partner, days off, trips, passes, goal and progress with this phone. The sites it blocks are chosen there.") { d ->
            addView(button("Unlink", primary = false) { d.dismiss(); online({ Share.unlink(this@linkBrowser) }) { done() } }.top(20))
            addView(button("Done") { d.dismiss() }.top(8))
        }
        return
    }
    panel("Link your browser", "The DSA Everyday extension blocks sites on your computer. Once linked, it shares your partner, days off, trips, passes, goal and progress with this phone.") { d ->
        val status = text("", 15f, R.color.ash).apply { visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val shown = text("", 30f, face = Face.MONO).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(0, dp(14), 0, dp(14)); background = key(R.color.ink, 10f) }
        lateinit var get: android.widget.Button
        fun watch(code: String) {
            shown.postDelayed({
                if (isDestroyed || !d.isShowing) return@postDelayed
                online({ if (!Share.waiting(this@linkBrowser, code)) Share.sync(this@linkBrowser) }) {
                    if (store.browserLinked) { d.dismiss(); done(); android.widget.Toast.makeText(this@linkBrowser, "Your browser is linked", android.widget.Toast.LENGTH_LONG).show() }
                    else if (d.isShowing) watch(code)
                }
            }, 3000)
        }
        get = button("Get a code") {
            get.isEnabled = false
            var code = ""
            online({ code = Share.code(this@linkBrowser) }) { failed ->
                get.isEnabled = true
                if (failed != null) return@online
                shown.text = Friends.showCode(code); shown.visibility = View.VISIBLE
                status.text = "On your computer, open the extension and enter this under Link your phone. It works once, for ${Share.MINUTES} minutes."; status.visibility = View.VISIBLE
                get.visibility = View.GONE
                watch(code)
            }
        }
        addView(shown.top(20))
        addView(status.top(12))
        addView(get.top(20))
        addView(button("Send myself the extension", primary = false) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://github.com/Ajay-1011-git/DSAeveryday#browser-extension"), null))
        }.top(8))
        addView(button("Close", primary = false) { d.dismiss() }.top(8))
    }
}
