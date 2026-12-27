package app.forge.system

import android.content.Context
import android.media.*
import android.util.Log
import android.util.LruCache
import forge.engine.Coaches
import forge.engine.Voice
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Plays the coach's recordings, joined without gaps. Your music gets quieter while the coach speaks. */
class CoachVoice(private val context: Context) {
    /** Looked up for every line, so a new choice counts at once. */
    private val who get() = chosen(context).folder
    private val thread = Executors.newSingleThreadExecutor()
    private val turn = AtomicInteger()
    private val lastVersion = HashMap<String, Int>()
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val manager = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()

    init { thread.execute { listOf("go", "two_more", "last_one", "half", "n1", "n2", "n3").forEach { k -> Voice.lines[k]?.versions?.indices?.forEach { load(Voice.file(k, it)) } } } }

    fun say(keys: List<String>) {
        if (thread.isShutdown || keys.isEmpty()) return
        val mine = turn.incrementAndGet()
        thread.execute { if (mine == turn.get()) runCatching { play(keys, mine) }.onFailure { Log.w("Forge", "The coach could not speak", it) } }
    }

    private fun play(keys: List<String>, mine: Int) {
        val clips = keys.mapNotNull { k -> Voice.lines[k]?.let { l -> load(Voice.file(k, pick(k, l.versions.size))) } }
        if (clips.isEmpty() || mine != turn.get()) return
        val gap = ShortArray(RATE / 9)
        val track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5)).build()
        manager.requestAudioFocus(focus)
        try {
            track.play(); var written = 0
            clips.forEachIndexed { i, c -> for (part in if (i > 0) listOf(gap, c) else listOf(c)) { var at = 0
                while (at < part.size) { if (mine != turn.get()) { track.pause(); track.flush(); return }; val n = track.write(part, at, minOf(RATE / 25, part.size - at)); if (n <= 0) return; at += n; written += n } } }
            track.stop()
            // Waits for the end of the sentence, unless something newer has to be said.
            val until = System.nanoTime() + 600_000_000L
            while (mine == turn.get() && track.playbackHeadPosition < written && System.nanoTime() < until) Thread.sleep(15)
        } finally { track.release(); manager.abandonAudioFocusRequest(focus) }
    }

    private fun pick(key: String, versions: Int): Int { if (versions == 1) return 0; val n = generateSequence { Random.nextInt(versions) }.first { it != lastVersion[key] }; lastVersion[key] = n; return n }
    fun close() { thread.shutdown() }

    // ---- recordings ----

    private fun load(file: String): ShortArray? = cache.get(who + file) ?: runCatching { decode(file) }.onFailure { Log.w("Forge", "No recording $file", it) }.getOrNull()?.also { cache.put(who + file, it) }

    private fun decode(file: String): ShortArray {
        val ex = MediaExtractor(); var codec: MediaCodec? = null
        try {
            context.assets.openFd("$who/$file").use { ex.setDataSource(it.fileDescriptor, it.startOffset, it.length) }; ex.selectTrack(0)
            val f = ex.getTrackFormat(0); val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!).also { codec = it }; c.configure(f, null, null, 0); c.start()
            var channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); val info = MediaCodec.BufferInfo(); var out = ShortArray(RATE); var n = 0; var fed = false
            while (true) {
                if (!fed) { val i = c.dequeueInputBuffer(5000); if (i >= 0) { val size = ex.readSampleData(c.getInputBuffer(i)!!, 0); if (size < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, size, ex.sampleTime, 0); ex.advance() } } }
                val o = c.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (o < 0) continue
                val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); b.position(info.offset); b.limit(info.offset + info.size); val s = b.asShortBuffer()
                while (s.remaining() >= channels) { if (n == out.size) out = out.copyOf(n * 2); out[n++] = s.get(); repeat(channels - 1) { s.get() } }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return out.copyOf(n)
            }
        } finally { runCatching { codec?.stop() }; codec?.release(); ex.release() }
    }

    companion object {
        private fun prefs(c: Context) = c.getSharedPreferences("coach", Context.MODE_PRIVATE)
        fun chosen(c: Context) = Coaches.entries.find { it.name == prefs(c).getString("who", null) } ?: Coaches.RYAN
        fun choose(c: Context, w: Coaches) = prefs(c).edit().putString("who", w.name).apply()
        private const val RATE = 48_000; private val cache = object : LruCache<String, ShortArray>(4_000_000) { override fun sizeOf(k: String, v: ShortArray) = v.size }
    }
}
