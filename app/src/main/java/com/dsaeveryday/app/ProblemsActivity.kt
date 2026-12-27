package com.dsaeveryday.app

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout

/** The whole list. Solved problems tick themselves; older ones can be ticked by hand. */
class ProblemsActivity : Activity() {
    private lateinit var store: Store

    private class Group(val view: View, val rows: List<Pair<View, String>>)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        val s = store.state()
        val page = column()
        page.addView(titleBar(store.list.title))
        page.addView(text("Tick what you've already finished on neetcode.io. This only updates your progress. Your apps unlock when LeetCode accepts a solution.", 15f, R.color.ash).top(16))
        val search = input("Search problems")
        page.addView(search.top(16))

        val groups = store.problems.groupBy { it.category }.map { (category, problems) ->
            val count = text("", 12f, R.color.ash, Face.MONO)
            fun recount() { val now = store.state().solved; count.text = "${problems.count { it.slug in now }}/${problems.size}" }
            recount()
            val card = card().apply { setPadding(dp(6), dp(6), dp(16), dp(6)) }
            val rows = problems.map { p ->
                val row = problemRow(p, p.slug in s.solved, p.slug in s.skipped && p.slug !in s.solved, ::recount)
                card.addView(row)
                row to "${p.title} ${p.id} ${p.category} ${p.difficulty}".lowercase()
            }
            val group = column().apply {
                addView(line(
                    text(category, 18f, face = Face.MEDIUM).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) },
                    count,
                ).apply { setPadding(dp(4), 0, dp(4), 0) })
                addView(card.top(10))
            }
            page.addView(group.top(28))
            Group(group, rows)
        }
        val none = text("No problem matches that search.", 15f, R.color.ash).apply { visibility = View.GONE }
        page.addView(none.top(24))
        search.onType { q -> none.show(!filter(groups, q)) }

        page.onInsets { l, t, r, bottom -> setPadding(l + dp(16), t + dp(12), r + dp(16), bottom + dp(24)) }
        setContentView(scrolling(page))
    }

    /** Returns whether anything is left to show. */
    private fun filter(groups: List<Group>, q: String): Boolean {
        for (g in groups) {
            g.rows.forEach { (row, words) -> row.show(q in words) }
            g.view.show(g.rows.any { (_, words) -> q in words })
        }
        return groups.any { it.view.visibility == View.VISIBLE }
    }

    private fun problemRow(p: Problem, solved: Boolean, skipped: Boolean, changed: () -> Unit): View {
        val box = keyCheck("${p.title} solved", solved)
        box.setOnClickListener {
            val now = Store.now()
            if (box.isChecked) store.update { it.copy(solved = it.solved + (p.slug to now)) }
            else {
                val s = store.state()
                val rules = store.rules
                // A slip of the finger can be undone the same day. Otherwise unticking would turn a repeat into a new problem.
                val slip = rules.day(s.solved[p.slug] ?: now) == rules.day(now) && s.credits.none { it.slug == p.slug }
                if (slip || store.mayRelax()) store.update { it.copy(solved = it.solved - p.slug) }
                else { box.isChecked = true; cantRelax() }
            }
            changed()
            ProgressWidget.refresh(this)
        }
        val label = column().apply {
            setPadding(dp(4), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            addView(text(p.title))
            addView(text(p.difficulty + (if (p.premium) ", needs LeetCode Premium" else "") + if (skipped) ", skipped" else "", 13f, R.color.ash))
            setBackgroundResource(R.drawable.row_press)
            isClickable = true
            isFocusable = true
            setOnClickListener { openProblem(p.slug) }
        }
        return line(box, label, text("#${p.id}", 12f, R.color.ash, Face.MONO)).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) }
    }
}

fun View.show(on: Boolean) { visibility = if (on) View.VISIBLE else View.GONE }

fun EditText.onType(change: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun afterTextChanged(e: Editable) = change(e.toString().trim().lowercase())
    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
})
