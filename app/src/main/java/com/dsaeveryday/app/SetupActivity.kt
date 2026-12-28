package com.dsaeveryday.app

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * The walkthrough shown the first time the app opens, and again from settings. One thing per page, and every
 * page that needs a phone setting opens it directly and moves on by itself once it is on.
 */
class SetupActivity : Activity() {
    private enum class Step { WELCOME, LIST, ACCOUNT, APPS, LOCK, BATTERY, REMINDER, LOOK, READY }

    private lateinit var store: Store
    private lateinit var picture: Picture
    private lateinit var trail: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var holder: FrameLayout
    private lateinit var buttons: LinearLayout
    private var step = Step.WELCOME
    /** Opened again from settings, where today's lock still limits what can be changed. */
    private var again = false
    /** Opened from the main screen to fix one thing. */
    private var only = false
    private var wasOn = false
    private var apps: List<AppEntry>? = null
    private val move = PathInterpolator(0.2f, 0f, 0f, 1f)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        again = store.setupDone
        // Written down, so entering a username later on doesn't look like an app set up long ago.
        if (again) store.setupDone = true else store.setupStep = store.setupStep
        step = Step.entries[b?.getInt(STEP) ?: if (intent.hasExtra(STEP)) intent.getIntExtra(STEP, 0) else if (again) 0 else store.setupStep.coerceIn(0, Step.entries.size - 1)]
        only = intent.hasExtra(STEP)
        path = Path.entries.firstOrNull { it.name == store.lockPath } ?: if (fromFile()) Path.TRY_ONCE else Path.SWITCH
        AppsActivity.beginChanges(store)

        picture = Picture(this)
        trail = LinearLayout(this).apply { gravity = Gravity.CENTER }
        holder = FrameLayout(this)
        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            defaultFocusHighlightEnabled = false
            addView(holder)
        }
        buttons = column()
        val page = column().apply {
            addView(picture, LinearLayout.LayoutParams(MATCH_PARENT, resources.displayMetrics.heightPixels * 27 / 100))
            addView(trail.top(20))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(buttons)
        }
        page.onInsets { l, t, r, bottom ->
            picture.inset = t
            // The keyboard needs the room more than the picture does.
            val typing = Build.VERSION.SDK_INT >= 30 && rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
            picture.show(!typing)
            trail.setPadding(0, if (typing) t else 0, 0, dp(12))
            holder.setPadding(l + dp(20), 0, r + dp(20), 0)
            buttons.setPadding(l + dp(20), dp(12), r + dp(20), bottom + dp(16))
        }
        setContentView(edgeToEdge(page))
        show(0)
        thread {
            val found = findApps()
            runOnUiThread { if (!isDestroyed) { apps = found; if (step == Step.APPS) show(0) } }
        }
    }

    override fun onSaveInstanceState(out: Bundle) { out.putInt(STEP, step.ordinal); super.onSaveInstanceState(out) }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i) }

    /** Back from a settings page: move on if it worked, otherwise show what is still needed. */
    override fun onResume() {
        super.onResume()
        waitingFor = null
        LockService.start(this)
        val on = isOn(step)
        if (on && !wasOn && step in SWITCHES) { wasOn = true; show(0); picture.postDelayed({ if (!isDestroyed && isOn(step)) next() }, 900) }
        else if (step in SWITCHES || step == Step.LOOK || step == Step.READY) show(0)
    }

    private fun isOn(s: Step): Boolean = when (s) {
        Step.LOCK -> LockService.isOn(this)
        Step.BATTERY -> getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        Step.REMINDER -> Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        else -> false
    }

    private fun next() = if (only) leave() else go(step.ordinal + 1)

    private fun go(to: Int) {
        val forward = to > step.ordinal
        step = Step.entries[to]
        if (!again) store.setupStep = to
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(holder.windowToken, 0)
        show(if (forward) 1 else -1)
    }

    /** Draws the current step. With a [direction] it slides in while the old one leaves. */
    private fun show(direction: Int) {
        wasOn = isOn(step)
        val body = column().apply { setPadding(0, dp(8), 0, dp(12)) }
        buttons.removeAllViews()
        body.build()
        trail()
        picture.show(store, if (step == Step.WELCOME) 1.1f else step.ordinal / (Step.entries.size - 1f), step == Step.READY)
        val old = if (direction != 0) holder.getChildAt(holder.childCount - 1) else null
        while (holder.childCount > (if (old == null) 0 else 1)) holder.removeViewAt(0)
        holder.addView(body, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (direction == 0) return
        scroll.scrollTo(0, 0)
        val far = dp(48) * direction.toFloat()
        old?.animate()?.translationX(-far)?.alpha(0f)?.setDuration(180)?.setInterpolator(move)?.withLayer()?.withEndAction { holder.removeView(old) }
        body.alpha = 0f
        body.translationX = far
        body.animate().translationX(0f).alpha(1f).setStartDelay(90).setDuration(420).setInterpolator(move).withLayer()
    }

    /** One small square per step, like the pieces of the picture. */
    private fun trail() {
        trail.removeAllViews()
        trail.contentDescription = "Step ${step.ordinal + 1} of ${Step.entries.size}"
        Step.entries.forEach { s ->
            val color = if (s == step) store.style.hot else if (s < step) getColor(R.color.mist) else 0x33FFFFFF
            trail.addView(View(this).apply { setBackgroundColor(color) }, LinearLayout.LayoutParams(dp(if (s == step) 20 else 8), dp(8)).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
    }

    private fun LinearLayout.headline(big: String, small: String) {
        addView(text(big, 32f))
        addView(text(small, 16f, R.color.mist).top(8))
    }

    private fun main(label: String, act: () -> Unit): Button = button(label, onClick = act).also { buttons.addView(it.top(0)) }
    private fun other(label: String, act: () -> Unit) { buttons.addView(button(label, primary = false, onClick = act).top(8)) }

    private fun LinearLayout.build() = when (step) {
        Step.WELCOME -> {
            headline("Solve first.\nScroll after.", "Distracting apps stay locked until you've solved today's problems.")
            addView(steps(listOf("Solve on your laptop", "Your phone sees it on LeetCode", "Your apps open for the day")).top(20))
            main(if (again) "Go through setup" else "Set it up") { next() }
            if (again) other("Close") { leave() }
            else buttons.addView(text("Takes about two minutes", 13f, R.color.mist).apply { gravity = Gravity.CENTER }.top(12))
        }
        Step.LIST -> list()
        Step.ACCOUNT -> account()
        Step.APPS -> apps()
        Step.LOCK -> lock()
        Step.BATTERY -> {
            headline("Keep it running", if (wasOn) "Your phone won't close the lock to save battery." else "Phones close apps like this one to save battery, and the lock would quietly stop. It uses almost none.")
            if (wasOn) main("Continue") { next() }
            else {
                main("Allow") { open(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName"))) }
                other("Not now") { next() }
            }
        }
        Step.REMINDER -> {
            headline("Remember early", "One reminder a day, before you're tired. It stays quiet once you've met your goal.")
            addView(card(row("Remind me at", clock(store.reminder)) { pickReminder(store) { show(0) } }).apply { setPadding(dp(20), dp(4), dp(20), dp(4)) }.top(20))
            if (wasOn) main("Continue") { next() }
            else {
                main("Turn on the reminder") { askNotifications(store) }
                other("Not now") { next() }
            }
        }
        Step.LOOK -> look()
        Step.READY -> ready()
    }

    private fun LinearLayout.list() {
        headline("What are you solving?", "You can switch later without losing progress.")
        val options = column()
        ProblemList.entries.forEach { l ->
            val on = l == store.list
            options.addView(column().apply {
                background = if (on) KeyDrawable(context, getColor(R.color.mist), 14f, 0xFFBDBDBD.toInt(), 0) else key(radius = 14f)
                setPadding(dp(18), dp(14), dp(18), dp(14))
                addView(text(l.title, 18f, if (on) R.color.ink else R.color.white, Face.MEDIUM))
                addView(text(l.about, 14f, if (on) R.color.iron else R.color.ash).top(2))
                contentDescription = "${l.title}. ${l.about}" + if (on) ". Chosen" else ""
                isClickable = true
                isFocusable = true
                setOnClickListener { if (l != store.list) { store.list = l; changed() } }
            }.top(if (options.childCount == 0) 0 else 8))
        }
        addView(options.top(20))
        addView(text("Problems per day", 16f, face = Face.MEDIUM).top(20))
        val goals = LinearLayout(context)
        for (n in 1..4) goals.addView(button("$n", primary = n == store.chosenGoal) {
            changeGoal(store, n)
            changed()
        }.apply {
            contentDescription = "$n a day" + if (n == store.chosenGoal) ", chosen" else ""
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (n > 1) marginStart = dp(8) }
        })
        addView(goals.top(10))
        main("Continue") { next() }
    }

    private fun LinearLayout.account() {
        if (store.username.isNotEmpty() && !store.mayRelax()) {
            headline("Your LeetCode", "Connected as ${store.username}. You can change it once today's goal is met.")
            main("Continue") { next() }
            return
        }
        headline("Your LeetCode", "Your username is the last part of your profile link: leetcode.com/u/name. The app never needs your password.")
        val field = input("Username").apply { setText(store.username); imeOptions = EditorInfo.IME_ACTION_DONE }
        val status = text("", 15f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; visibility = View.GONE }
        addView(field.top(20))
        addView(status.top(12))
        lateinit var go: Button
        go = main("Connect") { connect(field, status, go) }
        field.setOnEditorActionListener { _, _, _ -> if (go.isEnabled) go.performClick(); true }
    }

    private fun connect(field: EditText, status: TextView, go: Button) {
        val name = username(field.text.toString())
        fun say(s: String) { status.text = s; status.visibility = View.VISIBLE }
        if (name.isEmpty()) return say("Enter your username.")
        go.isEnabled = false
        go.text = "Looking you up…"
        thread {
            val r = LeetCode.fetch(name)
            if (r is Fetched.Ok) {
                if (name != store.username) { store.username = name; store.update { it.copy(lastProcessed = 0) } }
                store.update { store.rules.apply(it, r.submissions, Store.now()) }
            }
            runOnUiThread {
                if (isDestroyed || step != Step.ACCOUNT) return@runOnUiThread
                go.isEnabled = true
                go.text = "Connect"
                when (r) {
                    Fetched.NoSuchUser -> say("LeetCode has no user called $name.")
                    Fetched.Failed -> say("Couldn't reach LeetCode. Check your internet and try again.")
                    is Fetched.Ok -> {
                        if (!again && store.blocked.isEmpty())
                            store.blocked = Lockable.DEFAULT.filter { packageManager.getLaunchIntentForPackage(it) != null }.toSet()
                        ProgressWidget.refresh(this)
                        next()
                    }
                }
            }
        }
    }

    private fun LinearLayout.apps() {
        val found = store.problems.count { it.slug in store.state().solved }
        headline("What distracts you?", (if (found > 0) "Found $found of your solved problems. You can tick older ones later.\n\n" else "") +
            "Ticked apps stay locked until you've met the day's goal. Calls, messages, maps and payments always work.")
        val all = this@SetupActivity.apps
        if (all == null) addView(text("Finding your apps…", 15f, R.color.mist).top(20))
        else {
            val blocked = store.blocked
            val shown = all.filter { it.social || it.pkg in blocked }.sortedBy { it.pkg !in blocked }
            if (shown.isNotEmpty()) addView(card().apply {
                setPadding(dp(16), dp(6), dp(6), dp(6))
                shown.forEach { addView(appRow(it, it.pkg in blocked) {}) }
            }.top(20))
            addView(button("Add another app", primary = false) { startActivity(AppsActivity.adding(context)) }.top(12))
        }
        main("Continue") { next() }
    }

    private fun LinearLayout.lock() {
        val need = Access.missing(context)
        if (need == null) {
            headline("The lock is on", "It only sees which app is open, not what's in it.")
            main("Continue") { next() }
            return
        }
        // What the phone calls it, so the page that opens looks expected.
        val called = if (need == Access.SEE) "Usage access" else if (samsung) "Appear on top" else "Display over other apps"
        val title = if (need == Access.SHOW) "Let the lock\nshow itself" else if (Build.VERSION.SDK_INT < 29) "Turn on\nthe app lock" else "One more\nswitch"
        val app = getString(R.string.app_name)
        // Once the first switch has worked, the second isn't held back either.
        val held = need == Access.SHOW
        when (if (held) path else Path.SWITCH) {
            // Android only offers the way out after the switch has been tried once.
            Path.TRY_ONCE -> {
                headline(title, "The switch looks greyed out at first, because this app came from a file. Tap it anyway, and your phone will offer a way to allow it.")
                addView(steps(listOf("Tap the grey $app", "Close the message and come back")).top(20))
                main("Open the switch") { openLock(need) }
                other("Not now") { next() }
            }
            Path.APP_INFO -> {
                headline("Allow the switch", "Now tell your phone this app may use the greyed out switch. You only do this once.")
                addView(steps(listOf("Tap ⋮ at the top right", "Tap Allow restricted settings", "Confirm it's you, then come back")).top(20))
                main("Open App info") { openAppInfo() }
                other("Back to the switch") { path = Path.SWITCH; show(0) }
            }
            Path.SWITCH -> {
                headline(title, if (need == Access.SHOW) "Your phone calls this \"$called\". It's only used to open the lock screen when you open a blocked app."
                    else "\"$called\" tells the app which app is open. It can't see what's on your screen.")
                addView(steps(listOf("Find $app", "Switch it on")).top(20))
                main("Open the switch") { openLock(need) }
                if (held && Build.VERSION.SDK_INT >= 35 && (triedSwitch || fromFile())) other("The switch is greyed out") { path = Path.APP_INFO; show(0) }
                other("Not now") { next() }
            }
        }
    }

    private val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    /** What stands between the person and the switch. */
    private enum class Path { TRY_ONCE, APP_INFO, SWITCH }

    /**
     * Android 15 and newer hold these switches back for apps installed from a file, until it's allowed once in App info.
     * An app can't ask whether that has happened yet, so the guide remembers how far the person has come.
     */
    private var path = Path.SWITCH
        set(v) { field = v; store.lockPath = v.name }
    private var triedSwitch = false

    private fun fromFile() = Build.VERSION.SDK_INT >= 35 && runCatching {
        packageManager.getInstallSourceInfo(packageName).packageSource in
            setOf(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
    }.getOrDefault(false)

    private fun steps(what: List<String>) = card().apply {
        setPadding(dp(16), dp(8), dp(16), dp(8))
        what.forEachIndexed { i, s ->
            addView(line(
                text("${i + 1}", 14f, R.color.canvas, Face.MEDIUM).apply {
                    gravity = Gravity.CENTER
                    background = KeyDrawable(context, store.style.hot, 6f, ring = 0)
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                },
                text(s, 16f).apply { setPadding(dp(14), dp(10), 0, dp(10)); layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) },
            ))
        }
    }

    private fun openLock(need: Access) {
        waitingFor = need
        if (path == Path.TRY_ONCE) path = Path.APP_INFO
        triedSwitch = true
        // Started now, so it can notice the switch and bring the person back.
        LockService.start(this)
        val page = need.settings(this)
        // A few phones only know the page without our name.
        if (runCatching { startActivity(Intent(page).addFlags(APART)) }.isFailure) open(Intent(page.action).addFlags(APART))
        Toast.makeText(this, "Find ${getString(R.string.app_name)} and switch it on", Toast.LENGTH_LONG).show()
    }

    private fun openAppInfo() {
        path = Path.SWITCH
        open(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")).addFlags(APART))
    }

    private fun open(i: Intent) {
        runCatching { startActivity(i) }.onFailure { runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } }
    }

    private fun LinearLayout.look() {
        headline("See it everywhere", "A picture of your progress. Every piece is a problem, and only you know that.")
        val picker = StylePicker(context, store, store.rules.available().size, resources.displayMetrics.widthPixels - dp(40), store.rules.available().size * 45 / 100, shape = 0.68f) { store.style = it; changed() }
        picker.mark(store.style)
        addView(picker.top(20))
        if (hasWallpaper()) addView(text("Your wallpaper is set.", 15f, R.color.mist).top(16))
        if (hasWidget()) addView(text("Your widget is on the home screen.", 15f, R.color.mist).top(12))
        // Side by side, so both are in view without scrolling.
        val left = listOfNotNull(
            if (!hasWallpaper() && canWallpaper()) button("Set wallpaper", primary = false) { replaceWallpapers { show(0) } } else null,
            if (!hasWidget() && canWidget()) button("Add widget", primary = false) {
                AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, ProgressWidget::class.java), null, null)
            } else null,
        )
        if (left.isNotEmpty()) addView(LinearLayout(context).apply {
            left.forEachIndexed { i, b -> addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(10) }) }
        }.top(14))
        main("Continue") { next() }
    }

    private fun canWallpaper() = android.app.WallpaperManager.getInstance(this).isSetWallpaperAllowed
    private fun hasWallpaper() = Wallpaper.live(this)
    private fun canWidget() = AppWidgetManager.getInstance(this).isRequestPinAppWidgetSupported
    private fun hasWidget() = AppWidgetManager.getInstance(this).getAppWidgetIds(ComponentName(this, ProgressWidget::class.java)).isNotEmpty()

    private fun LinearLayout.ready() {
        val locked = isOn(Step.LOCK)
        val left = store.rules.leftToday(store.state(), Store.now())
        val connected = store.username.isNotEmpty()
        headline(if (locked && connected) "You're ready" else "Almost there", when {
            !connected -> "Add your LeetCode username so the app can see what you solve."
            !locked -> "Nothing is locked until the app lock is on."
            store.rules.doneToday(store.state(), Store.now()) -> "Today is already done. Your apps lock again at ${clock(store.dayStartHour * 60)}."
            else -> "Solve $left ${if (left == 1) "problem" else "problems"} today and your apps open."
        })
        val rows = listOfNotNull(
            Triple("LeetCode", if (connected) store.username else "add", Step.ACCOUNT),
            Triple("App lock", if (locked) "on" else "turn on", Step.LOCK),
            Triple("Keep it running", if (isOn(Step.BATTERY)) "on" else "turn on", Step.BATTERY),
            Triple("Daily reminder", if (isOn(Step.REMINDER)) clock(store.reminder) else "turn on", Step.REMINDER),
            if (canWallpaper()) Triple("Wallpaper", if (hasWallpaper()) "on" else "off", Step.LOOK) else null,
            if (canWidget()) Triple("Widget", if (hasWidget()) "on" else "off", Step.LOOK) else null,
        )
        addView(card().apply {
            setPadding(dp(20), dp(4), dp(20), dp(4))
            rows.forEachIndexed { i, (name, value, to) ->
                if (i > 0) addView(divider())
                addView(row(name, value) { go(to.ordinal) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        }.top(20))
        if (connected) main("Start") { store.setupDone = true; ProgressWidget.refresh(context); leave() }
        else main("Add my username") { go(Step.ACCOUNT.ordinal) }
    }

    private fun changed() { ProgressWidget.refresh(this); show(0) }

    private fun leave() {
        if (store.setupDone && isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) = Unit

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (step.ordinal > 0 && !only) go(step.ordinal - 1) else leave() }

    companion object {
        /** Settings opens beside this app, not inside it, so tapping the app's icon always leads back to the guide. */
        private const val APART = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

        private const val STEP = "step"
        private val SWITCHES = setOf(Step.LOCK, Step.BATTERY, Step.REMINDER)
        /** What the person is off turning on, so the app can bring them straight back. */
        @Volatile var waitingFor: Access? = null

        /** Opens on the page for the app lock. */
        fun lock(ctx: Context): Intent = Intent(ctx, SetupActivity::class.java).putExtra(STEP, Step.LOCK.ordinal)

        fun back(ctx: Context): Intent = Intent(ctx, SetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    /** The chosen artwork, filling up a little with every step until it shows real progress. */
    private class Picture(ctx: Context) : View(ctx) {
        var inset = 0
            set(v) { if (field != v) { field = v; art = null; invalidate() } }
        private var art: Artwork? = null
        private var pieces = 0
        private var look: Artwork.Look? = null
        private var filled = 0f
        private var motion: ValueAnimator? = null

        fun show(store: Store, part: Float, real: Boolean) {
            val count = store.rules.available().size
            val now = Wallpaper.look(store, Store.now())
            val target = if (real) now.solved.toFloat() else maxOf(now.solved.toFloat(), count * part * 0.6f)
            val restyled = look != null && (look?.style != now.style || pieces != count)
            if (pieces != count) { pieces = count; art = null }
            val first = look == null
            look = if (real) now else now.copy(due = store.goal, done = false)
            setBackgroundColor(ground())
            (parent as? View)?.setBackgroundColor(ground())
            if (!first && !restyled && filled == target) return invalidate()
            val from = if (first || restyled) 0f else filled
            motion?.cancel()
            motion = ValueAnimator.ofFloat(from, target).apply {
                duration = 1100
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener { filled = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        private fun ground() = look?.let { Artwork.skin(it).ground } ?: 0

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { art = null }

        override fun onDraw(c: Canvas) {
            val now = look ?: return
            val top = inset + context.dp(12)
            if (width == 0 || height - top < width / 6) return
            val a = art ?: Artwork(width, height - top, pieces, compact = true).also { art = it }
            c.translate(0f, top.toFloat())
            c.clipRect(0, 0, width, height - top)
            val n = filled.toInt()
            a.draw(c, now.copy(solved = n, due = minOf(now.due, pieces - n)), 0f)
        }

        override fun onDetachedFromWindow() { motion?.cancel(); super.onDetachedFromWindow() }
    }
}
