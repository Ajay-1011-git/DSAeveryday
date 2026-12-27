package com.dsaeveryday.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
    AGATE("Agate", 0xFF0F2A38.toInt(), 0xFF14402F.toInt(), 0xFFFFCE2B.toInt(), "Each ring is a problem, and the stone grows outwards. Yellow rings are what's left today."),
    BLOOM("Bloom", 0xFF27102F.toInt(), 0xFF123D2D.toInt(), 0xFFFFD23F.toInt(), "Each petal is a problem, opening from the heart. Yellow petals are what's left today."),
    TOWN("Town", 0xFF9E3527.toInt(), 0xFF17483A.toInt(), 0xFFFFE04A.toInt(), "Each building is a problem, and the town spreads from its centre. Yellow buildings are what's left today."),
}

/**
 * Progress drawn as a poster: every problem is one piece, so how much is left is plain to see,
 * but only to someone who knows what the pieces are.
 *
 * Drawn on a canvas 1080 units wide and scaled, so it suits any screen. [compact] fills the whole area,
 * for the widget; otherwise room is left at the top for the phone's clock. [across] fixes how many tiles fit in a row,
 * and [headroom] is space above the strands for their highest hills. [double] is set on a copy drawn at twice the size.
 */
class Artwork(private val w: Int, private val h: Int, private val total: Int, private val compact: Boolean = false, across: Int = 0, private val headroom: Float = 0f, private val double: Boolean = false) {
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
        // In a small picture the rings are thinner than a pixel, so it is drawn at twice the size and then reduced.
        if (look.style == Style.AGATE && compact && !double && minOf(w, h) < total * 4) return fine.draw(c, look, t, skin)
        c.save()
        c.scale(scale, scale)
        when (look.style) {
            Style.TILES -> tiles(c, look, t, skin)
            Style.SEEDS -> seeds(c, look, t, skin)
            Style.STRANDS -> strands(c, look, t, skin)
            else -> scene(look.style).draw(c, look, t, skin)
        }
        c.restore()
    }

    private val fine by lazy { Fine() }

    private inner class Fine {
        private val wide = minOf(w, h * 5 / 4)
        private val art = Artwork(wide * 2, h * 2, total, compact = true, double = true)
        private val picture = Bitmap.createBitmap(wide * 2, h * 2, Bitmap.Config.ARGB_8888)
        private val place = RectF((w - wide) / 2f, 0f, (w + wide) / 2f, h.toFloat())

        fun draw(c: Canvas, look: Look, t: Float, skin: Skin) {
            art.draw(Canvas(picture), look, t, skin)
            paint.color = Color.BLACK
            c.drawBitmap(picture, null, place, paint)
        }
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

    private val scenes = HashMap<Style, Scene>()
    private fun scene(style: Style) = scenes.getOrPut(style) {
        when (style) {
            Style.AGATE -> Agate(height, total, compact, 1 / scale)
            Style.BLOOM -> Bloom(height, total, compact, 1 / scale)
            else -> Town(height, total, compact, 1 / scale)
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
        mesh.begin(c, 1 / scale)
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
            mesh.lines(segments, n, thick, color)
        }
        mesh.end()
    }

    private val mesh by lazy { Mesh() }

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
        const val W = 1080f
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
        val GOLDEN = PI * (3 - sqrt(5.0))
        private val PALETTE = listOf(0xFF2F4FD0, 0xFFE8B023, 0xFFF0A9BB, 0xFF1F7A58, 0xFFECE4D2).map { it.toInt() }
        /** Where today's dots rest on the home screen, as parts of its width and height. */
        private val FREE = listOf(0.24f to 0.41f, 0.47f to 0.27f, 0.76f to 0.36f, 0.62f to 0.47f)

        fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        fun ease(x: Float) = look(EASE, x)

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
        fun random(seed: Int): () -> Float {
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
