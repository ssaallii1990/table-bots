package com.tablebots.core

/** What the player keeps between battles: coins, bosses beaten, powers bought and extra uses. */
class Save {
    @Volatile var coins = 0; @Volatile var wins = 0
    private val extra = IntArray(Gun.entries.size); private val owned = BooleanArray(Gun.entries.size)

    /** Each beaten boss gives the team this much more health, for good. */
    val bonusHp get() = wins * HP_PRIZE
    fun has(g: Gun) = g.price == 0 || owned[g.ordinal]
    fun extra(g: Gun) = extra[g.ordinal]
    fun uses(g: Gun) = if (has(g)) g.ammo + extra[g.ordinal] else 0
    fun loadout() = IntArray(Gun.entries.size) { uses(Gun.entries[it]) }
    fun beatBoss() { coins += COIN_PRIZE; wins++ }

    fun buy(g: Gun): Boolean { if (has(g) || coins < g.price) return false; coins -= g.price; owned[g.ordinal] = true; return true }
    fun canGrow(g: Gun) = has(g) && g.ammo < 99 && extra[g.ordinal] < MAX_EXTRA
    fun growPrice(g: Gun) = 5 * (extra[g.ordinal] + 1)
    fun grow(g: Gun): Boolean { val p = growPrice(g); if (!canGrow(g) || coins < p) return false; coins -= p; extra[g.ordinal]++; return true }

    /** Saved by name, so adding weapons later never mixes up old saves. */
    fun text() = "$coins;$wins;" + Gun.entries.filter { extra(it) > 0 }.joinToString(",") { "${it.name}=${extra(it)}" } + ";" + Gun.entries.filter { owned[it.ordinal] }.joinToString(",") { it.name }

    companion object {
        const val HP_PRIZE = 500; const val COIN_PRIZE = 10; const val MAX_EXTRA = 5
        fun read(s: String?) = Save().apply {
            val p = (s ?: "").split(';'); if (p.size < 4) return@apply
            coins = p[0].toIntOrNull()?.coerceAtLeast(0) ?: 0; wins = p[1].toIntOrNull()?.coerceAtLeast(0) ?: 0
            for (e in p[2].split(',')) { val g = Gun.entries.find { it.name == e.substringBefore('=') } ?: continue; extra[g.ordinal] = (e.substringAfter('=').toIntOrNull() ?: 0).coerceIn(0, MAX_EXTRA) }
            for (e in p[3].split(',')) Gun.entries.find { it.name == e }?.let { owned[it.ordinal] = true }
        }
    }
}
