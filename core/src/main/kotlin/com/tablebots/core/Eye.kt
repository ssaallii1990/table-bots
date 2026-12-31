package com.tablebots.core

import kotlin.math.*

/**
 * The camera inside the battlefield. On a player's turn it is the robot's own eyes; on the
 * computer's turn it floats behind the action. Yaw 0 looks along +z, like [Bot.yaw].
 */
class Eye {
    var yaw = 0f; var pitch = 0f
    val p = Vec(); val look = Vec()
    private var whose: Bot? = null; private var fresh = true

    fun reset() { whose = null; fresh = true }

    /** Turning right is positive [right]; looking up is positive [up]. Radians. */
    fun turn(right: Float, up: Float) { yaw -= right; pitch = (pitch + up).coerceIn(-1.2f, 1.3f) }

    /** Is the player seeing through this robot right now? */
    fun inside(g: Game) = !g.computer[g.team] && g.phase != Phase.OVER && !g.bot.dead && g.bot.fall == 0f

    private var round = 0f; private var tilt = .75f; private val mid = Vec()
    /** Swiping while looking from above walks the camera around the land. */
    fun orbit(right: Float, up: Float) { round += right; tilt = (tilt - up).coerceIn(.3f, 1.35f) }
    /** Looks down on the action, for lands that are not in the real room. */
    fun above(g: Game, dt: Float) {
        val f = g.shot?.p ?: g.rain.firstOrNull { it.wait <= 0 }?.p ?: g.blasts.firstOrNull()?.p ?: g.bot.p
        val k = if (fresh) 1f else min(1f, dt * 3); fresh = false; whose = null
        mid.set(mid.x + (f.x - mid.x) * k, mid.y + (max(0f, f.y) - mid.y) * k, mid.z + (f.z - mid.z) * k)
        val far = 9f + g.terrain.radius * .7f; val x = mid.x + sin(round) * cos(tilt) * far; val z = mid.z + cos(round) * cos(tilt) * far
        p.set(x, max(mid.y + sin(tilt) * far, max(0f, g.terrain.h(x, z)) + 1.5f), z); look.set(mid.x, mid.y, mid.z)
    }

    fun update(g: Game, dt: Float) {
        val b = g.bot
        if (inside(g)) {
            if (whose !== b) { // a new robot starts its turn facing the closest enemy
                whose = b
                g.alive(1 - b.team).minByOrNull { hypot(it.p.x - b.p.x, it.p.z - b.p.z) }?.let { yaw = atan2(it.p.x - b.p.x, it.p.z - b.p.z) }
                pitch = 0f
            }
            p.set(b.p.x, b.showY + 1.05f * b.size, b.p.z)
            look.set(p.x + sin(yaw) * cos(pitch), p.y + sin(pitch), p.z + cos(yaw) * cos(pitch)); fresh = true
            return
        }
        whose = null
        val f = g.shot?.p ?: g.rain.firstOrNull { it.wait <= 0 }?.p ?: g.blasts.firstOrNull()?.p ?: b.p
        val back = 5f + 2 * b.size; val x = b.p.x - sin(b.yaw) * back; val z = b.p.z - cos(b.yaw) * back
        val ground = max(0f, g.terrain.h(x, z)); val y = max(max(0f, b.p.y) + 3.4f * b.size, ground + 1.2f)
        val k = if (fresh) 1f else min(1f, dt * 3); fresh = false
        p.set(p.x + (x - p.x) * k, p.y + (y - p.y) * k, p.z + (z - p.z) * k)
        look.set(look.x + (f.x - look.x) * k, look.y + (max(0f, f.y) + .8f - look.y) * k, look.z + (f.z - look.z) * k)
    }
}
