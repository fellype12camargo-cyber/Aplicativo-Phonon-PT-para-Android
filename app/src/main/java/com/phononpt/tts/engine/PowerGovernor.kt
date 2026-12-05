package com.phononpt.tts.engine

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Process
import android.util.LruCache
import java.io.File

/**
 * Economia de energia interna (não é uma configuração; funciona sempre).
 *
 * Apps de Phonon de terceiros costumam gastar muita bateria porque usam todos os
 * núcleos (inclusive os econômicos, que ficam girando à toa), deixam o modelo em
 * f32, geram áudio que depois é descartado e geram de novo frases que o leitor
 * de tela repete o tempo todo ("Botão", "Toque duas vezes para ativar"...).
 *
 * O que este motor faz:
 * 1. Núcleos: "automático" usa só os núcleos de desempenho, no máximo 4.
 *    Mais threads que isso quase não diminui o atraso e aumenta muito o gasto.
 * 2. Cache de áudio: frases curtas já geradas tocam de novo sem usar o modelo.
 * 3. Para na hora: ao interromper a fala, a geração é cancelada no mesmo instante
 *    (o callback devolve false), sem terminar a frase em segundo plano.
 * 4. Geração sob demanda: o texto é gerado trecho a trecho, só à medida que toca;
 *    um texto longo interrompido não chega a ser gerado inteiro.
 * 5. Modo f32 cai para q8 automaticamente com a economia de bateria do Android
 *    ligada ou com a bateria abaixo de 20% fora da tomada.
 * 6. Prioridade "urgente" só com a tela ligada; com a tela desligada, prioridade de áudio comum.
 * 7. Com a tela desligada e sem falar por 5 minutos, o modelo sai da memória.
 * 8. Processamento de áudio desligado quando velocidade e tom são normais.
 * 9. Nenhum wakelock e nenhuma thread rodando em segundo plano sem fala.
 */
class PowerGovernor(private val ctx: Context) {

    // ---------------- núcleos ----------------

    companion object {
        const val IDLE_UNLOAD_MS = 5 * 60 * 1000L
        const val CACHE_MAX_CHARS = 60
        const val CACHE_BYTES = 4 * 1024 * 1024   // ~85 s de áudio

        /** Quantidade de núcleos de desempenho (os de frequência máxima mais alta). */
        fun performanceCores(): Int {
            val total = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val freqs = (0 until total).mapNotNull { i ->
                try {
                    File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
                } catch (_: Exception) { null }
            }
            if (freqs.size < 2) return (total / 2).coerceAtLeast(minOf(2, total))
            val min = freqs.min()
            val max = freqs.max()
            if (max <= min * 1.1) return total            // todos iguais
            // núcleos acima da faixa dos econômicos
            return freqs.count { it > min * 1.15 }.coerceAtLeast(1)
        }

        /** Índices dos núcleos de desempenho (vazio = não deu para saber). */
        fun performanceCoreIds(): IntArray {
            val total = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val freqs = (0 until total).map { i ->
                try {
                    File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
                } catch (_: Exception) { -1L }
            }
            val known = freqs.filter { it > 0 }
            if (known.size < total || known.size < 2) return IntArray(0)
            val min = known.min()
            if (known.max() <= min * 1.1) return IntArray(0)   // todos iguais: não precisa fixar
            return freqs.indices.filter { freqs[it] > min * 1.15 }.toIntArray()
        }

        /** Converte a configuração de núcleos ("auto", "half" ou número) em threads. */
        fun threadsFor(setting: String): Int {
            val total = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val auto = performanceCores().coerceIn(1, 4)
            return when (setting) {
                "auto" -> auto
                "half" -> (auto / 2).coerceAtLeast(1)
                else -> setting.toIntOrNull()?.coerceIn(1, total) ?: auto
            }
        }
    }

    // ---------------- bateria e tela ----------------

    private val power = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager

    val screenOn: Boolean get() = power.isInteractive

    private fun batteryLowUnplugged(): Boolean {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return !plugged && level >= 0 && level * 100 / scale.coerceAtLeast(1) < 20
    }

    private var lastBatteryCheck = 0L
    private var saving = false

    /** true quando é hora de economizar (verificado no máximo a cada 30 s). */
    fun savingMode(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastBatteryCheck > 30_000) {
            lastBatteryCheck = now
            saving = power.isPowerSaveMode || batteryLowUnplugged()
        }
        return saving
    }

    /** Qualidade a usar agora. */
    fun effectiveQuality(wanted: String): String =
        if (wanted == "f32" && savingMode()) "q8" else wanted

    /**
     * Núcleos onde as threads de cálculo devem ficar: só os de desempenho, quando há
     * pelo menos um para cada thread. null = não fixar (deixa o Android decidir).
     */
    fun pinCores(threads: Int): IntArray? {
        val ids = performanceCoreIds()
        return if (ids.isNotEmpty() && ids.size >= threads) ids else null
    }

    /** Prioridade com que as threads de cálculo nascem (valem por todo o processo). */
    fun poolPriority(setting: String): Int = when (setting) {
        "urgent" -> Process.THREAD_PRIORITY_URGENT_AUDIO
        "high" -> Process.THREAD_PRIORITY_AUDIO
        else -> Process.THREAD_PRIORITY_DEFAULT
    }

    fun threadPriority(setting: String): Int = when (setting) {
        "urgent" -> if (screenOn) Process.THREAD_PRIORITY_URGENT_AUDIO else Process.THREAD_PRIORITY_AUDIO
        "high" -> Process.THREAD_PRIORITY_AUDIO
        else -> Process.THREAD_PRIORITY_DEFAULT
    }

    // ---------------- prebuffer adaptativo ----------------

    /**
     * Quantas vezes o tempo real o modelo gera neste aparelho, medido na velocidade
     * normal da voz (null = ainda não sabemos).
     *
     * Antes a medida era feita no áudio já acelerado: com o leitor de tela rápido
     * (que é como a maioria usa), o aparelho parecia "lento", o buffer inicial
     * crescia a cada fala e o atraso voltava depois de alguns segundos de uso.
     */
    @Volatile var speed: Double? = null
        private set

    fun recordSpeed(audioSec: Float, genSec: Float, stretch: Float = 1f) {
        if (audioSec < 0.6f || genSec <= 0.01f) return   // falas muito curtas medem mal
        val s = audioSec * stretch / genSec.toDouble()
        val cur = speed
        // sobe rápido (aparelho acelerou) e desce devagar (uma fala lenta isolada não pesa)
        speed = when {
            cur == null -> s
            s > cur -> 0.5 * cur + 0.5 * s
            else -> 0.85 * cur + 0.15 * s
        }
    }

    /**
     * Amostras a juntar antes de tocar (-1 = frase inteira).
     * Automático: com o aparelho folgado, toca quase na hora; se ele gera mais devagar
     * que a fala, segura só o necessário. Falas curtas de leitor de tela ("Botão",
     * uma letra digitada) nunca seguram mais que 120 ms.
     */
    fun prebufferSamples(mode: String, text: String, stretch: Float, sampleRate: Int): Int {
        if (mode == "whole") return -1
        mode.toIntOrNull()?.let { return sampleRate * it / 1000 }
        val st = stretch.coerceAtLeast(0.25f)
        val sp = speed?.let { it / st }          // folga real na velocidade pedida
        val dur = text.length / 14.0 / st        // duração estimada da fala, em segundos
        // Textos curtos tocam quase na hora. Em textos longos a geração oscila de uma palavra
        // para outra; sem uma reserva de áudio a fala "picota" (para e anda). A reserva
        // cresce quando o aparelho tem pouca folga.
        val long = text.length >= 60
        var ms = when {
            sp == null -> if (long) 300 else 120
            sp >= 2.0 -> if (long) 120 else 0
            sp >= 1.3 -> if (long) 250 else 0
            sp >= 1.1 -> if (long) 450 else 50
            else -> (dur * (1.0 - minOf(sp, 1.0) + 0.1) * 1000).toInt().coerceAtLeast(if (long) 450 else 80)
        }
        if (text.length < 60) ms = ms.coerceAtMost(120)
        return sampleRate * ms.coerceIn(0, 1500) / 1000
    }

    // ---------------- cache de áudio ----------------

    private val cache = object : LruCache<String, ByteArray>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    fun cacheKey(text: String, voice: String, quality: String, p: SpeechParams.Params, trimTail: Boolean, loudness: String = "off"): String? {
        if (text.length > CACHE_MAX_CHARS) return null
        return "$voice|$quality|${p.stretch}|${p.pitch}|${p.volume}|$trimTail|$loudness|$text"
    }

    fun cached(key: String?): ByteArray? = key?.let { cache.get(it) }

    fun store(key: String?, pcm: ByteArray) {
        if (key != null && pcm.isNotEmpty() && pcm.size < CACHE_BYTES / 8) cache.put(key, pcm)
    }

    fun clearCache() = cache.evictAll()
}
