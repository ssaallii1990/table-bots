package com.tablebots.core

import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.*
import java.nio.*
import kotlin.math.*
import kotlin.random.Random

/** Records battle highlights from the real game for the commercial. Runs only when FILM_OUT is set. */
class Film {
    private class Clip(val seed: Int, val gun: Gun, val start: Float, val end: Float, val score: Float, val boom: Float)
    private fun world(seed: Int) = Room.scanned(seed).also { it.buildForts(Random(seed)) }

    private fun search(seed: Int): List<Clip> {
        val out = ArrayList<Clip>(); var time = 0f; var bricks = 0; var fired = -1f; var gun = Gun.ROCKET; var hp = 0; var hit = -1f
        val t = world(seed); val g = Game(t, booleanArrayOf(true, true), 2, Random(seed)); var last = g.phase; var n = 0
        while (g.phase != Phase.OVER && n++ < 9000) {
            g.tick(1 / 60f); time += 1 / 60f
            if (g.phase != last) {
                if (g.phase == Phase.SHOT) { fired = time; gun = g.gun; bricks = t.bricks.sumOf { it.size }; hp = g.bots.sumOf { it.hp } }
                if (g.phase == Phase.SETTLE) hit = time
                if (g.phase == Phase.AFTER && fired > 0) { val len = hit - fired; val score = (hp - g.bots.sumOf { it.hp }) + 1.6f * (bricks - t.bricks.sumOf { it.size })
                    if (len < 3.2f && fired > 1) out += Clip(seed, gun, fired - .7f, max(fired + 2.4f, hit + 1.5f), score, hit) }
                last = g.phase
            }
        }
        return out
    }

    @Test fun record() {
        val dir = System.getenv("FILM_OUT"); assumeNotNull(dir)
        val clips = (1..40).toList().parallelStream().map { search(it) }.collect(java.util.stream.Collectors.toList()).flatten()
        val best = listOf(Gun.ROCKET, Gun.BOMB, Gun.SHEEP, Gun.MAGNET).map { g -> clips.filter { it.gun == g }.maxBy { it.score } }
        val json = StringBuilder("{\"clips\":[")
        fun save(name: String, m: Mesh) = FileOutputStream("$dir/$name").channel.use { c -> val b = ByteBuffer.allocate(m.size * 4).order(ByteOrder.LITTLE_ENDIAN); b.asFloatBuffer().put(m.data, 0, m.size); c.write(b) }
        val m = Mesh()
        run { val t = world(best[0].seed); m.clear(); Scene.land(t, m); save("land.bin", m); m.clear(); Scene.bricks(t, m); save("bricks.bin", m); m.clear(); Scene.ring(t, m); save("ring.bin", m) }
        best.forEachIndexed { k, c ->
            println("clip ${c.gun} seed ${c.seed} score ${c.score} length ${c.end - c.start}")
            val sounds = ArrayList<String>(); var time = 0f
            val t = world(c.seed); val g = Game(t, booleanArrayOf(true, true), 2, Random(c.seed)) { if (time >= c.start) sounds += "[${time - c.start},\"$it\"]" }
            var focus = g.bot.p.copy(); var shown = false; val frames = StringBuilder(); var i = 0; var version = -1; var v = 0
            while (time < c.end) {
                g.tick(1 / 60f); time += 1 / 60f
                if (time < c.start || ++i % 2 != 0) continue
                if (t.version != version) { version = t.version; v++; m.clear(); Scene.land(t, m); Scene.bricks(t, m); save("w$k-$v.bin", m) }
                m.clear(); Scene.actors(g, m, time, emptyList()); val n = i / 2 - 1; save("a$k-$n.bin", m)
                (g.shot?.p ?: g.blasts.firstOrNull()?.p)?.let { focus = it.copy(); shown = true }; if (!shown) focus = g.bot.p.copy()
                val s = focus
                if (n > 0) frames.append(',')
                frames.append("{\"w\":$v,\"p\":[${s.x},${s.y},${s.z}],\"b\":[${g.bot.p.x},${g.bot.p.y},${g.bot.p.z}],\"pops\":[${g.pops.joinToString(",") { "[${it.p.x},${it.p.y + it.t},${it.p.z},\"${it.text}\"]" }}]}")
            }
            if (k > 0) json.append(','); json.append("{\"gun\":\"${c.gun.label}\",\"sounds\":[${sounds.joinToString(",")}],\"frames\":[$frames]}")
        }
        File(dir, "film.json").writeText(json.append("]}").toString())
        for (s in Snd.entries) DataOutputStream(BufferedOutputStream(FileOutputStream("$dir/$s.raw"))).use { o -> Sfx.make(s).forEach { v -> o.writeShort(java.lang.Short.reverseBytes(v).toInt()) } }
    }
}
