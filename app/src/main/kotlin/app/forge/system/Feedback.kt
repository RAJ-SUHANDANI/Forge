package app.forge.system

import android.content.Context
import android.media.*
import android.os.*
import java.util.concurrent.Executors
import kotlin.math.*

/** Voice, sound and vibration. Every part is optional and may be missing on a phone without breaking a workout. */
class Feedback(context: Context, voiceOn: Boolean, private val soundOn: Boolean, private val hapticsOn: Boolean) {
    private val audio = Executors.newSingleThreadExecutor()
    private var coach = if (voiceOn) CoachVoice(context.applicationContext) else null
    private var lastTip = 0L

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)

    fun say(line: String) = say(listOf(line))
    /** The newest line always wins, so the count never lags behind you. */
    fun say(lines: List<String>) { coach?.say(lines) }

    /** Corrections, at most one every few seconds so it never nags. */
    fun tip(line: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTip < 2500) return
        lastTip = now; say(line)
    }

    /** Each rep climbs a happy scale, and the last rep of a set lands on the top note. */
    fun rep(number: Int, target: Int, perfect: Boolean) {
        val top = SCALE.size - 1
        val step = if (target > 1) ((number - 1).toFloat() / (target - 1) * top).roundToInt().coerceIn(0, top) else (number - 1) % SCALE.size
        val f = 392.0 * 2.0.pow(SCALE[step] / 12.0)
        play(if (perfect) listOf(f to 70, f * 1.5 to 110) else listOf(f to 90))
        buzz(if (perfect) 45 else 25, if (perfect) 255 else 150)
    }
    fun miss() { play(listOf(180.0 to 130)); buzz(60, 90) }
    fun tick() = play(listOf(660.0 to 60))
    fun go() { play(listOf(523.0 to 80, 784.0 to 160)); buzz(60, 200) }
    fun setDone() { play(listOf(523.0 to 80, 659.0 to 80, 784.0 to 80, 1046.0 to 220)); buzz(120, 255) }
    fun reveal(rarity: Int) {
        val n = listOf(523.0, 659.0, 784.0, 1046.0, 1318.0, 1568.0).take(3 + rarity)
        play(n.map { it to 90 } + (n.last() to 260)); buzz(80L + 60 * rarity, 255)
    }

    private fun buzz(ms: Long, strength: Int) {
        if (!hapticsOn) return
        runCatching { vibrator?.takeIf { it.hasVibrator() }?.vibrate(VibrationEffect.createOneShot(ms, strength)) }
    }

    private fun play(notes: List<Pair<Double, Int>>) {
        if (!soundOn || audio.isShutdown) return
        audio.execute {
            runCatching {
                val pcm = notes.flatMap { (f, ms) -> tone(f, ms).asList() }.toShortArray()
                val track = AudioTrack.Builder().setAudioAttributes(attributes)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                try { track.write(pcm, 0, pcm.size); track.play(); Thread.sleep(pcm.size * 1000L / RATE + 40) } finally { track.release() }
            }
        }
    }

    private fun tone(freq: Double, ms: Int): ShortArray {
        val n = RATE * ms / 1000
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val fade = min(1.0, i / 120.0) * (1 - i.toDouble() / n).pow(0.7)
            ((sin(2 * PI * freq * t) + .3 * sin(4 * PI * freq * t)) / 1.3 * fade * 0.55 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** Lets the last line finish. */
    fun close() { coach?.close(); coach = null; audio.shutdown() }

    private companion object { const val RATE = 22050; val SCALE = listOf(0, 2, 4, 7, 9, 12, 14, 16, 19, 21, 24) }
}
