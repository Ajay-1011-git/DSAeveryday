package com.dsaeveryday.app

import android.app.Activity
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import java.time.LocalDate

/** Friends, their requests, and the days off they ask for. */
class FriendsActivity : Activity() {
    private lateinit var store: Store
    private lateinit var page: LinearLayout
    private var working = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        page = column()
        page.onInsets { l, t, r, bottom -> setPadding(l + dp(16), t + dp(12), r + dp(16), bottom + dp(24)) }
        setContentView(scrolling(page))
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
        val shown = store.circle
        // Redrawn only for news, or a tap at that moment would be lost.
        if (store.friendCode.isNotEmpty()) online({ Friends.sync(this) }) { if (!working && store.circle != shown) render() }
    }

    /** One thing at a time. The page dims meanwhile. */
    private fun go(then: () -> Unit = {}, work: () -> Unit) {
        if (working) return
        working = true
        page.alpha = 0.5f
        online(work) { failed -> working = false; page.alpha = 1f; render(); if (failed == null) then() }
    }

    private fun render() {
        page.removeAllViews()
        page.addView(titleBar("Friends"))
        if (!Cloud.on) return page.addView(card(text("This copy of the app was built without friends.", 15f, R.color.ash)).top(20))
        if (store.friendCode.isEmpty()) return page.addView(start().top(20))
        val c = store.circle
        var gap = 20
        fun add(v: View) { page.addView(v.top(gap)); gap = 12 }
        c.asks.forEach { add(askCard(it)) }
        c.requests.forEach { add(requestCard(it)) }
        add(code())
        val rest = c.friends.filter { it.bond != Bond.GOT }
        if (rest.isNotEmpty()) add(people(rest))
        page.addView(text("Friends can see your name, the days off you ask for, and how many you've had in the last 30 days. Your problems and blocked apps stay on this phone.", 14f, R.color.ash).top(16))
        page.addView(button("Stop using friends", primary = false) { leave() }.top(20))
    }

    private fun start(): View {
        val name = input("Your name").apply {
            filters = arrayOf(InputFilter.LengthFilter(Friends.LONGEST_NAME))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setText(store.friendName)
        }
        lateinit var begin: android.widget.Button
        begin = button("Get my friend code") {
            val typed = name.text.toString().trim()
            if (typed.isEmpty()) { name.error = "Enter your name."; return@button }
            begin.isEnabled = false
            begin.text = "Setting up…"
            // Not redrawn when it fails, so the name stays typed in.
            online({ Friends.join(this, typed) }) { failed ->
                if (failed == null) return@online render()
                begin.isEnabled = true
                begin.text = "Get my friend code"
            }
        }
        return card(
            text("Look out for each other", 20f, face = Face.MEDIUM),
            text("When you need a few days off, a friend decides. When they need some, you do.", 15f, R.color.ash).top(8),
            name.top(20),
            begin.top(12),
            text("Your name and your requests are kept online so friends can see them. No email or password needed.", 14f, R.color.ash).top(16),
        )
    }

    private fun askCard(a: Ask) = card(
        text("${a.name} asks for ${dayCount(a.days)} off", 20f, face = Face.MEDIUM),
        text((if (a.days == 1) "${a.from.short()}. " else "${a.from.short()} to ${a.to.short()}. ") +
            (if (a.taken == 0) "None in the last 30 days." else "They've already had ${dayCount(a.taken)} in the last 30."), 15f, R.color.ash).top(8),
        text("A yes opens their blocked apps without solving. If you're not sure, call them.", 15f, R.color.ash).top(8),
        button("Say yes") { go { Friends.answer(this, a, true) } }.top(20),
        button("Say no", primary = false) { go { Friends.answer(this, a, false) } }.top(8),
    )

    private fun requestCard(f: Friend) = card(
        text("${f.name} wants to be your friend", 20f, face = Face.MEDIUM),
        text("You'll be able to approve each other's days off from tomorrow.", 15f, R.color.ash).top(8),
        button("Accept") { go { Friends.accept(this, f.id) } }.top(20),
        button("Decline", primary = false) { go { Friends.remove(this, f.id) } }.top(8),
    )

    private fun code() = card(
        text("Your friend code", 14f, R.color.ash),
        text(Friends.showCode(store.friendCode), 28f, face = Face.MONO).apply { setTextIsSelectable(true) }.top(4),
        button("Send it to a friend", primary = store.circle.waiting == 0) { Friends.invite(this) }.top(20),
        button("Enter a friend's code", primary = false) { enter() }.top(8),
    )

    private fun enter() {
        panel("Your friend's code", "It's on their Friends page.") { dialog ->
            val code = input("ABCD-2345").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            lateinit var send: android.widget.Button
            send = button("Send request") {
                send.isEnabled = false
                online({ Friends.add(this@FriendsActivity, code.text.toString()) }) { failed ->
                    send.isEnabled = true
                    if (failed == null) dialog.dismiss()
                    render()
                }
            }
            addView(code.top(18))
            addView(send.top(14))
            addView(button("Cancel", primary = false) { dialog.dismiss() }.top(8))
            code.requestFocus()
        }
    }

    private fun people(list: List<Friend>) = card().apply {
        setPadding(dp(20), dp(8), dp(20), dp(8))
        val today = store.rules.day(Store.now())
        list.forEachIndexed { i, f ->
            if (i > 0) addView(divider())
            val state = when {
                f.bond == Bond.SENT -> "not accepted yet"
                dayOf(f.since) >= today -> "from tomorrow"
                else -> "can approve"
            }
            addView(row(f.name, state) { manage(f) })
        }
    }

    private fun dayOf(ms: Long): LocalDate = store.rules.day(ms / 1000)

    private fun manage(f: Friend) {
        val sent = f.bond == Bond.SENT
        panel(f.name, if (sent) "They haven't accepted yet." else "If you remove ${f.name}, you can't approve each other's days off any more.") { d ->
            addView(button(if (sent) "Take back request" else "Remove friend", primary = false) { d.dismiss(); go { Friends.remove(this@FriendsActivity, f.id) } }.top(20))
            addView(button("Close") { d.dismiss() }.top(8))
        }
    }

    private fun leave() {
        panel("Stop using friends?", "This deletes your name, code, friends and requests online, and can't be undone. Without friends, nobody can approve days off for you.") { d ->
            addView(button("Delete and stop", primary = false) { d.dismiss(); go { Friends.leave(this@FriendsActivity) } }.top(20))
            addView(button("Keep friends") { d.dismiss() }.top(8))
        }
    }
}
