package app.lullo.core

import kotlin.math.*

/**
 * The cry detector (index.html, `levelOf`, `ratioOf`, `floorStep`, `thrOf`, `detStep`): the same numbers the web nursery uses,
 * including the browser analyser's window, smoothing and byte scale, so both nurseries decide alike. tests: DetectorTest.
 */
class Detector(private val sampleRate: Int, var state: String = "quiet") {
    companion object {
        const val N = 2048
        private val window = DoubleArray(N) { i -> val x = 2 * PI * i / N; .42 - .5 * cos(x) + .08 * cos(2 * x) }
        fun level(x: FloatArray): Double { var s = 0.0; for (v in x) s += v * v; return ((20 * log10(sqrt(s / x.size) + 1e-9) + 60) / 50).coerceIn(0.0, 1.0) }
        fun thresholds(floor: Double, sens: Int, playing: Boolean): Pair<Double, Double> { val b = .6 - sens / 100.0 * .35; return (floor + b + if (playing) .08 else 0.0).coerceIn(0.0, .98) to (floor + b * .45 + if (playing) .06 else 0.0).coerceIn(0.0, .95) }
    }
    private val ring = FloatArray(N); private var pos = 0
    /** The last reading's samples and byte-scaled spectrum, for the sound analysis. */
    var samples = FloatArray(N); private set
    val bins = DoubleArray(N / 2)
    private val smooth = DoubleArray(N / 2); private val re = DoubleArray(N); private val im = DoubleArray(N)
    private val lv = ArrayDeque<Double>(); private val vr = ArrayDeque<Double>()
    var floor = .15; private set
    var low = 0; private set
    private var hi = 0; private var mid = 0

    /** Microphone samples, -1..1, mono. */
    fun push(x: FloatArray, n: Int = x.size) { for (i in 0 until n) { ring[pos] = x[i]; pos = (pos + 1) % N } }

    /** Ten times a second: the current level (0..1). */
    fun read(): Double {
        val x = FloatArray(N) { ring[(pos + it) % N] }; samples = x; val v = level(x)
        for (i in 0 until N) { re[i] = x[i] * window[i]; im[i] = 0.0 }
        fft(re, im)
        var tot = 0.0; var band = 0.0; val hz = sampleRate / 2.0 / (N / 2)
        for (i in 0 until N / 2) {
            smooth[i] = .8 * smooth[i] + .2 * sqrt(re[i] * re[i] + im[i] * im[i]) / N
            if (i == 0) continue
            val b = floor(255.0 / 70 * (20 * log10(smooth[i] + 1e-300) + 100)).coerceIn(0.0, 255.0); bins[i] = b; val e = b * b; tot += e; if (i * hz in 250.0..4000.0) band += e
        }
        lv.addLast(v); vr.addLast(if (tot > 0) band / tot else 0.0); if (lv.size > 10) { lv.removeFirst(); vr.removeFirst() }
        if (v < floor) floor += (v - floor) * .05 else if (v < floor + .1) floor += (v - floor) * .004
        floor = floor.coerceIn(.02, .6); return v
    }

    /** Once a second: the new state, or "" for no change. The caller skips this while a parent talks or the microphone is off. */
    fun decide(sens: Int, playing: Boolean): String {
        val (cry, stir) = thresholds(floor, sens, playing); val avg = lv.average(); val ratio = vr.average()
        if (avg > cry && ratio > .45) { hi++; mid++; low = 0 } else if (avg > stir) { mid++; hi = 0; low = 0 } else { low++; hi = 0; mid = 0 }
        return when { hi >= 3 -> "cry"; state == "cry" && hi == 0 && mid >= 10 -> "fuss"; mid >= 3 && state == "quiet" -> "fuss"; low >= 20 && state != "quiet" -> "quiet"; else -> "" }
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size; var j = 0
        for (i in 1 until n) { var b = n shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j or b; if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t; val u = im[i]; im[i] = im[j]; im[j] = u } }
        var len = 2
        while (len <= n) {
            val a = -2 * PI / len; val h = len / 2
            for (k in 0 until h) { val c = cos(a * k); val s = sin(a * k); var i = k; while (i < n) { val o = i + h; val x = re[o] * c - im[o] * s; val y = re[o] * s + im[o] * c; re[o] = re[i] - x; im[o] = im[i] - y; re[i] += x; im[i] += y; i += len } }
            len = len shl 1
        }
    }
}

/** Movement and a possibly covered camera, from 48×27 brightness pictures twice a second (`mvTick`, `obCheck`). Not a breathing monitor. */
class Motion {
    companion object { const val W = 48; const val H = 27 }
    private var prev: DoubleArray? = null; private var hits = 0; private var last = 0L; private var on = false
    private var since = 0L; private var cand = ""; private var ok = 0L
    /** Set after a camera switch or night-light change, whose brightness jump isn't movement. */
    var muteUntil = 0L
    var covered = ""; private set
    /** Feeds one picture (0..255 per pixel); true when movement starts. */
    fun frame(g: ByteArray, t: Long): Boolean {
        val n = W * H; if (g.size != n) return false
        val x = DoubleArray(n) { (g[it].toInt() and 255).toDouble() }; val m = x.average(); val d = DoubleArray(n) { x[it] - m }
        cover(x, d, m, t); val p = prev; prev = d
        if (p == null || t < muteUntil) return false
        var k = 0; for (i in 0 until n) if (abs(d[i] - p[i]) > 22) k++
        if (k > n * .025) { if (++hits >= 2) { last = t; if (!on) { on = true; return true } } } else { hits = 0; if (on && t - last > 30000) on = false }
        return false
    }
    private fun cover(x: DoubleArray, d: DoubleArray, m: Double, t: Long) {
        if (t < muteUntil) { since = 0; return }
        var e = 0.0; for (i in x.indices) { if (i % W < W - 1) e += abs(x[i] - x[i + 1]); if (i + W < x.size) e += abs(x[i] - x[i + W]) }
        val sd = sqrt(d.sumOf { it * it } / d.size); val edge = e / x.size / 2
        val k = if (m < 12 && sd < 9) "dark" else if (sd < 6 && edge < 2.2) "flat" else ""
        if (k.isNotEmpty()) { ok = 0; if (since == 0L || cand != k) { since = t; cand = k }; if (covered.isEmpty() && t - since >= if (k == "dark") 30000 else 10000) covered = k }
        else { since = 0; if (covered.isNotEmpty()) { if (ok == 0L) ok = t else if (t - ok >= 3000) covered = "" } }
    }
    fun cameraGone() { covered = ""; since = 0; prev = null; hits = 0; on = false }
}
