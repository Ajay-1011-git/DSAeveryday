package com.dsaeveryday.app

import android.animation.ValueAnimator
import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** Style, preview and setup for the lock and home screen artwork. */
class WallpaperActivity : Activity() {
    private lateinit var store: Store
    private lateinit var picture: ArtView
    private lateinit var caption: TextView
    private lateinit var controls: LinearLayout
    private lateinit var about: TextView
    private var solved: Int? = null
    private lateinit var styles: StylePicker

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store.get(this)
        val (sw, sh) = Wallpaper.screenSize(this)
        val w = resources.displayMetrics.widthPixels * 62 / 100
        val h = w * sh / sw
        val able = store.rules.available()

        val page = column()
        page.addView(titleBar("Lock and home screen"))
        page.addView(text("A picture that changes as you solve. Only you know what it means.", 15f, R.color.ash).top(16))
        picture = ArtView(this, w, h, able.size).apply {
            contentDescription = "Preview of the wallpaper. Tap to play the unlock."
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(24).toFloat())
            }
            foreground = KeyDrawable(context, 0, 24f)
            layoutParams = LinearLayout.LayoutParams(w, h).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(20) }
            setOnClickListener { play() }
            look = Wallpaper.look(store, Store.now())
        }
        styles = StylePicker(this, store, able.size, resources.displayMetrics.widthPixels - dp(32)) { choose(it) }
        page.addView(styles.top(20))
        page.addView(picture)
        caption = text("", 14f, R.color.ash).apply { gravity = Gravity.CENTER }
        page.addView(caption.top(14))
        page.addView(SeekBar(this).apply {
            max = able.size
            progress = able.count { it.slug in store.state().solved }
            contentDescription = "Preview another number of solved problems"
            minimumHeight = dp(48)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, v: Int, byUser: Boolean) { if (byUser) { solved = v; preview() } }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }.top(4))

        controls = column()
        page.addView(controls.top(12))
        about = text("", 15f, R.color.ash)
        page.addView(card(
            text("How to read it", 18f, face = Face.MEDIUM),
            about.top(8),
            text("The background turns green once today's goal is met.", 15f, R.color.ash).top(8),
        ).top(24))
        page.onInsets { l, t, r, bottom -> setPadding(l + dp(16), t + dp(12), r + dp(16), bottom + dp(24)) }
        setContentView(scrolling(page))
        choose(store.style)
    }

    override fun onResume() {
        super.onResume()
        renderControls()
    }

    private fun choose(style: Style) {
        val changed = style != store.style
        store.style = style
        styles.mark(style)
        about.text = style.about
        preview()
        picture.play()
        if (changed) ProgressWidget.refresh(this)
    }

    /** Shows today's real picture until the slider is moved. */
    private fun preview() {
        val n = solved
        caption.text = if (n == null) "This is you right now. Tap to see the unlock." else "$n solved. Tap to see the unlock."
        picture.look = Wallpaper.look(store, Store.now(), n)
    }

    private fun renderControls() {
        controls.removeAllViews()
        if (!WallpaperManager.getInstance(this).isSetWallpaperAllowed) {
            controls.addView(text("This phone doesn't let apps change the wallpaper.", 15f))
            return
        }
        val live = Wallpaper.live(this)
        if (!live && !store.wallpaperOn) {
            controls.addView(button("Use on my phone") { replaceWallpapers(::renderControls) })
            return
        }
        if (live) controls.addView(text("On. Your screens change by themselves.", 16f).apply { gravity = Gravity.CENTER })
        else {
            controls.addView(text("Your lock screen is set. Add the home screen to get the unlock animation.", 16f).apply { gravity = Gravity.CENTER })
            controls.addView(button("Set the home screen") { openWallpaperPicker() }.top(12))
        }
        if (store.wallpaperOn && !live) controls.addView(button("Stop changing it", primary = false) { Wallpaper.turnOff(this); renderControls() }.top(8))
        if (live) controls.addView(text("To stop, choose another wallpaper in your phone's settings.", 14f, R.color.ash).apply { gravity = Gravity.CENTER }.top(8))
    }
}

/** With [crop], shows only the lower part of a phone-shaped picture, for the small choices. */
class ArtView(ctx: Context, w: Int, h: Int, pieces: Int, crop: Float = 0f) : View(ctx) {
    private val art = Artwork(w, if (crop > 0) (w * crop).toInt() else h, pieces)
    private val room = if (crop > 0) w * crop - h else 0f
    var look: Artwork.Look? = null
        set(v) { field = v; invalidate() }
    private var t = 0f
    private var motion: ValueAnimator? = null

    /** To the home screen form, a pause, then back. */
    fun play() {
        motion?.cancel()
        motion = ValueAnimator.ofFloat(0f, 1f, 1f, 0f).apply {
            duration = Wallpaper.MOTION_MS * 3
            startDelay = 500
            interpolator = LinearInterpolator()
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val now = look ?: return
        // Tiles and the town reach the very bottom; the others sit nearer the middle.
        c.translate(0f, -room * if (now.style == Style.TILES || now.style == Style.TOWN) 1f else 0.7f)
        art.draw(c, now, t)
    }

    override fun onDetachedFromWindow() { motion?.cancel(); super.onDetachedFromWindow() }
}
/** Every style, three to a row, showing real progress or at least [atLeast] pieces, so a new start isn't an empty picture. [shape] is height over width. */
class StylePicker(ctx: Context, store: Store, pieces: Int, width: Int, atLeast: Int = 0, shape: Float = 1f, pick: (Style) -> Unit) : LinearLayout(ctx) {
    private val cards: List<View>

    init {
        orientation = VERTICAL
        val (sw, sh) = Wallpaper.screenSize(ctx)
        val gap = ctx.dp(10)
        val small = (width - gap * 2) / ACROSS
        cards = Style.entries.mapIndexed { i, style ->
            val thumb = ArtView(ctx, small, (small * shape).toInt(), pieces, crop = sh / sw.toFloat()).apply {
                look = Wallpaper.look(store, Store.now(), style = style).let { it.copy(solved = maxOf(it.solved, atLeast)) }
                layoutParams = LayoutParams(small, (small * shape).toInt())
            }
            ctx.column().apply {
                addView(thumb)
                addView(ctx.text(style.title, 14f, face = Face.MEDIUM).apply { gravity = Gravity.CENTER; setPadding(0, ctx.dp(10), 0, ctx.dp(10)) })
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, ctx.dp(14).toFloat())
                }
                isClickable = true
                isFocusable = true
                layoutParams = LayoutParams(small, LayoutParams.WRAP_CONTENT).apply { if (i % ACROSS > 0) marginStart = gap }
                setOnClickListener { pick(style) }
            }
        }
        cards.chunked(ACROSS).forEachIndexed { i, row ->
            addView(LinearLayout(ctx).apply { row.forEach { addView(it) } }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = gap })
        }
    }

    fun mark(chosen: Style) = Style.entries.forEachIndexed { i, style ->
        val on = style == chosen
        cards[i].apply {
            isSelected = on
            contentDescription = style.title + if (on) ", chosen" else ""
            background = KeyDrawable(context, context.getColor(R.color.graphite), 14f)
            foreground = GradientDrawable().apply {
                cornerRadius = context.dp(14).toFloat()
                setStroke(context.dp(if (on) 2 else 1), context.getColor(if (on) R.color.mist else R.color.iron))
            }
        }
    }

    private companion object { const val ACROSS = 3 }
}

fun Activity.replaceWallpapers(done: () -> Unit) = panel("Replace your wallpapers?", "This replaces your lock and home screen pictures, and the app can't bring them back. If you want them later, make sure you have a copy.\n\nNext, your phone shows its own wallpaper screen. Set it there for the home screen, or for both if it offers that.") { dialog ->
    addView(button("Replace them") {
        dialog.dismiss()
        Wallpaper.turnOn(context)
        done()
        openWallpaperPicker()
    }.top(20))
    addView(button("Cancel", primary = false) { dialog.dismiss() }.top(8))
}

fun Activity.openWallpaperPicker() {
    runCatching { startActivity(Wallpaper.picker(this)) }.onFailure {
        runCatching { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
    }
}
