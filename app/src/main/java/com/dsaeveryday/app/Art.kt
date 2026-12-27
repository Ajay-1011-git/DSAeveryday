package com.dsaeveryday.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View

/**
 * A surface that looks like a keyboard key: a hairline ring, a lit top edge and a shaded bottom edge,
 * with no drop shadow. Darkens while pressed.
 */
class KeyDrawable(
    ctx: Context,
    private val fill: Int,
    radiusDp: Float,
    private val pressedFill: Int = fill,
    private val ring: Int = 0x40FFFFFF,
) : Drawable() {
    private val d = ctx.resources.displayMetrics.density
    private val radius = radiusDp * d
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val topEdge = Path()
    private val bottomEdge = Path()
    private val box = RectF()
    private var pressed = false

    override fun onBoundsChange(b: android.graphics.Rect) {
        box.set(b)
        box.inset(d / 2, d / 2)
        shape.reset()
        shape.addRoundRect(box, radius, radius, Path.Direction.CW)
        fun edge(into: Path, dy: Float) {
            val moved = Path(shape).apply { offset(0f, dy) }
            into.op(shape, moved, Path.Op.DIFFERENCE)
        }
        edge(topEdge, 1.5f * d)
        edge(bottomEdge, -1.5f * d)
    }

    override fun draw(c: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = if (pressed) pressedFill else fill
        c.drawPath(shape, paint)
        paint.color = if (pressed) 0x05FFFFFF else 0x14FFFFFF
        c.drawPath(topEdge, paint)
        paint.color = 0x33000000
        c.drawPath(bottomEdge, paint)
        if (ring != 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d
            paint.color = ring
            c.drawPath(shape, paint)
        }
    }

    override fun isStateful() = true
    override fun onStateChange(state: IntArray): Boolean {
        val now = android.R.attr.state_pressed in state
        if (now == pressed) return false
        pressed = now
        invalidateSelf()
        return true
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * The top of the app and of the lock screen: the chosen wallpaper's colour, with its artwork in the space
 * above the headline. [mix] moves the colour from today's goal being open (0) to met (1).
 */
class HeroArt(private val look: Artwork.Look, private val pieces: Int, private val from: Int) : Drawable() {
    var mix = if (look.done) 1f else 0f
        set(v) { field = v; invalidateSelf() }
    private var until = 0
    private var art: Artwork? = null

    /** Keeps the artwork clear of [headline], and leaves it out where there is no room for it. */
    fun above(headline: View, gap: Int) {
        headline.addOnLayoutChangeListener { _, _, top, _, _, _, _, _, _ ->
            if (until != top - gap) { until = top - gap; prepare(); invalidateSelf() }
        }
    }

    override fun onBoundsChange(b: android.graphics.Rect) = prepare()

    private fun prepare() {
        val tall = until - from
        art = if (bounds.width() > 0 && tall > bounds.width() / 5) Artwork(bounds.width(), tall, pieces, compact = true) else null
    }

    override fun draw(c: Canvas) {
        val ground = Artwork.mix(look.style.open, look.style.met, mix)
        c.drawColor(ground)
        val a = art ?: return
        c.save()
        c.translate(bounds.left.toFloat(), from.toFloat())
        c.clipRect(0, 0, bounds.width(), until - from)
        a.draw(c, look, 0f, Artwork.skin(look, ground))
        c.restore()
    }

    /** Skips straight to the end when the phone has animations turned off. */
    fun animateTo(target: Float, ms: Long = 700) {
        if (mix == target) return
        ValueAnimator.ofFloat(mix, target).apply {
            duration = ms
            addUpdateListener { mix = it.animatedValue as Float }
            start()
        }
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/** One small key per problem: lit when solved, [hot] for the one that is next. */
class KeyGrid(ctx: Context, private val keys: List<Key>, private val cols: Int, private val hot: Int) : View(ctx) {
    enum class Key { SOLVED, NEXT, PENDING }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        setMeasuredDimension(w, w * rows(keys.size, cols) / cols)
    }

    override fun onDraw(c: Canvas) = paint(c, width.toFloat())

    companion object {
        private fun rows(n: Int, cols: Int) = (n + cols - 1) / cols

        fun keys(store: Store, s: State): List<Key> {
            val next = store.rules.nextProblem(s)
            return store.problems.map { if (it.slug in s.solved) Key.SOLVED else if (it == next) Key.NEXT else Key.PENDING }
        }
    }

    private fun paint(c: Canvas, width: Float) {
        val cell = width / cols
        val gap = cell * 0.09f
        val r = cell * 0.2f
        val line = cell * 0.045f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val box = RectF()
        keys.forEachIndexed { i, k ->
            val x = i % cols * cell
            val y = i / cols * cell
            box.set(x + gap, y + gap, x + cell - gap, y + cell - gap)
            p.style = Paint.Style.FILL
            p.color = when (k) {
                Key.SOLVED -> 0xFFE6E6E6.toInt()
                Key.NEXT -> hot
                Key.PENDING -> 0xFF111214.toInt()
            }
            c.drawRoundRect(box, r, r, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = line
            if (k == Key.PENDING) {
                p.color = 0xFF363739.toInt()
                c.drawRoundRect(box, r, r, p)
            } else {
                // Shaded lower lip, so lit keys still read as keys.
                p.color = Color.argb(70, 0, 0, 0)
                c.drawLine(box.left + r, box.bottom - line * 1.5f, box.right - r, box.bottom - line * 1.5f, p)
            }
        }
    }
}
