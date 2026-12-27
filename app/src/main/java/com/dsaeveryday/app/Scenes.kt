package com.dsaeveryday.app

import android.graphics.Canvas
import com.dsaeveryday.app.Artwork.Companion.GOLDEN
import com.dsaeveryday.app.Artwork.Companion.W
import com.dsaeveryday.app.Artwork.Companion.ease
import com.dsaeveryday.app.Artwork.Companion.lerp
import com.dsaeveryday.app.Artwork.Companion.mix
import com.dsaeveryday.app.Artwork.Companion.random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val HALF = PI.toFloat()
private const val TURN = HALF * 2

private fun colors(vararg c: Long) = IntArray(c.size) { c[it].toInt() }

/** One picture of [total] pieces, W units wide and [height] tall. [pixel] is the size of a screen pixel in those units. */
abstract class Scene(protected val height: Float, protected val total: Int, protected val compact: Boolean, protected val pixel: Float) {
    protected val mesh = Mesh()

    abstract fun draw(c: Canvas, look: Artwork.Look, t: Float, skin: Artwork.Skin)

    protected fun lit(look: Artwork.Look, i: Int) = i < look.solved
    protected fun due(look: Artwork.Look, i: Int) = i >= look.solved && i < look.solved + look.due
}

/** A cut stone that grows a ring for every problem. At home you are close to it, and it turns as you come in. */
class Agate(height: Float, total: Int, compact: Boolean, pixel: Float) : Scene(height, total, compact, pixel) {
    /** Where each ring ends, as a part of the whole stone. */
    private val reach = FloatArray(total + 1)
    private val tint = IntArray(total)
    private val cosines = Array(WAVES.size) { m -> FloatArray(POINTS) { cos(it * TURN / (POINTS - 1) * WAVES[m][0]) } }
    private val sines = Array(WAVES.size) { m -> FloatArray(POINTS) { sin(it * TURN / (POINTS - 1) * WAVES[m][0]) } }
    private val bend = FloatArray(WAVES.size * 2)
    /** One boundary between two rings: just inside it, where the earlier ring ends, and just outside, where the next begins. */
    private val inside = FloatArray(POINTS * 2)
    private val outside = FloatArray(POINTS * 2)

    init {
        // Bands of fine rings between bands of broad ones, with colours that drift like minerals do.
        val r = random(29)
        var at = 3
        var way = 1
        var left = 0
        var thick = 1f
        reach[0] = 4f
        for (i in 0 until total) {
            if (left-- <= 0) { left = 3 + (r() * 9).toInt(); thick = if (r() < 0.55f) 0.6f else 1.8f }
            reach[i + 1] = reach[i] + thick * (0.75f + r() * 0.6f)
            if (r() < 0.22f) way = -way
            if (at + way !in RAMP.indices) way = -way
            at += way
            tint[i] = RAMP[at]
        }
        // Early rings are broader, so the first weeks already make a picture.
        val all = reach[total]
        for (i in reach.indices) reach[i] = (reach[i] / all).pow(0.76f)
    }

    private fun edge(k: Int, wide: Float, tall: Float, t: Float) {
        val far = reach[k]
        // The outside is pulled first and the middle follows.
        val e = ease(t * 1.2f - (1 - far) * 0.2f)
        val grow = lerp(1f, 1.72f, e)
        val x = lerp(W * 0.5f, W * 0.90f, e)
        val y = lerp(height * if (compact) 0.5f else 0.645f, height * 0.87f, e)
        for (m in WAVES.indices) {
            val a = WAVES[m][2] + WAVES[m][3] * far + e * WAVES[m][4]
            bend[m * 2] = cos(a) * WAVES[m][1]
            bend[m * 2 + 1] = sin(a) * WAVES[m][1]
        }
        // Colours change across one pixel, which keeps every edge smooth, or less where a ring is thinner than that.
        val thin = minOf(if (k > 0) far - reach[k - 1] else 1f, if (k < total) reach[k + 1] - far else 1f)
        val soft = minOf(pixel / 2, thin * minOf(wide, tall) * grow * 0.3f)
        for (p in 0 until POINTS) {
            var v = 1f
            for (m in WAVES.indices) v += cosines[m][p] * bend[m * 2] - sines[m][p] * bend[m * 2 + 1]
            // The first wave goes round once, so its cosine and sine are also the direction.
            val dx = cosines[0][p]
            val dy = sines[0][p]
            val ex = x + far * v * wide * grow * dx
            val ey = y + far * v * tall * grow * dy
            inside[p * 2] = ex - dx * soft; inside[p * 2 + 1] = ey - dy * soft
            outside[p * 2] = ex + dx * soft; outside[p * 2 + 1] = ey + dy * soft
        }
    }

    override fun draw(c: Canvas, look: Artwork.Look, t: Float, skin: Artwork.Skin) {
        mesh.begin(c, pixel)
        val round = minOf(W, height) / 2 * 0.87f
        val wide = if (compact) round else W * 0.56f
        val tall = if (compact) round else height * 0.325f
        val core = if (look.solved > 0) mix(RAMP[3], skin.ground, ease(t * 1.2f - 0.2f) * 0.6f) else skin.ground
        fun color(b: Int) = if (due(look, b)) look.style.hot
        else if (lit(look, b)) mix(tint[b], skin.ground, ease(t * 1.2f - (1 - reach[b]) * 0.2f) * 0.6f)
        else mix(skin.faint, skin.ground, if (b % 2 == 0) 0.955f else 0.89f)
        if (mesh.plain) {
            for (b in total downTo 0) { edge(b, wide, tall, t); mesh.fill(inside, POINTS - 1, if (b == 0) core else color(b - 1)) }
            return
        }
        edge(0, wide, tall, t)
        mesh.fill(outside, POINTS - 1, core)
        var last = -1
        var before = 0
        for (b in 0 until total) {
            val color = color(b)
            if (!mesh.fits(POINTS * 3)) {
                mesh.end()
                // The next call starts where this one stopped.
                last = mesh.row(inside, POINTS, before)
            }
            val from = mesh.row(outside, POINTS, color)
            if (last >= 0) mesh.join(last, from, POINTS)
            edge(b + 1, wide, tall, t)
            last = mesh.row(inside, POINTS, color)
            mesh.join(from, last, POINTS)
            before = color
        }
        mesh.end()
    }

    private companion object {
        const val POINTS = 85
        /** How often round, how strong, where it starts, how it changes outwards, how far it turns on the way home. */
        val WAVES = arrayOf(
            floatArrayOf(1f, 0.10f, 0.4f, 1.3f, 1.4f), floatArrayOf(2f, 0.075f, 2.1f, -1.9f, -1.8f), floatArrayOf(3f, 0.05f, 4.0f, 2.6f, 2.2f),
            floatArrayOf(5f, 0.028f, 1.0f, -3.4f, -2.6f), floatArrayOf(8f, 0.012f, 3.0f, 4.0f, 3.0f),
        )
        val RAMP = colors(0xFF174D5E, 0xFF2C7F8D, 0xFF93C7C1, 0xFFF7ECD9, 0xFFF4B78C, 0xFFE0694A, 0xFF9A3535)
    }
}

/** A paper dahlia that opens from its heart. At home it leans into the corner, and today's petals drift loose above the icons. */
class Bloom(height: Float, total: Int, compact: Boolean, pixel: Float) : Scene(height, total, compact, pixel) {
    private val petal = FloatArray(SIDE * 4)
    private val along = FloatArray(SIDE) { it / (SIDE - 1f) }
    /** Narrow at the root, widest past the middle, ending in a point. */
    private val broad = FloatArray(SIDE) { sin(HALF * along[it].pow(0.88f)).coerceAtLeast(0f) * 1.06f * (1 - 0.12f * along[it].pow(3)) }

    override fun draw(c: Canvas, look: Artwork.Look, t: Float, skin: Artwork.Skin) {
        mesh.begin(c, pixel)
        val ground = skin.ground
        val whole = if (compact) minOf(W, height) * 0.495f else minOf(W * 0.49f, height * 0.35f)
        // From the outside in, so every petal lies on the ones that opened after it.
        for (i in total - 1 downTo 0) {
            val part = i / total.toFloat()
            val root = sqrt((i + 0.5f) / total)
            val e = ease(t * 1.5f - (1 - root) * 0.5f)
            val hot = due(look, i)
            val grow = whole * lerp(1f, 2.15f, e)
            var angle = (i * GOLDEN % (2 * PI)).toFloat() + e * 1.1f
            // The first petals start behind the centre, which closes the heart.
            val from = (root * 0.66f - 0.085f) * grow
            val heartX = lerp(W * 0.5f, W * 0.93f, e)
            val heartY = lerp(height * if (compact) 0.5f else 0.62f, height * 0.89f, e)
            if (i == HEARTS - 1 && look.solved >= HEARTS) {
                for (p in 0 until SIDE * 2) { petal[p * 2] = heartX + cos(HALF * p / SIDE) * grow * 0.155f; petal[p * 2 + 1] = heartY + sin(HALF * p / SIDE) * grow * 0.155f }
                mesh.fill(petal, SIDE * 2, tone(0.12f, 1, e))
            }
            var x = heartX + cos(angle) * from
            var y = heartY + sin(angle) * from
            var long = (0.13f + 0.295f * root) * grow * (1 + 0.10f * sin(HALF * e))
            if (hot) {
                val spot = LOOSE[(i - look.solved).coerceIn(0, LOOSE.size - 1)]
                x = lerp(x, W * spot[0], e); y = lerp(y, height * spot[1], e)
                angle = lerp(angle, spot[2], e); long = lerp(long, W * 0.225f, e)
            }
            val fat = long * lerp(0.30f, 0.235f, root)
            val ux = cos(angle)
            val uy = sin(angle)
            for (half in 0..1) {
                val s = if (half == 0) fat else -fat
                // The crease is straight and the edge is curved.
                for (p in 0 until SIDE) {
                    petal[p * 2] = x + ux * along[p] * long - uy * broad[p] * s
                    petal[p * 2 + 1] = y + uy * along[p] * long + ux * broad[p] * s
                }
                mesh.fill(petal, SIDE, when {
                    hot -> if (half == 0) look.style.hot else SHADE
                    lit(look, i) -> tone(part, half, e)
                    else -> mix(skin.faint, ground, if (half == 0) 0.885f else 0.94f)
                })
            }
        }
        mesh.end()
    }

    /** Pale in the heart, deep at the rim. The folded side is a step further along, and at home the whole flower deepens. */
    private fun tone(part: Float, half: Int, e: Float): Int {
        val at = lerp(part * (HEART.size - 2) + if (half == 0) 0f else 0.62f, 3.1f + part * 1.9f + if (half == 0) 0f else 0.9f, e).coerceAtMost(HEART.size - 1.001f)
        val i = at.toInt()
        return mix(mix(HEART[i], HEART[i + 1], at - i), NIGHT, e * 0.45f)
    }

    private companion object {
        const val SIDE = 16
        /** Once this many petals are open, a disc beneath them closes the last gaps in the heart. */
        const val HEARTS = 21
        val HEART = colors(0xFFFFEBC4, 0xFFFFC795, 0xFFFF9674, 0xFFF4636F, 0xFFD73F78, 0xFFA52C7B, 0xFF6E1F69)
        val NIGHT = 0xFF270F2E.toInt()
        val SHADE = 0xFFE9AE1C.toInt()
        /** Where today's petals come to rest, as parts of the screen, and which way they point. */
        val LOOSE = arrayOf(floatArrayOf(0.17f, 0.285f, 0.6f), floatArrayOf(0.56f, 0.235f, 2.2f), floatArrayOf(0.70f, 0.415f, 1.2f), floatArrayOf(0.24f, 0.47f, 2.7f))
    }
}

/** A little town, one building per problem, spreading out from its first houses. Unlocking lifts you high above it, to look down on today's. */
class Town(height: Float, total: Int, compact: Boolean, pixel: Float) : Scene(height, total, compact, pixel) {
    /** [a] and [b] are its place on the ground, [order] the problem it stands for. */
    private class House(val a: Float, val b: Float) {
        var order = 0
        var color = 0
        var kind = 0
        var tall = 0f
        var away = 0f
    }

    /** The side of a plot. */
    private val side: Float
    private val middle: Float
    /** Half the width of the slab a model stands on, in plots. */
    private val base: Float
    private val houses: List<House>
    /** The same, in the order they are built. */
    private val built: MutableList<House>

    init {
        val plots: List<House>
        if (compact) {
            // A model on a square base.
            val n = ceil(sqrt(total.toFloat())).toInt()
            base = n / 2f + 0.22f
            side = minOf(W, height * 0.83f / FLAT) / (base * 2 * sqrt(2f))
            middle = height * 0.5f + side * 0.2f
            plots = List(n * n) { House(it % n - (n - 1) / 2f, it / n - (n - 1) / 2f) }
        } else {
            // From edge to edge, with as many rows as it takes below the clock.
            fun rows(n: Int): Int { var left = total; var rows = 0; while (left > 0) { left -= n + rows % 2; rows++ }; return rows }
            base = 0f
            val n = generateSequence(6) { it + 1 }.first { W / it * (rows(it) + 2) * FLAT / 2 <= height * 0.57f }
            val rows = rows(n)
            side = W / n / sqrt(2f)
            middle = height - W / n * FLAT / 2 * rows / 2
            // The nearest row runs a little off the bottom.
            plots = (0 until rows).flatMap { row -> val across = if ((rows - 1 - row) % 2 == 0) n + 1 else n; List(across) { k ->
                val x = k - (across - 1) / 2f
                val y = (row - (rows - 1) / 2f) / 2
                House(x + y, y - x)
            } }
        }
        val farX = plots.maxOf { abs(it.a - it.b) } + 0.5f
        val farY = plots.maxOf { abs(it.a + it.b) } + 0.5f
        val r = random(11)
        plots.forEach {
            val x = (it.a - it.b) / farX
            val y = (it.a + it.b) / farY
            // Measured from a little in front of the middle, so the last plots are all along the back.
            // Spare plots are left out of the back row, or off the corners of the model.
            it.away = if (compact) maxOf(abs(it.a), abs(it.b)) * 2 / sqrt(plots.size.toFloat()) * 0.55f + sqrt(it.a * it.a + it.b * it.b) / sqrt(plots.size.toFloat()) * 0.62f
            else if (y < -0.95f) 1.2f + abs(x) else sqrt(x * x + (y - 0.2f) * (y - 0.2f)) / 1.42f
        }
        houses = plots.sortedBy { it.away }.take(total)
        // Work moves outwards, but next to the last building where it can, so the buildings of one day stand together.
        val rings = sqrt(total / HALF) * 1.05f / houses.maxOf { it.away }
        val left = houses.map { it to it.away * rings + r() * 0.3f }.toMutableList()
        built = ArrayList(total)
        while (left.isNotEmpty()) {
            val last = built.lastOrNull()
            val next = left.minBy { (it, cost) -> cost + 0.5f * if (last == null) 0f else sqrt((it.a - last.a).pow(2) + (it.b - last.b).pow(2)) }
            left.remove(next)
            built += next.first
        }
        built.forEachIndexed { i, it ->
            it.order = i
            it.color = (r() * WALLS.size).toInt()
            it.kind = (r() * KINDS).toInt()
            // Towers in the old centre, low houses at the edge.
            it.tall = 0.34f + r() * 0.42f + 0.50f * (1 - i / total.toFloat()).pow(2) * r()
        }
    }

    /** Back to front. This order holds however the camera turns within a quarter. */
    private val seen = houses.sortedBy { it.a + it.b }

    private val face = FloatArray(40)
    private var x = 0f
    private var y = 0f
    private var size = 0f
    private var turnS = 0f
    private var turnC = 0f
    private var flat = 0f
    private var up = 0f

    private fun point(at: Int, u: Float, v: Float, h: Float) {
        face[at * 2] = x + size * (u * turnC - v * turnS)
        face[at * 2 + 1] = y + size * ((u * turnS + v * turnC) * flat - h * up)
    }

    private fun top(u0: Float, v0: Float, u1: Float, v1: Float, h: Float, color: Int) {
        point(0, u0, v0, h); point(1, u1, v0, h); point(2, u1, v1, h); point(3, u0, v1, h)
        mesh.fill(face, 4, color)
    }

    private fun box(u0: Float, v0: Float, u1: Float, v1: Float, low: Float, high: Float, s: Shades) {
        point(0, u0, v1, low); point(1, u1, v1, low); point(2, u1, v1, high); point(3, u0, v1, high)
        mesh.fill(face, 4, s.left)
        point(0, u1, v0, low); point(1, u1, v1, low); point(2, u1, v1, high); point(3, u1, v0, high)
        mesh.fill(face, 4, s.right)
        top(u0, v0, u1, v1, high, s.top)
    }

    /** A round-topped opening, in the left wall or the [right] one. */
    private fun arch(from: Float, to: Float, low: Float, high: Float, right: Boolean, color: Int) {
        val r = (to - from) / 2
        val spring = maxOf(low, high - r)
        fun at(k: Int, p: Float, h: Float) = if (right) point(k, .5f, p, h) else point(k, p, .5f, h)
        at(0, from, low); at(1, to, low)
        for (k in 0..6) { val a = HALF * k / 6; at(k + 2, from + r + cos(a) * r, spring + sin(a) * (high - spring)) }
        mesh.fill(face, 9, color)
    }

    /** Half a ball on a roof: lit on the left, in shade on the right. */
    private fun dome(r: Float, h: Float, light: Int, dark: Int) {
        val cx = x
        val cy = y - h * size * up
        for (part in 0..1) {
            val s = if (part == 0) -1 else 1
            for (k in 0..12) {
                val a = HALF * k / 12
                face[k * 2] = cx + s * sin(a) * r * size
                face[k * 2 + 1] = cy - cos(a) * r * size * if (a > HALF / 2) flat else 1f
            }
            mesh.fill(face, 13, if (part == 0) light else dark)
        }
    }

    /** A clipped tree on a roof. */
    private fun tree(u: Float, v: Float, h: Float, r: Float, light: Int, dark: Int) {
        val cx = x + size * (u * turnC - v * turnS)
        val cy = y + size * ((u * turnS + v * turnC) * flat - (h + r) * up)
        for (k in 0 until 14) { val a = TURN * k / 14; face[k * 2] = cx + cos(a) * r * size; face[k * 2 + 1] = cy + sin(a) * r * size }
        mesh.fill(face, 14, dark)
        for (k in 0 until 14) { val a = TURN * k / 14; face[k * 2] = cx + (cos(a) * 0.74f - 0.2f) * r * size; face[k * 2 + 1] = cy + (sin(a) * 0.74f - 0.2f) * r * size }
        mesh.fill(face, 14, light)
    }

    private class Shades(val top: Int, val left: Int, val right: Int, val deep: Int)

    override fun draw(c: Canvas, look: Artwork.Look, t: Float, skin: Artwork.Skin) {
        mesh.begin(c, pixel)
        val ground = skin.ground
        val e = ease(t)
        // One camera for the whole town: it climbs, comes closer and swings round.
        val climb = lerp(LOW, HIGH, e)
        flat = sin(climb)
        up = cos(climb) / cos(LOW)
        size = side * lerp(1f, 1.34f, e)
        val angle = HALF / 4 - 0.42f * e
        turnS = sin(angle)
        turnC = cos(angle)
        // It comes to rest with today's buildings in the open space above the icons.
        val today = (look.solved until minOf(total, look.solved + look.due)).map { built[it] }.let { all -> all.filter { abs(it.a - all[0].a) + abs(it.b - all[0].b) < 7 } }
        val a = if (today.isEmpty()) 0f else today.sumOf { it.a.toDouble() }.toFloat() / today.size
        val b = if (today.isEmpty()) 0f else today.sumOf { it.b.toDouble() }.toFloat() / today.size
        val cx = W / 2 - size * (a * turnC - b * turnS) * e
        val cy = lerp(middle, if (today.isEmpty()) height * 0.56f else height * 0.36f - size * (a * turnS + b * turnC) * flat, e)
        // From above, the town is made of the colour it stands on, so only today's buildings stand out.
        val fade = e * 0.86f
        val clay = intArrayOf(mix(ground, PLASTER, 0.17f), mix(ground, PLASTER, 0.04f), mix(ground, INK, 0.22f), mix(ground, INK, 0.42f))
        val walls = WALLS.map { s -> Shades(mix(s[0], clay[0], fade), mix(s[1], clay[1], fade), mix(s[2], clay[2], fade), mix(s[3], clay[3], fade)) }
        val gold = Shades(HOT[0], HOT[1], HOT[2], HOT[3])
        val plot = mix(skin.faint, ground, if (compact) 0.88f else 0.925f)
        val water = mix(WATER, clay[2], fade)
        val leaf = mix(LEAF, clay[1], fade)
        val leafDark = mix(LEAF_DARK, clay[3], fade)
        if (compact) {
            x = W / 2
            y = cy
            box(-base, -base, base, base, -0.34f, 0f, Shades(mix(skin.faint, ground, 0.94f), mix(skin.faint, ground, 0.84f), mix(skin.faint, ground, 0.76f), 0))
        }
        for (house in seen) {
            x = cx + size * (house.a * turnC - house.b * turnS)
            y = cy + size * (house.a * turnS + house.b * turnC) * flat
            val hot = due(look, house.order)
            if (!hot && !lit(look, house.order)) { top(-.43f, -.43f, .43f, .43f, 0f, plot); continue }
            val s = if (hot) gold else walls[house.color]
            // A ripple runs out from the centre as you leave the ground.
            val h = house.tall * (1 - 0.45f * sin(HALF * ease(t * 1.7f - house.away * 0.5f)))
            when (house.kind) {
                0 -> { box(-.5f, -.5f, .5f, .5f, 0f, h * .62f, s); box(-.29f, -.29f, .29f, .29f, h * .62f, h * 1.25f, s) }
                1 -> { box(-.5f, -.5f, .5f, .5f, 0f, h * .8f, s); top(-.34f, -.34f, .34f, .34f, h * .8f, if (hot) s.deep else water) }
                2 -> { box(-.5f, -.5f, .5f, -.17f, 0f, h, s); box(-.5f, -.17f, .5f, .17f, 0f, h * .66f, s); box(-.5f, .17f, .5f, .5f, 0f, h * .33f, s) }
                3 -> { box(-.5f, -.5f, -.17f, .5f, 0f, h, s); box(-.17f, -.5f, .17f, .5f, 0f, h * .66f, s); box(.17f, -.5f, .5f, .5f, 0f, h * .33f, s) }
                4 -> { box(-.5f, -.5f, .5f, .5f, 0f, h, s); arch(-.2f, .2f, 0f, h * .72f, false, s.deep) }
                5 -> { box(-.5f, -.5f, .5f, .5f, 0f, h, s); for (k in 0..2) arch(-.38f + k * .28f, -.18f + k * .28f, h * .3f, h * .8f, true, s.deep) }
                6 -> { box(-.5f, -.5f, .5f, .5f, 0f, h * .66f, s); top(-.42f, -.42f, .42f, .42f, h * .66f, s.left); dome(.36f, h * .66f, s.top, s.right) }
                7 -> { box(-.5f, -.5f, .5f, .5f, 0f, h * .8f, s); tree(-.2f, .1f, h * .8f, .2f, if (hot) s.top else leaf, if (hot) s.deep else leafDark); tree(.2f, -.12f, h * .8f, .15f, if (hot) s.top else leaf, if (hot) s.deep else leafDark) }
                else -> { box(-.5f, -.5f, .5f, .5f, 0f, h, s); top(-.36f, -.36f, .36f, .36f, h, s.left); arch(-.3f, -.06f, h * .35f, h * .78f, false, s.deep); arch(.08f, .32f, h * .35f, h * .78f, false, s.deep) }
            }
        }
        mesh.end()
    }

    private companion object {
        const val KINDS = 9
        /** How steeply the camera looks down, in radians. The first is the classic drawing angle. */
        const val LOW = 0.6155f
        const val HIGH = 1.02f
        val FLAT = sin(LOW)
        /** Roof, left wall, right wall, openings. */
        val WALLS = listOf(
            colors(0xFFFFDDD0, 0xFFF5AC99, 0xFFDB8270, 0xFFB4574B), colors(0xFFFFF5E4, 0xFFF5DDBF, 0xFFDFBB95, 0xFFB98A63), colors(0xFFFA9A7C, 0xFFE46C50, 0xFFC24E37, 0xFF8E3227),
            colors(0xFFC3CFF6, 0xFF8C9DE0, 0xFF6374C0, 0xFF434F96), colors(0xFFFBB4C2, 0xFFE5859B, 0xFFC25F7B, 0xFF914058),
        )
        val HOT = colors(0xFFFFF3A6, 0xFFFFE04A, 0xFFEDB81F, 0xFFB98208)
        val PLASTER = 0xFFFFF1E0.toInt()
        val INK = 0xFF12060A.toInt()
        val WATER = 0xFF45BFDB.toInt()
        val LEAF = 0xFF4E9C80.toInt()
        val LEAF_DARK = 0xFF2C6E5C.toInt()
    }
}
