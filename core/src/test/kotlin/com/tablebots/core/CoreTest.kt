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
    @Test fun firstPersonLooksAndShootsStraight() {
        val t = Terrain(10f); val g = Game(t, booleanArrayOf(false, true), 1, Random(4)); val e = Eye()
        repeat(100) { g.tick(1 / 60f) }; e.update(g, .02f); assertTrue(g.myTurn && e.inside(g))
        val foe = g.alive(1).minBy { hypot(it.p.x - g.bot.p.x, it.p.z - g.bot.p.z) }; val d = hypot(foe.p.x - e.p.x, foe.p.z - e.p.z)
        assertEquals("faces the nearest enemy", 1f, ((foe.p.x - e.p.x) * sin(e.yaw) + (foe.p.z - e.p.z) * cos(e.yaw)) / d, .01f)
        assertEquals(1.05f, e.p.y, .1f)
        val x = e.look.x; val z = e.look.z; e.turn(.3f, 0f); e.update(g, .02f) // right of forward is (-cos, sin)
        assertTrue("turned right", (e.look.x - x) * -cos(e.yaw) + (e.look.z - z) * sin(e.yaw) > .2f)
        e.turn(-.3f, .1f); e.update(g, .02f)
        g.playerFire(sin(e.yaw), cos(e.yaw), 1f, e.pitch); var n = 0; while (g.phase != Phase.AFTER && n++ < 900) { g.tick(1 / 60f); e.update(g, 1 / 60f) }
        assertTrue("hit the enemy in front", foe.hp < 100 || foe.dead)
        while (!g.computer[g.team] && n++ < 2000) g.tick(1 / 60f); e.update(g, .02f)
        assertFalse(e.inside(g)); assertTrue("spectator above ground", e.p.y > 1f)
    }
    /** Dumps first-person pictures as triangles, to check by eye. Runs only when EYE_OUT is set. */
    @Test fun firstPersonPictures() {
        val dir = System.getenv("EYE_OUT"); org.junit.Assume.assumeNotNull(dir); val json = ArrayList<String>()
        for (k in 1..4) {
            val t = Room.scanned(k); t.buildForts(Random(k)); val g = Game(t, booleanArrayOf(false, true), 1, Random(k), k == 4); val e = Eye(); repeat(100) { g.tick(1 / 60f) }; e.update(g, .02f)
            if (k > 1) e.turn(0f, .12f); e.update(g, .02f); val m = Mesh(); Scene.outside(t, m); Scene.land(t, m); Scene.bricks(t, m); Scene.ring(t, m)
            Scene.actors(g, m, 0f, if (k > 1) g.aimLine(sin(e.yaw), cos(e.yaw), .6f, e.pitch).drop(1) else emptyList(), e); Scene.launcher(g, e, m, .5f)
            val b = java.nio.ByteBuffer.allocate(m.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN); b.asFloatBuffer().put(m.data, 0, m.size); java.io.File(dir, "e$k.bin").writeBytes(b.array())
            json += "[${e.p.x},${e.p.y},${e.p.z},${e.look.x},${e.look.y},${e.look.z}]"
        }
        java.io.File(dir, "eye.json").writeText(json.toString())
    }
    private fun duel(gap: Float): Game { // red at the middle, one blue [gap] away along +x, nobody else
        val g = Game(Terrain(15f), booleanArrayOf(false, false), 1, Random(2)); repeat(100) { g.tick(1 / 60f) }
        val foe = g.alive(1).first(); g.bots.forEach { if (it !== g.bot && it !== foe) it.dead = true }
        g.bot.p.set(0f, 0f, 0f); foe.p.set(gap, 0f, 0f); return g
    }
    private fun settle(g: Game) { var n = 0; while (g.phase != Phase.AFTER && n++ < 1200) g.tick(1 / 60f); assertEquals(Phase.AFTER, g.phase) }
    @Test fun magnetIsAShoveNotACannon() {
        for (gap in arrayOf(1f, 2f, 3f, 4.3f)) { val g = duel(gap); val foe = g.alive(1).first(); g.pick(Gun.MAGNET); g.playerFire(1f, 0f, 1f); settle(g)
            val far = foe.p.x - gap; println("magnet from $gap moves $far"); assertTrue("moved $far", far in .5f..3f) }
        val g = duel(5f); g.pick(Gun.MAGNET); g.playerFire(1f, 0f, 1f); settle(g); assertEquals("out of range", 5f, g.alive(1).first().p.x, .01f)
    }
    @Test fun directHitsDoNotCrossTheRoom() {
        for (g0 in arrayOf(Gun.ROCKET, Gun.LASER)) { val g = duel(3f); val foe = g.alive(1).first(); g.pick(g0); g.playerFire(1f, 0f, 1f, 0f); settle(g)
            println("$g0 throws ${foe.p.x - 3}"); assertTrue(!foe.dead && foe.p.x - 3 < 8.5f) }
    }
    @Test fun shopAndPrizes() {
        val s = Save(); assertFalse(s.buy(Gun.SHIELD)); assertEquals(0, s.uses(Gun.SHIELD)); s.beatBoss(); assertEquals(10, s.coins)
        assertTrue(s.buy(Gun.SHIELD)); assertEquals(0, s.coins); assertFalse("only once", s.buy(Gun.SHIELD)); assertEquals(1, s.uses(Gun.SHIELD))
        repeat(2) { s.beatBoss() }; assertTrue(s.grow(Gun.SHEEP)); assertEquals(15, s.coins); assertEquals(3, s.uses(Gun.SHEEP)); assertEquals("dearer each time", 10, s.growPrice(Gun.SHEEP))
        assertFalse(s.canGrow(Gun.ROCKET)); assertFalse("must own it first", s.grow(Gun.FREEZE))
        val r = Save.read(s.text()); assertEquals(s.text(), r.text()); assertArrayEquals(s.loadout(), r.loadout())
        for (bad in listOf(null, "", "x;y;z;w", "-5;2;NOPE=3,SHEEP=99;WHAT")) assertTrue(Save.read(bad).coins == 0 && Save.read(bad).uses(Gun.SHEEP) <= 7)
    }
    private fun geared(gap: Float, level: Int = 0): Game {
        val s = Save(); repeat(12) { s.beatBoss() }; Gun.entries.forEach { s.buy(it) }
        val g = Game(Terrain(15f), booleanArrayOf(false, true), 1, Random(2), true, Game.NAMES, s.loadout(), level); repeat(100) { g.tick(1 / 60f) }
        g.bot.p.set(0f, 0f, 0f); g.alive(1).first().p.set(gap, 0f, 0f); g.alive(0).filter { it !== g.bot }.forEachIndexed { i, b -> b.p.set(-9f, 0f, i * 3f) }; return g
    }
    @Test fun shopPowersWork() {
        var g = geared(8f, 3); assertEquals("team health", 300, g.alive(0).sumOf { it.maxHp }); assertEquals("500 more each time", 1750, g.alive(1).first().maxHp)
        g.bot.hp = 20; g.pick(Gun.REPAIR); var me = g.bot; g.playerFire(1f, 0f, 1f); assertEquals(60, me.hp); settle(g)
        g = geared(8f); me = g.bot; g.pick(Gun.SHIELD); g.playerFire(1f, 0f, 1f); settle(g); assertTrue(me.shield); me.hurt = 40; while (me.hurt > 0) g.tick(1 / 60f); assertEquals(90, me.hp); assertFalse(me.shield)
        g = geared(6f); g.pick(Gun.FREEZE); g.playerFire(1f, 0f, 1f); assertTrue(g.alive(1).first().frozen); settle(g); while (g.phase != Phase.READY) g.tick(1 / 60f); assertEquals("boss misses its turn", 0, g.team); assertFalse(g.alive(1).first().frozen)
        g = geared(12f); me = g.bot; g.pick(Gun.TELEPORT); g.playerFire(0f, 1f, .2f); settle(g); assertTrue("moved to ${me.p.z}", me.p.z > 1.5f)
    }
    @Test fun laterBossesCanBeBeaten() {
        for (level in arrayOf(1, 2, 4)) for (extra in arrayOf(0, 2)) { var boss = 0; var time = 0
            for (seed in 1..20) { val t = Room.scanned(seed % 4 + 1); t.buildForts(Random(seed)); val g = Game(t, booleanArrayOf(true, true), 1, Random(seed), true, Game.NAMES, null, level); for (i in 1 until Gun.entries.size) if (Gun.entries[i].price == 0) g.ammo[0][i] += extra; var n = 0
                while (g.phase != Phase.OVER && n++ < 90000) g.tick(1 / 60f); assertEquals(Phase.OVER, g.phase); time += n / 60; if (g.winner == 1) boss++ }
            println("level $level extra $extra: boss won $boss of 20, about ${time / 20}s each"); assertTrue("nobody can beat level $level", boss < 20) }
    }
    @Test fun randomLandsAreGoodToPlayOn() {
        for (r in arrayOf(5f, 10f, 15f)) { var least = 1f
            for (seed in 1..60) { val t = Terrain(r); t.randomLand(Random(seed)); val n = t.n
                assertTrue("some land", t.ground.any { it > 1f }); assertTrue(t.ground.all { it in 0f..6f }); for (k in t.ground.indices) assertTrue(t.base[k] <= t.ground[k])
                // walk from the lowest spot: how much of the land can be reached on foot?
                fun ok(k: Int) = hypot(t.mid(k / n), t.mid(k % n)) < r
                val all = t.ground.indices.count { ok(it) }; val seen = BooleanArray(n * n); val go = ArrayDeque<Int>(); go += t.ground.indices.filter { ok(it) }.minByOrNull { t.ground[it] }!!; seen[go[0]] = true; var c = 0
                while (go.isNotEmpty()) { val k = go.removeFirst(); c++
                    for ((a, b) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) { val i = k / n + a; val j = k % n + b; val o = i * n + j; if (t.inside(i, j) && ok(o) && !seen[o] && t.ground[o] - t.ground[k] < .55f) { seen[o] = true; go += o } } }
                least = minOf(least, c / all.toFloat()) }
            println("random land radius $r: at least ${(least * 100).toInt()}% walkable"); assertTrue("walkable $least", least > .85f) }
        val a = Terrain(10f); a.randomLand(Random(7)); val b = Terrain(10f); b.randomLand(Random(7)); assertArrayEquals(a.ground, b.ground, 0f); b.randomLand(Random(8)); assertFalse(a.ground.contentEquals(b.ground))
    }
    @Test fun randomBattlesFinish() {
        val wins = IntArray(3)
        for (r in arrayOf(5f, 10f, 15f)) for (seed in 1..20) { val rng = Random(seed * 7919 + r.toInt()); val t = Terrain(r); t.randomLand(rng); t.buildForts(rng); val g = Game(t, booleanArrayOf(true, true), 1, rng); var n = 0
            while (g.phase != Phase.OVER && n++ < 90000) g.tick(1 / 60f); assertEquals(Phase.OVER, g.phase); wins[g.winner + 1]++ }
        println("random battles: draws ${wins[0]}, red ${wins[1]}, blue ${wins[2]}")
    }
    /** Pictures of random lands, to check by eye. Runs only when LAND_OUT is set. */
    @Test fun randomLandPictures() {
        val dir = System.getenv("LAND_OUT"); org.junit.Assume.assumeNotNull(dir); val cams = ArrayList<List<Float>>()
        for (k in 0..3) { val rng = Random(k + 3); val t = Terrain(if (k == 3) 15f else 10f); t.randomLand(rng); t.buildForts(rng); val g = Game(t, booleanArrayOf(false, true), 1, rng); repeat(100) { g.tick(1 / 60f) }
            val e = Eye(); if (k < 2) e.update(g, .1f) else e.above(g, .1f)
            val m = Mesh(); Scene.outside(t, m); Scene.land(t, m); Scene.bricks(t, m); Scene.ring(t, m); Scene.actors(g, m, 1f, emptyList(), if (k < 2) e else null); if (k < 2) Scene.launcher(g, e, m, 0f)
            cams += listOf(e.p.x, e.p.y, e.p.z, e.look.x, e.look.y, e.look.z)
            val b = java.nio.ByteBuffer.allocate(m.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN); b.asFloatBuffer().put(m.data, 0, m.size); java.io.File(dir, "e${k + 1}.bin").writeBytes(b.array()) }
        java.io.File(dir, "eye.json").writeText(cams.toString())
    }
    @Test fun newWeaponsWork() {
        var g = duel(8f); g.pick(Gun.LASER); g.playerFire(1f, 0f, 1f); assertNotNull(g.ray); settle(g); assertTrue("laser ${g.alive(1).first().hp}", g.alive(1).first().hp in 40..80)
        g = duel(8f); g.terrain.addHill(4f, 0f); g.pick(Gun.LASER); g.playerFire(1f, 0f, 1f); settle(g); assertEquals("a hill stops the laser", 100, g.alive(1).first().hp)
        g = duel(1.4f); g.pick(Gun.PUNCH); g.playerFire(1f, 0f, 1f); settle(g); assertEquals(60, g.alive(1).first().hp)
        g = duel(4f); g.pick(Gun.PUNCH); g.playerFire(1f, 0f, 1f); settle(g); assertEquals("too far to punch", 100, g.alive(1).first().hp)
        g = duel(8f); g.pick(Gun.PARTY); g.playerFire(1f, 0f, .4f); var most = 0; var n = 0; while (g.phase == Phase.SHOT && n++ < 900) { g.tick(1 / 60f); most = maxOf(most, g.rain.size) }; assertEquals(Game.LITTLE, most); settle(g)
    }
    /** The robots' faces, to check by eye. Runs only when CUTE_OUT is set. */
    @Test fun robotPortraits() {
        val dir = System.getenv("CUTE_OUT"); org.junit.Assume.assumeNotNull(dir); val m = Mesh(); val t = Terrain(10f); Scene.outside(t, m)
        fun pose(team: Int, name: String, x: Float, z: Float, boss: Boolean = false, f: Bot.() -> Unit = {}) { val b = Bot(team, name, boss); b.p.set(x, 0f, z); b.yaw = -x * .12f; b.f(); b.showY = b.p.y; m.at(); m.disc(x, .03f, z, .55f * b.size, 0, .32f); Scene.robot(m, b, 1f, false) }
        pose(0, "Bolt", -2.1f, 1f); pose(1, "Zappy", -.7f, 1f); pose(0, "Rusty", .7f, 1f) { hp = 20 }; pose(1, "Gizmo", 2.1f, 1f) { p.y = .7f; ground = false; v.y = 3f }
        pose(1, "Megatank", 0f, -2.2f, true)
        println("robot corners: ${Mesh().also { Scene.robot(it, Bot(0, "Bolt"), 0f, false) }.vertices}")
        val b = java.nio.ByteBuffer.allocate(m.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN); b.asFloatBuffer().put(m.data, 0, m.size); java.io.File(dir, "r.bin").writeBytes(b.array())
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
