package com.phononpt.tts.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import java.io.File

/**
 * Modelo e vozes no armazenamento interno do app.
 *
 * O modelo vem dentro do APK (assets/model) e é copiado uma vez para
 * files/model, com um marcador de versão. Para escolher o modo (q8 ou f32)
 * sem copiar 300 MB duas vezes, são criadas duas pastas "vista" com links
 * simbólicos: a libptts usa o GGUF quando ele existe, então a vista f32
 * simplesmente não tem o model.q8.gguf.
 */
object ModelStore {

    private const val ASSET_DIR = "model"
    const val MODEL_VERSION = "phonon-40m-pt-1"   // mude ao trocar o modelo embutido
    private val VOICE_NAME = Regex("""[^\p{L}\p{N} _-]""")

    fun root(ctx: Context) = File(ctx.filesDir, "model")
    fun voicesDir(ctx: Context) = File(root(ctx), "voices")
    private fun marker(ctx: Context) = File(root(ctx), ".versao")

    @Volatile private var installed = false

    @Synchronized
    fun ensureInstalled(ctx: Context): String? {
        if (installed) return null   // não relê o marcador a cada fala
        val root = root(ctx)
        if (marker(ctx).takeIf { it.exists() }?.readText() == MODEL_VERSION) { installed = true; return null }
        return try {
            root.mkdirs()
            copyAssets(ctx, ASSET_DIR, root)
            marker(ctx).writeText(MODEL_VERSION)
            File(ctx.filesDir, "views").deleteRecursively()
            installed = true
            null
        } catch (e: Exception) {
            "falha ao instalar o modelo: ${e.message}"
        }
    }

    private fun copyAssets(ctx: Context, path: String, dest: File) {
        val am = ctx.assets
        val list = am.list(path) ?: emptyArray()
        if (list.isEmpty()) {
            // arquivo: grava em .part e renomeia (instalação interrompida é refeita do zero)
            dest.parentFile?.mkdirs()
            am.open(path).use { input ->
                val tmp = File(dest.parentFile, dest.name + ".part")
                tmp.outputStream().use { input.copyTo(it, 1 shl 16) }
                if (!tmp.renameTo(dest)) throw IllegalStateException("não consegui gravar ${dest.name}")
            }
            return
        }
        dest.mkdirs()
        for (name in list) copyAssets(ctx, "$path/$name", File(dest, name))
    }

    fun hasQuality(ctx: Context, q: String) = when (q) {
        "q8" -> File(root(ctx), "model.q8.gguf").exists()
        "f32" -> File(root(ctx), "model.safetensors").exists()
        else -> false
    }

    /** Qualidades disponíveis neste aparelho. */
    fun qualities(ctx: Context) = listOf("q8", "f32").filter { hasQuality(ctx, it) }

    /** Pasta a passar para ptts_new, conforme o modo escolhido. */
    fun viewFor(ctx: Context, quality: String): File {
        val root = root(ctx)
        val q = if (hasQuality(ctx, quality)) quality else qualities(ctx).firstOrNull() ?: return root
        val gguf = File(root, "model.q8.gguf").exists()
        val safetensors = File(root, "model.safetensors").exists()
        // só um tipo de peso: a pasta original já serve
        if (!(gguf && safetensors)) return root
        if (q == "q8") return root   // GGUF tem prioridade
        val view = File(ctx.filesDir, "views/$q")
        if (File(view, "config.json").exists()) return view
        view.deleteRecursively()
        view.mkdirs()
        try {
            for (f in root.listFiles() ?: emptyArray()) {
                if (f.name.endsWith(".gguf") || f.name.startsWith(".")) continue
                Os.symlink(f.absolutePath, File(view, f.name).absolutePath)
            }
        } catch (_: Exception) {
            return root
        }
        return view
    }

    private var voicesCache: List<String>? = null
    private var voicesStamp = 0L

    /** Nomes das vozes (arquivos .safetensors na pasta voices). Lista guardada em memória;
     *  só lê a pasta de novo quando ela muda (voz importada ou removida). */
    @Synchronized
    fun voices(ctx: Context): List<String> {
        val dirs = listOf(voicesDir(ctx), File(root(ctx), "embeddings"))
        val stamp = dirs.fold(17L) { acc, d -> acc * 31 + d.lastModified() }
        voicesCache?.let { if (stamp == voicesStamp) return it }
        return dirs.flatMap { d -> d.listFiles()?.toList() ?: emptyList() }
            .filter { it.isFile && it.name.endsWith(".safetensors", true) }
            .map { it.name.substringBeforeLast('.') }
            .distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
            .also { voicesCache = it; voicesStamp = stamp }
    }

    @Synchronized
    fun invalidateVoices() { voicesCache = null }

    private const val MAX_VOICE_BYTES = 64L * 1024 * 1024   // vozes têm poucos MB

    /** Confere o cabeçalho safetensors (tamanho coerente e JSON válido). */
    private fun looksLikeSafetensors(f: File): Boolean {
        if (f.length() < 1024) return false
        return try {
            f.inputStream().use { s ->
                val lenBytes = ByteArray(8)
                if (s.read(lenBytes) != 8) return false
                var len = 0L
                for (i in 7 downTo 0) len = (len shl 8) or (lenBytes[i].toLong() and 0xff)
                if (len < 2 || len > 1_000_000 || 8 + len > f.length()) return false
                val head = ByteArray(len.toInt())
                var off = 0
                while (off < head.size) { val n = s.read(head, off, head.size - off); if (n < 0) return false; off += n }
                val json = org.json.JSONObject(String(head, Charsets.UTF_8))
                // cada tensor precisa caber dentro do arquivo
                val dataLen = f.length() - 8 - len
                for (k in json.keys()) {
                    if (k == "__metadata__") continue
                    val offs = json.getJSONObject(k).getJSONArray("data_offsets")
                    if (offs.getLong(0) < 0 || offs.getLong(1) < offs.getLong(0) || offs.getLong(1) > dataLen) return false
                }
                true
            }
        } catch (_: Exception) { false }
    }

    /** Vozes importadas pelo usuário (as do modelo não podem ser removidas). */
    fun importedVoices(ctx: Context): List<String> =
        File(ctx.filesDir, "imported.txt").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()

    /** Copia um .safetensors escolhido pelo usuário. Devolve o nome da voz. */
    fun importVoice(ctx: Context, uri: Uri, wantedName: String?): String {
        var display = wantedName?.trim().orEmpty()
        if (display.isEmpty()) {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) display = c.getString(0) ?: ""
            }
            display = display.substringBeforeLast('.')
        }
        var name = VOICE_NAME.replace(display, "").trim().take(40).trim().ifEmpty { "Minha voz" }
        // nunca sobrescreve uma voz que veio com o app (senão "remover" apagaria a original)
        val builtIn = voices(ctx).filter { it !in importedVoices(ctx) }.map { it.lowercase() }.toSet()
        if (name.lowercase() in builtIn) {
            var i = 2
            while ("$name $i".lowercase() in builtIn) i++
            name = "$name $i"
        }
        val dir = voicesDir(ctx).apply { mkdirs() }
        val out = File(dir, "$name.safetensors")
        val tmp = File(dir, "$name.part")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_VOICE_BYTES) { o.close(); tmp.delete(); throw IllegalArgumentException("arquivo grande demais para ser uma voz") }
                    o.write(buf, 0, n)
                }
            }
        } ?: throw IllegalStateException("não consegui abrir o arquivo")
        // arquivo corrompido ou que não é voz não chega ao motor (evita travar a síntese)
        if (!looksLikeSafetensors(tmp)) {
            tmp.delete()
            throw IllegalArgumentException("o arquivo não parece ser uma voz .safetensors")
        }
        out.delete()
        if (!tmp.renameTo(out)) { tmp.delete(); throw IllegalStateException("não consegui gravar a voz") }
        invalidateVoices()
        val imp = importedVoices(ctx).toMutableList()
        if (name !in imp) imp.add(name)
        File(ctx.filesDir, "imported.txt").writeText(imp.joinToString("\n"))
        return name
    }

    fun removeVoice(ctx: Context, name: String): Boolean {
        if (name !in importedVoices(ctx)) return false
        val f = File(voicesDir(ctx), "$name.safetensors")
        // só apaga dentro da pasta de vozes
        if (f.canonicalFile.parentFile != voicesDir(ctx).canonicalFile) return false
        f.delete()
        invalidateVoices()
        File(ctx.filesDir, "imported.txt").writeText(importedVoices(ctx).filter { it != name }.joinToString("\n"))
        return true
    }
}
