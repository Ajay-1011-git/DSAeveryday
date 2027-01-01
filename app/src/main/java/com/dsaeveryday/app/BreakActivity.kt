package com.dsaeveryday.app

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Time off: a trip that is planned and packed for, or days off that a partner agrees to. */
class BreakActivity : Activity() {
    private lateinit var store: Store
    private lateinit var page: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        page = column()
        page.onInsets { l, t, r, bottom -> setPadding(l + dp(16), t + dp(12), r + dp(16), bottom + dp(24)) }
        setContentView(scrolling(page))
    }

    override fun onResume() {
        super.onResume()
        render()
        val shown = store.circle to store.state()
        // Redrawn only for news, or a tap at that moment would be lost.
        if (store.friendCode.isNotEmpty() || store.sharing) online({ Friends.quietly(this) }) { if (!working && store.circle to store.state() != shown) render() }
    }

    private fun render() {
        val s = store.state()
        val rules = store.rules
        val now = Store.now()
        page.removeAllViews()
        page.addView(titleBar("Time off"))
        page.addView(care(s, rules, now).top(20))
        // Nobody plans a trip on a day off, but one already planned stays in view.
        if (rules.breakToday(s, now)?.why != Away.CARE || (rules.trip(s)?.to ?: LocalDate.MIN) >= rules.day(now)) page.addView(trip(s, rules, now).top(12))
        page.addView(text("Your streak waits for you either way. Each day starts at ${clock(store.dayStartHour * 60)}.", 14f, R.color.ash).top(16))
    }

    private fun change(f: (State) -> State) {
        store.update(f)
        ProgressWidget.refresh(this)
        render()
    }

    private fun care(s: State, rules: Rules, now: Long): View {
        val on = rules.breakToday(s, now)?.takeIf { it.why == Away.CARE }
        val c = store.circle
        c.mine?.let { ask ->
            val dates = if (ask.days == 1) ask.from.short() else "${ask.from.short()} to ${ask.to.short()}"
            return card(
                text("Waiting for ${ask.name}", 20f, face = Face.MEDIUM),
                text("You asked for $dates. ${if (on != null) "Your days off go on until ${on.to.plusDays(1).short()}." else "Until they say yes, the day counts as usual."} A late yes still covers it and saves your streak.", 15f, R.color.ash).top(8),
                button("Message ${ask.name}") { Friends.nudge(this, ask) }.top(20),
                button("Take back request", primary = false) { go { Friends.cancel(this) } }.top(8),
            )
        }
        if (on == null) return card(
            text("Need a few days off?", 20f, face = Face.MEDIUM),
            text(if (c.real.isEmpty()) "When you're unwell or needed at home, you can take up to ${Rules.ALONE} days in any 30. Your apps open, reminders stop and there's nothing to make up. The first day back asks for one problem. A partner can approve more."
                else "Your partner decides. If they say yes, your apps open, reminders stop and there's nothing to make up. The first day back asks for one problem.", 15f, R.color.ash).top(8),
        ).apply { askButton(c, rules, now) }
        return card(
            text("Take care", 20f, face = Face.MEDIUM),
            text("Nothing to solve until ${on.to.plusDays(1).short()}. That day asks for one problem.", 15f, R.color.ash).top(8),
        ).apply {
            if (rules.canAskCare(s, now)) askButton(c, rules, now, more = true)
            addView(button("I'm ready again", primary = false) { change { rules.endBreak(it, Store.now()) } }.top(if (childCount == 2) 20 else 8))
        }
    }

    /** The way to ask, or what is missing first. */
    private fun LinearLayout.askButton(c: Circle, rules: Rules, now: Long, more: Boolean = false) {
        val today = rules.day(now)
        val able = c.askable(today, store.firstPartner) { rules.day(it / 1000) }
        fun page(label: String) = addView(button(label, primary = false) { startActivity(Intent(this@BreakActivity, FriendsActivity::class.java)) }.top(20))
        fun note(s: String) = addView(text(s, 15f, R.color.ash).top(8))
        if (c.refusedOn == today && able != null) note("${able.name} said no today. You can explain and ask them again.")
        when {
            able != null -> addView(button(if (more) "Ask ${able.name} for more days" else "Ask ${able.name}", primary = false) { pickDays(able) }.top(20))
            c.mustChoose -> page("Choose your partner")
            c.partner != null -> { note("${c.partner!!.name} can approve from tomorrow."); page("See partner") }
            else -> {
                val left = rules.aloneLeft(store.state(), now)
                when {
                    !c.mayTakeAlone(today) -> note("You had a partner today, so you can take days yourself from tomorrow.")
                    left == 0 -> note("You've taken your ${Rules.ALONE} days for now.")
                    else -> addView(button(if (more) "Take more days" else "Take days off", primary = false) { takeDays(left) }.top(20))
                }
                addView(button("Add a partner", primary = false) { startActivity(Intent(this@BreakActivity, FriendsActivity::class.java)) }.top(if (left > 0 && c.mayTakeAlone(today)) 8 else 20))
            }
        }
    }

    private fun pickDays(friend: Friend) {
        val days = listOf(1, 3, 5)
        val from = store.rules.careFrom(store.state(), Store.now())
        choose("How many days?", "They start on ${from.short()}. ${friend.name} also sees how many days off you've had in the last 30.", days.map(::dayCount), -1) { i ->
            go { Friends.ask(this, friend, days[i]) }
        }
    }

    /** Without a partner. */
    private fun takeDays(left: Int) {
        val from = store.rules.careFrom(store.state(), Store.now())
        choose("How many days?", "They start on ${from.short()}. You have $left of ${Rules.ALONE} left. Come back early and you keep the rest.", (1..left).map(::dayCount), -1) { i ->
            getSystemService(android.app.NotificationManager::class.java).cancel("ended", Friends.OTHER)
            change { store.rules.takeAlone(it, i + 1, Store.now()) }
        }
    }

    private fun go(work: () -> Unit) {
        if (working) return
        working = true
        page.alpha = 0.5f
        online(work) { working = false; page.alpha = 1f; render() }
    }
    private var working = false

    private fun trip(s: State, rules: Rules, now: Long): View {
        val t = rules.trip(s)
        val today = rules.day(now)
        if (t == null || rules.canPlanTrip(s, now) && t.from <= today) return card(
            text("Going on a trip", 20f, face = Face.MEDIUM),
            text("Your apps stay open while you're away. Each day costs one extra problem. Solve them before you leave, or make them up after.", 15f, R.color.ash).top(8),
            button("Plan a trip", primary = false) { plan(today.plusDays(1), today.plusDays(3)) }.top(20),
        )
        return tripCard(s, rules, now).apply {
            when {
                t.from > today -> {
                    addView(button("Change dates", primary = false) { plan(t.from, t.to) }.top(20))
                    addView(button("Cancel trip", primary = false) { change { rules.cancelTrip(it, Store.now()) } }.top(8))
                }
                rules.breakToday(s, now) == t -> addView(button("I'm back early", primary = false) { change { rules.endBreak(it, Store.now()) } }.top(20))
            }
        }
    }

    private fun plan(first: LocalDate, last: LocalDate) {
        var from = first
        var to = last
        panel("Your trip") { dialog ->
            val leaving = row("First day away", from.short()) {}
            val back = row("Last day away", to.short()) {}
            val price = text("", 15f, R.color.ash)
            fun show() {
                (leaving.getChildAt(1) as TextView).text = from.short()
                (back.getChildAt(1) as TextView).text = to.short()
                val days = Break(from, to, Away.TRIP).days
                price.text = "$days day${if (days == 1) "" else "s"} away, so $days extra problem${if (days == 1) "" else "s"}, before or after."
            }
            val tomorrow = store.rules.day(Store.now()).plusDays(1)
            leaving.setOnClickListener {
                pickDate(from, tomorrow, tomorrow.plusDays(180)) { d ->
                    // Moving the start moves the whole trip.
                    to = d.plusDays(to.toEpochDay() - from.toEpochDay())
                    from = d
                    show()
                }
            }
            back.setOnClickListener { pickDate(to, from, from.plusDays(Rules.LONGEST_TRIP - 1)) { d -> to = d; show() } }
            show()
            addView(leaving.top(12))
            addView(divider())
            addView(back)
            addView(price.top(8))
            addView(button("Save trip") { dialog.dismiss(); change { store.rules.planTrip(it, from, to, Store.now()) } }.top(20))
            addView(button("Not now", primary = false) { dialog.dismiss() }.top(8))
        }
    }

    private fun pickDate(at: LocalDate, first: LocalDate, last: LocalDate, done: (LocalDate) -> Unit) {
        fun millis(d: LocalDate) = d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        DatePickerDialog(this, { _, y, m, d -> done(LocalDate.of(y, m + 1, d)) }, at.year, at.monthValue - 1, at.dayOfMonth).apply {
            datePicker.minDate = millis(first)
            datePicker.maxDate = millis(last)
        }.show()
    }
}

fun LocalDate.short(): String = format(DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH))

/** The latest trip as a row of keys, one per day. A lit key is a day already earned. */
fun Context.tripCard(s: State, rules: Rules, now: Long): LinearLayout {
    val t = rules.trip(s)!!
    val today = rules.day(now)
    val cost = rules.cost(s)
    val owed = rules.owed(s)
    val packed = cost - owed
    val title: String
    val body: String
    when {
        t.from > today -> {
            title = "Pack for your trip"
            body = "${t.from.short()} to ${t.to.short()}. " +
                if (owed == 0) "All packed. Nothing to make up when you're back." else "Every problem beyond today's goal packs one day."
        }
        t.to >= today -> {
            title = "On your trip"
            body = "Your apps stay open until ${t.to.plusDays(1).short()}. " + if (owed == 0) "Nothing to make up after." else "$owed to make up after, never more than ${Rules.MOST_A_DAY} problems a day."
        }
        else -> {
            title = "Welcome back"
            body = "$owed left to make up from your trip, never more than ${Rules.MOST_A_DAY} problems a day."
        }
    }
    // Two rows of seven at most, so a key never gets too small to see.
    val rows = column()
    (0 until cost).chunked(7).forEachIndexed { r, chunk ->
        val row = line()
        for (i in 0 until 7) row.addView(View(this).apply {
            if (i < chunk.size) background = if (chunk[i] < packed) KeyDrawable(context, context.getColor(R.color.mist), 8f, ring = 0) else KeyDrawable(context, context.getColor(R.color.obsidian), 8f, ring = 0x40FFFFFF)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { if (i < 6) marginEnd = dp(6) }
        })
        rows.addView(if (r == 0) row else row.top(6))
    }
    rows.contentDescription = "$packed of $cost days earned"
    return card(
        line(
            text(title, 20f, face = Face.MEDIUM).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) },
            text("$packed/$cost", 13f, R.color.ash, Face.MONO),
        ),
        text(body, 15f, R.color.ash).top(8),
        rows.top(16),
    )
}
