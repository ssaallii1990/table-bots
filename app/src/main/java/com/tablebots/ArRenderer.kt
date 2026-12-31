package com.tablebots

import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import com.google.ar.core.Anchor
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.NotYetAvailableException
import com.tablebots.core.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

enum class Stage { MENU, PLACE, SCAN, PLAY }
enum class Mode(val label: String) { ONE("1 player"), TWO("2 players"), BOSS("Boss battle") }

class Tag(val x: Float, val y: Float, val text: String, val color: Int, val on: Boolean)

/** What the screen overlay draws. Made on the GL thread, read on the UI thread. */
class Ui(
    val stage: Stage, val tracking: Boolean, val canPlace: Boolean = false, val coverage: Float = 0f,
    val tags: List<Tag> = emptyList(), val pops: List<Tag> = emptyList(), val health: FloatArray = floatArrayOf(1f, 1f),
    val clock: Int = 0, val say: String = "", val mine: Boolean = false, val sheep: Boolean = false, val over: Boolean = false,
    val gun: Gun = Gun.ROCKET, val pull: Boolean = false, val ammo: IntArray = IntArray(Gun.entries.size),
    val inside: Boolean = false, val eyes: Boolean = false, val charge: Float = 0f, val prize: Boolean = false,
)

/** Camera picture, room scan and the 3D battle. Everything here runs on the GL thread. */
class ArRenderer(private val rotation: () -> Int, private val play: (Snd) -> Unit) : GLSurfaceView.Renderer {
    @Volatile var session: Session? = null
    @Volatile var hasDepth = false
    @Volatile var ui = Ui(Stage.MENU, false)
    var onFrame: () -> Unit = {}
    /** Coins and powers. Changed on the GL thread only; [onSave] stores it. */
    @Volatile var save = Save()
    var onSave: (Save) -> Unit = {}
    private var prized = false

    // stick positions, -1..1 in screen directions; written by the UI thread
    @Volatile var walkX = 0f; @Volatile var walkY = 0f; @Volatile var aimX = 0f; @Volatile var aimY = 0f; @Volatile var aiming = false
    @Volatile var grass = true
    /** True: play from inside the battlefield. False: look down on it in the real room. */
    @Volatile var inside = false

    /** True: a made-up land with no camera. False: the scanned room. */
    @Volatile var made = false; private var landSeed = 0

    private var stage = Stage.MENU
    private var metres = 2; private var mode = Mode.ONE; private var skill = 0
    /** Three red names, three blue, then the boss. */
    @Volatile var names: List<String> = Game.NAMES
    private var anchor: Anchor? = null; private var spot: Pose? = null
    private var terrain = Terrain(10f); private var scanner = Scanner(terrain); private var game: Game? = null
    private val hills = ArrayList<FloatArray>()
    private var coverage = 0f; private var lastDepth = 0L; private var lastScan = 0L; private var lastTime = 0L; private var clock = 0f
    private val aimDir = FloatArray(3)
    private val eye = Eye(); private var held = 0f; private var phone: FloatArray? = null

    private var w = 1; private var h = 1; private var tex = 0; private var bgProg = 0; private var prog = 0
    private val quad = floats(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); private val uv = floats(FloatArray(8))
    private class Vbo { var id = 0; var count = 0; var key: Any? = null; var version = -1; val mesh = Mesh(); var buf: FloatBuffer = floats(FloatArray(10)) }
    private val fixed = Vbo(); private val land = Vbo(); private val sky = Vbo(); private val moving = Vbo()
    private val view = FloatArray(16); private val proj = FloatArray(16); private val model = FloatArray(16); private val mvp = FloatArray(16); private val tmp = FloatArray(16)

    /* ---- called through queueEvent ---- */
    fun choosePlace(size: Int, how: Mode, hard: Int) { metres = size; mode = how; skill = hard; made = false; inside = false; stage = Stage.PLACE }
    fun randomBattle(size: Int, how: Mode, hard: Int) {
        metres = size; mode = how; skill = hard; made = true; inside = true; landSeed = Random.nextInt(); terrain = Terrain(metres / 2f / UNIT_M); startBattle()
    }
    fun placeHere() {
        val p = spot ?: return
        anchor?.detach(); anchor = session?.createAnchor(p) ?: return
        terrain = Terrain(metres / 2f / UNIT_M); scanner = Scanner(terrain); hills.clear(); coverage = 0f; stage = Stage.SCAN
    }
    fun startBattle() {
        // the seed brings the same land back, mended, for another go
        if (made) { val rng = Random(landSeed); terrain.randomLand(rng); terrain.buildForts(rng) } else { rescan(); terrain.buildForts(Random.Default) }
        game = Game(terrain, booleanArrayOf(false, mode != Mode.TWO), skill, Random.Default, mode == Mode.BOSS, names, save.loadout(), save.wins, play); prized = false; eye.reset(); held = 0f; stage = Stage.PLAY
    }
    fun swapView() { inside = !inside; eye.reset(); phone = null; held = 0f }
    fun turn(right: Float, up: Float) { if (inside) eye.turn(right, up) else eye.orbit(right, up) }
    /** First person: how long Fire was held sets the power. */
    fun letGo() { val g = game; if (g != null && held > 0f && eye.inside(g)) g.playerFire(sin(eye.yaw), cos(eye.yaw), power(), eye.pitch); held = 0f }
    private fun power() = (held / 1.3f).coerceIn(.08f, 1f)
    fun buy(g: Gun) { if (save.buy(g)) { play(Snd.WIN); onSave(save) } }
    fun grow(g: Gun) { if (save.grow(g)) { play(Snd.WIN); onSave(save) } }
    private fun prize(g: Game) {
        if (prized || !g.boss || g.phase != Phase.OVER || g.winner != 0) return
        prized = true; save.beatBoss(); onSave(save)
    }
    fun menu() { game = null; stage = Stage.MENU }
    fun aim(x: Float, y: Float) { val g = game ?: return; val l = direction(x, y) ?: return; g.playerFire(aimDir[0], aimDir[1], l) }
    fun withGame(f: Game.() -> Unit) { game?.f() }
    /** A tap while scanning adds a hill there, for clear glass the scanner cannot see. */
    fun tapHill(x: Float, y: Float) {
        if (stage != Stage.SCAN) return
        val f = frame ?: return; val a = anchor ?: return
        val hit = f.hitTest(x, y).firstOrNull() ?: return
        val p = a.pose.inverse().compose(hit.hitPose).translation
        hills += floatArrayOf(p[0] / UNIT_M, p[2] / UNIT_M); play(Snd.JUMP); rescan()
    }

    private fun rescan() { scanner.finish(); for (p in hills) terrain.addHill(p[0], p[1]) }

    /** Turns a stick position into a direction on the ground as seen by the camera; returns the strength. */
    private fun direction(x: Float, y: Float): Float? {
        val l = hypot(x, y); if (l < .18f) return null
        if (inside) return along(sin(eye.yaw), cos(eye.yaw), x, y, l)
        // forward plus up stays sensible even when the phone looks straight down
        Matrix.multiplyMM(tmp, 0, view, 0, model, 0)
        val fx = -tmp[2] + tmp[1]; val fz = -tmp[10] + tmp[9]; val n = hypot(fx, fz).coerceAtLeast(1e-4f)
        return along(fx / n, fz / n, x, y, l)
    }
    private fun along(ux: Float, uz: Float, x: Float, y: Float, l: Float): Float {
        val dx = ux * -y - uz * x; val dz = uz * -y + ux * x
        aimDir[0] = dx / l; aimDir[1] = dz / l
        return ((l - .18f) / .82f).coerceIn(0f, 1f)
    }

    private var frame: Frame? = null

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val ids = IntArray(4); glGenTextures(1, ids, 0); tex = ids[0]
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        for (p in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GL_CLAMP_TO_EDGE)
        for (p in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GL_LINEAR)
        glGenBuffers(4, ids, 0); sky.id = ids[3]; sky.key = null; fixed.id = ids[0]; moving.id = ids[1]; land.id = ids[2]; fixed.key = null; land.key = null
        bgProg = program(BG_VS, BG_FS); prog = program(VS, FS)
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height; phone = null; glViewport(0, 0, w, h) }

    override fun onDrawFrame(gl: GL10?) {
        glClearColor(.17f, .56f, .61f, 1f); glDepthMask(true); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val now = System.nanoTime(); val dt = ((now - lastTime) / 1e9f).coerceIn(0f, .05f); lastTime = now; clock += dt
        val g0 = game
        if (made && stage == Stage.PLAY && g0 != null) { virtual(g0, null, dt); onFrame(); return }
        val s = session
        if (s == null) { ui = Ui(stage, false); onFrame(); return }
        try {
            s.setCameraTextureName(tex); s.setDisplayGeometry(rotation(), w, h)
            val f = s.update(); frame = f
            if (f.timestamp != 0L) background(f)
            val cam = f.camera; val ok = cam.trackingState == TrackingState.TRACKING
            if (ok) { cam.getViewMatrix(view, 0); cam.getProjectionMatrix(proj, 0, .05f, 30f) }
            when (stage) {
                Stage.MENU -> ui = Ui(stage, ok)
                Stage.PLACE -> { spot = if (ok) floorAhead(f) else null
                    spot?.let { p -> fieldMatrix(p); drawFixed(fixed, PREVIEW + metres) { Scene.ring(Terrain(metres / 2f / UNIT_M), it) } }
                    ui = Ui(stage, ok, canPlace = spot != null) }
                Stage.SCAN -> { val a = anchor
                    if (ok && a != null) { fieldMatrix(a.pose); scan(f, s, a); drawWorld(emptyList(), null) }
                    ui = Ui(stage, ok, coverage = coverage) }
                Stage.PLAY -> { val g = game; val a = anchor; if (g != null && a != null) { if (inside) virtual(g, if (ok) cam.displayOrientedPose else null, dt) else battle(g, a, ok, dt) } }
            }
        } catch (e: CameraNotAvailableException) { Log.w("TableBots", "camera", e) }
        onFrame()
    }

    /** The floor or table top in the middle of the screen. */
    private fun floorAhead(f: Frame): Pose? {
        for (hit in f.hitTest(w / 2f, h / 2f)) { val p = hit.trackable
            if (p is Plane && p.type == Plane.Type.HORIZONTAL_UPWARD_FACING && p.isPoseInPolygon(hit.hitPose)) return hit.hitPose }
        return null
    }

    private fun fieldMatrix(p: Pose) { p.toMatrix(model, 0); Matrix.scaleM(model, 0, UNIT_M, UNIT_M, UNIT_M) }

    private fun scan(f: Frame, s: Session, a: Anchor) {
        val inv = a.pose.inverse()
        if (hasDepth) try {
            f.acquireRawDepthImage16Bits().use { img -> f.acquireRawDepthConfidenceImage().use { sure ->
                if (img.timestamp != lastDepth) {
                    lastDepth = img.timestamp
                    val k = f.camera.textureIntrinsics; val d = k.imageDimensions
                    val sx = img.width / d[0].toFloat(); val sy = img.height / d[1].toFloat()
                    val m = FloatArray(16); inv.compose(f.camera.pose).toMatrix(m, 0)
                    for (c in intArrayOf(0, 1, 2, 4, 5, 6, 8, 9, 10, 12, 13, 14)) m[c] /= UNIT_M
                    val p = img.planes[0]; val buf = p.buffer.order(ByteOrder.nativeOrder()); val q = sure.planes[0]; val cb = q.buffer
                    scanner.depth(img.width, img.height, k.focalLength[0] * sx, k.focalLength[1] * sy, k.principalPoint[0] * sx, k.principalPoint[1] * sy, 1, m,
                        { u, v -> buf.getShort(v * p.rowStride + u * p.pixelStride).toInt() and 0xffff },
                        { u, v -> (cb.get(v * q.rowStride + u * q.pixelStride).toInt() and 0xff) > 110 })
                }
            } }
        } catch (_: NotYetAvailableException) { /* depth needs a few frames of movement first */ }
        if (System.nanoTime() - lastScan < 700_000_000L) return
        lastScan = System.nanoTime()
        for (p in s.getAllTrackables(Plane::class.java)) {
            if (p.trackingState != TrackingState.TRACKING || p.subsumedBy != null || p.type != Plane.Type.HORIZONTAL_UPWARD_FACING) continue
            val to = inv.compose(p.centerPose); val poly = p.polygon; poly.rewind(); val out = FloatArray(poly.remaining()); var y = 0f
            for (i in 0 until out.size / 2) { val v = to.transformPoint(floatArrayOf(poly.get(), 0f, poly.get())); out[i * 2] = v[0] / UNIT_M; out[i * 2 + 1] = v[2] / UNIT_M; y = v[1] / UNIT_M }
            if (out.size >= 6) scanner.plane(out, y)
        }
        rescan(); coverage = scanner.coverage()
    }

    private fun battle(g: Game, a: Anchor, ok: Boolean, dt: Float) {
        var aimed = emptyList<Vec>()
        if (ok) { // the battle waits while the phone is lost
            fieldMatrix(a.pose)
            if (!aiming) direction(walkX, walkY)?.let { g.move(aimDir[0] * (.3f + it), aimDir[1] * (.3f + it), dt) }
            repeat(3) { g.tick(dt / 3) }
            if (aiming && g.myTurn) direction(aimX, aimY)?.let { aimed = g.aimLine(aimDir[0], aimDir[1], it) }
            drawWorld(aimed, g)
        }
        publish(g, ok, null)
    }

    /** Drawn with no view of the real room, so it can be played sitting down: the robot's eyes, or a made-up land from above. */
    private fun virtual(g: Game, pose: Pose?, dt: Float) {
        // turning the phone turns the robot's head, on top of swiping
        val now = pose?.let { val z = it.zAxis; val y = it.yAxis; floatArrayOf(atan2(y[0] - z[0], y[2] - z[2]), asin((-z[1]).coerceIn(-1f, 1f))) }
        val was = phone; phone = now
        if (now != null && was != null) { var d = now[0] - was[0]; if (d > PI_F) d -= 2 * PI_F; if (d < -PI_F) d += 2 * PI_F; if (abs(d) < .5f) eye.turn(-d, now[1] - was[1]) }
        if (inside || !aiming) direction(walkX, walkY)?.let { g.move(aimDir[0] * (.3f + it), aimDir[1] * (.3f + it), dt) }
        repeat(3) { g.tick(dt / 3) }
        if (inside) eye.update(g, dt) else eye.above(g, dt)
        val mine = inside && eye.inside(g)
        held = if (!inside) 0f else if (aiming && g.myTurn) held + dt else if (g.myTurn) held else 0f
        if (mine && g.phase == Phase.PLAY) g.bot.yaw = eye.yaw
        val dots = if (!inside) (if (aiming && g.myTurn) direction(aimX, aimY)?.let { g.aimLine(aimDir[0], aimDir[1], it) } else null) ?: emptyList()
            else if (held > 0f && mine) g.aimLine(sin(eye.yaw), cos(eye.yaw), power(), eye.pitch).drop(1) else emptyList()
        Matrix.setLookAtM(view, 0, eye.p.x, eye.p.y, eye.p.z, eye.look.x, eye.look.y, eye.look.z, 0f, 1f, 0f); Matrix.setIdentityM(model, 0)
        Matrix.perspectiveM(proj, 0, if (w > h) 50f else 72f, w / h.toFloat(), .06f, 260f)
        glClearColor(.55f, .82f, .96f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        drawFixed(sky, terrain) { Scene.outside(terrain, it) }
        drawFixed(fixed, terrain) { Scene.land(terrain, it); Scene.bricks(terrain, it); Scene.ring(terrain, it) }
        moving.mesh.clear(); Scene.actors(g, moving.mesh, clock, dots, if (mine) eye else null); if (mine) Scene.launcher(g, eye, moving.mesh, if (held > 0f) power() else 0f)
        upload(moving, GL_STREAM_DRAW); draw(moving)
        publish(g, true, if (mine) g.bot else null)
    }

    private fun publish(g: Game, ok: Boolean, self: Bot?) {
        prize(g)
        val tags = if (!ok) emptyList() else g.bots.filter { !it.dead && it !== self }.mapNotNull { b -> onScreen(b.p.x, b.showY + (if (b.boss) 3.8f else 1.8f), b.p.z)?.let { Tag(it[0], it[1], "${b.name} ${b.hp}", if (b.boss) Game.BOSS_COLOR else Game.TEAM_COLOR[b.team], b === g.bot) } }
        val pops = if (!ok) emptyList() else g.pops.mapNotNull { p -> onScreen(p.p.x, p.p.y + p.t, p.p.z)?.let { Tag(it[0], it[1], p.text, 0xffffff, false) } }
        ui = Ui(stage, ok, tags = tags, pops = pops, health = FloatArray(2) { t -> g.alive(t).sumOf { it.hp } / g.bots.filter { it.team == t }.sumOf { it.maxHp }.toFloat() }, clock = g.clock.toInt(), say = g.say,
            mine = g.myTurn, sheep = g.shot?.gun == Gun.SHEEP && !g.computer[g.team], over = g.phase == Phase.OVER, gun = g.gun, pull = g.pull, ammo = g.ammo[g.team].copyOf(),
            inside = inside, eyes = self != null, charge = if (held > 0f) power() else 0f, prize = prized)
    }

    private fun onScreen(x: Float, y: Float, z: Float): FloatArray? {
        val o = FloatArray(4); Matrix.multiplyMV(o, 0, mvp, 0, floatArrayOf(x, y, z, 1f), 0)
        return if (o[3] <= 0) null else floatArrayOf((o[0] / o[3] + 1) / 2 * w, (1 - o[1] / o[3]) / 2 * h)
    }

    /* ---- drawing ---- */
    private fun background(f: Frame) {
        quad.rewind(); uv.rewind(); f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, uv); quad.rewind(); uv.rewind()
        glDisable(GL_DEPTH_TEST); glDepthMask(false); glDisable(GL_BLEND); glUseProgram(bgProg)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex); glBindBuffer(GL_ARRAY_BUFFER, 0)
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, quad); glVertexAttribPointer(1, 2, GL_FLOAT, false, 0, uv)
        glEnableVertexAttribArray(0); glEnableVertexAttribArray(1); glDisableVertexAttribArray(2)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4); glDepthMask(true)
    }

    private fun drawWorld(aim: List<Vec>, g: Game?) {
        // With the grass off, the scanned shapes still hide robots standing behind the real furniture.
        if (grass) drawFixed(fixed, terrain) { Scene.land(terrain, it); Scene.bricks(terrain, it); Scene.ring(terrain, it) }
        else {
            glColorMask(false, false, false, false); drawFixed(land, terrain) { Scene.land(terrain, it) }; glColorMask(true, true, true, true)
            drawFixed(fixed, "rest") { Scene.bricks(terrain, it); Scene.ring(terrain, it) }
        }
        if (g != null) { moving.mesh.clear(); Scene.actors(g, moving.mesh, clock, aim); upload(moving, GL_STREAM_DRAW); draw(moving) }
    }
    private fun drawFixed(v: Vbo, key: Any, make: (Mesh) -> Unit) {
        if (v.key != key || v.version != terrain.version) { v.mesh.clear(); make(v.mesh); upload(v, GL_DYNAMIC_DRAW); v.key = key; v.version = terrain.version }
        draw(v)
    }
    private fun upload(v: Vbo, use: Int) {
        val n = v.mesh.size; if (v.buf.capacity() < n) v.buf = floats(FloatArray(n * 3 / 2))
        v.buf.clear(); v.buf.put(v.mesh.data, 0, n); v.buf.flip(); v.count = v.mesh.vertices
        glBindBuffer(GL_ARRAY_BUFFER, v.id); glBufferData(GL_ARRAY_BUFFER, n * 4, v.buf, use)
    }
    private fun draw(v: Vbo) {
        Matrix.multiplyMM(tmp, 0, view, 0, model, 0); Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
        glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LEQUAL); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glUseProgram(prog); glUniformMatrix4fv(glGetUniformLocation(prog, "m"), 1, false, mvp, 0); glBindBuffer(GL_ARRAY_BUFFER, v.id)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 40, 0); glVertexAttribPointer(1, 3, GL_FLOAT, false, 40, 12); glVertexAttribPointer(2, 4, GL_FLOAT, false, 40, 24)
        for (i in 0..2) glEnableVertexAttribArray(i)
        glDrawArrays(GL_TRIANGLES, 0, v.count); glBindBuffer(GL_ARRAY_BUFFER, 0)
    }
    private fun program(vs: String, fs: String): Int {
        val p = glCreateProgram()
        for ((t, src) in listOf(GL_VERTEX_SHADER to vs, GL_FRAGMENT_SHADER to fs)) {
            val s = glCreateShader(t); glShaderSource(s, src); glCompileShader(s); val r = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, r, 0)
            check(r[0] != 0) { glGetShaderInfoLog(s) }; glAttachShader(p, s)
        }
        glLinkProgram(p); return p
    }

    private companion object {
        const val PREVIEW = "preview"
        const val PI_F = Math.PI.toFloat()
        fun floats(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); rewind() }
        const val BG_VS = "#version 300 es\nlayout(location=0) in vec2 p; layout(location=1) in vec2 t; out vec2 uv; void main(){ uv=t; gl_Position=vec4(p,0.,1.); }"
        const val BG_FS = "#version 300 es\n#extension GL_OES_EGL_image_external_essl3 : require\nprecision mediump float; uniform samplerExternalOES s; in vec2 uv; out vec4 o; void main(){ o=vec4(texture(s,uv).rgb,1.); }"
        const val VS = "#version 300 es\nuniform mat4 m; layout(location=0) in vec3 p; layout(location=1) in vec3 n; layout(location=2) in vec4 c; out vec4 v; void main(){ float l=.62+.45*max(0.,dot(n,normalize(vec3(.45,.8,.35)))); v=vec4(min(c.rgb*l,1.),c.a); gl_Position=m*vec4(p,1.); }"
        const val FS = "#version 300 es\nprecision mediump float; in vec4 v; out vec4 o; void main(){ o=v; }"
    }
}
