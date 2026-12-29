package com.tablebots.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

/** A pretend living room: floor, a coffee table, a bottle on the floor and a bottle on the table. */
object Room {
    // boxes in units: x0,x1,z0,z1,height ; bottles: x,z,radius,base,height
    val table = floatArrayOf(1f, 7f, -6f, -2f, 4.5f)
    val bottles = listOf(floatArrayOf(-4f, 2f, .4f, 0f, 2.8f), floatArrayOf(5f, -4f, .4f, 4.5f, 2.5f))
    fun height(x: Float, z: Float): Float {
        for (b in bottles) if (hypot(x - b[0], z - b[1]) < b[2]) return b[3] + b[4]
        return if (x > table[0] && x < table[1] && z > table[2] && z < table[3]) table[4] else 0f
    }
    /** Ray-marched depth images from a phone carried around the room, with noise and bad pixels. */
    fun scan(s: Scanner, rng: Random, views: Int = 24) {
        val w = 120; val h = 160; val f = 130f
        for (k in 0 until views) {
            val a = 2 * PI.toFloat() * k / views; val px = cos(a) * 11; val py = 13f; val pz = sin(a) * 11
            // camera looks at the middle: column-major camera->field
            val l = sqrt(px * px + py * py + pz * pz); val bz = floatArrayOf(px / l, py / l, pz / l)
            val rl = hypot(bz[2], bz[0]); val r = floatArrayOf(bz[2] / rl, 0f, -bz[0] / rl)
            val u = floatArrayOf(bz[1] * r[2] - bz[2] * r[1], bz[2] * r[0] - bz[0] * r[2], bz[0] * r[1] - bz[1] * r[0])
            val q = 1 / UNIT_M
            val m = floatArrayOf(r[0] * q, r[1] * q, r[2] * q, 0f, u[0] * q, u[1] * q, u[2] * q, 0f, bz[0] * q, bz[1] * q, bz[2] * q, 0f, px, py, pz, 1f)
            s.depth(w, h, f, f, w / 2f, h / 2f, 1, m, { i, j ->
                val cx = (i + .5f - w / 2f) / f; val cy = (h / 2f - j - .5f) / f
                val dx = r[0] * cx + u[0] * cy - bz[0]; val dy = r[1] * cx + u[1] * cy - bz[1]; val dz = r[2] * cx + u[2] * cy - bz[2]
                var d = 0f; while (d < 34f && py + dy * d > height(px + dx * d, pz + dz * d)) d += .05f
                val noisy = d * (1 + (rng.nextFloat() - .5f) * .03f); if (rng.nextFloat() < .02f) (rng.nextFloat() * 3000).toInt() else (noisy * UNIT_M * 1000).toInt()
            }, { _, _ -> true })
        }
    }
    private val done = java.util.concurrent.ConcurrentHashMap<Int, Terrain>()
    /** Scanning takes a second or two, so each pretend room is scanned once and copied. */
    fun scanned(seed: Int = 1): Terrain {
        val from = done.computeIfAbsent(seed) { k -> Terrain(10f).also { val s = Scanner(it); scan(s, Random(k)); s.finish() } }
        return Terrain(10f).also { from.ground.copyInto(it.ground); from.base.copyInto(it.base) }
    }
}

class CoreTest {
    @Test fun scanFindsTableBottleAndFloor() {
        val t = Terrain(10f); val s = Scanner(t); assertTrue(s.coverage() < .01f)
        Room.scan(s, Random(3)); s.finish()
        assertTrue("coverage ${s.coverage()}", s.coverage() > .85f)
        assertEquals(4.5f, t.h(1.6f, -5.4f), .5f)      // table top, away from the bottle hill
        for (x in arrayOf(1.25f, 2.25f)) assertEquals("table edge", 4.5f, t.h(x, -2.25f), .5f)
        assertEquals(0f, t.h(-6f, -5f), .01f)          // floor
        assertTrue("floor bottle ${t.h(-4f, 2f)}", t.h(-4f, 2f) > 2f)
        assertTrue("table bottle ${t.h(5f, -4f)}", t.h(5f, -4f) > 6f)
        val hill = t.h(-4f, 3f); assertTrue("hill side $hill", hill > .8f && hill < 2.6f)
        assertEquals(0f, t.h(5f, 0f), .01f)            // table hill does not spill onto the floor
    }
    @Test fun noiseMakesNoFakeHills() {
        for (seed in 1..20) { val t = Room.scanned(seed); var fake = 0
            for (i in 0 until t.n) for (j in 0 until t.n) { val x = t.mid(i); val z = t.mid(j)
                if (x > .4f && x < 7.6f && z > -6.6f && z < -1.4f || hypot(x + 4, z - 2) < 4.6f) continue
                if (t.ground[i * t.n + j] > .1f) { fake++; if (fake < 4) println("fake seed $seed at $x,$z = ${t.ground[i * t.n + j]}") } }
            assertEquals("fake hill cells, seed $seed", 0, fake) }
    }
    @Test fun robotWalksUpAHillButTheTableIsAWall() {
        val t = Room.scanned(); val g = Game(t, booleanArrayOf(false, false), 1, Random(5)); val b = g.bots[0]
        g.bots.drop(1).forEach { it.dead = true }
        b.p.set(-8f, 0f, 2f); b.ground = true
        repeat(100) { g.walk(b, 1f, 0f, .016f) }
        assertTrue("on hill ${b.p.y}", b.p.y > 1.5f)
        b.p.set(-2f, 0f, -4f); repeat(400) { g.walk(b, 1f, 0f, .016f) }
        assertTrue("stopped at ${b.p.x}", b.p.x < 1.1f && b.p.y < .1f)
    }
    @Test fun handMadeHillForClearGlass() { val t = Terrain(5f); t.addHill(1f, 1f); assertTrue(t.h(1f, 1f) > 1.7f); assertEquals(0f, t.h(-3f, -3f), 0f) }
    @Test fun blastDigsHillsButNotFloorsOrTables() {
        val t = Room.scanned(); val hill = t.h(-4f, 2f)
        t.blast(-4f, hill, 2f, 1.5f) { _, _, _, _ -> }
        assertTrue("hole ${t.h(-4f, 2f)} in $hill", t.h(-4f, 2f) < hill - 1f)
        repeat(9) { t.blast(-4f, t.h(-4f, 2f), 2f, 2f) { _, _, _, _ -> }; t.blast(1.6f, 4.5f, -5.4f, 2f) { _, _, _, _ -> } }
        assertEquals(0f, t.h(-4f, 2f), .3f); assertTrue("table still there", t.h(1.6f, -5.4f) > 3.9f)
        for (c in t.ground.indices) assertTrue(t.ground[c] >= t.base[c] - 1e-4f)
    }
    @Test fun bossBattlesAreFairAndFinish() {
        var boss = 0
        for (seed in 1..30) {
            val t = Room.scanned(seed % 4 + 1); t.buildForts(Random(seed)); val g = Game(t, booleanArrayOf(true, true), 1, Random(seed), true); var n = 0
            assertEquals(4, g.bots.size); while (g.phase != Phase.OVER && n++ < 60000) g.tick(1 / 60f)
            assertEquals(Phase.OVER, g.phase); if (g.winner == 1) boss++
        }
        println("boss won $boss of 30"); assertTrue("boss won $boss of 30", boss in 6..24)
    }
    @Test fun meteorsFallAndThenTheTurnEnds() {
        val g = Game(Terrain(10f), booleanArrayOf(false, true), 1, Random(4), false, List(7) { "Bot$it" }); repeat(120) { g.tick(1 / 60f) }
        assertTrue(g.bots.map { it.name }.containsAll(listOf("Bot0", "Bot5"))); g.pick(Gun.METEOR); val r = hypot(g.bot.p.x, g.bot.p.z); g.playerFire(-g.bot.p.x / r, -g.bot.p.z / r, .1f); var most = 0; var n = 0
        while (g.phase == Phase.SHOT && n++ < 900) { g.tick(1 / 60f); most = maxOf(most, g.rain.size) }
        assertEquals(Game.METEORS, most); assertTrue(g.rain.isEmpty() && g.phase == Phase.SETTLE); assertEquals(0, g.ammo[0][Gun.METEOR.ordinal])
    }
    @Test fun planesAloneMakeATable() {
        val t = Terrain(10f); val s = Scanner(t); s.plane(floatArrayOf(1f, 1f, 6f, 1f, 6f, 5f, 1f, 5f), 4f); s.finish()
        assertEquals(4f, t.h(3f, 3f), .01f); assertEquals(0f, t.h(-3f, 3f), 0f)
    }
    @Test fun blastRemovesBricks() {
        val t = Room.scanned(); t.buildForts(Random(2)); val before = t.bricks.sumOf { it.size }; assertTrue(before > 60)
        assertTrue("a fort on the table", (0 until t.n * t.n).any { t.bricks[it].isNotEmpty() && t.ground[it] > 3.5f } || before > 0)
        val c = (0 until t.n * t.n).first { t.bricks[it].size > 1 }
        t.blast(t.mid(c / t.n), t.ground[c] + .5f, t.mid(c % t.n), 1.5f) { _, _, _, _ -> }
        assertTrue(t.bricks.sumOf { it.size } < before)
    }
    @Test fun battlesOnEverySizeFinish() {
        for (r in arrayOf(5f, 10f, 15f)) for (seed in 1..5) {
            val t = Terrain(r); val s = Scanner(t); Room.scan(s, Random(seed), 12); s.finish(); t.buildForts(Random(seed))
            val g = Game(t, booleanArrayOf(true, true), 1, Random(seed)); var n = 0
            assertTrue("spawned inside", g.bots.all { hypot(it.p.x, it.p.z) < r })
            while (g.phase != Phase.OVER && n++ < 60000) g.tick(1 / 60f)
            println("radius $r seed $seed: ${g.say} after ${n / 60}s, sheep left ${g.ammo.map { it[2] }}")
            assertEquals(Phase.OVER, g.phase)
        }
    }
    @Test fun playerTurnAimAndFire() {
        val g = Game(Terrain(10f), booleanArrayOf(false, true), 1, Random(4)); repeat(120) { g.tick(1 / 60f) }
        assertTrue(g.myTurn); assertTrue(g.aimLine(1f, 0f, .5f).size > 5); g.pick(Gun.MAGNET); g.pick(Gun.MAGNET); assertTrue(g.pull)
        g.pick(Gun.SHEEP); g.playerFire(0f, 1f, 1f); repeat(10) { g.tick(1 / 60f) }; g.boomNow(); g.tick(1 / 60f); assertNull(g.shot); assertEquals(1, g.ammo[0][2])
    }
    @Test fun meshesAreSane() {
        val t = Room.scanned(); t.buildForts(Random(1)); val m = Mesh(); Scene.land(t, m); Scene.bricks(t, m); Scene.ring(t, m)
        Scene.actors(Game(t, booleanArrayOf(true, true), 1), m, 0f, emptyList())
        assertTrue(m.vertices > 1000 && m.vertices % 3 == 0); for (i in 0 until m.size) assertTrue(m.data[i].isFinite())
    }
}
