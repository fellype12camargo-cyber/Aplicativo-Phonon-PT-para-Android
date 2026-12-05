package com.phononpt.tts.engine

/**
 * Declarações da ponte JNI (phonon_jni.c).
 * Uma instância do modelo (handle) é usada por uma thread de cada vez.
 */
object NativeEngine {

    /** Recebe o áudio já processado (PCM 16 bits mono, na taxa pedida). false = parar. */
    fun interface AudioSink {
        fun onAudio(data: ByteArray, length: Int): Boolean
    }

    private var libLoaded = false
    private var loadMessage = ""

    /** Carrega a ponte e a libptts_ffi. Devolve null se deu certo, ou a mensagem de erro. */
    @Synchronized
    fun ensureLoaded(): String? {
        if (libLoaded) return null
        try {
            System.loadLibrary("phonon_jni")
        } catch (t: Throwable) {
            loadMessage = "ponte nativa ausente: ${t.message}"
            return loadMessage
        }
        val r = nativeLoad()
        if (r.startsWith("ERRO")) {
            loadMessage = r
            return r
        }
        loadMessage = r
        libLoaded = true
        return null
    }

    val variant: String get() = loadMessage

    /** Interrompe na hora a fala em andamento (seguro chamar de qualquer thread). */
    fun requestStop() {
        if (libLoaded) try { nativeStop() } catch (_: Throwable) {}
    }

    @JvmStatic external fun nativeStop()

    /** Toca um áudio bruto guardado (24 kHz) com a velocidade, o tom e o volume de agora. */
    @JvmStatic external fun nativePlayRaw(
        pcm: ShortArray, sink: AudioSink, stretch: Float, pitch: Float, volume: Float,
        trimLead: Boolean, trimTail: Boolean, chunkBytes: Int, outRate: Int,
        normTarget: Float, normLevel: Float, stats: FloatArray,
    ): Boolean

    @JvmStatic external fun nativeLoad(): String
    @JvmStatic external fun nativeCreate(dir: String, lang: String): Long
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeSetVoice(handle: Long, name: String)
    @JvmStatic external fun nativeLastError(handle: Long): String
    @JvmStatic external fun nativeCpuInfo(): String

    /** Prende a thread atual aos núcleos indicados (vazio = todos). Threads criadas depois herdam. */
    @JvmStatic external fun nativeSetAffinity(cpus: IntArray): Boolean

    /**
     * Sintetiza [text]. stats (4 posições) recebe [segundos de áudio, segundos gerando,
     * interrompido(0/1), nível de fala medido]. prebufferSamples: -1 = frase inteira.
     * normTarget: volume desejado da otimização do volume (0 = desligada);
     * normLevel: nível já conhecido da voz (0 = desconhecido).
     */
    @JvmStatic external fun nativeSpeak(
        handle: Long, text: String, sink: AudioSink,
        stretch: Float, pitch: Float, volume: Float,
        trimLead: Boolean, trimTail: Boolean,
        prebufferSamples: Int, chunkBytes: Int, outRate: Int, normTarget: Float, normLevel: Float, stats: FloatArray,
        rawOut: Array<ShortArray?>?,
    ): Boolean
}
