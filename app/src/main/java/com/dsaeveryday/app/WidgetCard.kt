package com.dsaeveryday.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The widget, drawn as a printed card in the opposite colours of the chosen wallpaper, so the two belong together
 * but the card still stands out. Drawn as one picture because widgets can't use the app's own fonts.
 */
class WidgetCard(ctx: Context, private val w: Int, private val h: Int) {
    data class Words(val big: String, val label: String, val problem: String, val count: String)

    private val unit = ctx.resources.displayMetrics.density
    /** Follows the phone's text size, up to a point where the card would overflow. */
    private val letter = unit * ctx.resources.configuration.fontScale.coerceIn(0.85f, 1.25f)
    private val radius = if (android.os.Build.VERSION.SDK_INT >= 31) ctx.resources.getDimension(android.R.dimen.system_app_widget_background_radius) else 22 * unit

    fun draw(look: Artwork.Look, total: Int, words: Words): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, Path.Direction.CW) })
        val paper = when (look.style) {
            Style.TILES -> 0xFFECE4D2.toInt()
            Style.SEEDS -> 0xFFF7C6D4.toInt()
            Style.STRANDS -> 0xFFEFE9DC.toInt()
            Style.AGATE -> 0xFFDCE8E3.toInt()
            Style.BLOOM -> 0xFFE9DDF2.toInt()
            Style.TOWN -> 0xFFFCE1CC.toInt()
        }
        val ink = if (look.done) look.style.met else when (look.style) {
            Style.TILES, Style.STRANDS -> 0xFF1A1918.toInt()
            Style.TOWN -> 0xFF5E1A12.toInt()
            else -> look.style.open
        }
        c.drawColor(paper)

        // Beside the words on a wide card, below them on a tall one.
        val wide = w > h * 1.45f
        val pad = minOf(18 * unit, h * 0.13f)
        val frame = frame(look.style, total, wide, pad)
        val art = frame.area
        c.save()
        c.translate(art.left, art.top)
        // The art paints its own background, which must not cover the words.
        c.clipRect(0f, 0f, art.width(), art.height())
        Artwork(art.width().roundToInt(), art.height().roundToInt(), total, compact = true, frame.across, frame.headroom)
            .draw(c, look, 0f, Artwork.Skin(paper, ink, ink, ring = look.style == Style.SEEDS))
        c.restore()

        val room = (if (wide) art.left else w.toFloat()) - pad * 2
        val space = (if (wide) h - pad else art.top + frame.headroom * 0.4f - pad * 0.7f) - pad
        val small = lines(words.label, 14 * letter, Face.MEDIUM, ink, room, 1)
        val problem = lines(words.problem, 15 * letter, Face.MEDIUM, ink, room, 2)
        val count = lines(words.count, 12 * letter, Face.REGULAR, ink, room, 1)
        val showProblem = wide || space > 112 * unit
        val below = if (showProblem) problem.height + count.height + 4 * unit else 0f
        // On a very low card the label moves beside the number.
        val beside = showProblem && space - small.height - below < 44 * unit

        // The big number takes whatever height is left over.
        val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts[Face.MEDIUM]; color = ink; letterSpacing = -0.04f }
        val tallest = space - below - if (beside) 10 * unit else small.height + (if (showProblem) 14 else 4) * unit
        big.textSize = (tallest / 0.74f).coerceIn(20 * unit, 88 * unit)
        val wideness = big.measureText(words.big)
        val most = if (beside) room * 0.5f else room
        if (wideness > most) big.textSize *= most / wideness
        // Placed by its ink, not its box, so its edges sit exactly on the margins.
        val edges = Rect().also { big.getTextBounds(words.big, 0, words.big.length, it) }
        val cap = big.textSize * 0.727f
        c.drawText(words.big, pad - edges.left, pad + cap, big)
        if (beside) {
            val x = pad + big.measureText(words.big) + 8 * unit
            lines(words.label, 14 * letter, Face.MEDIUM, ink, room - x + pad, 1).let { it.at(c, x, pad + cap - it.getLineBaseline(0)) }
        } else small.at(c, pad, pad + cap + 6 * unit)
        if (showProblem) {
            // The last line stands on the margin; its tails hang below it.
            val end = pad + space + count.height - count.getLineBaseline(count.lineCount - 1)
            count.at(c, pad, end - count.height)
            problem.at(c, pad, end - count.height - problem.height - 2 * unit)
        }
        return b
    }

    private class Frame(val area: RectF, val across: Int = 0, val headroom: Float = 0f)

    /** Where the art goes, so that it lines up with the card's edges or with the words beside it. */
    private fun frame(style: Style, total: Int, wide: Boolean, pad: Float): Frame = when (style) {
        // Whole tiles from edge to edge, with as few gaps in the last row as possible.
        Style.TILES -> {
            val fits = if (wide) (3..60).map { rows ->
                val across = (total + rows - 1) / rows
                Triple(across, rows, abs(across * h / rows.toFloat() / w - 0.45f))
            } else (4..60).map { across ->
                val rows = (total + across - 1) / across
                Triple(across, rows, abs(rows * w / across.toFloat() / h - 0.48f))
            }
            val (across, rows, _) = fits.minBy { (across, rows, off) -> off * 6 + (across * rows - total) / across.toFloat() }
            Frame(if (wide) RectF(w - across * h / rows.toFloat(), 0f, w.toFloat(), h.toFloat())
            else RectF(0f, h - rows * w / across.toFloat(), w.toFloat(), h.toFloat()), across)
        }
        // The same distance to the edges all around.
        Style.SEEDS -> {
            val size = if (wide) minOf(h - pad * 2, w * 0.42f) else minOf(w - pad * 2, h * 0.46f)
            // The spiral leaves a thirtieth of its square free on each side.
            val square = size * 15 / 14
            val gap = (if (wide) (h - size) / 2 else pad) - (square - size) / 2
            Frame(if (wide) RectF(w - gap - square, (h - square) / 2, w - gap, (h + square) / 2)
            else RectF((w - square) / 2, h - gap - square, (w + square) / 2, h - gap))
        }
        // Larger than the card, so its rim runs off the edges like a stone cut in half.
        // Placed on whole pixels, which its fine rings need to stay smooth.
        Style.AGATE -> {
            val size = (if (wide) h * 1.16f else minOf(w * 1.12f, h * 0.72f)).roundToInt()
            val left = (if (wide) maxOf(w * 0.52f, w - size * 0.94f) else (w - size) / 2f).roundToInt()
            val top = (if (wide) (h - size) / 2f else h * 0.47f).roundToInt()
            Frame(RectF(left.toFloat(), top.toFloat(), (left + size).toFloat(), (top + size).toFloat()))
        }
        Style.BLOOM -> {
            val size = if (wide) minOf(h - pad * 1.5f, w * 0.44f) else minOf(w - pad * 1.5f, h * 0.48f)
            val gap = if (wide) minOf((h - size) / 2, pad) else pad * 0.75f
            Frame(if (wide) RectF(w - gap - size, (h - size) / 2, w - gap, (h + size) / 2)
            else RectF((w - size) / 2, h - gap - size, (w + size) / 2, h - gap))
        }
        // The model needs two thirds of its width in height.
        Style.TOWN -> {
            val across = if (wide) minOf(h * 0.92f, w * 0.47f) else minOf(w - pad, h * 0.48f / 0.68f)
            val tall = across * 0.68f
            Frame(if (wide) RectF(w - pad * 0.7f - across, (h - tall) / 2, w - pad * 0.7f, (h + tall) / 2)
            else RectF((w - across) / 2, h - pad * 0.8f - tall, (w + across) / 2, h - pad * 0.8f))
        }
        // Level with the top of the number and the foot of the last line.
        Style.STRANDS -> Frame(if (wide) RectF(w - pad - minOf(h - pad * 2, w * 0.42f), 0f, w - pad, h - pad)
        else RectF(pad, h * 0.54f - pad, w - pad, h - pad), headroom = pad)
    }

    private fun lines(s: String, size: Float, face: Face, color: Int, room: Float, max: Int): StaticLayout {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Fonts[face]; this.color = color }
        return StaticLayout.Builder.obtain(s, 0, s.length, p, room.toInt().coerceAtLeast(1))
            .setMaxLines(max).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0f, 0.98f)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
    }

    private fun StaticLayout.at(c: Canvas, x: Float, y: Float) { c.save(); c.translate(x, y); draw(c); c.restore() }
}
