package com.dsaeveryday.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.hypot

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
 * The one loud part of the app, and it means something: coral blades while locked,
 * a calm blue once today is solved. [mix] moves from 0 (locked) to 1 (unlocked).
 */
class HeroArt : Drawable() {
    var mix = 0f
        set(v) { field = v; invalidateSelf() }

    private class Blade(val at: Float, val width: Float, val color: Int, val coral: Boolean, val strength: Float)

    private val blades = listOf(
        Blade(-0.62f, 0.34f, 0xFF143CA3.toInt(), false, 0.9f),
        Blade(-0.34f, 0.30f, 0xFFFF6363.toInt(), true, 0.95f),
        Blade(-0.30f, 0.36f, 0xFF63A1FF.toInt(), false, 0.75f),
        Blade(0.02f, 0.40f, 0xFFFF6363.toInt(), true, 0.7f),
        Blade(0.10f, 0.42f, 0xFF143CA3.toInt(), false, 1f),
        Blade(0.42f, 0.24f, 0xFFFF6363.toInt(), true, 0.45f),
        Blade(0.50f, 0.30f, 0xFF63A1FF.toInt(), false, 0.45f),
    )
    private val plain = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) }
    private var wash: Shader? = null
    private var fade: Shader? = null
    private var bladeShaders = emptyList<Shader>()

    override fun onBoundsChange(b: android.graphics.Rect) {
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w == 0f || h == 0f) return
        wash = RadialGradient(w / 2, h * 0.26f, w, intArrayOf(0xB3043F96.toInt(), 0x40061225, 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        fade = LinearGradient(0f, h * 0.18f, 0f, h * 0.72f, 0, CANVAS, Shader.TileMode.CLAMP)
        // Each blade is sharp on one side and dissolves on the other.
        bladeShaders = blades.map {
            val x = w * it.at
            LinearGradient(x, 0f, x + w * it.width, 0f, intArrayOf(it.color, it.color and 0x66FFFFFF, it.color and 0xFFFFFF), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        }
    }

    override fun draw(c: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (bladeShaders.isEmpty()) return
        c.drawColor(CANVAS)
        plain.shader = wash
        plain.alpha = (90 + 165 * mix).toInt()
        c.drawRect(0f, 0f, w, h, plain)

        c.save()
        c.translate(w / 2, h * 0.2f)
        c.rotate(32f)
        val reach = hypot(w, h)
        blades.forEachIndexed { i, b ->
            glow.shader = bladeShaders[i]
            val share = if (b.coral) 1f - mix else 0.35f + 0.65f * mix
            glow.alpha = (255 * b.strength * share).toInt()
            val x = w * b.at
            c.drawRect(x, -reach, x + w * b.width, reach, glow)
        }
        c.restore()

        plain.shader = fade
        plain.alpha = 255
        c.drawRect(0f, 0f, w, h, plain)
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

    private companion object { const val CANVAS = 0xFF040506.toInt() }
}

/** One small key per problem: lit when solved, coral for the one that is next. */
class KeyGrid(ctx: Context, private val keys: List<Key>, private val cols: Int) : View(ctx) {
    enum class Key { SOLVED, NEXT, PENDING }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        setMeasuredDimension(w, w * rows(keys.size, cols) / cols)
    }

    override fun onDraw(c: Canvas) = paint(c, width.toFloat(), keys, cols)

    companion object {
        private fun rows(n: Int, cols: Int) = (n + cols - 1) / cols

        fun keys(store: Store, s: State): List<Key> {
            val next = store.rules.nextProblem(s)
            return store.problems.map { if (it.slug in s.solved) Key.SOLVED else if (it == next) Key.NEXT else Key.PENDING }
        }

        /** For the widget, which can't host custom views. */
        fun bitmap(keys: List<Key>, cols: Int, width: Int): Bitmap =
            Bitmap.createBitmap(width, width * rows(keys.size, cols) / cols, Bitmap.Config.ARGB_8888)
                .also { paint(Canvas(it), width.toFloat(), keys, cols) }

        private fun paint(c: Canvas, width: Float, keys: List<Key>, cols: Int) {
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
                    Key.NEXT -> 0xFFFF6363.toInt()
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
}
