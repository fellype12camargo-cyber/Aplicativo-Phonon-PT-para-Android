package com.phononpt.tts.text

/**
 * Dicionário de pronúncia do usuário.
 * Cada entrada troca um texto por outro antes de qualquer outro processamento.
 */
data class DictEntry(
    val pattern: String,
    val replacement: String,
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = true,
    val isRegex: Boolean = false,
    val enabled: Boolean = true,
)

class PronunciationDictionary(entries: List<DictEntry>) {

    private val compiled: List<Pair<Regex, String>> = entries.asSequence()
        .filter { it.enabled && it.pattern.isNotEmpty() && it.pattern.length <= MAX_PATTERN && it.replacement.length <= MAX_REPLACEMENT }
        .take(MAX_ENTRIES).toList().mapNotNull { e ->
        try {
            val body = if (e.isRegex) e.pattern else Regex.escape(e.pattern)
            val full = if (e.wholeWord && !e.isRegex) """(?<![\p{L}\p{N}])$body(?![\p{L}\p{N}])""" else body
            val opts = if (e.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            // substituição literal, exceto em regex (onde $1, $2... funcionam)
            Regex(full, opts) to (if (e.isRegex) e.replacement else Regex.escapeReplacement(e.replacement))
        } catch (_: Exception) {
            null  // expressão inválida: ignora a entrada
        }
    }

    val size get() = compiled.size

    fun apply(input: String): String {
        var text = input
        for ((re, rep) in compiled) {
            // Expressão regular mal feita pode travar o motor (backtracking sem fim).
            // Cada entrada tem um limite de tempo; se passar, é pulada.
            text = try {
                val out = re.replace(TimedText(text, System.nanoTime() + REGEX_LIMIT_NS), rep)
                if (out.length > MAX_OUTPUT) text else out
            } catch (_: Exception) { text }
        }
        return text
    }

    /** Texto que lança exceção se o regex demorar demais para percorrê-lo. */
    private class TimedText(private val s: CharSequence, private val deadline: Long) : CharSequence {
        override val length get() = s.length
        override fun get(index: Int): Char {
            if (System.nanoTime() > deadline) throw IllegalStateException("regex lento")
            return s[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = TimedText(s.subSequence(startIndex, endIndex), deadline)
        override fun toString() = s.toString()
    }

    companion object {
        val EMPTY = PronunciationDictionary(emptyList())
        const val MAX_ENTRIES = 5000
        const val MAX_PATTERN = 500
        const val MAX_REPLACEMENT = 1000
        const val MAX_OUTPUT = 20_000
        private const val REGEX_LIMIT_NS = 50_000_000L   // 50 ms por entrada
    }
}
