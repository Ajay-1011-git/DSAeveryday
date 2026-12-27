package com.dsaeveryday.app

import android.Manifest
import android.animation.AnimatorInflater
import android.app.Activity
import android.app.Dialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** The shared pieces every screen is built from. */

enum class Face { REGULAR, MEDIUM, MONO }

object Fonts {
    private lateinit var faces: Map<Face, Typeface>

    fun load(ctx: Context) {
        fun font(file: String, weight: Int) =
            Typeface.Builder(ctx.assets, "fonts/$file.ttf").setFontVariationSettings("'wght' $weight").build() ?: Typeface.DEFAULT
        faces = mapOf(Face.REGULAR to font("inter", 400), Face.MEDIUM to font("inter", 500), Face.MONO to font("geistmono", 400))
    }

    operator fun get(f: Face) = faces.getValue(f)
}

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun <T : TextView> T.face(f: Face): T = apply {
    typeface = Fonts[f]
    fontFeatureSettings = "'calt', 'kern', 'liga', 'ss03'"
}

fun Context.text(s: CharSequence, size: Float = 16f, color: Int = R.color.white, face: Face = Face.REGULAR) = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(getColor(color))
    face(face)
    // Large text gets slightly open tracking and tight lines, small text gets room to breathe.
    letterSpacing = if (face == Face.MONO) 0.017f else if (size >= 32f) 0.004f else 0.01f
    setLineSpacing(0f, if (size >= 28f) 1f else 1.12f)
}

/** Small technical facts, separated by pipes. */
fun Context.meta(vararg parts: String) = text(parts.joinToString("  |  "), 12f, R.color.ash, Face.MONO)

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.line(vararg children: View) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    children.forEach { addView(it) }
}

fun Context.key(fill: Int = R.color.ink, radius: Float = 16f, pressed: Int = R.color.obsidian) =
    KeyDrawable(this, getColor(fill), radius, getColor(pressed))

fun Context.card(vararg children: View) = column().apply {
    background = key()
    setPadding(dp(20), dp(20), dp(20), dp(20))
    children.forEach { addView(it) }
}

fun Context.badge(s: String) = text(s, 12f, R.color.white, Face.MEDIUM).apply {
    background = KeyDrawable(context, getColor(R.color.graphite), 6f, ring = 0)
    maxLines = 1
    ellipsize = android.text.TextUtils.TruncateAt.END
    setPadding(dp(8), dp(4), dp(8), dp(4))
    layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) }
}

fun Context.badges(p: Problem) = line(badge("#${p.id}"), badge(p.difficulty), badge(p.category))

/** Light and filled for the one main action, a dark key for the rest. */
fun Context.button(label: String, primary: Boolean = true, onClick: () -> Unit) = Button(this).apply {
    text = label
    isAllCaps = false
    textSize = 15f
    face(Face.MEDIUM)
    minHeight = dp(50)
    minimumHeight = dp(50)
    setPadding(dp(16), dp(8), dp(16), dp(8))
    setTextColor(getColor(if (primary) R.color.iron else R.color.white))
    background = if (primary) KeyDrawable(context, getColor(R.color.mist), 8f, 0xFFBDBDBD.toInt(), 0)
    else key(R.color.obsidian, 8f, R.color.canvas)
    stateListAnimator = AnimatorInflater.loadStateListAnimator(context, R.animator.key_press)
    setOnClickListener { onClick() }
}

/** A settings line: name on the left, current value on the right. */
fun Context.row(title: String, value: String, onClick: () -> Unit) = line(
    text(title, 16f).apply { layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) },
    text(value, 13f, R.color.ash, Face.MONO).apply { gravity = Gravity.END; maxWidth = dp(150); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
    text("›", 18f, R.color.ash).apply { setPadding(dp(10), 0, 0, dp(2)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
).apply {
    minimumHeight = dp(56)
    isClickable = true
    isFocusable = true
    setBackgroundResource(R.drawable.row_press)
    setOnClickListener { onClick() }
}

fun Context.divider() = View(this).apply {
    setBackgroundColor(getColor(R.color.graphite))
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1))
}

fun <T : View> T.top(margin: Int): T = apply {
    val old = layoutParams as? LinearLayout.LayoutParams
    layoutParams = LinearLayout.LayoutParams(old?.width ?: MATCH_PARENT, old?.height ?: WRAP_CONTENT).apply { topMargin = context.dp(margin) }
}

fun Context.input(hintText: String) = EditText(this).apply {
    hint = hintText
    textSize = 16f
    face(Face.REGULAR)
    setTextColor(getColor(R.color.white))
    setHintTextColor(getColor(R.color.ash))
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    background = KeyDrawable(context, 0x0DFFFFFF, 8f, ring = 0x26FFFFFF)
    minHeight = dp(50)
    setPadding(dp(14), dp(8), dp(14), dp(8))
}

/** A checkbox drawn as a key that lights up when it is on. */
fun Context.keyCheck(label: String, on: Boolean) = CheckBox(this).apply {
    buttonDrawable = CheckKey(context)
    background = null
    isChecked = on
    contentDescription = label
    minWidth = dp(48)
    minHeight = dp(48)
}

private class CheckKey(private val ctx: Context) : Drawable() {
    private val off = ctx.key(R.color.obsidian, 6f)
    private val on = KeyDrawable(ctx, ctx.getColor(R.color.mist), 6f, ring = 0)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(2).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ctx.getColor(R.color.ink)
    }
    private var checked = false

    override fun getIntrinsicWidth() = ctx.dp(48)
    override fun getIntrinsicHeight() = ctx.dp(48)
    override fun onBoundsChange(b: android.graphics.Rect) {
        val r = ctx.dp(12)
        for (k in listOf(off, on)) k.setBounds(b.centerX() - r, b.centerY() - r, b.centerX() + r, b.centerY() + r)
    }
    override fun draw(c: Canvas) {
        if (!checked) return off.draw(c)
        on.draw(c)
        val u = ctx.dp(1).toFloat()
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        c.drawPath(Path().apply { moveTo(x - 5 * u, y + 0.5f * u); lineTo(x - 1.5f * u, y + 4 * u); lineTo(x + 5 * u, y - 3.5f * u) }, tick)
    }
    override fun isStateful() = true
    override fun onStateChange(state: IntArray): Boolean {
        checked = android.R.attr.state_checked in state
        invalidateSelf()
        return true
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** App name and logo in a floating bar, with a short note on the right. */
fun Context.navBar(note: String?) = line(
    ImageView(this).apply { setImageResource(R.drawable.ic_logo); layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)) },
    text(getString(R.string.app_name), 13f, R.color.white, Face.MEDIUM).apply {
        setPadding(dp(10), 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
    },
).apply {
    if (note != null) addView(text(note, 12f, R.color.mist, Face.MONO))
    setPadding(0, dp(12), 0, dp(12))
}

/** Back button and title for the screens below the main one. */
fun Activity.titleBar(title: String) = line(
    button("←", primary = false) { finish() }.apply {
        contentDescription = "Back"
        textSize = 18f
        minWidth = dp(48); minimumWidth = dp(48); minHeight = dp(48); minimumHeight = dp(48)
        setPadding(0, 0, 0, dp(2))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    },
    text(title, 24f, face = Face.MEDIUM).apply { setPadding(dp(16), 0, 0, 0) },
)

/** Calls back with the space taken by the status bar, navigation bar, keyboard and camera cut-out. */
fun View.onInsets(apply: View.(left: Int, top: Int, right: Int, bottom: Int) -> Unit) {
    setOnApplyWindowInsetsListener { v, i ->
        if (Build.VERSION.SDK_INT >= 30) {
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.apply(b.left, b.top, b.right, b.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.apply(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
        }
        i
    }
}

/** Lets [page] draw behind the status and navigation bars, on every Android version. */
fun Activity.edgeToEdge(page: View): View {
    // Android 15 draws behind the system bars by itself. Older versions have to be asked.
    if (Build.VERSION.SDK_INT >= 30) {
        @Suppress("DEPRECATION")
        window.setDecorFitsSystemWindows(false)
        // Light icons on our dark screens, whatever theme the phone uses.
        val dark = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.decorView.post { window.insetsController?.setSystemBarsAppearance(0, dark) }
    } else @Suppress("DEPRECATION") {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    return page
}

/** Scrolls [page], dimming what passes under the status icons and the navigation buttons. */
fun Activity.scrolling(page: View): View {
    val shade = View(this).apply { setBackgroundColor(0xF7040506.toInt()); alpha = 0f }
    val scroll = ScrollView(this).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        defaultFocusHighlightEnabled = false
        addView(page)
        setOnScrollChangeListener { _, _, y, _, _ -> shade.alpha = (y / dp(24).toFloat()).coerceIn(0f, 1f) }
    }
    val floor = View(this).apply { setBackgroundColor(0xF7040506.toInt()) }
    return edgeToEdge(FrameLayout(this).apply {
        addView(scroll)
        addView(shade, FrameLayout.LayoutParams(MATCH_PARENT, 0))
        addView(floor, FrameLayout.LayoutParams(MATCH_PARENT, 0, Gravity.BOTTOM))
        shade.onInsets { _, t, _, _ -> layoutParams = layoutParams.apply { height = t } }
        floor.onInsets { _, _, _, b -> layoutParams = layoutParams.apply { height = b } }
    })
}

/** Our own dialog: a key-shaped panel at the bottom, within reach of a thumb. */
fun Activity.panel(title: String, body: String? = null, fill: LinearLayout.(Dialog) -> Unit): Dialog {
    val dialog = Dialog(this, R.style.PanelDialog)
    val box = column().apply {
        background = key(R.color.obsidian, 20f, R.color.obsidian)
        setPadding(dp(20), dp(22), dp(20), dp(20))
        addView(text(title, 22f, face = Face.MEDIUM))
        if (body != null) addView(text(body, 15f, R.color.ash).top(8))
        fill(dialog)
    }
    dialog.setContentView(column().apply { setPadding(dp(12), 0, dp(12), dp(16)); addView(box) })
    dialog.window!!.apply {
        setLayout(MATCH_PARENT, WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        @Suppress("DEPRECATION")
        setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    dialog.show()
    return dialog
}

/** A panel for picking one of a few values. */
fun Activity.choose(title: String, body: String?, options: List<String>, current: Int, onPick: (Int) -> Unit) = panel(title, body) { dialog ->
    options.forEachIndexed { i, label ->
        addView(button(label, primary = i == current) { dialog.dismiss(); onPick(i) }.apply { if (i == current) contentDescription = "$label, selected" }.top(if (i == 0) 18 else 8))
    }
}

fun Activity.cantRelax() {
    panel("Meet today's goal first", "You can make the rules stricter any time. Making them easier only works once today is done.") { d ->
        addView(button("OK") { d.dismiss() }.top(20))
    }
}

/** Always possible. A lower number waits for the next day unless today is already done. */
fun Activity.changeGoal(store: Store, to: Int) {
    store.changeGoal(to)
    if (store.goal == to) return
    panel("$to a day from ${clock(store.dayStartHour * 60)}", "Saved. Today still needs ${store.goal}, and the new number starts when your apps next lock.") { d ->
        addView(button("OK") { d.dismiss() }.top(20))
    }
}

fun LocalDate.pretty(): String = format(DateTimeFormatter.ofPattern("d MMM yyyy"))

fun clock(minutes: Int) = "%d:%02d %s".format((minutes / 60 + 11) % 12 + 1, minutes % 60, if (minutes < 720) "am" else "pm")

fun Activity.openProblem(slug: String) =
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://leetcode.com/problems/$slug/")))

/** Accepts a whole profile link as well as the name alone. */
fun username(typed: String) = typed.trim().trimEnd('/').substringAfterLast('/')

/** Android's own question the first time, then the settings page once it no longer asks. */
fun Activity.askNotifications(store: Store) {
    if (Build.VERSION.SDK_INT < 33) return
    if (store.askedNotifications && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    else requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    store.askedNotifications = true
}

fun Activity.pickReminder(store: Store, done: () -> Unit) {
    TimePickerDialog(this, { _, h, m ->
        val t = h * 60 + m
        if (t > Reminder.LATEST || t < store.dayStartHour * 60)
            Toast.makeText(this, "Pick a time before 9 pm, while you still have energy.", Toast.LENGTH_LONG).show()
        else { store.reminder = t; Reminder.schedule(this); done() }
    }, store.reminder / 60, store.reminder % 60, false).show()
}
