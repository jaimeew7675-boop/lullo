package app.lullo.core

import kotlinx.serialization.json.*
import kotlin.math.*

/**
 * Sound analysis (index.html, `saFrame`, `saSum`, `saClassify`): experimental, off by default. It only names what the microphone
 * hears; the cry detector and every alert work the same without it. Tested on synthetic sounds only, with the web app's frozen weights.
 */
class SoundAnalysis(private val rate: Int) {
    class Frame(val v: Double, val active: Boolean, val f0: Double, val r: Double, val flat: Double, val nov: Double)
    class Result(val label: String, val conf: Int, val similar: Boolean, val vec: List<Double>?, val cry: Int)
    class Feedback(val id: String, val f: List<Double>, val y: Int)
    companion object {
        private val BAND = DoubleArray(25) { 100 * 80.0.pow(it / 24.0) }
        private fun sig(x: Double) = 1 / (1 + exp(-x))
        private fun mean(l: List<Double>) = if (l.isEmpty()) 0.0 else l.sum() / l.size
        fun classify(fr: List<Frame>, fb: List<Feedback>, playing: Boolean): Result {
            val a = fr.filter { it.active }; if (a.isEmpty() || a.size < fr.size * .25) return Result("quiet", 0, false, null, 0)
            val v = a.filter { it.r >= .5 && it.f0 > 0 }; val nv = max(1, v.size).toDouble(); val fs = v.map { it.f0 }.sorted(); val f0m = if (fs.isEmpty()) 0.0 else fs[fs.size / 2]
            var pp = 0; var ps = 0
            for (i in 1 until fr.size) { val x = fr[i - 1]; val y = fr[i]; if (x.active && y.active && x.f0 > 0 && y.f0 > 0 && x.r >= .5 && y.r >= .5) { pp++; if (abs(y.f0 - x.f0) / x.f0 < .007) ps++ } }
            val runs = ArrayList<Double>(); var k = 0; for (f in fr) if (f.active && f.r >= .5 && f.f0 > 0) k++ else if (k > 0) { runs.add(k.toDouble()); k = 0 }; if (k > 0) runs.add(k.toDouble())
            val vf = v.size / a.size.toDouble(); val hi = v.count { it.f0 in 290.0..1000.0 } / nv; val lo = v.count { it.f0 >= 70 && it.f0 < 290 } / nv
            val pf = if (pp >= 3) ps / pp.toDouble() else 0.0; val seg = mean(runs); val fl = mean(a.map { it.flat }); val nov = mean(a.map { it.nov }); val md = sqrt(max(0.0, mean(a.map { it.v * it.v }) - mean(a.map { it.v }).pow(2))); val sg = min(seg, 10.0)
            val music = sig(12 * (pf - .45) + 2 * (vf - .4) - 4 * (fl - .35))
            val talk = sig(10 * (lo - .4) + 3 * (vf - .25) - 1.2 * (sg - 4) / 3 - 5 * (fl - .4) + 10 * (md - .05))
            val noise = sig(8 * (fl - .2) - 8 * (vf - .15) - 10 * (md - .08))
            var cry = sig(8 * (hi - lo - .2) + 4 * (vf - .35) + 1.2 * (sg - 3) / 3 - 6 * (fl - .35) + 3 * (nov - .25)) * (1 - .8 * music)
            val x = listOf(hi, vf, min(seg, 20.0) / 10, fl, min(f0m, 1000.0) / 1000); var sm = false
            if (fb.isNotEmpty()) {
                fun cen(y: Int) = fb.filter { it.y == y }.let { l -> if (l.size >= 2) x.indices.map { i -> mean(l.map { it.f[i] }) } else null }
                fun d(c: List<Double>) = sqrt(c.indices.sumOf { (c[it] - x[it]).pow(2) })
                val neg = cen(0); val pos = cen(1) ?: listOf(.9, .7, .8, .25, .45)
                if (neg != null && d(neg) < .35 && d(neg) < d(pos)) { cry = max(0.0, cry - .2); sm = true }
            }
            if (playing) cry *= .9
            val best = listOf("cry" to cry, "talk" to talk, "noise" to noise, "music" to music).maxByOrNull { it.second }!!; val ok = best.second >= .5
            return Result(if (ok) best.first else "other", round((if (ok) best.second else 1 - best.second) * 100).toInt(), sm, x, round(cry * 100).toInt())
        }
    }
    var room: List<Double>? = null
    private val bf = DoubleArray(24) { -200.0 }; private val db = DoubleArray(24); private var lastPitch: Pair<Double, Double>? = null
    private val dec = DoubleArray(1024); private val ac = DoubleArray(400)
    private var learn: DoubleArray? = null; private var learnN = 0; private var learnActive = 0
    fun startLearning() { learn = DoubleArray(24); learnN = 0; learnActive = 0 }
    /** Ends learning: true if the room was quiet enough to learn. */
    fun finishLearning(): Boolean { val l = learn ?: return false; learn = null; if (learnN < 150 || learnActive > learnN * .3) return false; room = l.map { round(it / learnN * 10) / 10 }; return true }

    fun frame(d: Detector, v: Double, skipPitch: Boolean): Frame {
        val p = if (skipPitch) lastPitch ?: pitch(d.samples) else pitch(d.samples); lastPitch = p; val (fl, nov) = spectrum(d.bins); val act = v > d.floor + .06
        learn?.let { l -> learnN++; if (act) learnActive++; for (b in 0 until 24) l[b] += db[b] }
        return Frame(v, act, p.first, p.second, fl, nov)
    }
    private fun pitch(td: FloatArray): Pair<Double, Double> {
        val n = 512; var pv = 0.0; for (i in 0 until 1024) { val s = (td[2 * i] + td[2 * i + 1]) / 2.0; dec[i] = s - .95 * pv; pv = s }
        val r2 = rate / 2.0; val lo = max(2, floor(r2 / 1000).toInt()); val hi = minOf(ceil(r2 / 70).toInt(), 1023 - n, 399)
        var e0 = 0.0; for (i in 0 until n) e0 += dec[i] * dec[i]; if (e0 < 1e-7) return 0.0 to 0.0
        var et = 0.0; for (i in lo until lo + n) et += dec[i] * dec[i]; var best = 0.0
        for (k in lo..hi) { var s = 0.0; for (i in 0 until n) s += dec[i] * dec[i + k]; val r = if (et > 1e-9) s / sqrt(e0 * et) else 0.0; ac[k] = r; if (r > best) best = r; et += dec[k + n] * dec[k + n] - dec[k] * dec[k] }
        if (best < .3) return 0.0 to best
        var mn = 1.0; for (k in lo + 1 until hi) { mn = min(mn, ac[k]); if (ac[k] >= .9 * best && ac[k] >= ac[k - 1] && ac[k] >= ac[k + 1]) return if (ac[k] - mn >= .25) r2 / k to best else 0.0 to best * .5 }
        return 0.0 to best
    }
    private fun spectrum(fd: DoubleArray): Pair<Double, Double> {
        val hz = rate / 2.0 / fd.size; val p = DoubleArray(24); var gl = 0.0; var ar = 0.0; var nb = 0
        for (i in 1 until fd.size) { val f = i * hz; if (f < 100 || f >= 8000) continue; var b = 0; while (b < 23 && f >= BAND[b + 1]) b++
            val pw = 10.0.pow((-100 + fd[i] * 70 / 255) / 10); p[b] += pw; if (f in 150.0..6000.0) { gl += ln(pw); ar += pw; nb++ } }
        val fl = if (nb > 0 && ar > 0) exp(gl / nb) / (ar / nb) else 1.0; var nov = 0.0; var nn = 0
        for (b in 0 until 24) { db[b] = 10 * log10(p[b] + 1e-13); if (bf[b] < -150) bf[b] = db[b] else bf[b] += (db[b] - bf[b]) * if (db[b] < bf[b]) .2 else .003
            if (BAND[b] >= 250 && BAND[b + 1] <= 4100) { val ref = room?.let { max(it[b], bf[b] - 3) } ?: bf[b]; nov += max(0.0, db[b] - ref - 6); nn++ } }
        return fl to (nov / nn / 20).coerceIn(0.0, 1.0)
    }
}
