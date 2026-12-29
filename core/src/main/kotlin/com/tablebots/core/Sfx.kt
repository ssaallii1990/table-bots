package com.tablebots.core

import kotlin.math.*
import kotlin.random.Random

/** Every sound is made from maths, so the app carries no sound files. 22050 Hz mono. */
object Sfx {
    const val RATE = 22050
    fun make(s: Snd): ShortArray {
        if (s == Snd.BOOM) { val r = Random(1); val n = RATE * 8 / 10; var low = 0f
            return ShortArray(n) { val k = it / n.toFloat(); low += (r.nextFloat() * 2 - 1 - low) * (.35f * (1 - k).pow(3) + .015f); (low * (1 - k).pow(2) * 60000).coerceIn(-32000f, 32000f).toInt().toShort() } }
        val (a, b, len) = when (s) { Snd.FIRE -> Triple(300f, 900f, .2f); Snd.JUMP -> Triple(250f, 520f, .15f); Snd.ZAP -> Triple(120f, 1100f, .7f); Snd.FALL -> Triple(700f, 90f, .8f); Snd.BAA -> Triple(330f, 260f, .45f); else -> Triple(520f, 1040f, .6f) }
        val n = (RATE * len).toInt(); var ph = 0f
        return ShortArray(n) { val k = it / n.toFloat(); val wob = if (s == Snd.BAA) 1 + .06f * sin(k * 60) else 1f; ph += a * (b / a).pow(k) * wob / RATE; ph -= floor(ph)
            ((if (s == Snd.JUMP || s == Snd.WIN) (if (ph < .5f) 1f else -1f) else 2 * ph - 1) * (1 - k) * 7000).toInt().toShort() }
    }
}
