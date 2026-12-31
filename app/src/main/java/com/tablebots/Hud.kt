package com.tablebots

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tablebots.core.Game
import com.tablebots.core.Gun
import com.tablebots.core.Save
import kotlin.math.hypot

enum class Turn { FREE, WIDE, TALL }

/** Menu, buttons, sticks and name tags, drawn over the camera. */
@SuppressLint("ViewConstructor")
class Hud(context: Context, private val r: ArRenderer, private val gl: (() -> Unit) -> Unit) : View(context) {
    var problem: String? = null
        set(v) { field = v; postInvalidate() }
    private val dp = resources.displayMetrics.density
    private val prefs = context.getSharedPreferences("tablebots", Context.MODE_PRIVATE)
    private var mode = Mode.entries[prefs.getInt("mode", 0).coerceIn(0, 2)]; private var skill = prefs.getInt("skill", 0); private var metres = prefs.getInt("metres", 2)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = INK }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-black", Typeface.NORMAL); textAlign = Paint.Align.CENTER }
    private class Btn(val box: RectF, val tap: () -> Unit)
    private var buttons = ArrayList<Btn>()
    private var random = prefs.getBoolean("random", false)
    private fun again() = gl { if (r.made) r.randomBattle(metres, mode, skill) else r.choosePlace(metres, mode, skill) }
    private fun find() = gl { if (random) r.randomBattle(metres, mode, skill) else r.choosePlace(metres, mode, skill) }
    private var topPad = 0f; private var botPad = 0f
    /** Keeps buttons clear of the camera hole when the phone is held sideways. */
    private var sidePad = 0f
    private val wide get() = width > height
    var onTurn: (Turn) -> Unit = {}
    private var turn = Turn.FREE
    private fun turnTo(t: Turn) { if (t != turn) { turn = t; post { onTurn(t) } } }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); lookId = -1; release() }
    private class Stick { var id = -1; var x = 0f; var y = 0f; val c = floatArrayOf(0f, 0f) }
    private val walk = Stick(); private val aim = Stick()

    init {
        r.names = names(); r.save = Save.read(prefs.getString("save", null))
        r.onSave = { prefs.edit().putString("save", it.text()).apply(); postInvalidate() }
        contentDescription = context.getString(R.string.hud)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, i -> val b = i.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.systemBars()); topPad = b.top.toFloat(); botPad = b.bottom.toFloat(); sidePad = maxOf(b.left, b.right).toFloat(); i }
    }

    private fun button(c: Canvas, x: Float, y: Float, w: Float, h: Float, s: String, color: Int = PAPER, ink: Int = INK, size: Float = 16f, live: Boolean = true, tap: () -> Unit) {
        val b = RectF(x, y, x + w, y + h); fill.color = color; fill.alpha = if (live) 255 else 110
        c.drawRoundRect(b, 14 * dp, 14 * dp, fill); c.drawRoundRect(b, 14 * dp, 14 * dp, line)
        val rows = s.split('\n')
        text.color = ink; text.textSize = size * dp; while (rows.any { text.measureText(it) > w - 8 * dp }) text.textSize *= .94f
        val tall = text.textSize * 1.1f
        rows.forEachIndexed { i, t -> c.drawText(t, b.centerX(), b.centerY() - (text.ascent() + text.descent()) / 2 + (i - (rows.size - 1) / 2f) * tall, text) }
        if (live) buttons += Btn(b, tap)
    }
    private fun big(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = WHITE) {
        text.textSize = size * dp; while (text.measureText(s) > width - 24 * dp) text.textSize *= .94f
        text.style = Paint.Style.STROKE; text.strokeWidth = size * dp * .2f; text.strokeJoin = Paint.Join.ROUND; text.color = INK; c.drawText(s, x, y, text)
        text.style = Paint.Style.FILL; text.color = color; c.drawText(s, x, y, text)
    }
    /** Card with wrapped text; returns its bottom. */
    private fun note(c: Canvas, s: String, y: Float): Float {
        text.textSize = 16 * dp; text.color = INK; text.textAlign = Paint.Align.LEFT
        val w = width - 64 * dp; val l = StaticLayout.Builder.obtain(s, 0, s.length, text, w.toInt()).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val b = RectF(16 * dp, y, width - 16 * dp, y + l.height + 28 * dp); fill.color = PAPER; c.drawRoundRect(b, 18 * dp, 18 * dp, fill); c.drawRoundRect(b, 18 * dp, 18 * dp, line)
        c.save(); c.translate(32 * dp, y + 14 * dp); l.draw(c); c.restore(); text.textAlign = Paint.Align.CENTER; return b.bottom
    }

    override fun onDraw(c: Canvas) {
        buttons = ArrayList(); val u = r.ui; val w = width.toFloat(); val h = height - botPad
        if (u.stage == Stage.MENU) turnTo(Turn.FREE) else if (turn == Turn.FREE && width > 0) turnTo(if (wide) Turn.WIDE else Turn.TALL)
        val p = 16 * dp + sidePad
        problem?.takeIf { u.stage != Stage.MENU && !r.made }?.let { // a random land works without the camera
            val y = note(c, "$it You can still play on a random land.", height * .3f); button(c, w / 2 - 60 * dp, y + 14 * dp, 120 * dp, 52 * dp, "Menu") { gl { r.menu() } }; return }
        when (u.stage) {
            Stage.MENU -> menu(c, w, h)
            Stage.PLACE -> {
                note(c, if (!u.tracking) "Move the phone slowly so it can see the room" else if (u.canPlace) "The yellow ring is your battlefield. Aim it, then tap the button." else "Point at the floor or a table top", topPad + 16 * dp)
                button(c, p, h - 84 * dp, w - 2 * p, 60 * dp, "Put the battle here", SUN, size = 22f, live = u.canPlace) { gl { r.placeHere() } }
                button(c, p, h - 144 * dp, 90 * dp, 48 * dp, "Menu") { gl { r.menu() } }
            }
            Stage.SCAN -> {
                note(c, if (!u.tracking) "Move the phone slowly so it can see the room" else "Walk all the way around so the scanner sees every side of tables, bottles and toys. Tap clear glass to turn it into a hill.", topPad + 16 * dp)
                val y = h - 116 * dp; fill.color = INK; c.drawRoundRect(RectF(p, y, w - p, y + 26 * dp), 13 * dp, 13 * dp, fill)
                fill.color = GREEN; c.drawRoundRect(RectF(p + 4 * dp, y + 4 * dp, p + 4 * dp + (w - 2 * p - 8 * dp) * u.coverage.coerceIn(.03f, 1f), y + 22 * dp), 9 * dp, 9 * dp, fill)
                text.color = WHITE; text.textSize = 14 * dp; c.drawText("Scanned ${(u.coverage * 100).toInt()}%", w / 2, y + 18 * dp, text)
                button(c, p, h - 80 * dp, 90 * dp, 60 * dp, "Menu") { gl { r.menu() } }
                button(c, p + 100 * dp, h - 80 * dp, w - 2 * p - 100 * dp, 60 * dp, "Send in the robots!", SUN, size = 21f) { gl { r.startBattle() } }
            }
            Stage.PLAY -> if (wide) wideBattle(c, u, w, h) else battle(c, u, w, h)
        }
    }

    private var shop = false; private var shopTab = 0
    private fun shop(c: Canvas, w: Float, h: Float) {
        val s = r.save; val x = 14 * dp + sidePad; val iw = w - 2 * x; var y = topPad + 14 * dp; val tag = 104 * dp
        fill.color = PAPER; c.drawRect(0f, 0f, w, height.toFloat(), fill)
        fun left(t: String, tx: Float, ty: Float, size: Float, max: Float) { text.textAlign = Paint.Align.LEFT; text.color = INK; text.textSize = size * dp; while (text.measureText(t) > max) text.textSize *= .94f; c.drawText(t, tx, ty, text); text.textAlign = Paint.Align.CENTER }
        fun coins(cx: Float, cy: Float) { fill.color = SUN; c.drawCircle(cx - 44 * dp, cy, 13 * dp, fill); c.drawCircle(cx - 44 * dp, cy, 13 * dp, line); text.color = INK; text.textSize = 20 * dp; c.drawText("${s.coins} coins", cx + 18 * dp, cy + 7 * dp, text) }
        fun tabs(tx: Float, tw: Float) = listOf("New powers", "Extra uses").forEachIndexed { i, t -> button(c, tx + i * (tw + 8 * dp) / 2, y, (tw - 8 * dp) / 2, 46 * dp, t, if (i == shopTab) INK else SAND, if (i == shopTab) WHITE else INK) { shopTab = i } }
        val cols = if (wide) 2 else 1; val gap = 24 * dp; val cw = (iw - gap * (cols - 1)) / cols; val end: Float
        if (wide) { button(c, x, y, 84 * dp, 46 * dp, "Back", INK, WHITE) { shop = false }; coins(x + 170 * dp, y + 23 * dp); tabs(w - x - 300 * dp, 300 * dp); y += 60 * dp; end = h - 8 * dp }
        else { big(c, "Shop", w / 2, y + 42 * dp, 44f); y += 60 * dp; coins(w / 2, y + 12 * dp); y += 38 * dp; tabs(x, iw); y += 58 * dp; button(c, x, h - 70 * dp, iw, 56 * dp, "Back", INK, WHITE, 20f) { shop = false }; end = h - 82 * dp }
        val items = Gun.entries.filter { if (shopTab == 0) it.price > 0 else it.ammo < 99 && s.has(it) }; val rows = (items.size + cols - 1) / cols
        val row = if (shopTab == 0) 64 * dp else ((end - y) / rows).coerceIn(36 * dp, 52 * dp)
        items.forEachIndexed { i, g ->
            val ix = x + i / rows * (cw + gap); val iy = y + i % rows * row; val bx = ix + cw - tag
            if (shopTab == 0) {
                left(g.label, ix, iy + 22 * dp, 19f, cw - tag - 10 * dp); left(g.tip, ix, iy + 43 * dp, 14f, cw - tag - 10 * dp)
                val own = s.has(g); button(c, bx, iy + 2 * dp, tag, 46 * dp, if (own) "Got it!" else "${g.price} coins", if (own) GREEN else SUN, live = !own && s.coins >= g.price) { gl { r.buy(g) } }
            } else {
                left(g.label, ix, iy + row * .62f, 17f, cw * .38f); left("${s.uses(g)} a battle", ix + cw * .4f, iy + row * .62f, 14f, cw * .6f - tag - 8 * dp)
                val can = s.canGrow(g); button(c, bx, iy + 2 * dp, tag, row - 6 * dp, if (can) "+1: ${s.growPrice(g)} coins" else "Max!", if (can) SUN else GREEN, size = 14f, live = can && s.coins >= s.growPrice(g)) { gl { r.grow(g) } }
            }
        }
        if (shopTab == 0) { text.color = INK; text.textSize = 15 * dp; c.drawText("Beat a boss: +${Save.COIN_PRIZE} coins. The next one is bigger!", w / 2, y + rows * row + 24 * dp, text) }
    }

    private fun menu(c: Canvas, w: Float, h: Float) {
        if (shop) { shop(c, w, h); return }
        val rh = if (wide) 38 * dp else 48 * dp; val step = if (wide) 44 * dp else 58 * dp
        val tall = step * (if (mode == Mode.TWO) 4 else 5) + (if (wide) 100 else 122) * dp
        val x = if (wide) w * .43f else 28 * dp; val iw = w - x - 28 * dp - sidePad; var y = if (wide) (h - tall) / 2 + 10 * dp else h - 12 * dp - tall
        if (wide) big(c, "Table Bots", (sidePad + x) / 2, h / 2 + 14 * dp, 42f) else big(c, "Table Bots", w / 2, topPad + 96 * dp, 58f)
        val b = RectF(x - 16 * dp, y - 14 * dp, x + iw + 16 * dp, y + tall - 4 * dp); fill.color = PAPER; c.drawRoundRect(b, 22 * dp, 22 * dp, fill); c.drawRoundRect(b, 22 * dp, 22 * dp, line)
        fun row(names: List<String>, on: Int, pick: (Int) -> Unit) { val g = 6 * dp; val bw = (iw - g * (names.size - 1)) / names.size
            names.forEachIndexed { i, s -> button(c, x + i * (bw + g), y, bw, rh, s, if (i == on) INK else SAND, if (i == on) WHITE else INK) { pick(i); save() } }; y += step }
        row(listOf("My room", "Random land"), if (random) 1 else 0) { random = it == 1 }
        row(Mode.entries.map { it.label }, mode.ordinal) { mode = Mode.entries[it] }
        if (mode != Mode.TWO) row(listOf("Easy", "Medium", "Hard"), skill) { skill = it }
        text.color = INK; text.textSize = 15 * dp; c.drawText("Size of the battlefield", x + iw / 2, y + 14 * dp, text); y += 24 * dp
        row(if (random) listOf("Small", "Medium", "Big") else listOf("1 metre", "2 metres", "3 metres"), metres - 1) { metres = it + 1 }
        button(c, x, y, iw / 2 - 3 * dp, rh, "Name robots") { nameRobots() }
        button(c, x + iw / 2 + 3 * dp, y, iw / 2 - 3 * dp, rh, "Shop: ${r.save.coins} coins", SUN) { shop = true }; y += step
        val fh = if (wide) 44 * dp else 62 * dp; button(c, x, y, iw, fh, if (random) "Make a random land" else "Find a battlefield", SUN, size = 23f) { find() }
        text.textSize = 13 * dp; text.color = INK; c.drawText("Next boss: ${Game.BOSS_HP + r.save.wins * Game.BOSS_GROWS} HP. Build ${BuildConfig.VERSION_CODE}", x + iw / 2, y + fh + (if (wide) 17 else 22) * dp, text)
    }
    private fun names() = Game.NAMES.mapIndexed { i, s -> prefs.getString("name$i", null)?.takeIf { it.isNotBlank() } ?: s }
    /** Leave a box empty to get the usual name back. */
    private fun nameRobots() {
        val now = names(); val pad = (20 * dp).toInt()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        val boxes = now.mapIndexed { i, s ->
            val who = if (i == 6) "The boss" else if (i < 3) "Red robot ${i + 1}" else "Blue robot ${i - 2}"
            list.addView(TextView(context).apply { text = who })
            EditText(context).apply { setText(s); hint = who; isSingleLine = true; filters = arrayOf(InputFilter.LengthFilter(10)); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS; list.addView(this) }
        }
        AlertDialog.Builder(context).setTitle("Name your robots").setView(ScrollView(context).apply { addView(list) }).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ -> prefs.edit().apply { boxes.forEachIndexed { i, b -> putString("name$i", b.text.toString().trim()) } }.apply(); r.names = names() }.show()
    }
    private fun save() { prefs.edit().putInt("mode", mode.ordinal).putInt("skill", skill).putInt("metres", metres).putBoolean("random", random).apply(); invalidate() }

    private fun tags(c: Canvas, u: Ui) {
        for (t in u.tags) { text.textSize = 13 * dp; val tw = text.measureText(t.text) / 2 + 7 * dp; val b = RectF(t.x - tw, t.y - 11 * dp, t.x + tw, t.y + 11 * dp)
            if (t.on) { fill.color = SUN; c.drawRoundRect(RectF(b.left - 3 * dp, b.top - 3 * dp, b.right + 3 * dp, b.bottom + 3 * dp), 11 * dp, 11 * dp, fill) }
            fill.color = t.color or OPAQUE; c.drawRoundRect(b, 9 * dp, 9 * dp, fill); text.color = WHITE; c.drawText(t.text, t.x, t.y + 5 * dp, text) }
        for (p in u.pops) big(c, p.text, p.x, p.y, 26f)
    }
    private fun bars(c: Canvas, u: Ui, w: Float, y: Float, side: Float, bw: Float) {
        for (t in 0..1) { val x = if (t == 0) side else w - side - bw; fill.color = INK; c.drawRoundRect(RectF(x, y + 8 * dp, x + bw, y + 34 * dp), 13 * dp, 13 * dp, fill)
            val l = (bw - 8 * dp) * u.health[t]; val a = if (t == 0) x + 4 * dp else x + bw - 4 * dp - l; fill.color = if (t == 0) RED else BLUE; if (l > 1) c.drawRoundRect(RectF(a, y + 12 * dp, a + l, y + 30 * dp), 9 * dp, 9 * dp, fill) }
        fill.color = INK; c.drawRoundRect(RectF(w / 2 - 30 * dp, y, w / 2 + 30 * dp, y + 44 * dp), 14 * dp, 14 * dp, fill); text.color = WHITE; text.textSize = 24 * dp; c.drawText("${u.clock}", w / 2, y + 31 * dp, text)
    }
    private fun middle(c: Canvas, u: Ui, w: Float) {
        big(c, if (u.tracking) u.say else "Move the phone slowly", w / 2, height * .3f, 40f)
        if (u.inside && u.eyes && u.mine) { // crosshair, and the power bar while Fire is held
            val cy = height / 2f; line.color = WHITE; c.drawCircle(w / 2, cy, 13 * dp, line); line.color = INK; fill.color = WHITE; c.drawCircle(w / 2, cy, 2.5f * dp, fill)
            if (u.charge > 0) { fill.color = INK; c.drawRoundRect(RectF(w / 2 - 80 * dp, cy - 54 * dp, w / 2 + 80 * dp, cy - 34 * dp), 10 * dp, 10 * dp, fill); fill.color = if (u.charge > .8f) RED else SUN; c.drawRoundRect(RectF(w / 2 - 76 * dp, cy - 50 * dp, w / 2 - 76 * dp + 152 * dp * u.charge, cy - 38 * dp), 6 * dp, 6 * dp, fill) }
        }
    }
    private fun prize(c: Canvas, u: Ui, w: Float) {
        if (u.prize) { big(c, "+${Save.COIN_PRIZE} coins!", w / 2, height * .3f + 46 * dp, 32f, SUN); big(c, "The next boss has +${Game.BOSS_GROWS} HP!", w / 2, height * .3f + 84 * dp, 26f) }
    }
    /** The weapon buttons, with the tip above them. */
    private fun guns(c: Canvas, u: Ui, x: Float, cols: Int, gw: Float, bh: Float, step: Float, top: Float) {
        var n = 0; val cx = x + (cols * (gw + 6 * dp) - 6 * dp) / 2
        for (g in Gun.entries) { val i = g.ordinal; if (g.price > 0 && !r.save.has(g)) continue; val gx = x + n % cols * (gw + 6 * dp); val gy = top + n / cols * step; n++; val left = u.ammo[i]
            button(c, gx, gy, gw, bh, if (g == Gun.MAGNET) (if (u.pull) "Magnet pull" else "Magnet push") else g.label, if (g == u.gun) SUN else PAPER, size = 14f, live = left > 0) { gl { r.withGame { pick(g) } } }
            if (left in 1..9) { fill.color = INK; c.drawCircle(gx + gw - 6 * dp, gy, 11 * dp, fill); text.color = WHITE; text.textSize = 13 * dp; c.drawText("$left", gx + gw - 6 * dp, gy + 5 * dp, text) } }
        val tip = if (!u.inside) u.gun.tip else if (u.gun == Gun.SHEEP || u.gun == Gun.MAGNET || u.gun == Gun.LASER || u.gun == Gun.PUNCH || u.gun.price in 10..20 && u.gun != Gun.TELEPORT) "Swipe to look, then tap Fire" else "Swipe to look. Hold Fire for more power"
        text.textSize = 14 * dp; val tw = text.measureText(tip) / 2 + 12 * dp; fill.color = INK; c.drawRoundRect(RectF(cx - tw, top - 40 * dp, cx + tw, top - 12 * dp), 12 * dp, 12 * dp, fill); text.color = WHITE; c.drawText(tip, cx, top - 21 * dp, text)
    }
    /** Held sideways: a thumb on each stick, weapons between them. */
    private fun wideBattle(c: Canvas, u: Ui, w: Float, h: Float) {
        tags(c, u)
        val p = 12 * dp + sidePad; val y = topPad + 10 * dp; val corner = p + 142 * dp
        bars(c, u, w, y, corner, (w - 2 * corner - 72 * dp) / 2)
        button(c, p, y, 132 * dp, 44 * dp, if (!u.inside) "Be the robot" else if (r.made) "See from above" else "See my room", SUN, size = 15f) { release(); gl { r.swapView() } }
        button(c, w - p - 64 * dp, y, 64 * dp, 44 * dp, "Menu", size = 14f) { gl { r.menu() } }
        button(c, w - p - 132 * dp, y, 62 * dp, 44 * dp, "Turn", size = 14f) { turnTo(Turn.TALL) }
        if (!u.inside && !r.made) button(c, p, y + 50 * dp, 92 * dp, 40 * dp, if (r.grass) "Hide grass" else "Show grass", size = 14f) { r.grass = !r.grass }
        middle(c, u, w)
        if (u.over) {
            prize(c, u, w); val bw = (w - 2 * p - 12 * dp) / 2
            button(c, p, h - 76 * dp, bw, 60 * dp, if (r.made) "Same land again" else "Play again here", SUN, size = 20f) { gl { r.startBattle() } }
            button(c, p + bw + 12 * dp, h - 76 * dp, bw, 60 * dp, if (r.made) "New random land" else "Find a new battlefield") { again() }
        } else if (u.sheep) button(c, w / 2 - 90 * dp, h - 90 * dp, 180 * dp, 68 * dp, "Boom now!", SUN, size = 24f) { gl { r.withGame { boomNow() } } }
        if (!u.mine) { release(); return }
        val x = p + 154 * dp; val room = w - 2 * x; val n = Gun.entries.count { it.price == 0 || r.save.has(it) }
        val cols = if (room > 420 * dp) 6 else 4; val rows = (n + cols - 1) / cols
        guns(c, u, x, cols, (room - 6 * dp * (cols - 1)) / cols, 33 * dp, 37 * dp, h - 4 * dp - rows * 37 * dp)
        stick(c, walk, p + STICK * dp, h - 82 * dp, 0x991d1a2b.toInt(), "Walk"); stick(c, aim, w - p - STICK * dp, h - 82 * dp, 0x99e8372c.toInt(), "Fire")
        button(c, w - p - (STICK + 34) * dp, h - 214 * dp, 68 * dp, 54 * dp, "Jump", SUN) { gl { r.withGame { jump(hypot(walk.x, walk.y) > .2f) } } }
    }
    private fun battle(c: Canvas, u: Ui, w: Float, h: Float) {
        tags(c, u)
        val y = topPad + 12 * dp; bars(c, u, w, y, 12 * dp, (w - 96 * dp) / 2)
        button(c, w - 84 * dp, y + 54 * dp, 72 * dp, 44 * dp, "Menu", size = 14f) { gl { r.menu() } }
        button(c, w - 84 * dp, y + 104 * dp, 72 * dp, 44 * dp, "Turn", size = 14f) { turnTo(Turn.WIDE) }
        button(c, w / 2 - 74 * dp, y + 54 * dp, 148 * dp, 44 * dp, if (!u.inside) "Be the robot" else if (r.made) "See from above" else "See my room", SUN, size = 15f) { release(); gl { r.swapView() } }
        if (!u.inside && !r.made) button(c, 12 * dp, y + 54 * dp, 86 * dp, 44 * dp, if (r.grass) "Hide grass" else "Show grass", size = 14f) { r.grass = !r.grass }
        middle(c, u, w)
        if (u.over) {
            prize(c, u, w)
            button(c, 28 * dp, h - 150 * dp, w - 56 * dp, 60 * dp, if (r.made) "Same land again" else "Play again here", SUN, size = 22f) { gl { r.startBattle() } }
            button(c, 28 * dp, h - 82 * dp, w - 56 * dp, 52 * dp, if (r.made) "New random land" else "Find a new battlefield") { again() }
        } else if (u.sheep) button(c, w / 2 - 90 * dp, h - 110 * dp, 180 * dp, 68 * dp, "Boom now!", SUN, size = 24f) { gl { r.withGame { boomNow() } } }
        if (!u.mine) { release(); return }
        val gw = (w - 42 * dp) / 4; val thirdRow = if (Gun.entries.any { it.price > 0 && r.save.has(it) }) 18 * dp else 0f // once you own shop powers; rows get slimmer too
        val bh = if (thirdRow > 0) 36 * dp else 44 * dp; val step = if (thirdRow > 0) 41 * dp else 50 * dp
        guns(c, u, 12 * dp, 4, gw, bh, step, h - 268 * dp - thirdRow)
        stick(c, walk, 86 * dp, h - 90 * dp, 0x991d1a2b.toInt(), "Walk"); stick(c, aim, w - 86 * dp, h - 90 * dp, 0x99e8372c.toInt(), "Fire")
        button(c, w / 2 - 34 * dp, h - 100 * dp, 68 * dp, 64 * dp, "Jump", SUN) { gl { r.withGame { jump(hypot(walk.x, walk.y) > .2f) } } }
    }
    private fun stick(c: Canvas, s: Stick, x: Float, y: Float, color: Int, label: String) {
        s.c[0] = x; s.c[1] = y; fill.color = color; c.drawCircle(x, y, STICK * dp, fill); line.color = WHITE; c.drawCircle(x, y, STICK * dp, line); line.color = INK
        fill.color = WHITE; val still = s === aim && r.inside; val kx = x + if (still) 0f else s.x * 44 * dp; val ky = y + if (still) 0f else s.y * 44 * dp; c.drawCircle(kx, ky, 31 * dp, fill); text.color = INK; text.textSize = 16 * dp; c.drawText(label, kx, ky + 6 * dp, text)
    }

    private var lookId = -1; private var lookX = 0f; private var lookY = 0f
    private fun look(x: Float, y: Float) { val a = (x - lookX) / minOf(width, height) * 3.2f; val b = (lookY - y) / minOf(width, height) * 2.4f; lookX = x; lookY = y; gl { r.turn(a, b) } }
    private fun release() { for (s in arrayOf(walk, aim)) { s.id = -1; s.x = 0f; s.y = 0f }; push() }
    private fun push() { r.walkX = walk.x; r.walkY = walk.y; r.aimX = aim.x; r.aimY = aim.y; r.aiming = aim.id >= 0 }
    private fun drag(s: Stick, x: Float, y: Float) { val m = if (s === aim) 95 * dp else 55 * dp; var a = (x - s.c[0]) / m; var b = (y - s.c[1]) / m; val l = hypot(a, b); if (l > 1) { a /= l; b /= l }; s.x = a; s.y = b }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex; val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i); val u = r.ui
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val b = buttons.lastOrNull { it.box.contains(x, y) }
                val s = if (u.stage == Stage.PLAY && u.mine) arrayOf(walk, aim).firstOrNull { it.id < 0 && hypot(x - it.c[0], y - it.c[1]) < STICK * dp } else null
                if (b != null) b.tap() else if (s != null) { s.id = id; drag(s, x, y); if (s === aim && r.inside) { lookId = id; lookX = x; lookY = y } }
                else if (u.stage == Stage.PLAY && (r.inside || r.made)) { if (lookId < 0) { lookId = id; lookX = x; lookY = y } } else if (u.stage == Stage.SCAN) gl { r.tapHill(x, y) }
            }
            MotionEvent.ACTION_MOVE -> for (k in 0 until e.pointerCount) { if (e.getPointerId(k) == lookId) look(e.getX(k), e.getY(k)); for (s in arrayOf(walk, aim)) if (s.id == e.getPointerId(k)) drag(s, e.getX(k), e.getY(k)) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> { if (id == lookId) lookId = -1; for (s in arrayOf(walk, aim)) if (s.id == id) { val ax = s.x; val ay = s.y; s.id = -1; s.x = 0f; s.y = 0f; if (s === aim) { if (r.inside) gl { r.letGo() } else gl { r.aim(ax, ay) } } } }
            MotionEvent.ACTION_CANCEL -> { lookId = -1; release() }
        }
        push(); invalidate(); return true
    }

    private companion object {
        const val STICK = 68f
        const val OPAQUE = 0xff000000.toInt(); const val INK = 0xff1d1a2b.toInt(); const val PAPER = 0xfffff8e6.toInt(); const val SAND = 0xffefe3c2.toInt()
        const val SUN = 0xffffc92b.toInt(); const val WHITE = 0xffffffff.toInt(); const val RED = 0xffe8372c.toInt(); const val BLUE = 0xff1976e8.toInt(); const val GREEN = 0xff5dbb46.toInt()
    }
}
