package com.dsaeveryday.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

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
        }
        val ink = if (look.done) look.style.met else if (look.style == Style.SEEDS) look.style.open else 0xFF1A1918.toInt()
        c.drawColor(paper)

        // Beside the words on a wide card, below them on a tall one.
        val wide = w > h * 1.45f
        val art = if (wide) RectF(w - minOf(h.toFloat(), w * 0.48f), 0f, w.toFloat(), h.toFloat()) else RectF(0f, h * 0.48f, w.toFloat(), h.toFloat())
        c.save()
        c.translate(art.left, art.top)
        c.clipRect(0f, 0f, art.width(), art.height())
        Artwork(art.width().toInt(), art.height().toInt(), total, compact = true)
            .draw(c, look, 0f, Artwork.Skin(paper, ink, ink, ring = look.style == Style.SEEDS))
        c.restore()

        val pad = 16 * unit
        val room = (if (wide) art.left else w.toFloat()) - pad * if (wide) 1.6f else 2f
        val space = (if (wide) h.toFloat() else art.top) - pad * if (wide) 2f else 1.4f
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
        val cap = big.textSize * 0.727f
        c.drawText(words.big, pad - big.textSize * 0.04f, pad + cap, big)
        if (beside) {
            val x = pad + big.measureText(words.big) + 8 * unit
            lines(words.label, 14 * letter, Face.MEDIUM, ink, room - x + pad, 1).let { it.at(c, x, pad + cap - it.getLineBaseline(0)) }
        } else small.at(c, pad, pad + cap + 6 * unit)
        if (showProblem) {
            val end = pad + space
            count.at(c, pad, end - count.height)
            problem.at(c, pad, end - count.height - problem.height - 2 * unit)
        }
        return b
    }

    private fun lines(s: String, size: Float, face: Face, color: Int, room: Float, max: Int): StaticLayout {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Fonts[face]; this.color = color }
        return StaticLayout.Builder.obtain(s, 0, s.length, p, room.toInt().coerceAtLeast(1))
            .setMaxLines(max).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0f, 0.98f)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
    }

    private fun StaticLayout.at(c: Canvas, x: Float, y: Float) { c.save(); c.translate(x, y); draw(c); c.restore() }
}
