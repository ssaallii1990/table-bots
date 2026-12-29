package com.tablebots.core

import kotlin.math.*

/** Triangles as position(3) normal(3) colour(4), ready for the graphics card. */
class Mesh(cap: Int = 4096) {
    var data = FloatArray(cap * 10); var size = 0
    val vertices get() = size / 10
    // current part transform: turn about y, tilt about x, scale, move
    private var tx = 0f; private var ty = 0f; private var tz = 0f; private var s = 1f; private var cy = 1f; private var sy = 0f; private var cx = 1f; private var sx = 0f
    fun clear() { size = 0 }
    fun at(x: Float = 0f, y: Float = 0f, z: Float = 0f, yaw: Float = 0f, tilt: Float = 0f, scale: Float = 1f) { tx = x; ty = y; tz = z; s = scale; cy = cos(yaw); sy = sin(yaw); cx = cos(tilt); sx = sin(tilt) }
    private fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, c: Int, a: Float) {
        if (size + 10 > data.size) data = data.copyOf(data.size * 2)
        val y1 = y * cx - z * sx; val z1 = y * sx + z * cx; val m1 = ny * cx - nz * sx; val o1 = ny * sx + nz * cx
        val d = data; var i = size
        d[i++] = tx + s * (x * cy + z1 * sy); d[i++] = ty + s * y1; d[i++] = tz + s * (z1 * cy - x * sy)
        d[i++] = nx * cy + o1 * sy; d[i++] = m1; d[i++] = o1 * cy - nx * sy
        d[i++] = (c shr 16 and 255) / 255f; d[i++] = (c shr 8 and 255) / 255f; d[i++] = (c and 255) / 255f; d[i++] = a
        size = i
    }
    fun quad(p: FloatArray, nx: Float, ny: Float, nz: Float, c: Int, a: Float = 1f) { for (k in ORDER) v(p[k * 3], p[k * 3 + 1], p[k * 3 + 2], nx, ny, nz, c, a) }
    /** Box by centre and size; [faces] bits: +x -x +y -y +z -z. */
    fun box(x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, c: Int, faces: Int = 63) {
        val a = w / 2; val b = h / 2; val e = d / 2
        for (f in 0..5) if (faces shr f and 1 == 1) {
            val g = if (f % 2 == 0) 1f else -1f
            val q = when (f / 2) {
                0 -> floatArrayOf(x + g * a, y - b, z + g * e, x + g * a, y - b, z - g * e, x + g * a, y + b, z - g * e, x + g * a, y + b, z + g * e)
                1 -> floatArrayOf(x - a, y + g * b, z + g * e, x + a, y + g * b, z + g * e, x + a, y + g * b, z - g * e, x - a, y + g * b, z - g * e)
                else -> floatArrayOf(x - g * a, y - b, z + g * e, x + g * a, y - b, z + g * e, x + g * a, y + b, z + g * e, x - g * a, y + b, z + g * e)
            }
            quad(q, if (f / 2 == 0) g else 0f, if (f / 2 == 1) g else 0f, if (f / 2 == 2) g else 0f, c)
        }
    }
    fun ball(x: Float, y: Float, z: Float, r: Float, c: Int, a: Float = 1f, seg: Int = 10) {
        val rows = seg / 2
        for (i in 0 until rows) for (j in 0 until seg) {
            fun p(u: Int, w: Int): FloatArray { val t = PI.toFloat() * u / rows; val f = 2 * PI.toFloat() * w / seg; return floatArrayOf(sin(t) * cos(f), cos(t), sin(t) * sin(f)) }
            for (k in arrayOf(p(i, j), p(i + 1, j + 1), p(i + 1, j), p(i, j), p(i, j + 1), p(i + 1, j + 1))) v(x + k[0] * r, y + k[1] * r, z + k[2] * r, k[0], k[1], k[2], c, a)
        }
    }
    /** Smooth egg shape with its own radius each way: the robots are made of these. [front] draws only the +z half. */
    fun egg(x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, c: Int, seg: Int = 12, front: Boolean = false) {
        val b = if (front) FRONTS[seg] else BALLS[seg]; var i = 0
        while (i < b.size) {
            val nx = b[i] / rx; val ny = b[i + 1] / ry; val nz = b[i + 2] / rz; val l = 1 / sqrt(nx * nx + ny * ny + nz * nz)
            v(x + b[i] * rx, y + b[i + 1] * ry, z + b[i + 2] * rz, nx * l, ny * l, nz * l, c, 1f); i += 3
        }
    }
    /** A smooth oval sticker, [w] by [h], on the front of an egg. */
    fun patch(x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, dy: Float, w: Float, h: Float, c: Int) {
        fun p(r: Int, k: Int) { val a = CIRCLE[k % 24 * 2] * w * r / 3; val b = dy + CIRCLE[k % 24 * 2 + 1] * h * r / 3
            val e = rz * sqrt(max(0f, 1 - (a / rx) * (a / rx) - (b / ry) * (b / ry))); val nx = a / (rx * rx); val ny = b / (ry * ry); val nz = e / (rz * rz); val l = 1 / sqrt(nx * nx + ny * ny + nz * nz)
            v(x + a + nx * l * .012f, y + b + ny * l * .012f, z + e + nz * l * .012f, nx * l, ny * l, nz * l, c, 1f) }
        for (r in 0 until 3) for (k in 0 until 24) { p(r, k); p(r + 1, k); p(r + 1, k + 1); if (r > 0) { p(r, k); p(r + 1, k + 1); p(r, k + 1) } }
    }
    /** Cylinder or cone along z. */
    fun tube(x: Float, y: Float, z: Float, r0: Float, r1: Float, len: Float, c: Int, seg: Int = 10) {
        for (j in 0 until seg) {
            val a = 2 * PI.toFloat() * j / seg; val b = 2 * PI.toFloat() * (j + 1) / seg
            val q = floatArrayOf(x + cos(a) * r0, y + sin(a) * r0, z - len / 2, x + cos(b) * r0, y + sin(b) * r0, z - len / 2, x + cos(b) * r1, y + sin(b) * r1, z + len / 2, x + cos(a) * r1, y + sin(a) * r1, z + len / 2)
            quad(q, cos((a + b) / 2), sin((a + b) / 2), 0f, c)
            v(x, y, z + len / 2, 0f, 0f, 1f, c, 1f); v(q[9], q[10], q[11], 0f, 0f, 1f, c, 1f); v(q[6], q[7], q[8], 0f, 0f, 1f, c, 1f)
        }
    }
    /** Flat disc facing up: shadows and brick studs. */
    fun disc(x: Float, y: Float, z: Float, r: Float, c: Int, a: Float, seg: Int = 12) {
        for (j in 0 until seg) { val p = 2 * PI.toFloat() * j / seg; val q = 2 * PI.toFloat() * (j + 1) / seg
            v(x, y, z, 0f, 1f, 0f, c, a); v(x + cos(q) * r, y, z + sin(q) * r, 0f, 1f, 0f, c, a); v(x + cos(p) * r, y, z + sin(p) * r, 0f, 1f, 0f, c, a) }
    }
    companion object {
        private val ORDER = intArrayOf(0, 1, 2, 0, 2, 3)
        private val CIRCLE = FloatArray(48) { val a = 2 * PI.toFloat() * (it / 2) / 24; if (it % 2 == 0) cos(a) else sin(a) }
        /** Unit balls worked out once, because the robots use hundreds of thousands of points a second. */
        private val BALLS = Array(25) { ballOf(it, false) }
        private val FRONTS = Array(25) { ballOf(it, true) }
        private fun ballOf(seg: Int, front: Boolean): FloatArray {
            if (seg < 4) return FloatArray(0)
            val out = ArrayList<Float>(); val rows = seg / 2
            fun p(u: Int, w: Int): FloatArray { val t = PI.toFloat() * u / rows; val f = 2 * PI.toFloat() * w / seg; return floatArrayOf(sin(t) * cos(f), cos(t), sin(t) * sin(f)) }
            fun tri(vararg q: FloatArray) { if (!front || q.sumOf { it[2].toDouble() } > .01) q.forEach { a -> a.forEach { out += it } } }
            for (i in 0 until rows) for (j in 0 until seg) { if (i < rows - 1) tri(p(i, j), p(i + 1, j + 1), p(i + 1, j)); if (i > 0) tri(p(i, j), p(i, j + 1), p(i + 1, j + 1)) }
            return out.toFloatArray()
        }
    }
}

object Scene {
    private fun shade(c: Int, f: Float): Int {
        fun q(s: Int): Int = (((c shr s) and 255) * f).toInt().coerceIn(0, 255)
        return (q(16) shl 16) or (q(8) shl 8) or q(0)
    }

    /** Bricks: only the faces that can be seen. */
    fun bricks(t: Terrain, m: Mesh) {
        m.at(); val n = t.n
        fun top(i: Int, j: Int) = if (t.inside(i, j)) t.top(i, j) else VOID
        for (i in 0 until n) for (j in 0 until n) {
            val c = t.bricks[i * n + j]; val g = t.ground[i * n + j]
            for (k in c.indices) {
                val y = g + (k + 1) * BRICK; var f = 0
                if (top(i + 1, j) < y - .05f) f = f or 1
                if (top(i - 1, j) < y - .05f) f = f or 2
                if (k == c.size - 1) f = f or 4
                if (top(i, j + 1) < y - .05f) f = f or 16
                if (top(i, j - 1) < y - .05f) f = f or 32
                if (f != 0) m.box(t.mid(i), y - BRICK / 2, t.mid(j), CELL * .98f, BRICK * .97f, CELL * .98f, c[k], f)
            }
            if (c.isNotEmpty()) { val y = t.top(i, j); m.box(t.mid(i), y + .04f, t.mid(j), CELL * .46f, .09f, CELL * .46f, shade(c.last(), 1.08f), 55) }
        }
    }

    /** Grass over everything the scan raised above the floor; the real floor stays visible. */
    fun land(t: Terrain, m: Mesh, grow: Float = 1f) {
        m.at(); val n = t.n
        fun g(i: Int, j: Int) = if (t.inside(i, j)) t.ground[i * n + j] else 0f
        for (i in 0 until n) for (j in 0 until n) {
            val h = g(i, j); if (h < .12f || t.h(t.mid(i), t.mid(j)) == VOID) continue
            // a corner blends with neighbours of similar height, and stays sharp at a cliff
            fun corner(a: Int, b: Int): Float { var s = 0f; var k = 0
                for (p in 0..1) for (q in 0..1) { val o = g(i + a * p, j + b * q); if (abs(o - h) < 1f) { s += o; k++ } }
                return s / k * grow }
            val y00 = corner(-1, -1); val y10 = corner(1, -1); val y11 = corner(1, 1); val y01 = corner(-1, 1)
            val x = t.mid(i); val z = t.mid(j); val e = CELL / 2
            val nx = (y00 + y01 - y10 - y11) / 2; val nz = (y00 + y10 - y01 - y11) / 2; val l = sqrt(nx * nx + nz * nz + CELL * CELL)
            val patch = if ((i / 2 * 7 + j / 2 * 13) % 5 < 2) .92f else 1f
            m.quad(floatArrayOf(x - e, y01, z + e, x + e, y11, z + e, x + e, y10, z - e, x - e, y00, z - e), nx / l, CELL / l, nz / l, shade(if (t.dug[i * n + j]) 0x8a5a33 else 0x5dbb46, patch))
            fun wall(di: Int, dj: Int, ax: Float, az: Float, ay: Float, bx: Float, bz: Float, by: Float) {
                val o = g(i + di, j + dj); if (o > h - 1f) return
                val lo = o * grow; val lip = .22f * grow; val fx = di.toFloat(); val fz = dj.toFloat()
                m.quad(floatArrayOf(ax, ay - lip, az, bx, by - lip, bz, bx, by, bz, ax, ay, az), fx, 0f, fz, 0x469936)
                m.quad(floatArrayOf(ax, lo, az, bx, lo, bz, bx, by - lip, bz, ax, ay - lip, az), fx, 0f, fz, shade(0x9b6a3f, patch))
            }
            wall(1, 0, x + e, z + e, y11, x + e, z - e, y10); wall(-1, 0, x - e, z - e, y00, x - e, z + e, y01)
            wall(0, 1, x - e, z + e, y01, x + e, z + e, y11); wall(0, -1, x + e, z - e, y10, x - e, z - e, y00)
        }
    }

    /** What the robots see beyond the scan: a floor to walk on, sea all round, clouds and a sun. */
    fun outside(t: Terrain, m: Mesh) {
        m.at(); val r = t.radius; val k = ceil(r).toInt()
        for (i in -k until k) for (j in -k until k) {
            val x = i + .5f; val z = j + .5f; if (hypot(x, z) > r + .2f) continue
            m.quad(floatArrayOf(x - .5f, -.02f, z + .5f, x + .5f, -.02f, z + .5f, x + .5f, -.02f, z - .5f, x - .5f, -.02f, z - .5f), 0f, 1f, 0f, if ((i + j) and 1 == 0) 0xe8cf94 else 0xdfc385)
        }
        for (i in 0 until 48) { val a = 2 * PI.toFloat() * i / 48; val b = 2 * PI.toFloat() * (i + 1) / 48; val q = r + .16f
            m.quad(floatArrayOf(cos(a) * q, -3f, sin(a) * q, cos(b) * q, -3f, sin(b) * q, cos(b) * q, 0f, sin(b) * q, cos(a) * q, 0f, sin(a) * q), cos(a), 0f, sin(a), 0xb98d52) }
        m.disc(0f, -3f, 0f, 150f, 0x2f9fd0, 1f, 40)
        for (i in 0 until 14) { val a = i * 2.4f; val d = 55f + i % 4 * 12; val y = 20f + i % 5 * 5; for (q in -1..1) m.ball(cos(a) * d - sin(a) * q * 5, y - abs(q), sin(a) * d + cos(a) * q * 5, 5f - abs(q) * 1.4f, 0xffffff, 1f, 10) }
        m.ball(52f, 66f, 40f, 7f, 0xfff0a0, 1f, 16)
    }

    /** The robot's own launcher, seen from inside its head. */
    fun launcher(g: Game, e: Eye, m: Mesh, charge: Float) {
        val s = g.bot.size; m.at(e.p.x, e.p.y, e.p.z, e.yaw, -e.pitch, s)
        val z = .62f - charge * .1f; val c = Game.TEAM_COLOR[g.team]
        m.box(-.17f, -.36f, z - .1f, .1f, .1f, .3f, c); m.tube(-.17f, -.34f, z + .15f, .045f, .06f, .3f, 0xf4f1ea, 14); m.box(-.17f, -.28f, z + .22f, .02f, .04f, .02f, 0xffc92b)
    }

    fun ring(t: Terrain, m: Mesh) {
        m.at(); val k = 96
        for (i in 0 until k) { val a = 2 * PI.toFloat() * i / k; val b = 2 * PI.toFloat() * (i + 1) / k; val r = t.radius; val q = r + .16f
            m.quad(floatArrayOf(cos(a) * r, .03f, sin(a) * r, cos(b) * r, .03f, sin(b) * r, cos(b) * q, .03f, sin(b) * q, cos(a) * q, .03f, sin(a) * q), 0f, 1f, 0f, if (i / 4 % 2 == 0) 0xffc92b else 0x1d1a2b) }
    }

    /** Everything that moves. [time] drives the wobbles. */
    fun actors(g: Game, m: Mesh, time: Float, aim: List<Vec>, inside: Eye? = null) {
        val t = g.terrain
        m.at()
        fun shadow(p: Vec, r: Float) { val h = t.h(p.x, p.z); if (h != VOID) m.disc(p.x, h + .03f, p.z, r, 0, .32f) }
        for (b in g.bots) if (!b.dead && b.fall == 0f) shadow(b.p, .55f * b.size)
        g.shot?.let { shadow(it.p, .3f) }
        for (b in g.bots) if (!b.dead && (inside == null || b !== g.bot)) robot(m, b, time, b === g.bot)
        val a = g.bot
        if (inside == null && !a.dead && (g.phase == Phase.READY || g.phase == Phase.PLAY)) { m.at(a.p.x, a.showY + (if (a.boss) 4.2f else 2.1f) + sin(time * 5) * .12f, a.p.z, time * 2, PI.toFloat() / 2); m.tube(0f, 0f, 0f, .24f, 0f, .42f, 0xffc92b, 4) }
        m.at(); for (d in aim) m.ball(d.x, d.y, d.z, .09f, 0xffffff, 1f, 6)
        g.shot?.let { s ->
            val yaw = atan2(s.v.x, s.v.z)
            when (s.gun) {
                Gun.METEOR -> { m.at(s.p.x, s.p.y, s.p.z, yaw, s.t * 9); m.tube(0f, 0f, 0f, .08f, .08f, .5f, 0xe8372c); m.ball(0f, 0f, .3f, .14f + .05f * sin(time * 30), 0xfff27a, 1f, 6) }
                Gun.TELEPORT -> { m.at(s.p.x, s.p.y, s.p.z, time * 8); m.egg(0f, 0f, 0f, .24f, .24f, .24f, 0x9ff3ff); m.box(0f, 0f, 0f, .7f, .06f, .7f, 0x7a35c9) }
                Gun.PARTY -> { m.at(s.p.x, s.p.y, s.p.z, yaw, s.t * 9); m.ball(0f, 0f, 0f, .27f, 0xff5fa8); m.box(0f, 0f, 0f, .5f, .12f, .12f, 0xffc92b); m.box(0f, 0f, 0f, .12f, .5f, .12f, 0x27b3c4) }
                Gun.ROCKET -> { m.at(s.p.x, s.p.y, s.p.z, yaw, -atan2(s.v.y, hypot(s.v.x, s.v.z))); m.tube(0f, 0f, 0f, .14f, .14f, .5f, 0xf4f1ea); m.tube(0f, 0f, .37f, .14f, 0f, .25f, 0xe8372c); m.ball(0f, 0f, -.32f, .1f + .05f * sin(time * 40), 0xffb52e, 1f, 6) }
                Gun.BOMB -> { m.at(s.p.x, s.p.y, s.p.z, yaw, s.t * 8); m.ball(0f, 0f, 0f, .26f, 0x24222e); m.box(0f, .28f, 0f, .12f, .12f, .12f, 0xffc92b) }
                else -> { m.at(s.p.x, s.p.y, s.p.z, yaw); m.ball(0f, .46f, 0f, .34f, 0xf4f1ea); m.ball(0f, .48f, -.25f, .29f, 0xf4f1ea); m.box(0f, .56f, .4f, .28f, .28f, .3f, 0x34323f)
                    for (x in arrayOf(-1, 1)) { m.box(x * .08f, .6f, .56f, .07f, .07f, .03f, 0xff4030); for (z in arrayOf(-1, 1)) m.box(x * .17f, .13f, z * .2f, .09f, .26f, .09f, 0x34323f) } }
            }
        }
        m.at()
        for (d in g.rain) if (d.gun == Gun.PARTY) m.ball(d.p.x, d.p.y, d.p.z, .17f, 0xff5fa8, 1f, 8) else if (d.wait <= 0) { m.ball(d.p.x, d.p.y, d.p.z, .34f, 0x5a3a2a, 1f, 8); for (k in 1..4) m.ball(d.p.x - d.v.x * k * .025f, d.p.y - d.v.y * k * .025f, d.p.z - d.v.z * k * .025f, .34f - k * .06f, if (k < 3) 0xff7f2a else 0xffc92b, .9f - k * .15f, 6) }
        m.at()
        for (b in g.bots) if (!b.dead && (inside == null || b !== g.bot)) {
            if (b.frozen) for (k in 0..5) m.box(b.p.x + cos(k * 1.05f) * .5f * b.size, b.showY + .35f * b.size, b.p.z + sin(k * 1.05f) * .5f * b.size, .22f * b.size, (.5f + k % 3 * .2f) * b.size, .22f * b.size, 0xbdf1ff)
            if (b.shield) m.ball(b.p.x, b.showY + .7f * b.size, b.p.z, .95f * b.size, 0x7de3ff, .28f, 16)
        }
        for (b in g.bits) { m.at(b.p.x, b.p.y, b.p.z, b.t * 6, b.t * 8, (3 - b.t * 1.5f).coerceIn(0f, 1f)); m.box(0f, 0f, 0f, .2f, .2f, .2f, b.color) }
        m.at()
        for (b in g.blasts) { val r = b.r * sqrt(b.t) * .9f; m.ball(b.p.x, b.p.y, b.p.z, r * .7f, 0xfff0a0, 1 - b.t, 14); m.ball(b.p.x, b.p.y, b.p.z, r, 0xff9d2a, (1 - b.t) * .7f, 14) }
        g.ray?.let { r ->
            val dx = r.b.x - r.a.x; val dy = r.b.y - r.a.y; val dz = r.b.z - r.a.z; val flat = hypot(dx, dz); val l = sqrt(flat * flat + dy * dy)
            if (r.gun != Gun.PUNCH) { m.at((r.a.x + r.b.x) / 2, (r.a.y + r.b.y) / 2, (r.a.z + r.b.z) / 2, atan2(dx, dz), -atan2(dy, flat)); val w = .09f * (1 - r.t / .6f) + .01f; m.tube(0f, 0f, 0f, w, w, l, if (r.gun == Gun.FREEZE) 0x7de3ff else 0xff3b5c); m.tube(0f, 0f, 0f, w * .4f, w * .4f, l + .02f, 0xffffff) }
            else { val k = sin((r.t / .6f).coerceIn(0f, 1f) * PI.toFloat()); m.at(r.a.x + dx * k, r.a.y, r.a.z + dz * k, atan2(dx, dz), 0f, l / 1.6f); m.ball(0f, 0f, 0f, .32f, 0xe8372c, 1f, 12); m.box(0f, 0f, -.32f, .3f, .3f, .2f, 0xf4f1ea); m.box(-.24f, .14f, 0f, .16f, .16f, .26f, 0xe8372c) }
            m.at()
        }
        g.beam?.let { b -> for (k in 0..2) { var q = (b.t * 1.6f + k / 3f) % 1f; if (b.pull) q = 1 - q; val r = .6f + q * (Gun.MAGNET.blast - .6f); val a0 = atan2(b.dz, b.dx)
            for (i in -6..6) m.ball(b.by.p.x + cos(a0 + i * .11f) * r, b.by.p.y + .7f, b.by.p.z + sin(a0 + i * .11f) * r, .11f, 0x7de3ff, .9f, 6) } }
    }

    /** A cuddly robot: big head, big eyes, small feet. Its face shows how it feels. */
    internal fun robot(m: Mesh, b: Bot, time: Float, active: Boolean) {
        val c = if (b.boss) Game.BOSS_COLOR else Game.TEAM_COLOR[b.team]
        val pale = 0xfff6e8; val dark = 0x262338; val glow = if (b.boss) 0xffe45c else 0x9ff3ff; val pink = 0xff8fa8
        val beat = (b.name.hashCode() and 1023) / 100f // so they do not all blink together
        val flying = !b.ground; val sad = !flying && b.hp * 3 < b.maxHp
        val y = (if (b.fall > 0) b.p.y else b.showY) + if (active && b.ground) abs(sin(b.step)) * .09f else 0f
        val sc = max(.05f, 1 - b.fall * .75f) * b.size; val tilt = b.fall * 5 + if (b.ground) 0f else (b.v.y * .03f).coerceIn(-.3f, .3f)
        val sway = if (active) sin(b.step) * .12f else 0f; val breathe = 1 + .02f * sin(time * 2.6f + beat)

        m.at(b.p.x, y, b.p.z, b.yaw + sway, tilt, sc)
        val stride = if (active) sin(b.step) * .09f else 0f
        for (s in arrayOf(-1f, 1f)) m.egg(s * .17f, .1f, .05f + s * stride, .15f, .11f, .2f, dark, 10)
        m.egg(0f, .38f, 0f, .32f * breathe, .28f, .27f * breathe, c); m.patch(0f, .38f, 0f, .32f * breathe, .28f, .27f * breathe, -.02f, .2f, .17f, pale)
        for (s in arrayOf(-1f, 1f)) m.egg(s * .035f, .4f, .285f, .045f, .04f, .02f, 0xff4f6d, 10, true) // a little heart
        m.egg(0f, .37f, .285f, .035f, .045f, .02f, 0xff4f6d, 10, true)
        m.egg(-.35f, .4f + if (flying) .16f else 0f, .02f, .09f, .15f, .1f, c, 10); m.egg(.35f, .44f, .1f, .1f, .1f, .15f, c, 10)
        m.tube(.35f, .46f, .32f, .075f, .1f, .28f, pale, 12); m.tube(.35f, .46f, .463f, .07f, .07f, .01f, dark, 12)

        // the head looks about while it waits
        m.at(b.p.x, y, b.p.z, b.yaw + sway + if (b.ground) sin(time * 1.1f + beat) * .16f else 0f, tilt, sc)
        val hy = .92f + .012f * sin(time * 2.6f + beat)
        m.egg(0f, hy, 0f, .47f, .39f, .41f, c, 18)
        for (s in arrayOf(-1f, 1f)) { m.egg(s * .46f, hy, 0f, .08f, .14f, .14f, pale, 10); m.egg(s * .5f, hy, 0f, .06f, .08f, .08f, 0xffc92b, 8) }
        m.patch(0f, hy, 0f, .47f, .39f, .41f, -.02f, .36f, .235f, dark)
        // a point on the face: x and y from its middle, lifted a touch off the glass
        fun dot(x: Float, dy: Float, rx: Float, ry: Float, col: Int, lift: Float = 0f, seg: Int = 10) {
            val b = dy - .02f; val z = .41f * sqrt(max(0f, 1 - (x / .47f).pow(2) - (b / .39f).pow(2))) + .008f; m.egg(x, hy + b, z + lift, rx, ry, .018f, col, seg, true)
        }
        val shut = (time + beat) % 3.6f < .13f && !flying
        for (s in arrayOf(-1f, 1f)) {
            val x = s * .145f
            if (shut) dot(x, .02f, .085f, .016f, glow) else {
                val big = if (flying) 1.18f else 1f; dot(x, .03f, .085f * big, .115f * big, glow, 0f, 12)
                dot(x, .015f, .05f, .072f, dark, .012f); dot(x + .022f, .062f, .024f, .028f, 0xffffff, .024f, 8); dot(x - .02f, -.018f, .012f, .014f, 0xffffff, .024f, 6)
            }
            dot(s * .255f, -.075f, .045f, .028f, pink)
            // brows: cross for the boss, worried when badly hurt
            if (b.boss || sad) for (k in 0..3) dot(x + (k - 1.5f) * .04f, .165f + (k - 1.5f) * s * if (b.boss) .02f else -.018f, .026f, .015f, if (b.boss) 0xff5a4a else glow, .012f, 6)
        }
        if (flying) { dot(0f, -.13f, .04f, .05f, glow); dot(0f, -.13f, .024f, .032f, 0xff6f86, .012f) }
        else for (k in -3..3) dot(k * .021f, -.125f + (k * k - 4) * (if (sad) -.0045f else .0045f), .015f, .013f, glow, 0f, 6)
        if (b.boss) {
            for (s in arrayOf(-1f, 1f)) { for (k in 0..3) m.egg(s * (.25f + k * .035f), hy + .32f + k * .06f, 0f, .085f - k * .018f, .07f, .085f - k * .018f, 0xffc92b, 8); dot(s * .035f, -.15f, .016f, .026f, 0xffffff, .012f, 6) }
        } else {
            val wob = sin(time * 4 + beat) * .03f; m.box(wob / 2, hy + .43f, 0f, .035f, .16f, .035f, dark); m.egg(wob, hy + .55f, 0f, .085f, .085f, .085f, if (active) 0xffc92b else 0xff8fa8, 10)
        }
    }
}
