package app.lullo.core

import kotlin.math.*
import kotlin.random.Random

/**
 * Lullo's soothing sounds and chimes, generated sample by sample (index.html, `startSound`, `startSong`, `chime`): no recordings.
 * The platform pulls [render] from its audio thread. 100% volume is a gain of 0.7; that doesn't guarantee a safe level at the crib.
 */
class Synth(private val rate: Int = 48000) {
    companion object {
        private val TW = listOf(intArrayOf(72, 1, 72, 1, 79, 1, 79, 1, 81, 1, 81, 1, 79, 2), intArrayOf(77, 1, 77, 1, 76, 1, 76, 1, 74, 1, 74, 1, 72, 2), intArrayOf(79, 1, 79, 1, 77, 1, 77, 1, 76, 1, 76, 1, 74, 2))
        private val LU = listOf(intArrayOf(72, 1, 72, 1, 72, 1, 74, 1, 76, 2, 74, 2, 72, 1, 76, 1, 74, 1, 74, 1, 72, 4), intArrayOf(74, 1, 74, 1, 74, 1, 74, 1, 69, 2, 69, 2, 74, 1, 72, 1, 71, 1, 69, 1, 67, 4))
        private fun notes(vararg p: IntArray) = p.flatMap { a -> (a.indices step 2).map { a[it] to a[it + 1].toDouble() } }
        private val JQ = listOf(72 to 1.0, 74 to 1.0, 76 to 1.0, 72 to 1.0); private val JQ2 = listOf(76 to 1.0, 77 to 1.0, 79 to 2.0); private val JQ3 = listOf(79 to .5, 81 to .5, 79 to .5, 77 to .5, 76 to 1.0, 72 to 1.0); private val JQ4 = listOf(72 to 1.0, 67 to 1.0, 72 to 2.0)
        val SONGS: Map<String, List<Pair<Int, Double>>> = mapOf("twinkle" to notes(TW[0], TW[1], TW[2], TW[2], TW[0], TW[1]), "jacques" to JQ + JQ + JQ2 + JQ2 + JQ3 + JQ3 + JQ4 + JQ4, "lune" to notes(LU[0], LU[0], LU[1], LU[0]))
        val CHIMES = mapOf(Alarm.LOST to listOf(79 to 0.0, 74 to .25, 67 to .5), Alarm.MOVE to listOf(72 to 0.0, 79 to .3), Alarm.JOIN to listOf(72 to 0.0, 79 to .3), Alarm.CRY to listOf(76 to 0.0, 83 to .2, 76 to .6, 83 to .8))
        fun drift(r: Random = Random.Default): List<Pair<Int, Double>> { val s = intArrayOf(60, 62, 64, 67, 69, 72, 74, 76, 79); var i = 4; return List(40) { i = (i + intArrayOf(-2, -1, -1, 1, 1, 2)[r.nextInt(6)]).coerceIn(0, 8); s[i] to if (r.nextDouble() < .3) 2.0 else 1.0 } + (60 to 4.0) }
    }
    private class Note(m: Int, val at: Double, val dur: Double, val vol: Double) { val f = 440 * 2.0.pow((m - 69) / 12.0) }
    /** One playing sound with its own fade. */
    private inner class Voice(val k: String, fadeIn: Double) {
        var gain = 0.0; var target = 1.0; var tau = fadeIn; var t = 0.0
        private val r = Random.Default; private var l = 0.0; private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0
        private val fl: Biquad? = when (k) { "white" -> Biquad(0, 9000.0, 1.0); "rain" -> Biquad(1, 380.0, 1.0); "brown" -> Biquad(0, 480.0, 1.0); "ocean" -> Biquad(0, 900.0, 1.0); "shush" -> Biquad(2, 2300.0, .7); else -> null }
        private var song: List<Note> = emptyList(); private var songEnd = 0.0
        private fun compose() { val beat = 60.0 / 64; var at = t + .1; val l = ArrayList<Note>(); for ((m, d) in SONGS[k] ?: drift()) { l.add(Note(m, at, d * beat, .3)); at += d * beat }; song = l; songEnd = at + 1.2 }
        fun next(): Double {
            gain += (target - gain) * (1 - exp(-1 / (tau * rate)))
            val w = r.nextDouble() * 2 - 1
            val s = when (k) {
                "white", "shush" -> fl!!.run(w * .5) * if (k == "white") .35 else .5 + .42 * sin(2 * PI * .8 * t)
                "rain" -> { b0 = .99765 * b0 + w * .099; b1 = .963 * b1 + w * .2965; b2 = .57 * b2 + w * 1.0526; fl!!.run((b0 + b1 + b2 + w * .1848) * .16) * .55 }
                "brown", "ocean" -> { l = (l + .02 * w) / 1.02; fl!!.run(l * 3.5) * if (k == "brown") .9 else .55 + .45 * sin(2 * PI * .1 * t) }
                "heart" -> { val b = t % .857; thump(b, .8) + thump(b - .28, .5) }
                else -> { if (t >= songEnd) compose(); melody(song, t) }
            }
            t += 1.0 / rate; return s * gain
        }
        private fun thump(x: Double, v: Double) = if (x < 0 || x > .3) 0.0 else sin(2 * PI * 58 * x) * if (x < .02) v * x / .02 else v * (.001 / v).pow(min(1.0, (x - .02) / .2))
    }
    private fun melody(l: List<Note>, t: Double): Double {
        var s = 0.0
        for (n in l) { val x = t - n.at; if (x < 0) break; if (x > 2.6) continue
            val end = min(2.6, n.dur * 1.9); val g = if (x < .012) n.vol * x / .012 else if (x < end) n.vol * (.001 / n.vol).pow((x - .012) / (end - .012)) else 0.0
            if (g > 0) s += g * (sin(2 * PI * n.f * x) + .22 * sin(4 * PI * n.f * x) + .06 * sin(2 * PI * 3.01 * n.f * x)) }
        return s
    }
    private inner class Biquad(type: Int, f: Double, q: Double) {
        private val b = DoubleArray(3); private val a = DoubleArray(2); private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        init { val w = 2 * PI * f / rate; val c = cos(w); val al = sin(w) / (2 * if (type == 2) q else 10.0.pow(q / 20)); val a0 = 1 + al
            when (type) { 0 -> { b[0] = (1 - c) / 2; b[1] = 1 - c; b[2] = b[0] }; 1 -> { b[0] = (1 + c) / 2; b[1] = -(1 + c); b[2] = b[0] }; else -> { b[0] = al; b[1] = 0.0; b[2] = -al } }
            for (i in 0..2) b[i] /= a0; a[0] = -2 * c / a0; a[1] = (1 - al) / a0 }
        fun run(x: Double): Double { val y = b[0] * x + b[1] * x1 + b[2] * x2 - a[0] * y1 - a[1] * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; return y }
    }

    // changed from the main thread, read from the audio thread: a list swapped as a whole, never edited in place
    @kotlin.concurrent.Volatile private var voices: List<Voice> = emptyList()
    @kotlin.concurrent.Volatile private var chime: Pair<List<Note>, DoubleArray>? = null
    @kotlin.concurrent.Volatile private var volume = .28
    val silent get() = voices.isEmpty() && chime == null
    fun volume(percent: Int) { volume = percent.coerceIn(0, 100) / 100.0 * .7 }
    fun play(k: String, slow: Boolean) { val v = Voice(k, if (slow) 1.5 else .3); voices = voices.onEach { it.target = 0.0; it.tau = .05 } + v }
    fun stop(fast: Boolean = false) { voices.forEach { it.target = 0.0; it.tau = if (fast) .05 else .8 } }
    fun chime(a: Alarm) { chime = CHIMES.getValue(a).map { (m, at) -> Note(m, at + .03, .6, if (a == Alarm.MOVE || a == Alarm.JOIN) .25 else .45) } to doubleArrayOf(0.0) }

    /** Fills [out] with mono samples, -1..1. */
    fun render(out: FloatArray, n: Int = out.size) {
        val vs = voices; val c = chime
        for (i in 0 until n) {
            var s = 0.0; for (v in vs) s += v.next() * volume
            if (c != null) { s += melody(c.first, c.second[0]); c.second[0] += 1.0 / rate }
            out[i] = s.coerceIn(-1.0, 1.0).toFloat()
        }
        if (vs.any { it.target == 0.0 && it.gain < .0005 }) voices = voices.filterNot { it.target == 0.0 && it.gain < .0005 }
        if (c != null && c.second[0] > 3.6 && chime === c) chime = null
    }
}
