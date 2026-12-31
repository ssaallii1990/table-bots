package com.tablebots.core

import kotlin.math.*
import kotlin.random.Random

/** One game unit is 10 cm of real room. Every height and distance in :core is in units. */
const val UNIT_M = 0.1f
const val CELL = 0.5f
const val BRICK = 0.5f
const val VOID = -99f

/** The battlefield: scanned ground height per 5 cm cell, with toy bricks stacked on top. */
class Terrain(val radius: Float) {
    val n = ceil(radius * 2 / CELL).toInt()
    val ground = FloatArray(n * n)
    /** The solid part: floor, tables, sofas. Hills stand on it and can be dug away, down to here. */
    val base = FloatArray(n * n)
    val dug = BooleanArray(n * n)
    val bricks = Array(n * n) { ArrayList<Int>(0) }
    /** Goes up on every change, so the renderer knows when to rebuild its mesh. */
    @Volatile var version = 0

    fun cell(v: Float) = floor(v / CELL + n / 2f).toInt()
    fun mid(i: Int) = (i - n / 2f + .5f) * CELL
    fun inside(i: Int, j: Int) = i in 0 until n && j in 0 until n

    /** Height of the ground plus bricks, or [VOID] beyond the ring. */
    fun h(x: Float, z: Float): Float {
        if (x * x + z * z > radius * radius) return VOID
        val i = cell(x); val j = cell(z)
        if (!inside(i, j)) return VOID
        return top(i, j)
    }
    fun top(i: Int, j: Int) = ground[i * n + j] + bricks[i * n + j].size * BRICK

    /** Removes bricks in a ball, and digs a hole in hills. Floors and tables are real, so they stay. */
    fun blast(x: Float, y: Float, z: Float, r: Float, lost: (Float, Float, Float, Int) -> Unit) {
        var changed = false
        for (i in cell(x - r)..cell(x + r)) for (j in cell(z - r)..cell(z + r)) {
            if (!inside(i, j)) continue
            val dx = mid(i) - x; val dz = mid(j) - z; val at = i * n + j
            val left = r * r - dx * dx - dz * dz
            if (left > 0 && ground[at] > base[at]) {
                val hole = max(base[at], y - sqrt(left))
                if (hole < ground[at] - .05f) { ground[at] = hole; dug[at] = true; changed = true }
            }
            val c = bricks[at]; if (c.isEmpty()) continue
            val g = ground[at]
            var k = 0
            val before = c.size
            c.removeAll { col ->
                val by = g + (k++ + .5f) * BRICK
                val hit = dx * dx + dz * dz + (by - y) * (by - y) < r * r
                if (hit) lost(mid(i), by, mid(j), col)
                hit
            }
            if (c.size != before) changed = true
        }
        if (changed) version++
    }

    /** A hill somebody adds by hand, for things the scanner cannot see such as clear glass. */
    fun addHill(x: Float, z: Float, height: Float = 2.2f) {
        val base = h(x, z); if (base == VOID) return
        for (i in 0 until n) for (j in 0 until n) {
            val g = ground[i * n + j]
            if (abs(g - base) > 1f) continue
            ground[i * n + j] = max(g, base + height - hypot(mid(i) - x, mid(j) - z) * SLOPE)
        }
        version++
    }

    /** A made-up land for playing without scanning a room: round hills to dig, and solid blocks with a ramp up. */
    fun randomLand(rng: Random) {
        ground.fill(0f); base.fill(0f); dug.fill(false); bricks.forEach { it.clear() }
        fun rnd(a: Float, b: Float) = a + rng.nextFloat() * (b - a)
        repeat((radius * rnd(.4f, .75f)).roundToInt().coerceIn(3, 11)) {
            val a = rnd(0f, 2 * PI.toFloat()); val r = sqrt(rng.nextFloat()) * radius * .9f; val x = cos(a) * r; val z = sin(a) * r
            val high = rnd(1f, 2f + radius * .1f); val wide = high * rnd(2f, 2.8f) // wide enough to walk up
            for (i in 0 until n) for (j in 0 until n) { val s = hypot(mid(i) - x, mid(j) - z) / wide; if (s < 1) ground[i * n + j] = max(ground[i * n + j], high * (1 - s * s) * (1 - s * s)) }
        }
        val blocks = ArrayList<FloatArray>(); val want = if (radius < 7) 1 else 1 + rng.nextInt((radius / 4).toInt())
        var tries = 0
        while (blocks.size < want && tries++ < 60) {
            val a = rnd(0f, 2 * PI.toFloat()); val r = rnd(.3f, .65f) * radius; val x = cos(a) * r; val z = sin(a) * r
            val hx = rnd(1.1f, .8f + radius * .13f); val hz = rnd(1.1f, .8f + radius * .13f); val high = rnd(1.4f, 1.6f + radius * .12f); val long = high / .8f
            if (blocks.any { hypot(it[0] - x, it[1] - z) < it[2] + max(hx, hz) + long + 1 }) continue
            blocks += floatArrayOf(x, z, max(hx, hz) + long)
            val alongX = abs(x) > abs(z); val to = if (alongX) -sign(x) else -sign(z) // the ramp faces the middle
            for (i in 0 until n) for (j in 0 until n) {
                val dx = mid(i) - x; val dz = mid(j) - z; val at = i * n + j
                val out = if (alongX) dx * to - hx else dz * to - hz; val side = abs(if (alongX) dz else dx)
                val y = if (abs(dx) <= hx && abs(dz) <= hz) high else if (out > 0 && out < long && side < 1.05f) high - out * .8f else continue
                ground[at] = y; base[at] = y
            }
        }
        version++
    }

    /** Toy-brick forts on flat spots, on the floor or on a table top. */
    fun buildForts(rng: Random) {
        bricks.forEach { it.clear() }
        val want = (radius * .7f).roundToInt().coerceIn(3, 9)
        val placed = ArrayList<FloatArray>()
        var tries = 0
        while (placed.size < want && tries++ < 400) {
            val a = rng.nextFloat() * 2 * PI.toFloat(); val r = sqrt(rng.nextFloat()) * (radius - 2f)
            val x = cos(a) * r; val z = sin(a) * r
            if (placed.any { hypot(it[0] - x, it[1] - z) < 3.6f }) continue
            val ci = cell(x); val cj = cell(z)
            var flat = true
            for (i in ci - 2..ci + 2) for (j in cj - 2..cj + 2)
                if (!inside(i, j) || abs(ground[i * n + j] - ground[ci * n + cj]) > .3f) flat = false
            if (!flat) continue
            val p = PALETTE[rng.nextInt(PALETTE.size)]; val q = PALETTE[rng.nextInt(PALETTE.size)]
            fun put(i: Int, j: Int, high: Int) {
                val c = bricks[(ci + i) * n + cj + j]
                while (c.size < high) c.add(if (c.size % 2 == 0) p else q)
            }
            when (placed.size % 4) {
                0 -> for (i in -2..2) for (j in -2..2) {
                    val e = max(abs(i), abs(j)) == 2; val corner = abs(i) == 2 && abs(j) == 2
                    put(i, j, if (corner) 5 else if (e) (if ((i + j) and 1 == 0) 3 else 2) else 1)
                }
                1 -> { val s = rng.nextBoolean(); for (i in -2..2) for (w in 0..1) put(if (s) i else w, if (s) w else i, if (i and 1 == 0) 3 else 2) }
                2 -> for (i in 0..3) for (j in -1..1) put(i - 2, j, i + 1)
                else -> for (i in -1..1) for (j in -1..1) put(i, j, 5)
            }
            placed += floatArrayOf(x, z)
        }
        version++
    }

    companion object {
        const val SLOPE = .85f
        val PALETTE = intArrayOf(0xffc92b, 0x35b566, 0xff7f2a, 0x8f56d8, 0xf2efe6, 0x27b3c4)
    }
}

/**
 * Turns depth-camera points into a [Terrain]. Each cell keeps a small histogram of the heights seen
 * there, so walking around an object keeps improving it and a few bad points do no harm.
 */
class Scanner(val terrain: Terrain) {
    private val n = terrain.n
    private val bins = ShortArray(n * n * BINS)
    private val total = IntArray(n * n)
    private val planeTop = FloatArray(n * n)

    fun point(x: Float, y: Float, z: Float) {
        if (y < -.6f || x * x + z * z > terrain.radius * terrain.radius) return
        val i = terrain.cell(x); val j = terrain.cell(z)
        if (!terrain.inside(i, j)) return
        val b = (max(0f, y) / BIN).toInt(); if (b >= BINS) return
        val c = i * n + j
        if (bins[c * BINS + b] < 30000) { bins[c * BINS + b]++; total[c]++ }
    }

    /** A flat surface ARCore found, as an x,z polygon at height [y]. Works on phones with no depth. */
    fun plane(poly: FloatArray, y: Float) {
        if (y < MIN_H || y > BINS * BIN) return
        for (i in 0 until n) for (j in 0 until n)
            if (inPolygon(poly, terrain.mid(i), terrain.mid(j))) planeTop[i * n + j] = max(planeTop[i * n + j], y)
    }

    /**
     * One depth image. [mm] gives millimetres, [ok] whether the pixel can be trusted, [toField] is a
     * column-major 4x4 from camera metres to field units. Camera looks down -z, y up.
     */
    fun depth(w: Int, h: Int, fx: Float, fy: Float, cx: Float, cy: Float, step: Int, toField: FloatArray, mm: (Int, Int) -> Int, ok: (Int, Int) -> Boolean) {
        val m = toField
        var v = 0
        while (v < h) {
            var u = 0
            while (u < w) {
                val d = mm(u, v) / 1000f
                if (d > .15f && d < 3.5f && ok(u, v)) {
                    val x = d * (u + .5f - cx) / fx; val y = d * (cy - v - .5f) / fy; val z = -d
                    point(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14])
                }
                u += step
            }
            v += step
        }
    }

    /** How much of the ring has been looked at, 0..1. */
    fun coverage(): Float {
        var seen = 0; var all = 0
        for (i in 0 until n) for (j in 0 until n) if (terrain.h(terrain.mid(i), terrain.mid(j)) != VOID) { all++; if (total[i * n + j] >= 4 || planeTop[i * n + j] > 0) seen++ }
        return seen.toFloat() / max(1, all)
    }

    /**
     * The highest place where points bunch together. Real surfaces fill neighbouring bins; stray
     * points are spread thinly. The share is small because at a table's edge most points are on its side.
     */
    private fun raw(c: Int): Float {
        val need = max(6, total[c] * 8 / 100); val o = c * BINS
        for (b in BINS - 1 downTo 1) if (bins[o + b] + bins[o + b - 1] >= need) {
            val h = ((if (bins[o + b] >= bins[o + b - 1]) b else b - 1) + .5f) * BIN
            return if (h < MIN_H) planeTop[c] else max(h, planeTop[c])
        }
        return planeTop[c]
    }

    /** Works out the ground: big things (tables, sofas) stay cliffs, small things (bottles) become hills. */
    fun finish() {
        val seen = FloatArray(n * n) { raw(it) }
        // even a bottle covers two cells, so a cell unlike all its neighbours is a camera mistake
        val h = FloatArray(n * n) { c ->
            val i = c / n; val j = c % n
            val friend = (-1..1).any { a -> (-1..1).any { b -> (a != 0 || b != 0) && terrain.inside(i + a, j + b) && abs(seen[(i + a) * n + j + b] - seen[c]) < max(.8f, seen[c] * .3f) } }
            if (friend) seen[c] else 0f
        }
        val base = spread(spread(h, false), true)
        val out = base.copyOf()
        val reach = 14
        for (i in 0 until n) for (j in 0 until n) {
            val c = i * n + j
            if (h[c] - base[c] < MIN_H) continue
            // touching something wide that is as tall or taller: this is its edge or side, not a separate object
            if ((-1..1).any { a -> (-1..1).any { b -> terrain.inside(i + a, j + b) && base[(i + a) * n + j + b] > max(h[c] - .8f, base[c] + .8f) } }) continue
            val peak = min(h[c], base[c] + MAX_HILL)
            for (a in max(0, i - reach)..min(n - 1, i + reach)) for (b in max(0, j - reach)..min(n - 1, j + reach)) {
                val k = a * n + b
                if (abs(base[k] - base[c]) > .6f) continue // a hill on a table does not spill onto the floor
                out[k] = max(out[k], peak - hypot((a - i).toFloat(), (b - j).toFloat()) * CELL * Terrain.SLOPE)
            }
        }
        out.copyInto(terrain.ground); base.copyInto(terrain.base); terrain.dug.fill(false)
        terrain.version++
    }

    /** Smallest or largest height within [WIDE] cells: used to separate wide things from narrow ones. */
    private fun spread(src: FloatArray, big: Boolean): FloatArray {
        fun pass(s: FloatArray, along: Boolean) = FloatArray(n * n) { c ->
            val i = c / n; val j = c % n; var r = s[c]
            for (d in -WIDE..WIDE) {
                val a = if (along) i + d else i; val b = if (along) j else j + d
                if (!terrain.inside(a, b)) continue
                val q = s[a * n + b]; r = if (big) max(r, q) else min(r, q)
            }
            r
        }
        return pass(pass(src, true), false)
    }

    companion object {
        const val BIN = .25f
        const val BINS = 56 // up to 1.4 m
        const val MIN_H = .5f // ignore bumps under 5 cm: that is camera noise
        const val MAX_HILL = 3.2f
        const val WIDE = 2 // things under about 25 cm wide become hills

        fun inPolygon(p: FloatArray, x: Float, z: Float): Boolean {
            var inside = false; var j = p.size - 2; var i = 0
            while (i < p.size) {
                if ((p[i + 1] > z) != (p[j + 1] > z) && x < (p[j] - p[i]) * (z - p[i + 1]) / (p[j + 1] - p[i + 1]) + p[i]) inside = !inside
                j = i; i += 2
            }
            return inside
        }
    }
}
