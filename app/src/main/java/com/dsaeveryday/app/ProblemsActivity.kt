package com.dsaeveryday.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView

/** The whole list. Solved problems tick themselves; older ones can be ticked by hand. */
class ProblemsActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val store = Store.get(this)
        val s = store.state()
        val page = column(20)
        page.addView(text("NeetCode 150", 28f, bold = true))
        page.addView(text("Tick what you've already finished on neetcode.io. Ticking here only updates your progress. Your apps unlock when LeetCode accepts a solution.", 15f, R.color.muted).top(this, 6))
        for ((category, problems) in store.problems.groupBy { it.category }) {
            page.addView(text(category, 18f, bold = true).top(this, 24))
            for (p in problems) page.addView(line(store, p, p.slug in s.solved))
        }
        setInsetContent(ScrollView(this).apply { addView(page) })
    }

    private fun line(store: Store, p: Problem, solved: Boolean): LinearLayout {
        val box = CheckBox(this).apply {
            isChecked = solved
            contentDescription = "${p.title} solved"
            minHeight = dp(48)
            minWidth = dp(48)
        }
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
            ProgressWidget.refresh(this)
        }
        val label = column().apply {
            setPadding(dp(8), dp(8), 0, dp(8))
            addView(text(p.title))
            addView(text(p.difficulty + if (p.premium) ", needs LeetCode Premium" else "", 13f, R.color.muted))
            isClickable = true
            setOnClickListener { openProblem(p.slug) }
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(box)
            addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }
}
