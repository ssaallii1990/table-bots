package com.tablebots.core

import kotlin.math.*
import kotlin.random.Random

const val GRAVITY = 12f

class Vec(@JvmField var x: Float = 0f, @JvmField var y: Float = 0f, @JvmField var z: Float = 0f) {
    fun set(a: Float, b: Float, c: Float) { x = a; y = b; z = c }
    fun copy() = Vec(x, y, z)
}

enum class Gun(val label: String, val lift: Float, val ammo: Int, val blast: Float, val damage: Int, val tip: String) {
    ROCKET("Rocket", .6f, 99, 2.1f, 50, "Pull the red pad to aim, let go to fire"),
    BOMB("Bomb", .95f, 99, 2.4f, 55, "Boing! It explodes after 3 seconds"),
    SHEEP("Sheep", 0f, 2, 2.8f, 65, "Pick a direction and set the sheep free"),
    METEOR("Meteors", .7f, 1, 2.1f, 25, "Throw the flare, then look up!"),
    MAGNET("Magnet", 0f, 3, 7f, 8, "Tap the magnet again to swap push and pull"),
}

class Bot(val team: Int, val name: String, val boss: Boolean = false) {
    val size = if (boss) 2.2f else 1f
    /** How hard it is to throw about. */
    val weight = if (boss) 2.6f else 1f
    val maxHp = if (boss) Game.BOSS_HP else 100
    var hp = maxHp; val p = Vec(); val v = Vec(); var yaw = 0f
    var ground = true; var dead = false; var fall = 0f; var hurt = 0; var step = 0f
    var showY = 0f
}

class Shot(val gun: Gun, val by: Bot, val p: Vec, val v: Vec) { var t = 0f }
/** One falling meteor; [wait] seconds before it drops. */
class Drop(val p: Vec, val v: Vec, var wait: Float)
class Bit(val p: Vec, val v: Vec, val color: Int) { var t = 0f }
class Blast(val p: Vec, val r: Float) { var t = 0f }
class Pop(val p: Vec, val text: String) { var t = 0f }
class Beam(val by: Bot, val dx: Float, val dz: Float, val pull: Boolean) { var t = 0f }

enum class Phase { READY, PLAY, SHOT, SETTLE, AFTER, OVER }
enum class Snd { FIRE, BOOM, JUMP, ZAP, FALL, BAA, WIN }

/** Turn-based robot battle on a [Terrain]. No Android in here, so all of it is tested on a computer. */
class Game(val terrain: Terrain, val computer: BooleanArray, val skill: Int, private val rng: Random = Random.Default, val boss: Boolean = false, names: List<String> = NAMES, private val sound: (Snd) -> Unit = {}) {
    val bots = ArrayList<Bot>(); val bits = ArrayList<Bit>(); val blasts = ArrayList<Blast>(); val pops = ArrayList<Pop>()
    val rain = ArrayList<Drop>()
    var shot: Shot? = null; var beam: Beam? = null
    var phase = Phase.READY; var team = 0; lateinit var bot: Bot
    var gun = Gun.ROCKET; var pull = false; var clock = TURN; var say = ""
    var winner = -1
    val ammo = Array(2) { IntArray(Gun.entries.size) { g -> Gun.entries[g].ammo } }
    private val next = IntArray(2); private var t = 0f
    private class Plan(val gun: Gun, var dx: Float, var dz: Float, var power: Float, val score: Float)
    private var plan: Plan? = null; private var aiT = 0f; private var aiGo = 0f; private var aiAng = 0f; private var aiFire = 0f; private var aiTries = 0

    init {
        val off = rng.nextFloat() * 6.28f
        for (i in 0 until 6) {
            if (boss && i % 2 == 1 && i > 1) continue // the boss fights alone
            val b = if (boss && i == 1) Bot(1, names[6], true) else Bot(i % 2, names[i % 2 * 3 + i / 2])
            for (k in 0 until 400) {
                val a = off + (i + .5f + rnd(-.3f, .3f) * (1 + k / 60f)) * PI.toFloat() / 3; val r = terrain.radius * rnd(.3f, .85f)
                val x = cos(a) * r; val z = sin(a) * r; val y = terrain.h(x, z)
                b.p.set(x, y, z)
                val level = listOf(.5f to 0f, -.5f to 0f, 0f to .5f, 0f to -.5f).all { abs(terrain.h(x + it.first, z + it.second) - y) < .6f }
                if (y != VOID && level && bots.none { dist(it.p, b.p) < .7f * (it.size + b.size) }) break
            }
            if (b.p.y == VOID) b.p.y = 0f
            b.showY = b.p.y; b.yaw = atan2(-b.p.x, -b.p.z); bots += b
        }
        team = 1; nextTurn()
    }

    private fun rnd(a: Float, b: Float) = a + rng.nextFloat() * (b - a)
    private fun dist(a: Vec, b: Vec) = sqrt((a.x - b.x).pow(2) + (a.y - b.y).pow(2) + (a.z - b.z).pow(2))
    fun alive(t: Int) = bots.filter { it.team == t && !it.dead }
    val myTurn get() = phase == Phase.PLAY && !computer[team]
    private fun go(p: Phase) { phase = p; t = 0f }

    private fun nextTurn() {
        val a = alive(0).size; val b = alive(1).size
        if (a == 0 || b == 0) {
            winner = if (a == b) -1 else if (a > 0) 0 else 1
            say = if (winner < 0) "It's a draw!" else if (boss) (if (winner == 0) "You beat the boss!" else "The boss wins!") else "${TEAMS[winner]} team wins!"
            go(Phase.OVER); sound(Snd.WIN); return
        }
        team = 1 - team
        val l = alive(team); bot = l[next[team]++ % l.size]
        gun = Gun.ROCKET; pull = false; clock = TURN; plan = null; aiT = 0f; aiGo = rnd(.5f, 1.6f); aiAng = rnd(0f, 6.28f); aiTries = 0
        say = if (bot.boss) "Boss: ${bot.name}!" else if (computer[team]) "Computer: ${bot.name}" else "${TEAMS[team]} team: ${bot.name}!"
        go(Phase.READY)
    }

    /* ---- what a player can do ---- */
    fun pick(g: Gun) { if (!myTurn || ammo[team][g.ordinal] == 0) return; if (g == Gun.MAGNET && gun == g) pull = !pull; gun = g }
    fun move(dx: Float, dz: Float, dt: Float) { if (myTurn) walk(bot, dx, dz, dt) }
    fun jump(running: Boolean) {
        if (!myTurn || !bot.ground) return
        val s = if (running) 1.4f else 2.2f
        bot.ground = false; bot.p.y += .05f; bot.v.set(sin(bot.yaw) * s, 6.4f, cos(bot.yaw) * s); sound(Snd.JUMP)
    }
    fun playerFire(dx: Float, dz: Float, power: Float) { if (myTurn) fire(dx, dz, power) }
    fun boomNow() { val s = shot ?: return; if (s.gun == Gun.SHEEP && !computer[team]) s.t = 99f }

    private fun fire(dx: Float, dz: Float, power: Float) {
        bot.yaw = atan2(dx, dz); ammo[team][gun.ordinal]--; go(Phase.SHOT)
        if (gun == Gun.MAGNET) magnet(dx, dz) else { shot = launch(bot, gun, dx, dz, power); sound(if (gun == Gun.SHEEP) Snd.BAA else Snd.FIRE) }
    }

    /** Where the shot would go: dots for the aiming line. */
    fun aimLine(dx: Float, dz: Float, power: Float): List<Vec> {
        bot.yaw = atan2(dx, dz)
        if (gun == Gun.MAGNET) return List(16) { Vec(bot.p.x + dx * (it + 1) * .42f, bot.p.y + .7f, bot.p.z + dz * (it + 1) * .42f) }
        val s = launch(bot, gun, dx, dz, power); val out = ArrayList<Vec>()
        repeat(16) { repeat(4) { if (step(s, .022f) != 0) return out }; out += s.p.copy() }
        return out
    }

    /* ---- physics ---- */
    fun walk(b: Bot, dx: Float, dz: Float, dt: Float) {
        val l = hypot(dx, dz); if (l < .2f) return
        b.yaw = atan2(dx, dz)
        val s = 2.6f * min(l, 1f) * dt / l; val nx = b.p.x + dx * s; val nz = b.p.z + dz * s
        for ((px, pz) in arrayOf(nx to nz, nx to b.p.z, b.p.x to nz)) {
            val h = terrain.h(px, pz)
            if (h <= b.p.y + CLIMB * b.size && bots.none { it !== b && !it.dead && hypot(it.p.x - px, it.p.z - pz) < .4f * (it.size + b.size) && hypot(it.p.x - px, it.p.z - pz) < hypot(it.p.x - b.p.x, it.p.z - b.p.z) && abs(it.p.y - b.p.y) < 1f }) {
                if (b.ground && h > b.p.y) b.p.y = h
                if (b.ground && h < b.p.y && h > b.p.y - CLIMB * b.size) b.p.y = h // walk down slopes without hopping
                b.p.x = px; b.p.z = pz; b.step += dt * 14; break
            }
        }
    }

    private fun stepBot(b: Bot, dt: Float) {
        if (b.dead) return
        val h = terrain.h(b.p.x, b.p.z)
        if (b.ground && b.p.y > h + .02f) b.ground = false
        if (b.ground) b.p.y = h else {
            b.v.y -= GRAVITY * dt
            var o = b.p.x; b.p.x += b.v.x * dt; if (terrain.h(b.p.x, b.p.z) > b.p.y + .35f) { b.p.x = o; b.v.x *= -.4f }
            o = b.p.z; b.p.z += b.v.z * dt; if (terrain.h(b.p.x, b.p.z) > b.p.y + .35f) { b.p.z = o; b.v.z *= -.4f }
            b.p.y += b.v.y * dt
            val f = terrain.h(b.p.x, b.p.z)
            if (f != VOID && b.p.y <= f) {
                b.p.y = f
                if (b.v.y < -10) b.hurt += ((-b.v.y - 9) * 3).roundToInt()
                if (b.v.y < -4) { b.v.y *= -.3f; b.v.x *= .55f; b.v.z *= .55f } else { b.v.set(0f, 0f, 0f); b.ground = true }
            }
            if (b.p.y < -.3f) { if (b.fall == 0f) { sound(Snd.FALL); pops += Pop(Vec(b.p.x, .5f, b.p.z), "Bye!") }; b.fall += dt; if (b.fall > 1.2f) kill(b) }
        }
        b.showY += (b.p.y - b.showY) * min(1f, dt * if (b.ground) 14f else 60f)
    }
    private fun kill(b: Bot) { b.dead = true; b.hp = 0; b.hurt = 0 }

    private fun launch(b: Bot, g: Gun, dx: Float, dz: Float, power: Float): Shot {
        val sp = if (g == Gun.SHEEP) 3.6f else 4 + power * 11; val c = cos(g.lift) * sp
        return Shot(g, b, Vec(b.p.x + dx * .5f * b.size, b.p.y + if (g == Gun.SHEEP) .05f else .9f * b.size, b.p.z + dz * .5f * b.size), Vec(dx * c, sin(g.lift) * sp, dz * c))
    }

    /** One step of a shot: 0 still going, 1 boom, 2 gone. Used for real shots, the dots and the computer's aim. */
    private fun step(s: Shot, dt: Float): Int {
        s.t += dt; val p = s.p; val v = s.v; v.y -= GRAVITY * dt
        if (s.gun != Gun.BOMB) for (b in bots) if (!b.dead && (b !== s.by || s.t > .6f) && (s.gun != Gun.SHEEP || b.team != s.by.team) &&
            hypot(p.x - b.p.x, p.z - b.p.z) < .6f * b.size && p.y > b.p.y - .2f && p.y < b.p.y + 1.3f * b.size) return 1
        if (s.gun == Gun.ROCKET || s.gun == Gun.METEOR) { p.x += v.x * dt; p.y += v.y * dt; p.z += v.z * dt; if (p.y <= terrain.h(p.x, p.z)) return 1 }
        else {
            val up = if (s.gun == Gun.SHEEP) CLIMB else .05f; val back = if (s.gun == Gun.SHEEP) -1f else -.6f
            var o = p.x; p.x += v.x * dt; if (terrain.h(p.x, p.z) > p.y + up) { p.x = o; v.x *= back }
            o = p.z; p.z += v.z * dt; if (terrain.h(p.x, p.z) > p.y + up) { p.z = o; v.z *= back }
            p.y += v.y * dt
            val f = terrain.h(p.x, p.z); val r = if (s.gun == Gun.BOMB) .26f else 0f
            if (f != VOID && p.y <= f + r) { p.y = f + r; if (s.gun == Gun.SHEEP) v.y = 2.2f else { v.y = abs(v.y) * .62f; v.x *= .8f; v.z *= .8f } }
            if (s.t > if (s.gun == Gun.BOMB) 3f else 6f) return 1
        }
        return if (p.y < -4) 2 else 0
    }

    private fun callMeteors(p: Vec) {
        sound(Snd.FALL)
        repeat(METEORS) { i ->
            val sx = rnd(-1.5f, 1.5f); val sz = rnd(-1.5f, 1.5f); val x = p.x + rnd(-1.8f, 1.8f); val z = p.z + rnd(-1.8f, 1.8f)
            rain += Drop(Vec(x - sx, max(0f, p.y) + 14f, z - sz), Vec(sx, -14f, sz), .3f + i * .28f)
        }
    }
    private fun stepRain(dt: Float) {
        rain.removeAll { d ->
            d.wait -= dt
            if (d.wait > 0) return@removeAll false
            d.p.x += d.v.x * dt; d.p.y += d.v.y * dt; d.p.z += d.v.z * dt
            val hit = d.p.y <= terrain.h(d.p.x, d.p.z)
            if (hit) boom(d.p, Gun.METEOR)
            hit || d.p.y < -4
        }
    }

    private fun boom(p: Vec, g: Gun) {
        sound(Snd.BOOM); blasts += Blast(p.copy(), g.blast)
        terrain.blast(p.x, p.y, p.z, g.blast * .72f) { x, y, z, c -> if (rng.nextFloat() < .5f) bit(Vec(x, y, z), p, c) }
        repeat(14) { bit(p.copy(), p, SPARKS[it % 3]) }
        for (b in bots) {
            if (b.dead) continue
            val dx = b.p.x - p.x; val dy = b.p.y + .5f * b.size - p.y; val dz = b.p.z - p.z; val d = max(0f, sqrt(dx * dx + dy * dy + dz * dz) - (b.size - 1) * .7f)
            if (d > g.blast + .4f) continue
            val f = (1.15f - d / (g.blast + .4f)).coerceIn(.12f, 1f); b.hurt += (g.damage * f).roundToInt()
            val l = hypot(dx, dz); val a = rnd(0f, 6.28f)
            val ux = if (l < .1f) cos(a) else dx / l; val uz = if (l < .1f) sin(a) else dz / l
            b.v.set(ux * 9 * f / b.weight, (3 + 5 * f) / b.weight, uz * 9 * f / b.weight); b.ground = false; b.p.y += .05f
        }
    }
    private fun bit(p: Vec, from: Vec, c: Int) {
        if (bits.size > 130) return
        bits += Bit(p, Vec((p.x - from.x) * 2 + rnd(-3f, 3f), (p.y - from.y) * 2 + rnd(3f, 8f), (p.z - from.z) * 2 + rnd(-3f, 3f)), c)
    }

    private fun pullOn(b: Bot, dx: Float, dz: Float, o: Bot): Vec? {
        val x = o.p.x - b.p.x; val z = o.p.z - b.p.z; val d = hypot(x, z)
        return if (o !== b && !o.dead && d > .01f && d < Gun.MAGNET.blast && abs(o.p.y - b.p.y) < 2.5f && (x * dx + z * dz) / d > .72f) Vec(x / d, d, z / d) else null
    }
    private fun magnet(dx: Float, dz: Float) {
        sound(Snd.ZAP); beam = Beam(bot, dx, dz, pull)
        for (o in bots) { val f = pullOn(bot, dx, dz, o) ?: continue; val s = if (pull) -min(8f, f.y * 1.6f) else 9f
            o.hurt += Gun.MAGNET.damage; o.v.set(f.x * s / o.weight, 5.5f / o.weight, f.z * s / o.weight); o.p.y += .05f; o.ground = false }
    }

    /* ---- the computer player ---- */
    private fun think(): Plan? {
        var best: Plan? = null; val b = bot
        fun offer(p: Plan) { if (p.score > (best?.score ?: 0f)) best = p }
        for (f in alive(1 - b.team)) {
            val a0 = atan2(f.p.z - b.p.z, f.p.x - b.p.x)
            for (k in -2..2) {
                val dx = cos(a0 + k * .1f); val dz = sin(a0 + k * .1f)
                for (g in arrayOf(Gun.ROCKET, Gun.BOMB, Gun.SHEEP, Gun.METEOR)) {
                    if (ammo[b.team][g.ordinal] == 0) continue
                    var pw = if (g == Gun.SHEEP) 1f else .05f
                    while (pw <= 1f) {
                        val s = launch(b, g, dx, dz, pw); var r = 0; var i = 0
                        while (r == 0 && i++ < 260) r = step(s, .025f)
                        if (r == 1) {
                            var q = 0f
                            for (o in bots) { if (o.dead) continue
                                val d = sqrt((o.p.x - s.p.x).pow(2) + (o.p.y + .5f * o.size - s.p.y).pow(2) + (o.p.z - s.p.z).pow(2)) - (o.size - 1) * .7f; val rr = g.blast + if (g == Gun.METEOR) 1.2f else .4f
                                if (d > rr) continue
                                var w = g.damage * (if (g == Gun.METEOR) 2.4f else 1f) * (1.15f - d / rr).coerceIn(.12f, 1f); if (o.team != b.team && !o.boss && hypot(o.p.x, o.p.z) > terrain.radius - 2.2f) w += 20
                                q += if (o.team == b.team) -w * 1.4f else w }
                            offer(Plan(g, dx, dz, pw, q * if (g == Gun.SHEEP) .8f else 1f))
                        }
                        pw += .06f
                    }
                }
                if (ammo[b.team][Gun.MAGNET.ordinal] > 0) {
                    var q = 0f
                    for (o in bots) { val m = pullOn(b, dx, dz, o) ?: continue
                        val e = if (hypot(o.p.x + m.x * 7 / o.weight, o.p.z + m.z * 7 / o.weight) > terrain.radius) 45f else 8f; q += if (o.team == b.team) -e * 1.4f else e }
                    offer(Plan(Gun.MAGNET, dx, dz, 1f, q))
                }
            }
        }
        return best
    }

    private fun aiPlay(dt: Float) {
        val b = bot; aiT += dt
        if (aiT < aiGo) { val x = cos(aiAng); val z = sin(aiAng); if (hypot(b.p.x + x, b.p.z + z) < terrain.radius - 1.2f && terrain.h(b.p.x + x * .5f, b.p.z + z * .5f) > b.p.y - 1.5f) walk(b, x, z, dt); return }
        if (!b.ground) return
        if (plan == null) {
            val f = alive(1 - b.team).first(); val a = atan2(f.p.z - b.p.z, f.p.x - b.p.x)
            val p = think()
            if (p == null && aiTries++ < 4) { aiAng = a + rnd(-1f, 1f); aiT = 0f; aiGo = 1.2f; return }
            val q = p ?: Plan(Gun.ROCKET, cos(a), sin(a), .6f, 0f)
            if (q.gun != Gun.MAGNET) { val e = floatArrayOf(.17f, .08f, .015f)[skill]; val w = atan2(q.dz, q.dx) + rnd(-e, e); q.dx = cos(w); q.dz = sin(w); q.power = (q.power + rnd(-e, e) * .7f).coerceIn(0f, 1f) }
            plan = q; gun = q.gun; pull = false; b.yaw = atan2(q.dx, q.dz); aiFire = aiT + .8f
        }
        if (aiT > aiFire) plan?.let { fire(it.dx, it.dz, it.power) }
    }

    fun tick(dt: Float) {
        t += dt
        when (phase) {
            Phase.READY -> if (t > 1.5f) { say = ""; go(Phase.PLAY) }
            Phase.PLAY -> if (bot.dead || bot.fall > 0 || bot.hurt > 0) go(Phase.SETTLE)
                else if (computer[team]) aiPlay(dt) else { clock -= dt; if (clock <= 0) { say = "Time's up!"; go(Phase.SETTLE) } }
            Phase.SHOT -> { val s = shot
                if (s != null) { val r = step(s, dt); if (r != 0) { shot = null; if (r == 1 && s.gun == Gun.METEOR) callMeteors(s.p) else { if (r == 1) boom(s.p, s.gun); go(Phase.SETTLE) } } }
                else if (rain.isNotEmpty()) stepRain(dt) else if (t > 1) go(Phase.SETTLE) }
            Phase.SETTLE -> if (t > 1 && (t > 8 || bots.all { it.dead || it.ground })) {
                for (b in bots) if (b.hurt > 0 && !b.dead) { b.hp = max(0, b.hp - b.hurt); pops += Pop(Vec(b.p.x, b.p.y + 1.6f * b.size, b.p.z), "-${b.hurt}"); b.hurt = 0
                    if (b.hp == 0) { sound(Snd.BOOM); blasts += Blast(Vec(b.p.x, b.p.y + .5f * b.size, b.p.z), .9f * b.size); repeat(16) { i -> bit(Vec(b.p.x, b.p.y + .5f, b.p.z), b.p, if (i % 2 == 0) TEAM_COLOR[b.team] else 0x34323f) }; kill(b) } }
                go(Phase.AFTER) }
            Phase.AFTER -> if (t > 1.1f) nextTurn()
            Phase.OVER -> {}
        }
        for (b in bots) stepBot(b, dt)
        bits.removeAll { b -> b.t += dt; b.v.y -= GRAVITY * dt; b.p.x += b.v.x * dt; b.p.y += b.v.y * dt; b.p.z += b.v.z * dt
            val h = terrain.h(b.p.x, b.p.z); if (h != VOID && b.p.y < h + .1f) { b.p.y = h + .1f; b.v.set(b.v.x * .7f, b.v.y * -.4f, b.v.z * .7f) }; b.t > 2 }
        blasts.removeAll { it.t += dt * 2.6f; it.t > 1 }
        pops.removeAll { it.t += dt; it.t > 1.5f }
        beam?.let { it.t += dt; if (it.t > 1) beam = null }
    }

    companion object {
        const val TURN = 45f
        const val CLIMB = .56f
        val TEAMS = arrayOf("Red", "Blue")
        const val BOSS_HP = 250
        const val METEORS = 6
        const val BOSS_COLOR = 0x7a35c9
        /** Three red robots, three blue robots, then the boss. */
        val NAMES = listOf("Bolt", "Rusty", "Clank", "Sprocket", "Zappy", "Gizmo", "Megatank")
        val TEAM_COLOR = intArrayOf(0xe8372c, 0x1976e8)
        private val SPARKS = intArrayOf(0xffc92b, 0xff7f2a, 0xffffff)
    }
}
