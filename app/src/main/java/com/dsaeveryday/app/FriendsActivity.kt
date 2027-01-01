package com.dsaeveryday.app

import android.app.Activity
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.LinearLayout

/** Your partner, requests to become one, and the days off they ask for. */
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
        if (store.friendCode.isNotEmpty() || store.sharing) online({ Friends.sync(this) }) { if (!working && store.circle != shown) render() }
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
        page.addView(titleBar("Partner"))
        if (!Cloud.on) return page.addView(card(text("This copy of the app was built without partners.", 15f, R.color.ash)).top(20))
        if (store.friendCode.isEmpty()) return page.addView(start().top(20))
        val c = store.circle
        var gap = 20
        fun add(v: View) { page.addView(v.top(gap)); gap = 12 }
        c.asks.forEach { add(askCard(it)) }
        when {
            c.mustChoose -> add(chooseCard(c.real))
            c.partner != null -> add(partnerCard(c.partner!!))
        }
        c.requests.forEach { add(requestCard(it, c)) }
        if (c.real.isEmpty()) {
            c.sent?.let { add(sentCard(it)) }
            add(code(c))
        }
        page.addView(text("Your partner sees you as ${store.friendName}, the days off you ask for, and how many you've had in the last 30 days. Your problems and blocked apps stay private.", 14f, R.color.ash).top(16))
        page.addView(button("Stop using this", primary = false) { leave() }.top(20))
    }

    private fun partnerCard(p: Friend): View {
        val asked = store.circle.askable(store.rules.day(Store.now()), store.firstPartner) { store.rules.day(it / 1000) }
        val refused = store.circle.refusedOn == store.rules.day(Store.now())
        return card(
            text("Your partner", 14f, R.color.ash),
            text(p.name, 28f, face = Face.MEDIUM).top(4),
            text(if (asked == null && !refused) "They can approve your days off from tomorrow. You can already approve theirs." else "You approve each other's days off.", 15f, R.color.ash).top(8),
            button("Ask for days off", primary = store.circle.waiting == 0) { startActivity(android.content.Intent(this, BreakActivity::class.java)) }.top(20),
            button("Change partner", primary = false) { part(p) }.top(8),
        )
    }

    private fun part(p: Friend) {
        panel("End with ${p.name}?", "You'll no longer approve each other's days off. A new partner can approve yours from the day after they join.") { d ->
            addView(button("End partnership", primary = false) { d.dismiss(); go { Friends.remove(this@FriendsActivity, p.id) } }.top(20))
            addView(button("Keep ${p.name}") { d.dismiss() }.top(8))
        }
    }

    /** Only after updating from a version that allowed several. */
    private fun chooseCard(all: List<Friend>) = card(
        text("Choose one partner", 20f, face = Face.MEDIUM),
        text("Each person now has one partner. Nobody can approve your days off until you choose.", 15f, R.color.ash).top(8),
    ).apply {
        all.forEachIndexed { i, f ->
            addView(button(f.name, primary = false) {
                val rest = all.filter { it.id != f.id }.joinToString(" and ") { it.name }
                panel("Keep ${f.name}?", "$rest will be removed and told.") { d ->
                    addView(button("Yes, ${f.name}") { d.dismiss(); go { Friends.choose(this@FriendsActivity, f.id) } }.top(20))
                    addView(button("Not yet", primary = false) { d.dismiss() }.top(8))
                }
            }.top(if (i == 0) 20 else 8))
        }
    }

    private fun sentCard(f: Friend) = card(
        text("Waiting for ${f.name}", 20f, face = Face.MEDIUM),
        text("They have to accept before you're partners.", 15f, R.color.ash).top(8),
        button("Take back request", primary = false) { go { Friends.remove(this, f.id) } }.top(20),
    )

    private fun start(): View {
        val name = input("Your name").apply {
            filters = arrayOf(InputFilter.LengthFilter(Friends.LONGEST_NAME))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setText(store.friendName)
        }
        lateinit var begin: android.widget.Button
        begin = button("Get my partner code") {
            val typed = name.text.toString().trim()
            if (typed.isEmpty()) { name.error = "Enter your name."; return@button }
            begin.isEnabled = false
            begin.text = "Setting up…"
            // Not redrawn when it fails, so the name stays typed in.
            online({ Friends.join(this, typed) }) { failed ->
                if (failed == null) return@online render()
                begin.isEnabled = true
                begin.text = "Get my partner code"
            }
        }
        return card(
            text("Look out for each other", 20f, face = Face.MEDIUM),
            text("When you need a few days off, your partner decides. When they need some, you do.", 15f, R.color.ash).top(8),
            name.top(20),
            begin.top(12),
            text("Your partner sees this name, so use the one they know you by. It's kept online with your requests. No email or password needed.", 14f, R.color.ash).top(16),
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

    private fun requestCard(f: Friend, c: Circle): View {
        val taken = c.real.firstOrNull()
        val card = card(
            text("${f.name} wants to be your partner", 20f, face = Face.MEDIUM),
            text(when {
                c.mustChoose -> "Choose one partner first."
                taken != null -> "You already have ${taken.name}. Each person can have one partner."
                else -> "You'd approve each other's days off. Each person can have one partner."
            }, 15f, R.color.ash).top(8),
        )
        if (taken == null) card.addView(button("Accept") { go { Friends.accept(this, f.id) } }.top(20))
        card.addView(button("Decline", primary = false) { go { Friends.remove(this, f.id) } }.top(if (taken == null) 8 else 20))
        return card
    }

    private fun code(c: Circle) = card(
        text("Your partner code", 14f, R.color.ash),
        text(Friends.showCode(store.friendCode), 28f, face = Face.MONO).apply { setTextIsSelectable(true) }.top(4),
        button("Send it to someone", primary = c.waiting == 0) { Friends.invite(this) }.top(20),
    ).apply { if (c.sent == null) addView(button("Enter their code", primary = false) { enter() }.top(8)) }

    private fun enter() {
        panel("Their partner code", "It's on their Partner page.") { dialog ->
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

    private fun leave() {
        panel("Stop using this?", "This deletes your name, code, partner and requests online, and can't be undone. Without a partner you can take ${Rules.ALONE} days off in any 30, from tomorrow if you have one now.") { d ->
            addView(button("Delete and stop", primary = false) { d.dismiss(); go { Friends.leave(this@FriendsActivity) } }.top(20))
            addView(button("Cancel") { d.dismiss() }.top(8))
        }
    }
}
