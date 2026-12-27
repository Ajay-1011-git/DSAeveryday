package com.dsaeveryday.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import kotlin.math.sqrt

/**
 * Collects flat shapes and thin lines into one drawing call, with soft edges. Android draws each path or line as its
 * own shape, which is far too slow for a picture of hundreds of pieces that all move.
 */
class Mesh {
    private val paint = Paint().apply { color = Color.WHITE }
    private val spots = FloatArray(ROOM * 2)
    private val colors = IntArray(ROOM)
    private val order = ShortArray(ROOM * 9)
    private var used = 0
    private var corners = 0
    private lateinit var c: Canvas
    private var soft = 1f

    /** On Android 9 and older a hardware canvas can't draw a mesh, so shapes are drawn one by one and rows are not available. */
    var plain = false
        private set
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    /** [soft] is the width of one pixel in the units being drawn. */
    fun begin(canvas: Canvas, soft: Float) {
        c = canvas
        this.soft = soft
        plain = Build.VERSION.SDK_INT < 29 && canvas.isHardwareAccelerated
    }

    /** [lines] holds x, y, x, y for each piece; pieces that touch are joined. */
    fun lines(lines: FloatArray, count: Int, thick: Float, color: Int) {
        if (plain) {
            brush.style = Paint.Style.STROKE
            brush.strokeWidth = thick
            brush.color = color
            return c.drawLines(lines, 0, count, brush)
        }
        val inner = maxOf(0f, (thick - soft) / 2)
        val outer = (thick + soft) / 2
        val clear = color and 0xFFFFFF
        var i = 0
        while (i < count) {
            if (used + 8 > ROOM) end()
            val joined = used >= 4 && i > 0 && lines[i] == lines[i - 2] && lines[i + 1] == lines[i - 1] && corners > 0
            val more = i + 4 < count && lines[i + 4] == lines[i + 2] && lines[i + 5] == lines[i + 3]
            if (!joined) across(lines[i], lines[i + 1], lines[i + 2] - lines[i], lines[i + 3] - lines[i + 1], inner, outer, color, clear)
            // Between two pieces the edge points along both, so the line bends without a notch.
            val dx = (if (more) lines[i + 6] else lines[i + 2]) - lines[i]
            val dy = (if (more) lines[i + 7] else lines[i + 3]) - lines[i + 1]
            across(lines[i + 2], lines[i + 3], dx, dy, inner, outer, color, clear)
            for (k in 0 until 3) {
                val a = used - 8 + k
                triangle(a, a + 1, a + 4)
                triangle(a + 1, a + 5, a + 4)
            }
            i += 4
        }
    }

    /** Four corners across a line: clear, solid, solid, clear. */
    private fun across(x: Float, y: Float, dx: Float, dy: Float, inner: Float, outer: Float, color: Int, clear: Int) {
        val long = sqrt(dx * dx + dy * dy)
        val nx = -dy / long
        val ny = dx / long
        corner(x + nx * outer, y + ny * outer, clear)
        corner(x + nx * inner, y + ny * inner, color)
        corner(x - nx * inner, y - ny * inner, color)
        corner(x - nx * outer, y - ny * outer, clear)
    }

    /** Fills a shape without dents, or any shape when [plain]. [shape] holds [count] corners as x, y. The soft edge lies outside it, so neighbours meet without a gap. */
    fun fill(shape: FloatArray, count: Int, color: Int) {
        if (plain) {
            path.rewind()
            path.moveTo(shape[0], shape[1])
            for (i in 1 until count) path.lineTo(shape[i * 2], shape[i * 2 + 1])
            path.close()
            brush.style = Paint.Style.FILL
            brush.color = color
            return c.drawPath(path, brush)
        }
        if (used + count * 2 > ROOM) end()
        var area = 0f
        for (i in 0 until count) {
            val j = (i + 1) % count
            area += shape[i * 2] * shape[j * 2 + 1] - shape[j * 2] * shape[i * 2 + 1]
        }
        // Seen from the side a face has no width, and nothing to show.
        if (area * area < 0.01f) return
        val out = if (area > 0) soft else -soft
        val first = used
        for (i in 0 until count) corner(shape[i * 2], shape[i * 2 + 1], color)
        for (i in 0 until count) {
            val b = (i + count - 1) % count
            val n = (i + 1) % count
            var ax = shape[i * 2 + 1] - shape[b * 2 + 1]
            var ay = shape[b * 2] - shape[i * 2]
            var bx = shape[n * 2 + 1] - shape[i * 2 + 1]
            var by = shape[i * 2] - shape[n * 2]
            val la = sqrt(ax * ax + ay * ay).coerceAtLeast(0.001f)
            val lb = sqrt(bx * bx + by * by).coerceAtLeast(0.001f)
            ax /= la; ay /= la; bx /= lb; by /= lb
            val stretch = out / maxOf(0.35f, 1 + ax * bx + ay * by)
            corner(shape[i * 2] + (ax + bx) * stretch, shape[i * 2 + 1] + (ay + by) * stretch, color and 0xFFFFFF)
        }
        for (i in 1 until count - 1) triangle(first, first + i, first + i + 1)
        for (i in 0 until count) {
            val j = (i + 1) % count
            triangle(first + i, first + j, first + count + i)
            triangle(first + j, first + count + j, first + count + i)
        }
    }

    /** True when [more] corners still fit in this drawing call. */
    fun fits(more: Int) = used + more <= ROOM

    /** Adds a row of corners in one colour and gives its place, to be joined to another row with [join]. */
    fun row(points: FloatArray, count: Int, color: Int): Int {
        val first = used
        for (i in 0 until count) corner(points[i * 2], points[i * 2 + 1], color)
        return first
    }

    fun join(a: Int, b: Int, count: Int) {
        for (i in 0 until count - 1) {
            triangle(a + i, a + i + 1, b + i)
            triangle(a + i + 1, b + i + 1, b + i)
        }
    }

    private fun corner(x: Float, y: Float, color: Int) {
        spots[used * 2] = x
        spots[used * 2 + 1] = y
        colors[used++] = color
    }

    private fun triangle(a: Int, b: Int, d: Int) {
        order[corners++] = a.toShort(); order[corners++] = b.toShort(); order[corners++] = d.toShort()
    }

    /** Draws everything collected so far. */
    fun end() {
        if (corners > 0) c.drawVertices(Canvas.VertexMode.TRIANGLES, used * 2, spots, 0, null, 0, colors, 0, order, 0, corners, paint)
        used = 0
        corners = 0
    }

    private companion object {
        /** Corners per drawing call; an index can't go past 65535. */
        const val ROOM = 32_000
    }
}
