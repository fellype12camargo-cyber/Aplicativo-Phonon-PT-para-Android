package com.phononpt.tts.engine

import android.content.Context
import android.os.Process
import android.util.Log
import android.util.LruCache
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Cache de áudio bruto (como sai do modelo, 24 kHz, velocidade e tom normais).
 *
 * Como a velocidade, o tom e o volume são aplicados depois, na hora de tocar, o mesmo
 * áudio guardado serve para qualquer configuração do leitor de tela. Letras,
 * números e palavras que o leitor de tela repete o tempo todo ("botão", "marcado",
 * "toque duas vezes para ativar") saem na hora, sem o modelo calcular nada.
 *
 * Fica na memória e também no armazenamento do app, então continua valendo depois
 * de reiniciar o celular ou o leitor de tela. Cada voz tem sua pasta; o total é
 * limitado e os arquivos mais antigos saem primeiro.
 */
class RawCache(ctx: Context) {

    companion object {
        const val MAX_CHARS = 80
        private const val MEM_BYTES = 24 * 1024 * 1024
        private const val DISK_BYTES = 48L * 1024 * 1024
        private const val TAG = "PhononPT"
    }

    private val root = File(ctx.filesDir, "cache-audio")
    private val mem = object : LruCache<String, ShortArray>(MEM_BYTES) {
        override fun sizeOf(key: String, value: ShortArray) = value.size * 2
    }
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "phonon-cache")
    }
    @Volatile private var namespace = ""

    /** Define a voz/modelo atual. [ns] muda quando a voz, a qualidade ou o modelo muda. */
    fun setNamespace(ns: String) {
        if (ns == namespace) return
        namespace = ns
    }

    private fun dir() = File(root, safe(namespace))

    private fun safe(s: String) = sha1(s).take(16)

    private fun sha1(s: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }

    /** "Botão." e "botão." soam iguais: o cache não diferencia maiúsculas. */
    private fun norm(text: String) = text.lowercase()
    private fun key(text: String) = "$namespace|${norm(text)}"
    private fun fileFor(text: String) = File(dir(), sha1(norm(text)) + ".pcm")

    fun eligible(text: String) = text.length <= MAX_CHARS && namespace.isNotEmpty()

    /** Áudio bruto já guardado, da memória ou do armazenamento (null = não tem). */
    fun get(text: String): ShortArray? {
        if (!eligible(text)) return null
        val k = key(text)
        mem.get(k)?.let { return it }
        val f = fileFor(text)
        if (!f.isFile) return null
        return try {
            val bytes = f.readBytes()
            if (bytes.size < 2 || bytes.size > 24000 * 2 * 30) return null
            val out = ShortArray(bytes.size / 2)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
            mem.put(k, out)
            f.setLastModified(System.currentTimeMillis())
            out
        } catch (_: Exception) { null }
    }

    fun contains(text: String): Boolean =
        eligible(text) && (mem.get(key(text)) != null || fileFor(text).isFile)

    /** Guarda na memória já e no armazenamento em segundo plano. */
    fun put(text: String, pcm: ShortArray) {
        if (!eligible(text) || pcm.isEmpty()) return
        mem.put(key(text), pcm)
        val target = fileFor(text)
        val d = target.parentFile!!
        val name = target.name
        io.execute {
            try {
                d.mkdirs()
                val bb = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                bb.asShortBuffer().put(pcm)
                val tmp = File(d, "$name.tmp")
                tmp.writeBytes(bb.array())
                tmp.renameTo(File(d, name))
                trimDisk()
            } catch (e: Exception) {
                Log.e(TAG, "cache de áudio: ${e.message}")
            }
        }
    }

    private var lastTrim = 0L

    /** Mantém o total no armazenamento abaixo do limite (apaga os mais antigos). */
    private fun trimDisk() {
        val now = System.currentTimeMillis()
        if (now - lastTrim < 60_000) return
        lastTrim = now
        val files = root.walkTopDown().filter { it.isFile }.toMutableList()
        var total = files.sumOf { it.length() }
        if (total <= DISK_BYTES) return
        files.sortBy { it.lastModified() }
        for (f in files) {
            if (total <= DISK_BYTES * 8 / 10) break
            total -= f.length()
            f.delete()
        }
        root.listFiles()?.forEach { if (it.isDirectory && it.list().isNullOrEmpty()) it.delete() }
    }

    fun clearMemory() = mem.evictAll()

    fun shutdown() = io.shutdown()
}
