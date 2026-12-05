package com.phononpt.tts.engine

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * TTS alternativo: quando a voz do Phonon não consegue falar (modelo ainda
 * carregando, erro, voz importada com defeito), a fala sai por outro motor
 * instalado no aparelho (Google, eSpeak, Vocalizer...), escolhido nas configurações.
 *
 * O áudio do outro motor chega em pedaços (onAudioAvailable, Android 7+), é
 * convertido para 24 kHz mono 16 bits e entregue ao leitor de tela como se fosse
 * do Phonon. Assim o leitor de tela nunca fica mudo.
 */
class FallbackTts(private val ctx: Context) {

    companion object {
        const val TAG = "PhononPT"
        const val OUT_RATE = 24000
        private val END = ByteArray(0)

        /** Motores de voz instalados, menos o próprio Phonon PT: pacote -> nome. */
        fun installedEngines(ctx: Context): Map<String, String> {
            val pm = ctx.packageManager
            val list = try {
                pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            } catch (_: Exception) { emptyList() }
            val out = LinkedHashMap<String, String>()
            for (ri in list) {
                val pkg = ri.serviceInfo?.packageName ?: continue
                if (pkg == ctx.packageName) continue
                out[pkg] = ri.loadLabel(pm)?.toString() ?: pkg
            }
            return out
        }
    }

    private class Pending {
        val queue = LinkedBlockingQueue<ByteArray>()
        @Volatile var rate = 0
        @Volatile var format = AudioFormat.ENCODING_PCM_16BIT
        @Volatile var channels = 1
    }

    private val main = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<String, Pending>()
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var engine = ""
    @Volatile private var ready = false
    private var initLatch = CountDownLatch(1)

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onBeginSynthesis(id: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
            pending[id ?: return]?.let { it.rate = sampleRateInHz; it.format = audioFormat; it.channels = channelCount.coerceAtLeast(1) }
        }
        override fun onAudioAvailable(id: String?, audio: ByteArray?) {
            if (audio != null && audio.isNotEmpty()) pending[id ?: return]?.queue?.offer(audio)
        }
        override fun onDone(id: String?) { pending[id ?: return]?.queue?.offer(END) }
        @Deprecated("API antiga") override fun onError(id: String?) { pending[id ?: return]?.queue?.offer(END) }
        override fun onError(id: String?, errorCode: Int) { pending[id ?: return]?.queue?.offer(END) }
        override fun onStop(id: String?, interrupted: Boolean) { pending[id ?: return]?.queue?.offer(END) }
    }

    /** Liga (ou troca) o motor alternativo. Não bloqueia. */
    @Synchronized
    fun ensure(pkg: String) {
        if (pkg.isEmpty()) { shutdown(); return }
        if (pkg == engine && tts != null) return
        shutdown()
        engine = pkg
        ready = false
        initLatch = CountDownLatch(1)
        val latch = initLatch
        main.post {
            try {
                var created: TextToSpeech? = null
                created = TextToSpeech(ctx, { status ->
                    val t = created
                    if (status == TextToSpeech.SUCCESS && t != null) {
                        try { t.language = Locale("pt", "BR") } catch (_: Exception) {}
                        t.setOnUtteranceProgressListener(listener)
                        ready = true
                    } else {
                        Log.e(TAG, "TTS alternativo ($pkg) não iniciou: $status")
                    }
                    latch.countDown()
                }, pkg)
                tts = created
            } catch (e: Exception) {
                Log.e(TAG, "TTS alternativo indisponível: ${e.message}")
                latch.countDown()
            }
        }
    }

    @Synchronized
    fun shutdown() {
        val t = tts
        tts = null
        ready = false
        engine = ""
        for (p in pending.values) p.queue.offer(END)
        if (t != null) main.post { try { t.shutdown() } catch (_: Exception) {} }
    }

    val enginePackage: String get() = engine

    /**
     * Fala [text] pelo motor alternativo e entrega PCM mono 16 bits, na taxa [outRate], em [sink].
     * Devolve true se entregou algum áudio (ou se o texto foi interrompido).
     */
    fun speak(text: String, rate: Float, pitch: Float, volume: Float, outRate: Int,
              stop: () -> Boolean, sink: (ByteArray, Int) -> Boolean): Boolean {
        if (engine.isEmpty()) return false
        if (!ready) initLatch.await(2500, TimeUnit.MILLISECONDS)
        val t = tts ?: return false
        if (!ready) return false
        val id = "phonon-" + UUID.randomUUID()
        val p = Pending()
        pending[id] = p
        val file = File(ctx.cacheDir, "alternativo.wav")
        var delivered = false
        try {
            t.setSpeechRate(rate.coerceIn(0.3f, 4f))
            t.setPitch(pitch.coerceIn(0.5f, 2f))
            if (t.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) return false
            val rs = Resampler(outRate)
            while (true) {
                if (stop()) { t.stop(); return true }
                val chunk = p.queue.poll(4000, TimeUnit.MILLISECONDS)
                if (chunk == null) { Log.e(TAG, "TTS alternativo não respondeu"); t.stop(); break }
                if (chunk === END) break
                val pcm = rs.convert(chunk, p.rate.takeIf { it > 0 } ?: 22050, p.format, p.channels, volume)
                if (pcm.isEmpty()) continue
                delivered = true
                if (!sink(pcm, pcm.size)) { t.stop(); return true }
            }
        } catch (e: Exception) {
            Log.e(TAG, "falha no TTS alternativo: ${e.message}")
        } finally {
            pending.remove(id)
            file.delete()
        }
        return delivered
    }

    /** Converte qualquer PCM para 24 kHz mono 16 bits (reamostragem linear contínua). */
    private class Resampler(private val outRate: Int) {
        // sequência virtual: índice 0 = última amostra do bloco anterior, k = mono[k-1]
        private var pos = 1.0
        private var last = 0f

        fun convert(data: ByteArray, rate: Int, format: Int, channels: Int, volume: Float): ByteArray {
            val mono = toMonoFloat(data, format, channels)
            if (mono.isEmpty()) return ByteArray(0)
            val step = rate.toDouble() / outRate
            val out = ByteArray((((mono.size - pos) / step).toInt() + 2).coerceAtLeast(0) * 2)
            var n = 0
            while (pos < mono.size && n + 1 < out.size) {
                val i = pos.toInt()
                val f = (pos - i).toFloat()
                val s0 = if (i == 0) last else mono[i - 1]
                val s1 = mono[i]
                val v = ((s0 + (s1 - s0) * f) * volume).coerceIn(-1f, 1f)
                val iv = (v * 32767f).toInt()
                out[n++] = (iv and 0xff).toByte()
                out[n++] = ((iv shr 8) and 0xff).toByte()
                pos += step
            }
            pos -= mono.size
            if (pos < 0) pos = 0.0
            last = mono[mono.size - 1]
            return if (n == out.size) out else out.copyOf(n)
        }

        private fun toMonoFloat(d: ByteArray, format: Int, ch: Int): FloatArray {
            val c = ch.coerceAtLeast(1)
            return when (format) {
                AudioFormat.ENCODING_PCM_8BIT -> FloatArray(d.size / c) { k ->
                    var sum = 0f; for (j in 0 until c) sum += ((d[k * c + j].toInt() and 0xff) - 128) / 128f; sum / c
                }
                AudioFormat.ENCODING_PCM_FLOAT -> {
                    val frames = d.size / 4 / c
                    val bb = java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    FloatArray(frames) { k -> var sum = 0f; for (j in 0 until c) sum += bb.getFloat((k * c + j) * 4); sum / c }
                }
                else -> {
                    val frames = d.size / 2 / c
                    FloatArray(frames) { k ->
                        var sum = 0f
                        for (j in 0 until c) {
                            val o = (k * c + j) * 2
                            sum += ((d[o].toInt() and 0xff) or (d[o + 1].toInt() shl 8)).toShort() / 32768f
                        }
                        sum / c
                    }
                }
            }
        }
    }
}
