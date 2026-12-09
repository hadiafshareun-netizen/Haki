package com.airhockey.game

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

class Sfx(ctx: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
    private val hitId: Int
    private val wallId: Int
    private val goalId: Int

    @Suppress("DEPRECATION")
    private val vib: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    } catch (ignored: Exception) { null }

    init {
        hitId = load(ctx, "hit", listOf(Triple(950f, 320f, 75)), 0.9f)
        wallId = load(ctx, "wall", listOf(Triple(480f, 260f, 60)), 0.55f)
        goalId = load(ctx, "goal", listOf(Triple(523f, 523f, 110), Triple(659f, 659f, 110), Triple(784f, 784f, 240)), 0.8f)
    }

    private fun load(ctx: Context, name: String, segs: List<Triple<Float, Float, Int>>, vol: Float): Int {
        val f = File(ctx.cacheDir, "sfx_$name.wav")
        if (!f.exists()) f.writeBytes(wav(segs, vol))
        return pool.load(f.absolutePath, 1)
    }

    private fun wav(segs: List<Triple<Float, Float, Int>>, vol: Float): ByteArray {
        val rate = 22050
        val pcm = ArrayList<Short>()
        var ph = 0.0
        for ((f0, f1, ms) in segs) {
            val n = rate * ms / 1000
            for (i in 0 until n) {
                val t = i.toFloat() / n
                val f = f0 + (f1 - f0) * t
                ph += 2 * PI * f / rate
                val env = (1f - t).pow(1.5f) * min(1f, i / 60f)
                pcm.add((sin(ph) * env * vol * 32767).toInt().toShort())
            }
        }
        val dataLen = pcm.size * 2
        val b = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt(36 + dataLen); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
        b.putInt(rate); b.putInt(rate * 2); b.putShort(2); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(dataLen)
        for (s in pcm) b.putShort(s)
        return b.array()
    }

    @Volatile var soundOn = true
    @Volatile var vibeOn = true

    fun hit() { if (soundOn) pool.play(hitId, 1f, 1f, 1, 0, 1f) }
    fun wall() { if (soundOn) pool.play(wallId, 0.8f, 0.8f, 1, 0, 1f) }
    fun goal() { if (soundOn) pool.play(goalId, 1f, 1f, 1, 0, 1f) }

    fun vibrate(pattern: LongArray) {
        if (!vibeOn) return
        try {
            val v = vib ?: return
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            else @Suppress("DEPRECATION") v.vibrate(pattern, -1)
        } catch (ignored: Exception) {}
    }

    fun release() { try { pool.release() } catch (ignored: Exception) {} }
}
