package com.phononpt.tts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFormat
import android.os.Build
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.system.Os
import android.util.Log
import com.phononpt.tts.engine.FallbackTts
import com.phononpt.tts.engine.ModelStore
import com.phononpt.tts.engine.NativeEngine
import com.phononpt.tts.engine.PerfBoost
import com.phononpt.tts.engine.Pregen
import com.phononpt.tts.engine.RawCache
import com.phononpt.tts.engine.PowerGovernor
import com.phononpt.tts.engine.SpeechParams
import com.phononpt.tts.settings.Prefs
import com.phononpt.tts.text.PronunciationDictionary
import com.phononpt.tts.text.TextProcessor
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * Motor de voz do Android (aparece em Configurações > Acessibilidade >
 * Saída de texto para fala). Roda no processo ":engine".
 */
class PhononTtsService : TextToSpeechService() {

    companion object {
        const val TAG = "PhononPT"
        const val SAMPLE_RATE = 24000
        const val VOICE_PREFIX = "pt-br-phonon-"
        const val MAX_TEXT = 20_000
        /** Com TTS alternativo ligado: quanto esperar o modelo ocupado antes de usar o alternativo. */
        const val BUSY_WAIT_MS = 350L
        val LOCALE: Locale = Locale("pt", "BR")
    }

    private lateinit var governor: PowerGovernor
    private lateinit var fallback: FallbackTts
    private lateinit var boost: PerfBoost
    private lateinit var rawCache: RawCache
    /** Geração antecipada em andamento (a fala de verdade a interrompe na hora). */
    @Volatile private var pregenActive = false
    @Volatile private var pregenRunning = false
    @Volatile private var modelGeneration = 0
    @Volatile private var cacheHits = 0
    /** Threads de cálculo criadas pela biblioteca ao abrir o modelo (para o reforço de processador). */
    private var poolThreads: Set<Int> = emptySet()
    /** Protege o modelo. ReentrantLock permite "esperar só um pouco" (tryLock com prazo). */
    private val modelLock = ReentrantLock()
    private var handle = 0L
    private var loadedDir = ""
    private var loadedVoicesStamp = -1L
    /** Voz com que o modelo foi aberto (a troca só pega de verdade abrindo de novo). */
    @Volatile private var loadedVoice = ""
    /** Nível de fala medido de cada voz (a otimização do volume já começa no ponto certo). */
    private val voiceLevels = HashMap<String, Float>()
    private var appliedThreads = 0
    @Volatile private var lastError = ""
    private var installError: String? = null
    private var pinned = false
    @Volatile private var crashes = 0
    @Volatile private var alternativeUses = 0

    @Volatile private var stopRequested = false
    @Volatile private var lastSpeechAt = 0L
    private val main = Handler(Looper.getMainLooper())

    private var dictCacheKey: List<*>? = null
    private var dictCompiled = PronunciationDictionary.EMPTY

    // ---------------------------------------------------------------- ciclo de vida

    override fun onCreate() {
        // RAYON_NUM_THREADS precisa ser definido antes de carregar o modelo pela primeira vez.
        val s = Prefs.get(this)
        appliedThreads = PowerGovernor.threadsFor(s.threads)
        try { Os.setenv("RAYON_NUM_THREADS", appliedThreads.toString(), true) } catch (_: Exception) {}
        governor = PowerGovernor(this)
        fallback = FallbackTts(this)
        boost = PerfBoost(this)
        rawCache = RawCache(this)
        super.onCreate()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        settingsObserver.startWatching()
        if (s.fallbackEngine.isNotEmpty()) fallback.ensure(s.fallbackEngine)
        // nomes oficiais dos emojis (Unicode CLDR), sem travar a inicialização
        Thread({ com.phononpt.tts.text.EmojiData.load(applicationContext) }, "phonon-emoji").start()
        // carrega o modelo já, para a primeira fala não ter atraso
        Thread({ prepareSafely(Prefs.get(this)) }, "phonon-preparo").start()
    }

    override fun onDestroy() {
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        settingsObserver.stopWatching()
        main.removeCallbacksAndMessages(null)
        fallback.shutdown()
        boost.close()
        rawCache.shutdown()
        modelLock.lock()
        try { freeModel() } finally { modelLock.unlock() }
        super.onDestroy()
    }

    /**
     * As configurações mudaram (a tela de configurações roda em outro processo e grava
     * settings.json). O motor percebe na hora pelo próprio arquivo e, se a voz ou o modo
     * mudou, já reabre o modelo em segundo plano. Não usa broadcast: assim o app não
     * precisa de nenhuma permissão e nenhum outro app consegue mexer no motor.
     */
    @Suppress("DEPRECATION")
    private val settingsObserver by lazy {
        object : FileObserver(filesDir.path, FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO) {
            override fun onEvent(event: Int, path: String?) {
                if (path != "settings.json") return
                main.removeCallbacks(applySettings)
                main.postDelayed(applySettings, 120)   // junta várias gravações seguidas
            }
        }
    }

    private val applySettings = Runnable {
        Thread({
            ModelStore.invalidateVoices()   // a lista pode ter mudado (voz importada/removida)
            val s = Prefs.get(this)
            fallback.ensure(s.fallbackEngine)
            prepareSafely(s)
            Log.i(TAG, "configurações aplicadas; voz: $loadedVoice")
        }, "phonon-config").start()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> scheduleIdleUnload()
                // tela ligou: recarrega em segundo plano antes do leitor de tela falar
                Intent.ACTION_SCREEN_ON -> if (handle == 0L) Thread({ prepareSafely(Prefs.get(this@PhononTtsService)) }, "phonon-preparo").start()
            }
        }
    }

    private val idleCheck = Runnable {
        val idle = System.currentTimeMillis() - lastSpeechAt
        if (!governor.screenOn && idle >= PowerGovernor.IDLE_UNLOAD_MS) {
            Thread({
                // tryLock: se estiver falando ou carregando, deixa para a próxima
                if (modelLock.tryLock()) {
                    try { if (System.currentTimeMillis() - lastSpeechAt >= PowerGovernor.IDLE_UNLOAD_MS) freeModel() }
                    finally { modelLock.unlock() }
                } else scheduleIdleUnloadFromAnyThread()
            }, "phonon-libera").start()
        } else if (!governor.screenOn) {
            scheduleIdleUnload()
        }
    }

    private fun scheduleIdleUnloadFromAnyThread() = main.post { scheduleIdleUnload() }

    private fun scheduleIdleUnload() {
        main.removeCallbacks(idleCheck)
        val wait = PowerGovernor.IDLE_UNLOAD_MS - (System.currentTimeMillis() - lastSpeechAt)
        main.postDelayed(idleCheck, wait.coerceIn(10_000L, PowerGovernor.IDLE_UNLOAD_MS))
    }

    // ---------------------------------------------------------------- modelo

    private fun freeModel() {
        if (handle != 0L) {
            NativeEngine.nativeFree(handle)
            handle = 0L
            loadedDir = ""
            loadedVoice = ""
            poolThreads = emptySet()
            boost.close()
            governor.clearCache()
            Log.i(TAG, "modelo liberado da memória")
        }
    }

    private fun prepareSafely(s: Prefs.Settings) {
        try { prepare(s) } catch (t: Throwable) { lastError = "falha ao preparar: ${t.message}"; Log.e(TAG, lastError, t) }
    }

    /** Garante o modelo carregado com a qualidade e as vozes atuais. Devolve o erro, se houver. */
    private fun prepare(s: Prefs.Settings, requestedVoice: String? = null): String? {
        modelLock.lock()
        try {
            installError = ModelStore.ensureInstalled(this)
            installError?.let { lastError = it; writeDiag(); return it }
            NativeEngine.ensureLoaded()?.let { lastError = it; writeDiag(); return it }

            val quality = governor.effectiveQuality(s.quality)
            val dir = ModelStore.viewFor(this, quality).absolutePath
            // Voz nova = abre o modelo de novo com ela (ptts_set_voice com o modelo já
            // aberto não tinha efeito). O modelo é pequeno e reabre rápido.
            val wantedVoice = pickVoice(requestedVoice, s)
            if (handle != 0L && (dir != loadedDir || s.voicesStamp != loadedVoicesStamp || wantedVoice != loadedVoice)) freeModel()
            if (handle == 0L) {
                val t0 = System.nanoTime()
                // As threads de cálculo (rayon) nascem uma vez só e herdam a prioridade e
                // os núcleos da thread que abre o modelo; por isso ele é aberto e aquecido
                // já com a prioridade configurada e preso aos núcleos de desempenho.
                val oldPrio = Process.getThreadPriority(Process.myTid())
                val pin = governor.pinCores(appliedThreads)
                val before = PerfBoost.threadIds()
                try {
                    Process.setThreadPriority(governor.poolPriority(s.priority))
                    if (pin != null) pinned = NativeEngine.nativeSetAffinity(pin)
                    handle = NativeEngine.nativeCreate(dir, "pt")
                    if (handle != 0L) warmUp(wantedVoice)
                } finally {
                    poolThreads = PerfBoost.threadIds() - before
                    if (pin != null) NativeEngine.nativeSetAffinity(IntArray(0))
                    Process.setThreadPriority(oldPrio)
                }
                if (handle == 0L) {
                    lastError = "não foi possível abrir o modelo: " + NativeEngine.nativeLastError(0)
                    Log.e(TAG, lastError)
                    writeDiag()
                    return lastError
                }
                loadedDir = dir
                loadedVoicesStamp = s.voicesStamp
                loadedVoice = wantedVoice
                modelGeneration++
                rawCache.setNamespace("${ModelStore.MODEL_VERSION}|$quality|$wantedVoice|${s.voicesStamp}")
                startPregen()
                Log.i(TAG, "modelo carregado ($quality, $appliedThreads threads) em ${(System.nanoTime() - t0) / 1_000_000} ms")
                lastError = ""
                writeDiag()
            }
            return null
        } finally {
            modelLock.unlock()
        }
    }

    /**
     * Fala uma frase curta sem tocar, logo depois de abrir o modelo: cria as threads de
     * cálculo com a prioridade certa, carrega os pesos na memória e mede o volume da voz.
     */
    private fun warmUp(voice: String) {
        if (voice.isNotEmpty()) NativeEngine.nativeSetVoice(handle, voice)
        val stats = FloatArray(4)
        val t0 = System.nanoTime()
        NativeEngine.nativeSpeak(handle, "Olá, tudo bem?", NativeEngine.AudioSink { _, _ -> true },
            1f, 1f, 1f, false, false, -1, 4800, SAMPLE_RATE, 0.16f, voiceLevels[voice] ?: 0f, stats, null)
        governor.recordSpeed(stats[0], stats[1])
        if (stats[3] > 0f && voice.isNotEmpty()) voiceLevels[voice] = stats[3]
        Log.i(TAG, "aquecimento em ${(System.nanoTime() - t0) / 1_000_000} ms")
    }

    /**
     * Voz a usar: a escolhida nas configurações do Phonon PT vale sempre (o leitor de
     * tela guarda o nome da voz de quando conectou). Sem escolha, usa a pedida pelo
     * leitor de tela e, por último, mantém a que já está aberta, para não reabrir o
     * modelo à toa a cada fala.
     */
    private fun pickVoice(requested: String?, s: Prefs.Settings): String {
        val all = ModelStore.voices(this)
        val fromReq = requested?.removePrefix(VOICE_PREFIX)
        return when {
            s.voice in all -> s.voice
            fromReq != null && fromReq in all -> fromReq
            loadedVoice in all -> loadedVoice
            else -> all.firstOrNull() ?: ""
        }
    }

    // ---------------------------------------------------------------- geração antecipada

    /**
     * Gera com antecedência, uma vez por voz, as letras, números, símbolos e palavras
     * que aparecem ao digitar e varrer a tela, e guarda no cache de áudio (que fica
     * salvo). Depois disso, digitar e varrer não precisam esperar o modelo.
     *
     * Para não atrapalhar: roda com prioridade baixa, só com a tela ligada e fora da
     * economia de bateria, espera o usuário parar de navegar e cede o modelo na hora
     * quando o leitor de tela pede uma fala (a geração em andamento é interrompida).
     */
    private fun startPregen() {
        if (pregenRunning) return
        pregenRunning = true
        val gen = modelGeneration
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            try {
                val s = Prefs.get(this)
                val opts = s.textOptions(dictionary(s))
                val texts = Pregen.phrases.flatMap { ph -> TextProcessor.process(ph, opts).map { it.text } }.distinct()
                val stats = FloatArray(4)
                val discard = NativeEngine.AudioSink { _, _ -> true }
                var done = 0
                for (t in texts) {
                    if (gen != modelGeneration) break                 // modelo trocou: recomeça depois
                    if (rawCache.contains(t)) continue
                    // espera um momento tranquilo
                    while (gen == modelGeneration &&
                        (!governor.screenOn || governor.savingMode() || System.currentTimeMillis() - lastSpeechAt < 1500)) {
                        Thread.sleep(500)
                    }
                    if (gen != modelGeneration) break
                    if (!modelLock.tryLock()) { Thread.sleep(200); continue }
                    try {
                        if (handle == 0L || gen != modelGeneration) break
                        if (modelLock.hasQueuedThreads()) continue   // uma fala está esperando: cede já
                        pregenActive = true
                        val rawOut = arrayOfNulls<ShortArray>(1)
                        NativeEngine.nativeSpeak(handle, t, discard, 1f, 1f, 1f, false, false, -1, 4800,
                            SAMPLE_RATE, 0f, 0f, stats, rawOut)
                        if (stats[2] < 0.5f) rawOut[0]?.let { rawCache.put(t, it); done++ }
                    } finally {
                        pregenActive = false
                        modelLock.unlock()
                    }
                    Thread.sleep(40)
                }
                Log.i(TAG, "geração antecipada: $done frases novas no cache")
            } catch (t: Throwable) {
                Log.e(TAG, "geração antecipada falhou: ${t.message}")
            } finally {
                pregenRunning = false
                // se o modelo trocou durante a geração, começa de novo para a voz nova
                if (gen != modelGeneration && handle != 0L) main.post { startPregen() }
            }
        }, "phonon-pregera").start()
    }

    // ---------------------------------------------------------------- idiomas e vozes

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val l = lang?.lowercase() ?: return TextToSpeech.LANG_NOT_SUPPORTED
        if (l != "por" && l != "pt") return TextToSpeech.LANG_NOT_SUPPORTED
        return when (country?.uppercase()) {
            "BRA", "BR" -> TextToSpeech.LANG_COUNTRY_AVAILABLE
            else -> TextToSpeech.LANG_AVAILABLE
        }
    }

    override fun onGetLanguage(): Array<String> = arrayOf("por", "BRA", "")

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int =
        onIsLanguageAvailable(lang, country, variant)

    override fun onGetVoices(): MutableList<Voice> {
        // API recente: informa que a voz roda no aparelho (sem internet)
        val features = if (Prefs.get(this).modernApi) setOf(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS) else emptySet()
        return ModelStore.voices(this).map { name ->
            Voice(VOICE_PREFIX + name, LOCALE, Voice.QUALITY_VERY_HIGH, Voice.LATENCY_LOW, false, features)
        }.toMutableList()
    }

    override fun onIsValidVoiceName(voiceName: String?): Int =
        if (voiceName != null && voiceName.removePrefix(VOICE_PREFIX) in ModelStore.voices(this)) TextToSpeech.SUCCESS
        else TextToSpeech.ERROR

    override fun onLoadVoice(voiceName: String?): Int = onIsValidVoiceName(voiceName)

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        if (onIsLanguageAvailable(lang, country, variant) < 0) return null
        val v = pickVoice(null, Prefs.get(this))
        return if (v.isEmpty()) null else VOICE_PREFIX + v
    }

    // ---------------------------------------------------------------- fala

    override fun onStop() {
        stopRequested = true
        NativeEngine.requestStop()   // a geração para na hora, mesmo antes de o áudio começar
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopRequested = false
        try {
            synthesize(request, callback)
        } catch (t: Throwable) {
            // Nunca deixa o motor cair: antes, um erro inesperado derrubava o processo,
            // e o leitor de tela ficava mudo até o Android reabrir o motor.
            crashes++
            lastError = "erro inesperado: ${t.javaClass.simpleName}: ${t.message}"
            Log.e(TAG, lastError, t)
            try { callback.error(TextToSpeech.ERROR_SYNTHESIS) } catch (_: Throwable) {}
        } finally {
            lastSpeechAt = System.currentTimeMillis()
            if (!governor.screenOn) main.post { scheduleIdleUnload() }
        }
    }

    private class Out(val callback: SynthesisCallback, val maxBuf: Int, val rate: Int) {
        var frames = 0L   // amostras já entregues (para os marcadores da API recente)
    }

    private fun synthesize(request: SynthesisRequest, callback: SynthesisCallback) {
        // o Android já limita o tamanho; o limite extra protege contra pedidos fora do padrão
        val text = (request.charSequenceText ?: request.text ?: "").toString().take(MAX_TEXT)
        val s = Prefs.get(this)

        val chunks = TextProcessor.process(text, s.textOptions(dictionary(s)))
        val rate = Prefs.outputRate(s.sampleRate)
        if (callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return
        if (chunks.isEmpty()) { callback.done(); return }

        val sysVolume = request.params?.getFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f) ?: 1f
        val p = SpeechParams.compute(s, request.speechRate, request.pitch, sysVolume)
        val out = Out(callback, callback.maxBufferSize.coerceAtLeast(480), rate)
        val useAlt = s.fallbackEngine.isNotEmpty()
        if (useAlt) fallback.ensure(s.fallbackEngine)
        val ranges = if (s.modernApi && Build.VERSION.SDK_INT >= 26) mapRanges(text, chunks) else null

        val oldPrio = Process.getThreadPriority(Process.myTid())
        try {
            Process.setThreadPriority(governor.threadPriority(s.priority))
            // Modelo ocupado (abrindo, trocando de voz): com o TTS alternativo ligado não
            // espera; fala pelo alternativo e o leitor de tela nunca fica mudo.
            // a geração antecipada (em segundo plano) cede o modelo na hora
            if (pregenActive) NativeEngine.requestStop()
            val got = if (useAlt) modelLock.tryLock(BUSY_WAIT_MS, TimeUnit.MILLISECONDS) else { modelLock.lock(); true }
            if (!got) { speakAlternative(chunks, 0, p, out, "modelo ocupado"); return }
            try {
                val err = prepare(s, request.voiceName)
                if (err != null || handle == 0L) {
                    if (useAlt) speakAlternative(chunks, 0, p, out, "modelo indisponível")
                    else callback.error(TextToSpeech.ERROR_SERVICE)
                    return
                }
                boost.attach(poolThreads, Process.myTid())
                boost.kick()
                speakChunks(chunks, s, p, out, useAlt, ranges)
            } finally {
                modelLock.unlock()
            }
        } finally {
            Process.setThreadPriority(oldPrio)
        }
    }

    /** Chamado com o modelo travado (modelLock) e aberto. */
    private fun speakChunks(chunks: List<TextProcessor.Chunk>, s: Prefs.Settings, p: SpeechParams.Params,
                            out: Out, useAlt: Boolean, ranges: List<IntArray>?) {
        val callback = out.callback
        val chunkBytes = minOf(out.maxBuf, out.rate / 5) and 1.inv()   // até 100 ms por entrega, número par
        val stats = FloatArray(4)
        val normTarget = Prefs.loudnessTarget(s.loudness)
        val voice = loadedVoice   // prepare() já abriu o modelo com a voz certa
        val quality = governor.effectiveQuality(s.quality)

        for ((i, chunk) in chunks.withIndex()) {
            if (stopRequested) break
            ranges?.getOrNull(i)?.let { r ->
                try { callback.rangeStart(out.frames.toInt(), r[0], r[1]) } catch (_: Throwable) {}
            }
            val trimLead = s.trimSilence && i == 0
            val trimTail = chunk.trimTail || (s.trimSilence && i == chunks.size - 1)
            val sink = NativeEngine.AudioSink { data, len ->
                if (stopRequested) return@AudioSink false
                out.frames += len / 2
                callback.audioAvailable(data, 0, len) == TextToSpeech.SUCCESS && !stopRequested
            }
            val level = voiceLevels[voice] ?: 0f

            // 1) cache: áudio bruto já guardado toca na hora, na velocidade e no tom de agora
            val raw = rawCache.get(chunk.text)
            if (raw != null) {
                cacheHits++
                NativeEngine.nativePlayRaw(raw, sink, p.stretch, p.pitch, p.volume, trimLead, trimTail,
                    chunkBytes, out.rate, normTarget, level, stats)
                if (stats[2] > 0.5f) break
            } else {
                // 2) gera, entregando ao Android à medida que sai do modelo (e guarda o bruto)
                val rawOut = if (rawCache.eligible(chunk.text)) arrayOfNulls<ShortArray>(1) else null
                val pre = governor.prebufferSamples(s.prebuffer, chunk.text, p.stretch, out.rate)
                val ok = NativeEngine.nativeSpeak(handle, chunk.text, sink, p.stretch, p.pitch, p.volume,
                    trimLead, trimTail, pre, chunkBytes, out.rate, normTarget, level, stats, rawOut)
                val stopped = stats[2] > 0.5f
                // falhou (ou, com o alternativo ligado, não saiu som): fala o resto pelo TTS alternativo
                val silent = ok && !stopped && stats[0] <= 0f
                if (!stopRequested && (!ok || (silent && useAlt))) {
                    lastError = NativeEngine.nativeLastError(handle).ifEmpty { "a voz não gerou áudio" }
                    Log.e(TAG, "falha ao falar: $lastError")
                    if (useAlt) speakAlternative(chunks, i, p, out, lastError)
                    else callback.error(TextToSpeech.ERROR_SYNTHESIS)
                    return
                }
                if (normTarget != 0f && stats[3] > 0f) voiceLevels[voice] = stats[3]
                rawOut?.get(0)?.let { rawCache.put(chunk.text, it) }
                if (stopped) break
                governor.recordSpeed(stats[0], stats[1], p.stretch)
                boost.record(stats[0], stats[1], p.stretch)
            }
            // 3) pausa de entonação controlada pelo app
            if (chunk.pauseAfterMs > 0 && i < chunks.size - 1 && !stopRequested) {
                if (!deliver(out, ByteArray(out.rate * chunk.pauseAfterMs / 1000 * 2))) break
            }
        }
        if (!stopRequested) callback.done()
        writeDiagThrottled()
    }

    /** Fala os trechos a partir de [from] pelo TTS alternativo. */
    private fun speakAlternative(chunks: List<TextProcessor.Chunk>, from: Int, p: SpeechParams.Params, out: Out, why: String) {
        val text = chunks.drop(from).joinToString(" ") { it.text }
        alternativeUses++
        Log.i(TAG, "usando o TTS alternativo (${fallback.enginePackage}): $why")
        val ok = fallback.speak(text, p.stretch, p.pitch, p.volume, out.rate, { stopRequested }) { data, len ->
            deliver(out, if (len == data.size) data else data.copyOf(len))
        }
        if (stopRequested) return
        if (ok) out.callback.done() else out.callback.error(TextToSpeech.ERROR_SYNTHESIS)
    }

    private fun deliver(out: Out, pcm: ByteArray): Boolean {
        var off = 0
        while (off < pcm.size) {
            if (stopRequested) return false
            val n = minOf(out.maxBuf, pcm.size - off) and 1.inv()
            if (n <= 0) break
            if (out.callback.audioAvailable(pcm, off, n) != TextToSpeech.SUCCESS) return false
            off += n
            out.frames += n / 2
        }
        return true
    }

    /**
     * API recente (Android 8+): posição, no texto original, de cada trecho falado,
     * para o leitor de tela ou o app destacar o que está sendo lido (onRangeStart).
     * Os trechos já foram processados (números por extenso etc.), então a posição é
     * estimada proporcionalmente e ajustada para começar e terminar em palavras inteiras.
     */
    private fun mapRanges(original: String, chunks: List<TextProcessor.Chunk>): List<IntArray> {
        val len = original.length
        val total = chunks.sumOf { it.text.length }.coerceAtLeast(1)
        fun snap(pos: Int): Int {
            var q = pos.coerceIn(0, len)
            while (q in 1 until len && !original[q - 1].isWhitespace()) q++
            return q
        }
        val out = ArrayList<IntArray>(chunks.size)
        var acc = 0
        var start = 0
        for ((i, c) in chunks.withIndex()) {
            acc += c.text.length
            val end = if (i == chunks.size - 1) len else snap((acc.toLong() * len / total).toInt()).coerceAtLeast(start)
            out.add(intArrayOf(start, end))
            start = end
        }
        return out
    }

    private fun dictionary(s: Prefs.Settings): PronunciationDictionary {
        if (!s.dictionaryEnabled) return PronunciationDictionary.EMPTY
        val entries = Prefs.dictionary(this)
        if (entries !== dictCacheKey) {
            dictCompiled = PronunciationDictionary(entries)
            dictCacheKey = entries
        }
        return dictCompiled
    }

    // ---------------------------------------------------------------- diagnóstico

    private var lastDiag = 0L

    private fun writeDiagThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastDiag > 15_000) writeDiag()
    }

    /** Grava um resumo para a tela de diagnóstico (que roda em outro processo). */
    private fun writeDiag() {
        lastDiag = System.currentTimeMillis()
        try {
            val o = JSONObject()
            o.put("variante", NativeEngine.variant)
            o.put("cpu", try { NativeEngine.nativeCpuInfo() } catch (_: Throwable) { "indisponível" })
            o.put("threads", appliedThreads)
            o.put("nucleosFixos", pinned)
            o.put("nucleosDesempenho", PowerGovernor.performanceCores())
            o.put("nucleosTotal", Runtime.getRuntime().availableProcessors())
            o.put("modeloCarregado", handle != 0L)
            o.put("pastaModelo", loadedDir)
            o.put("vozAtual", loadedVoice)
            o.put("velocidade", governor.speed ?: JSONObject.NULL)
            o.put("economia", governor.savingMode())
            o.put("vozes", ModelStore.voices(this).joinToString(", "))
            o.put("ttsAlternativo", fallback.enginePackage)
            o.put("reforcoProcessador", boost.active)
            o.put("usosCache", cacheHits)
            o.put("threadsCalculo", poolThreads.size)
            o.put("usosAlternativo", alternativeUses)
            o.put("errosEvitados", crashes)
            o.put("erro", lastError)
            o.put("hora", System.currentTimeMillis())
            File(filesDir, "diag.json").writeText(o.toString(2))
        } catch (_: Exception) {}
    }
}
