package com.phononpt.tts.text

import android.content.Context
import java.io.File

/**
 * Nomes oficiais de emojis em português (Unicode CLDR, a lista mais recente na hora de
 * gerar o APK). O build.bat baixa os arquivos "annotations" e "annotationsDerived" do
 * CLDR para assets/unicode; na primeira execução eles são lidos e guardados numa
 * tabela compacta, que as próximas execuções carregam em poucos milissegundos.
 * Sem esses arquivos, o app usa a tabela que já vem no código.
 */
object EmojiData {
    private const val CACHE_VERSION = 1
    private val ENTRY = Regex("""<annotation cp="([^"]+)" type="tts"[^>]*>([^<]*)</annotation>""")
    private val FILES = listOf("unicode/annotations-pt.xml", "unicode/annotationsDerived-pt.xml")

    @Volatile var names: Map<String, String> = emptyMap()
        private set

    /** Carrega (ou cria) a tabela. Chamar fora da thread principal. */
    fun load(ctx: Context) {
        if (names.isNotEmpty()) return
        try {
            val present = FILES.any { f -> try { ctx.assets.open(f).close(); true } catch (_: Exception) { false } }
            if (!present) return
            val upd = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime } catch (_: Exception) { 0L }
            val stamp = "v$CACHE_VERSION:$upd"
            val cache = File(ctx.filesDir, "emoji-pt.tsv")
            if (cache.isFile) {
                cache.bufferedReader().use { r ->
                    if (r.readLine() == stamp) { names = readTable(r.lineSequence()); return }
                }
            }
            val map = HashMap<String, String>(6000)
            for (f in FILES) {
                try {
                    ctx.assets.open(f).bufferedReader().use { r -> parse(r.lineSequence(), map) }
                } catch (_: Exception) {}
            }
            if (map.isEmpty()) return
            names = map
            val tmp = File(cache.path + ".tmp")
            tmp.bufferedWriter().use { w ->
                w.write(stamp); w.newLine()
                for ((k, v) in map) { w.write(k); w.write("\t"); w.write(v); w.newLine() }
            }
            tmp.renameTo(cache)
        } catch (_: Throwable) {}
    }

    private fun readTable(lines: Sequence<String>): Map<String, String> {
        val m = HashMap<String, String>(6000)
        for (l in lines) {
            val t = l.indexOf('\t')
            if (t > 0) m[l.substring(0, t)] = l.substring(t + 1)
        }
        return m
    }

    /** Lê as linhas <annotation cp="😀" type="tts">rosto risonho</annotation>. */
    fun parse(lines: Sequence<String>, into: MutableMap<String, String>) {
        for (l in lines) {
            val m = ENTRY.find(l) ?: continue
            val key = normalize(unescape(m.groupValues[1]))
            val name = unescape(m.groupValues[2]).trim()
            if (key.isNotEmpty() && name.isNotEmpty()) into[key] = name
        }
    }

    /** Chave sem seletores de variação (FE0E/FE0F), para casar com qualquer forma do emoji. */
    fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (cp != 0xFE0E && cp != 0xFE0F) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    private fun unescape(s: String) = if ('&' !in s) s else
        s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")

    /** Só para testes. */
    internal fun setForTest(m: Map<String, String>) { names = m }
}
