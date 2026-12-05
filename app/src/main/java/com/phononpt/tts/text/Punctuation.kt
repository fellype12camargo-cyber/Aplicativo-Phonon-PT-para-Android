package com.phononpt.tts.text

/**
 * Leitura de pontuação e símbolos, por nível (como no NVDA):
 * 0 Nenhuma, 1 Alguma, 2 Maioria, 3 Toda.
 *
 * Um símbolo é falado quando o nível escolhido é maior ou igual ao nível dele.
 * Os sinais que dão entonação (. , ! ? ; :) continuam no texto depois do nome,
 * para a voz manter a pausa.
 */
object Punctuation {

    enum class Level { NONE, SOME, MOST, ALL }

    private data class Sym(val name: String, val level: Level, val keepForProsody: Boolean = false)

    private val SYMBOLS: Map<Char, Sym> = mapOf(
        // Alguma
        '@' to Sym("arroba", Level.SOME), '#' to Sym("cerquilha", Level.SOME), '$' to Sym("cifrão", Level.SOME),
        '%' to Sym("por cento", Level.SOME), '&' to Sym("e comercial", Level.SOME), '*' to Sym("asterisco", Level.SOME),
        '/' to Sym("barra", Level.SOME), '\\' to Sym("barra invertida", Level.SOME), '_' to Sym("sublinhado", Level.SOME),
        '+' to Sym("mais", Level.SOME), '=' to Sym("igual", Level.SOME), '<' to Sym("menor", Level.SOME),
        '>' to Sym("maior", Level.SOME), '|' to Sym("barra vertical", Level.SOME), '~' to Sym("til", Level.SOME),
        '^' to Sym("circunflexo", Level.SOME), '`' to Sym("acento grave", Level.SOME), '°' to Sym("grau", Level.SOME),
        '§' to Sym("parágrafo", Level.SOME), '•' to Sym("marcador", Level.SOME), '€' to Sym("euro", Level.SOME),
        '£' to Sym("libra", Level.SOME), '×' to Sym("vezes", Level.SOME), '÷' to Sym("dividido por", Level.SOME),
        // Maioria
        '(' to Sym("abre parênteses", Level.MOST), ')' to Sym("fecha parênteses", Level.MOST),
        '[' to Sym("abre colchetes", Level.MOST), ']' to Sym("fecha colchetes", Level.MOST),
        '{' to Sym("abre chaves", Level.MOST), '}' to Sym("fecha chaves", Level.MOST),
        '"' to Sym("aspas", Level.MOST), '“' to Sym("abre aspas", Level.MOST), '”' to Sym("fecha aspas", Level.MOST),
        '\'' to Sym("apóstrofo", Level.MOST), '‘' to Sym("abre aspas simples", Level.MOST), '’' to Sym("apóstrofo", Level.MOST),
        '-' to Sym("hífen", Level.MOST), '–' to Sym("traço", Level.MOST), '—' to Sym("travessão", Level.MOST),
        ';' to Sym("ponto e vírgula", Level.MOST, true), ':' to Sym("dois pontos", Level.MOST, true),
        // Toda
        '.' to Sym("ponto", Level.ALL, true), ',' to Sym("vírgula", Level.ALL, true),
        '!' to Sym("exclamação", Level.ALL, true), '?' to Sym("interrogação", Level.ALL, true),
        '…' to Sym("reticências", Level.ALL, true), '¡' to Sym("exclamação invertida", Level.ALL),
        '¿' to Sym("interrogação invertida", Level.ALL),
    )

    /** Nome de um símbolo isolado (usado ao soletrar), ou null. */
    fun nameOf(c: Char): String? = SYMBOLS[c]?.name

    fun process(text: String, level: Level): String {
        if (level == Level.NONE) return text
        val sb = StringBuilder(text.length + 16)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val sym = SYMBOLS[c]
            // "..." vira reticências; hífen dentro de palavra ("guarda-chuva") não é lido
            if (c == '.' && text.startsWith("...", i) && level >= Level.ALL) {
                sb.append(" reticências… "); i += 3; continue
            }
            if (sym == null || level < sym.level ||
                (c == '-' && i > 0 && i + 1 < text.length && text[i - 1].isLetter() && text[i + 1].isLetter())) {
                sb.append(c); i++; continue
            }
            sb.append(' ').append(sym.name)
            if (sym.keepForProsody) sb.append(c)
            sb.append(' ')
            i++
        }
        return sb.toString().replace(Regex(" {2,}"), " ").trim()
    }
}
