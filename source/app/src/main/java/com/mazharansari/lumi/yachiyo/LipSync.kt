package com.mazharansari.lumi.yachiyo

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** One lip-sync frame: loudness 0..1 and A/I/U/E/O vowel weights (sum 1 while voiced). */
data class MouthFrame(val level: Float, val a: Float, val i: Float, val u: Float, val e: Float, val o: Float) {
    companion object {
        val SILENT = MouthFrame(0f, 0f, 0f, 0f, 0f, 0f)
    }
}

/**
 * Language-agnostic vowel estimation from PCM (Urdu, Hindi, English all share the same five mouth shapes):
 * FFT formant peak-picking (F1 in 200–1000 Hz, F2 with +6 dB/oct pre-emphasis), Bark-space distance to vowel
 * prototypes, and a fricative/silence branch. Ported from the yachiyo-claw model-v2 lip-sync.
 */
object LipSync {
    private val PROTOTYPES = arrayOf(
        floatArrayOf(820f, 1400f), // a
        floatArrayOf(320f, 2500f), // i
        floatArrayOf(360f, 950f), // u
        floatArrayOf(520f, 2100f), // e
        floatArrayOf(560f, 1000f), // o
    )

    fun toBark(f: Float): Float = (13.0 * kotlin.math.atan(0.00076 * f) + 3.5 * kotlin.math.atan((f / 7500.0) * (f / 7500.0))).toFloat()

    fun weightsFromFormants(f1: Float, f2: Float, sharpness: Float = 1.4f): FloatArray {
        val b1 = toBark(f1)
        val b2 = toBark(f2)
        val w = FloatArray(5)
        var sum = 0f
        for (k in 0 until 5) {
            val d1 = b1 - toBark(PROTOTYPES[k][0])
            val d2 = (b2 - toBark(PROTOTYPES[k][1])) * 0.6f
            w[k] = exp(-(d1 * d1 + d2 * d2) / (2 * sharpness * sharpness)).toFloat()
            sum += w[k]
        }
        if (sum > 0) for (k in 0 until 5) w[k] /= sum
        return w
    }

    fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t; val u = im[i]; im[i] = im[j]; im[j] = u }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val tr = re[b] * cr - im[b] * ci
                    val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** Analyzes [size] samples of [pcm] (floats -1..1) from [offset]. */
    fun analyze(pcm: FloatArray, offset: Int, size: Int, sampleRate: Int): MouthFrame {
        val n = 1024
        val re = FloatArray(n)
        val im = FloatArray(n)
        var energy = 0.0
        var zc = 0
        var prev = 0f
        val count = minOf(size, n, pcm.size - offset)
        if (count <= 16) return MouthFrame.SILENT
        for (k in 0 until count) {
            val s = pcm[offset + k]
            energy += s * s
            if ((s >= 0) != (prev >= 0)) zc++
            prev = s
            re[k] = s * (0.5f - 0.5f * cos(2 * PI * k / (count - 1)).toFloat())
        }
        val rms = sqrt(energy / count)
        val db = 20 * log10(rms + 1e-9)
        val level = ((db + 54) / 54).toFloat().coerceIn(0f, 1f)
        if (level < 0.08f) return MouthFrame.SILENT
        fft(re, im)
        val binHz = sampleRate.toFloat() / n
        val mag = FloatArray(n / 2) { sqrt(re[it] * re[it] + im[it] * im[it]) }
        fun peak(lo: Float, hi: Float, tilt: Boolean): Float {
            var best = -1f
            var at = lo
            val a = (lo / binHz).toInt().coerceAtLeast(1)
            val b = (hi / binHz).toInt().coerceAtMost(mag.size - 1)
            for (k in a..b) {
                val f = k * binHz
                val v = if (tilt) mag[k] * (f / 1000f) else mag[k]
                if (v > best) { best = v; at = f }
            }
            return at
        }
        val zcr = zc.toFloat() / count
        var hi = 0f
        var all = 0f
        for (k in 1 until mag.size) { val m2 = mag[k] * mag[k]; all += m2; if (k * binHz > 3500) hi += m2 }
        // Fricatives (s, sh, f) barely open the mouth and spread the lips.
        if (all > 0 && (hi / all > 0.55f || zcr > 0.35f)) return MouthFrame(level * 0.35f, 0.1f, 0.6f, 0f, 0.3f, 0f)
        val f1 = peak(200f, 1000f, false)
        val f2 = peak(maxOf(f1 + 250f, 700f), 3000f, true)
        val w = weightsFromFormants(f1, f2)
        return MouthFrame(level, w[0], w[1], w[2], w[3], w[4])
    }

    /** A 50 fps lip-sync track of 16-bit mono/stereo PCM. */
    fun track(samples: ShortArray, channels: Int, sampleRate: Int, fps: Int = 50): List<MouthFrame> {
        val mono = FloatArray(samples.size / channels) { idx ->
            var s = 0f
            for (c in 0 until channels) s += samples[idx * channels + c] / 32768f
            s / channels
        }
        val hop = sampleRate / fps
        val out = ArrayList<MouthFrame>(mono.size / hop + 1)
        var at = 0
        while (at < mono.size) {
            out.add(analyze(mono, at, minOf(1024, hop * 2), sampleRate))
            at += hop
        }
        return out
    }
}
