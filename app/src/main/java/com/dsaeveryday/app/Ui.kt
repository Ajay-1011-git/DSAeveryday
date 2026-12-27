package com.dsaeveryday.app

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The few shared pieces the screens are built from. */

fun Activity.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Activity.column(pad: Int = 0) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
}

fun Activity.text(s: CharSequence, size: Float = 16f, color: Int = R.color.ink, bold: Boolean = false) = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(getColor(color))
    if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

private fun Activity.rounded(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(getColor(color))
    cornerRadius = dp(radius).toFloat()
}

fun Activity.card(vararg children: View) = column(18).apply {
    background = rounded(R.color.card, 18)
    children.forEach { addView(it) }
}

fun Activity.button(label: String, primary: Boolean = true, onClick: () -> Unit) = Button(this).apply {
    text = label
    isAllCaps = false
    textSize = 16f
    stateListAnimator = null
    minHeight = dp(52)
    val fg = getColor(if (primary) R.color.on_accent else R.color.accent)
    setTextColor(fg)
    background = RippleDrawable(ColorStateList.valueOf(fg and 0x33FFFFFF), rounded(if (primary) R.color.accent else R.color.track, 14), null)
    setOnClickListener { onClick() }
}

/** A tappable settings line: a name with its current value under it. */
fun Activity.row(title: String, value: String, onClick: () -> Unit) = column().apply {
    setPadding(0, dp(12), 0, dp(12))
    minimumHeight = dp(56)
    gravity = Gravity.CENTER_VERTICAL
    addView(text(title))
    addView(text(value, 14f, R.color.muted))
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
}

fun <T : View> T.top(a: Activity, margin: Int): T = apply {
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = a.dp(margin) }
}

/** Keeps content clear of the status bar, navigation bar and camera cut-out. */
fun Activity.setInsetContent(v: View) {
    v.setOnApplyWindowInsetsListener { view, insets ->
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(i.left, i.top, i.right, i.bottom)
        } else {
            @Suppress("DEPRECATION")
            view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
        insets
    }
    setContentView(v)
}

fun LocalDate.pretty(): String = format(DateTimeFormatter.ofPattern("d MMMM yyyy"))

fun Activity.openProblem(slug: String) =
    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://leetcode.com/problems/$slug/")))

fun Activity.cantRelax() {
    android.app.AlertDialog.Builder(this)
        .setTitle("Solve today's problem first")
        .setMessage("You can make the rules stricter any time. Making them easier only works once today is done.")
        .setPositiveButton("OK", null)
        .show()
}
