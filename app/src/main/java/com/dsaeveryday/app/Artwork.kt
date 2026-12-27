package com.dsaeveryday.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.view.animation.PathInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.math.roundToInt

/** [open] is the background while today's goal is open, [met] once it is done, [hot] marks what is left today. */
enum class Style(val title: String, val open: Int, val met: Int, val hot: Int, val about: String) {
    TILES("Tiles", 0xFF22211F.toInt(), 0xFF16382C.toInt(), 0xFFFF4A26.toInt(), "Each tile is a problem, laid from the bottom up. Red tiles are what's left today."),
    SEEDS("Seeds", 0xFF2036B8.toInt(), 0xFF0B5A43.toInt(), 0xFFFFE03D.toInt(), "Each dot is a problem, filling from the centre. Yellow dots are what's left today."),
    STRANDS("Strands", 0xFF141413.toInt(), 0xFF123B2C.toInt(), 0xFFFF5A1F.toInt(), "Each line is a problem. Solved lines rise into hills, and orange ones are what's left today."),
}

/**
 * Progress drawn as a poster: every problem is one piece, so how much is left is plain to see,
 * but only to someone who knows what the pieces are.
 *
 * Drawn on a canvas 1080 units wide and scaled, so it suits any screen. [compact] fills the whole area,
 * for the widget; otherwise room is left at the top for the phone's clock. [across] fixes how many tiles fit in a row,
 * and [headroom] is space above the strands for their highest hills.
 */
class Artwork(private val w: Int, h: Int, private val total: Int, private val compact: Boolean = false, across: Int = 0, private val headroom: Float = 0f) {
    /** [due] is how many problems are still to solve today. */
    data class Look(val style: Style, val solved: Int, val due: Int, val done: Boolean)

    /** [ink] draws dots and lines, [faint] outlines the tiles still to come. */
    class Skin(val ground: Int, val ink: Int, val faint: Int, val ring: Boolean = false)

    private val scale = w / W
    private val height = h / scale
    /** Vertical sizes were drawn for a 1080 x 2340 screen. */
    private val tall = height / 2340f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    /** Longer lists use smaller pieces, so the whole picture keeps its size. */
    private val dense = minOf(1f, sqrt(150f / total))

    /** [t] is 0 for the lock screen and 1 for the home screen. */
    fun draw(c: Canvas, look: Look, t: Float, skin: Skin = skin(look)) {
        c.drawColor(skin.ground)
        c.save()
        c.scale(scale, scale)
        when (look.style) {
            Style.TILES -> tiles(c, look, t, skin)
            Style.SEEDS -> seeds(c, look, t, skin)
            Style.STRANDS -> strands(c, look, t, skin)
        }
        c.restore()
    }

    fun still(look: Look, t: Float): Bitmap = Bitmap.createBitmap(w, (height * scale).toInt(), Bitmap.Config.ARGB_8888).also { draw(Canvas(it), look, t) }

    private fun lit(look: Look, i: Int) = i < look.solved
    private fun due(look: Look, i: Int) = i >= look.solved && i < look.solved + look.due

    // --- Tiles ---

    private class Tile(val back: Int, val front: Int, val shape: Int, val turn: Int)

    private val tiles = random(21).let { r ->
        List(total) {
            val a = (r() * 5).toInt()
            var b = (r() * 5).toInt()
            if (a == b) b = (a + 2) % 5
            Tile(PALETTE[a], PALETTE[b], (r() * 5).toInt(), (r() * 4).toInt())
        }
    }

    /** Ten across, or more on a short, wide screen so the quilt stays clear of the clock. */
    private val columns = if (across > 0) across else generateSequence(10) { it + 1 }.first { ceil(total / it.toFloat()) * W / it <= height * if (compact) 1f else 0.70f }

    private fun tiles(c: Canvas, look: Look, t: Float, skin: Skin) {
        val ground = skin.ground
        val z = W / columns
        val rows = ceil(total / columns.toFloat())
        val middle = (columns - 1) / 2f
        val stamps = stamps(z)
        for (i in tiles.indices) {
            val tile = tiles[i]
            val row = i / columns
            // Laid like a bricklayer would: left to right, then back again.
            val col = if (row % 2 == 1) columns - 1 - i % columns else i % columns
            val e = ease(t * 1.8f - (row + abs(col - middle) * 0.8f) / (rows + middle * 0.8f) * 0.8f)
            val hot = due(look, i)
            c.save()
            c.translate(col * z + z / 2, height - row * z - z / 2)
            val size = z * (1 - 0.16f * sin(PI * e).toFloat())
            paint.style = Paint.Style.FILL
            if (hot || lit(look, i)) {
                paint.color = if (hot) look.style.hot else mix(tile.back, ground, e * 0.6f)
                c.drawRect(-size / 2 - 0.5f, -size / 2 - 0.5f, size / 2 + 0.5f, size / 2 + 0.5f, paint)
                paint.color = if (hot) 0xFFFFD0C0.toInt() else mix(tile.front, ground, e * 0.6f)
            } else paint.color = mix(skin.faint, ground, 0.78f)
            c.rotate((tile.turn + e) * 90f)
            val reach = size / 2 + PAD / scale * size / z
            spot.set(-reach, -reach, reach, reach)
            c.drawBitmap(stamps[tile.shape + if (hot || lit(look, i)) 0 else SHAPES], null, spot, paint)
            c.restore()
        }
    }

    private val spot = RectF()
    private var stamps: List<Bitmap>? = null

    /**
     * Every shape once, filled and outlined, as a mask to colour while drawing. Turning a finished picture
     * is far cheaper than working out each curve again for every frame.
     */
    private fun stamps(z: Float) = stamps ?: List(SHAPES * 2) { i ->
        val side = (z * scale).roundToInt().coerceAtLeast(1) + PAD * 2
        Bitmap.createBitmap(side, side, Bitmap.Config.ALPHA_8).also { b ->
            val c = Canvas(b)
            c.translate(side / 2f, side / 2f)
            c.scale(scale, scale)
            paint.color = Color.BLACK
            paint.style = if (i < SHAPES) Paint.Style.FILL else Paint.Style.STROKE
            paint.strokeWidth = if (compact) 3f else 2f
            shape(c, i % SHAPES, z)
        }
    }.also { stamps = it; paint.style = Paint.Style.FILL }

    private fun shape(c: Canvas, kind: Int, z: Float) {
        val h = z / 2
        when (kind) {
            0 -> c.drawArc(-h - z, -h - z, -h + z, -h + z, 0f, 90f, true, paint)
            1 -> c.drawArc(-h, -h - h, h, 0f, 0f, 180f, true, paint)
            2 -> {
                c.drawArc(-z, -z, 0f, 0f, 0f, 90f, true, paint)
                c.drawArc(0f, 0f, z, z, 180f, 90f, true, paint)
            }
            3 -> {
                path.rewind()
                path.moveTo(-h, h); path.lineTo(h, h); path.lineTo(h, -h); path.close()
                c.drawPath(path, paint)
            }
            else -> c.drawCircle(0f, 0f, h * 0.62f, paint)
        }
    }

    // --- Seeds ---

    /** A sunflower's own packing. At home it blooms from the corner while today's dots float free above the icons. */
    private fun seeds(c: Canvas, look: Look, t: Float, skin: Skin) {
        val ground = skin.ground
        val ink = skin.ink
        val fit = if (compact) (minOf(W, height) / 2 - 36f) / (sqrt(total.toFloat()) * 37.5f + 31f) else dense
        val middle = if (compact) 0.5f else 0.56f
        paint.style = Paint.Style.FILL
        for (i in total - 1 downTo 0) {
            val part = i / total.toFloat()
            val e = ease(t * 1.5f - part * 0.5f)
            val hot = due(look, i)
            val far = sqrt(i + 0.6f) * 37.5f * fit
            val angle = i * GOLDEN - PI / 2 + if (hot) 0.0 else e * 0.9
            val reach = far * if (hot) 1f else lerp(1f, 2.75f, e)
            val spot = FREE[(i - look.solved).coerceIn(0, FREE.size - 1)]
            val x = lerp(W / 2, if (hot) W * spot.first else W * 0.98f, e) + cos(angle).toFloat() * reach * if (hot) 1 - e else 1f
            val y = lerp(height * middle, height * if (hot) spot.second else 0.93f, e) + sin(angle).toFloat() * reach * if (hot) 1 - e else 1f
            val size = (if (hot) 33f else if (lit(look, i)) lerp(23f, 31f, part) else if (compact) 9f else 5.5f) * lerp(1f, 2.55f, e) * fit
            paint.color = if (hot) look.style.hot else if (lit(look, i)) mix(ink, ground, e * 0.62f) else mix(ink, ground, 0.35f + e * 0.3f)
            c.drawCircle(x, y, size, paint)
            if (hot && skin.ring) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.28f
                paint.color = ink
                c.drawCircle(x, y, size, paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    // --- Strands ---

    private val waves = random(8).let { r -> List(5) { floatArrayOf(r() * 6.28f, r() * 6.28f, r() * 0.5f + 0.75f) } }
    private val points = (W / STEP).toInt() + 3
    private val horizon = FloatArray(points)
    private val rippleSin = FloatArray(points) { sin((it - 1) * STEP * 0.09f) }
    private val rippleCos = FloatArray(points) { cos((it - 1) * STEP * 0.09f) }
    private val centre = FloatArray(5)
    private val narrow = FloatArray(5)
    private val strength = FloatArray(5)
    private val line = FloatArray(points)
    private val segments = FloatArray(points * 4)

    /** Drawn from the front backwards, leaving out whatever a nearer hill hides. */
    private fun strands(c: Canvas, look: Look, t: Float, skin: Skin) {
        val ground = skin.ground
        val ink = skin.ink
        val foot = height * if (compact) 0.995f else 0.895f
        val stack = if (compact) (height - headroom / scale) * 0.985f else 1335f * tall
        horizon.fill(Float.MAX_VALUE)
        // Before Android 10 a hardware canvas can't draw a mesh.
        val mesh = if (Build.VERSION.SDK_INT >= 29 || !c.isHardwareAccelerated) ribbon else null
        paint.style = Paint.Style.STROKE
        for (j in 0 until total) {
            val u = j / total.toFloat()
            val e = ease(t * 1.45f - u * 0.45f)
            val hot = due(look, j)
            val lit = lit(look, j)
            val base = lerp(foot - u * stack, height - u * height, e)
            val rise = stack / 1335f * lerp(1f, 0.34f, e) * if (lit) lerp(150f, 120f, u) else if (hot) lerp(190f, 150f, u) else 0f
            if (rise == 0f) line.fill(base) else hills(line, base, rise, u, e, j)
            var n = 0
            var open = false
            for (k in 1 until points) {
                val visible = line[k - 1] <= horizon[k - 1] && line[k] <= horizon[k]
                if (visible && open && rise == 0f) {
                    // A line still to come is flat, so it stays one long piece until a hill hides it.
                    segments[n - 2] = (k - 1) * STEP
                } else if (visible) {
                    segments[n++] = (k - 2) * STEP; segments[n++] = line[k - 1]
                    segments[n++] = (k - 1) * STEP; segments[n++] = line[k]
                }
                open = visible
            }
            for (k in 0 until points) if (line[k] < horizon[k]) horizon[k] = line[k]
            val color = if (hot) look.style.hot else if (lit) mix(ink, ground, e * 0.62f) else mix(ink, ground, (if (compact) 0.92f else 0.72f) + e * 0.08f)
            val thick = if (hot) 7f else (if (lit) 2.6f else 1.6f) * dense
            if (mesh != null) mesh.add(c, segments, n, thick, 1 / scale, color)
            else {
                paint.color = color
                paint.strokeWidth = thick
                c.drawLines(segments, 0, n, paint)
            }
        }
        mesh?.flush(c)
    }

    private val ribbon by lazy { Ribbon() }

    /**
     * Turns thousands of short lines into one mesh with soft edges. Android draws each line of a drawLines call
     * as its own shape, which is far too slow to animate.
     */
    private class Ribbon {
        private val paint = Paint().apply { color = Color.WHITE }
        private val spots = FloatArray(ROOM * 2)
        private val colors = IntArray(ROOM)
        private val order = ShortArray(ROOM * 9)
        private var used = 0
        private var corners = 0

        /** [lines] holds x, y, x, y for each piece; pieces that touch are joined. [soft] is the width of one pixel. */
        fun add(c: Canvas, lines: FloatArray, count: Int, thick: Float, soft: Float, color: Int) {
            val inner = maxOf(0f, (thick - soft) / 2)
            val outer = (thick + soft) / 2
            val clear = color and 0xFFFFFF
            var i = 0
            while (i < count) {
                if (used + 8 > ROOM) flush(c)
                val joined = used >= 4 && i > 0 && lines[i] == lines[i - 2] && lines[i + 1] == lines[i - 1] && corners > 0
                val more = i + 4 < count && lines[i + 4] == lines[i + 2] && lines[i + 5] == lines[i + 3]
                if (!joined) end(lines[i], lines[i + 1], lines[i + 2] - lines[i], lines[i + 3] - lines[i + 1], inner, outer, color, clear)
                // Between two pieces the edge points along both, so the ribbon bends without a notch.
                val dx = (if (more) lines[i + 6] else lines[i + 2]) - lines[i]
                val dy = (if (more) lines[i + 7] else lines[i + 3]) - lines[i + 1]
                end(lines[i + 2], lines[i + 3], dx, dy, inner, outer, color, clear)
                for (k in 0 until 3) {
                    val a = used - 8 + k
                    order[corners++] = a.toShort(); order[corners++] = (a + 1).toShort(); order[corners++] = (a + 4).toShort()
                    order[corners++] = (a + 1).toShort(); order[corners++] = (a + 5).toShort(); order[corners++] = (a + 4).toShort()
                }
                i += 4
            }
        }

        /** Four corners across the ribbon: clear, solid, solid, clear. */
        private fun end(x: Float, y: Float, dx: Float, dy: Float, inner: Float, outer: Float, color: Int, clear: Int) {
            val long = sqrt(dx * dx + dy * dy)
            val nx = -dy / long
            val ny = dx / long
            corner(x + nx * outer, y + ny * outer, clear)
            corner(x + nx * inner, y + ny * inner, color)
            corner(x - nx * inner, y - ny * inner, color)
            corner(x - nx * outer, y - ny * outer, clear)
        }

        private fun corner(x: Float, y: Float, color: Int) {
            spots[used * 2] = x
            spots[used * 2 + 1] = y
            colors[used++] = color
        }

        fun flush(c: Canvas) {
            if (corners > 0) c.drawVertices(Canvas.VertexMode.TRIANGLES, used * 2, spots, 0, null, 0, colors, 0, order, 0, corners, paint)
            used = 0
            corners = 0
        }

        private companion object {
            /** Corners per drawing call; an index can't go past 65535. */
            const val ROOM = 32_000
        }
    }

    private fun hills(out: FloatArray, base: Float, rise: Float, u: Float, e: Float, j: Int) {
        for (m in waves.indices) {
            val p = waves[m]
            centre[m] = 0.5f + 0.30f * sin(p[0] + u * (3.2f + m) + m * 1.7f + e * 1.1f)
            val wide = 0.055f + 0.05f * sin(p[1] + u * 4 + m).pow(2)
            narrow[m] = 1 / (2 * wide * wide)
            strength[m] = 0.35f + 0.65f * sin(p[1] + u * 9 * p[2] + m * 2).pow(2)
        }
        val turnSin = 2.4f * sin(j * 1.9f)
        val turnCos = 2.4f * cos(j * 1.9f)
        for (k in out.indices) {
            val x = (k - 1) * STEP / W
            var v = 0f
            for (m in centre.indices) { val d = x - centre[m]; v += look(BELL, d * d * narrow[m] / 8f) * strength[m] }
            out[k] = base - rise * 0.864f * look(SOFT, v / 1.2f / 4f) - rippleSin[k] * turnCos - rippleCos[k] * turnSin
        }
    }

    companion object {
        private const val W = 1080f
        private const val STEP = 13.5f
        private const val SHAPES = 5
        /** Clear pixels around each tile shape, so its edge stays smooth while it turns. */
        private const val PAD = 2

        /** Curves worked out once and then looked up: thousands of points move in every frame. */
        private fun table(of: (Float) -> Float) = FloatArray(1026) { of(minOf(it, 1024) / 1024f) }
        private val BELL = table { exp(-it * 8f) }
        private val SOFT = table { tanh(it * 4f) }
        /** Leaves quickly, so it moves with the finger that unlocked, then settles slowly. */
        private val EASE = PathInterpolator(0.24f, 0.02f, 0.04f, 1f).let { p -> table { p.getInterpolation(it) } }

        private fun look(table: FloatArray, x: Float): Float {
            if (x >= 1f) return table[1024]
            val at = x.coerceAtLeast(0f) * 1024
            val i = at.toInt()
            return table[i] + (table[i + 1] - table[i]) * (at - i)
        }
        private val GOLDEN = PI * (3 - sqrt(5.0))
        private val PALETTE = listOf(0xFF2F4FD0, 0xFFE8B023, 0xFFF0A9BB, 0xFF1F7A58, 0xFFECE4D2).map { it.toInt() }
        /** Where today's dots rest on the home screen, as parts of its width and height. */
        private val FREE = listOf(0.24f to 0.41f, 0.47f to 0.27f, 0.76f to 0.36f, 0.62f to 0.47f)

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        private fun ease(x: Float) = look(EASE, x)

        fun skin(look: Look, ground: Int = if (look.done) look.style.met else look.style.open) = Skin(
            ground,
            ink = if (look.style == Style.SEEDS) 0xFFF7C6D4.toInt() else 0xFFEFE9DC.toInt(),
            faint = 0xFFECE4D2.toInt(),
        )

        fun mix(a: Int, b: Int, t: Float) = Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
        )

        /** A fixed sequence, so the artwork is the same on every phone and every Android version. */
        private fun random(seed: Int): () -> Float {
            var s = seed
            return {
                s += 0x6D2B79F5
                var t = (s xor (s ushr 15)) * (1 or s)
                t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
                ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296f
            }
        }
    }
}
