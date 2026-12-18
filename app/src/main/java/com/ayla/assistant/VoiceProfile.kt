package com.ayla.assistant

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

object VoiceProfile {
    private const val SAMPLE_RATE = 16000

    fun isEnrolled(ctx: Context): Boolean =
        (ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE)
            .getString("voice_profile", "") ?: "").isNotEmpty()

    fun clear(ctx: Context) {
        ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE).edit()
            .remove("voice_profile").apply()
    }

    // Record 3 samples and save averaged voice features. Background thread.
    fun enroll(ctx: Context, onProgress: (Int) -> Unit = {}): Boolean {
        var sum: DoubleArray? = null
        var count = 0
        repeat(3) { i ->
            onProgress(i + 1)
            Thread.sleep(500)
            val f = recordFeatures(2200)
            if (f != null) {
                if (sum == null) sum = DoubleArray(f.size)
                for (i in f.indices) sum!![i] += f[i]
                count++
            }
        }
        if (count == 0 || sum == null) return false
        val avg = DoubleArray(sum!!.size) { sum!![it] / count }
        ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE).edit()
            .putString("voice_profile", avg.joinToString(",")).apply()
        return true
    }

    // Record ~2 seconds and compare with saved profile. Call from background thread.
    fun verify(ctx: Context): Boolean {
        val saved = ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE)
            .getString("voice_profile", "") ?: ""
        if (saved.isEmpty()) return true
        val profile = saved.split(",").mapNotNull { it.toDoubleOrNull() }
        val f = recordFeatures(2600) ?: return false
        if (profile.size != f.size) return false
        var dist = 0.0
        for (i in profile.indices) {
            val d = profile[i] - f[i]
            dist += d * d
        }
        dist = sqrt(dist)
        ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE).edit()
            .putString("voice_last_dist", String.format("%.2f", dist)).apply()
        return dist < 1.9
    }

    private fun recordFeatures(durationMs: Int): DoubleArray? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, SAMPLE_RATE * 2)
            )
        } catch (e: Exception) { return null }
        val total = SAMPLE_RATE * durationMs / 1000
        val samples = ShortArray(total)
        var read = 0
        try {
            recorder.startRecording()
            while (read < total) {
                val n = recorder.read(samples, read, total - read)
                if (n <= 0) break
                read += n
            }
        } catch (e: Exception) {
            try { recorder.release() } catch (_: Exception) { }
            return null
        }
        try { recorder.stop() } catch (_: Exception) { }
        recorder.release()
        if (read < SAMPLE_RATE / 2) return null
        return features(samples.copyOf(read))
    }

    private fun features(s: ShortArray): DoubleArray {
        // Frame-based pitch (autocorrelation), energy, zero-crossing, brightness.
        val frame = 512
        var pitchSum = 0.0; var pitchSq = 0.0; var pitchCount = 0
        var energySum = 0.0; var zcrSum = 0.0; var brightSum = 0.0; var frames = 0
        var start = 0
        while (start + frame <= s.size) {
            var energy = 0.0; var zcr = 0; var bright = 0.0
            for (i in start until start + frame) {
                val v = s[i] / 32768.0
                energy += v * v
                if (i > start && (s[i] >= 0) != (s[i - 1] >= 0)) zcr++
                if (i > start) bright += abs(s[i] - s[i - 1]) / 32768.0
            }
            energy /= frame
            if (energy > 0.0005) {
                frames++
                energySum += ln(energy + 1e-9)
                zcrSum += zcr.toDouble() / frame
                brightSum += bright / frame
                // pitch 70-400 Hz
                var bestLag = -1; var bestCorr = 0.0
                val minLag = SAMPLE_RATE / 400; val maxLag = SAMPLE_RATE / 70
                for (lag in minLag..maxLag) {
                    var corr = 0.0
                    for (i in start until start + frame - lag) {
                        corr += (s[i] / 32768.0) * (s[i + lag] / 32768.0)
                    }
                    if (corr > bestCorr) { bestCorr = corr; bestLag = lag }
                }
                if (bestLag > 0 && bestCorr > energy * frame * 0.25) {
                    val pitch = ln(SAMPLE_RATE.toDouble() / bestLag)
                    pitchSum += pitch; pitchSq += pitch * pitch; pitchCount++
                }
            }
            start += frame
        }
        if (frames == 0) return doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0)
        val pitchMean = if (pitchCount > 0) pitchSum / pitchCount else 0.0
        val pitchStd = if (pitchCount > 0)
            sqrt(maxOf(0.0, pitchSq / pitchCount - pitchMean * pitchMean)) else 0.0
        return doubleArrayOf(
            pitchMean * 2.0,
            pitchStd * 2.0,
            (zcrSum / frames) * 8.0,
            (brightSum / frames) * 6.0,
            (energySum / frames) * 0.25
        )
    }
}
