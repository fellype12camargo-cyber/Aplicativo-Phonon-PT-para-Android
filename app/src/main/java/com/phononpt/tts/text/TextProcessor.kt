package com.phononpt.tts.text

/**
 * Prepara o texto para o Phonon e o divide em trechos.
 *
 * Ordem: dicionário do usuário -> letra sozinha -> correções embutidas -> emoji
 * -> hora/data/números -> abreviaturas -> letras soltas -> pontuação -> trechos.
 */
object TextProcessor {

    enum class Numbers { WORDS, DIGITS, OFF }

    /** Pausas de entonação: NATURAL deixa o modelo decidir. */
    enum class Pauses(val shortMs: Int, val longMs: Int) {
        NATURAL(0, 0), SHORT(40, 140), MEDIUM(110, 320), LONG(220, 650)
    }

    data class Options(
        val emoji: Emoji.Mode = Emoji.Mode.NAME,
        val punctuation: Punctuation.Level = Punctuation.Level.NONE,
        val numbers: Numbers = Numbers.WORDS,
        val pauses: Pauses = Pauses.NATURAL,
        val abbreviations: Boolean = true,
        val splitLong: Boolean = true,
        val dictionary: PronunciationDictionary = PronunciationDictionary.EMPTY,
    )

    /**
     * Um trecho a sintetizar. pauseAfterMs > 0 = silêncio inserido depois;
     * trimTail = cortar o silêncio final do modelo (quando a pausa é controlada aqui).
     */
    data class Chunk(val text: String, val pauseAfterMs: Int, val trimTail: Boolean)

    private const val SPLIT_MIN = 220
    private val SENTENCE_END = Regex("""(?<=[.!?…])\s+(?=\S)|\n+""")
    private val CLAUSE = Regex("""(?<=[.!?…;:,])\s+|\n+""")
    private val ONLY_SYMBOLS = Regex("""^[\s\p{P}\p{S}]*$""")
    private val SPACES = Regex("""\s{2,}""")

    // espaços "especiais" (sem quebra, finos...) e caracteres invisíveis que o TalkBack
    // e alguns apps mandam; sem isso "S\u00A0maiúsculo" não era reconhecido
    private val ODD_SPACES = Regex("[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]")
    private val INVISIBLE = Regex("[\u200B\u2060\uFEFF\u00AD]")

    fun normalize(input: String, o: Options): String {
        var text = INVISIBLE.replace(ODD_SPACES.replace(input, " "), "")
        if (o.dictionary.size > 0) text = o.dictionary.apply(text)
        PtBr.singleLetter(text)?.let { return it }
        text = Corrections.apply(text)
        // um único símbolo (ex.: TalkBack lendo caractere por caractere)
        val t = text.trim()
        if (t.length == 1 && !t[0].isLetterOrDigit()) {
            Punctuation.nameOf(t[0])?.let { return it }
        }
        text = Emoji.process(text, o.emoji)
        text = when (o.numbers) {
            Numbers.WORDS -> PtBr.normalizeNumbers(PtBr.normalizeDateTime(text))
            Numbers.DIGITS -> PtBr.digitsMode(text)
            Numbers.OFF -> text
        }
        if (o.abbreviations) text = Abbreviations.process(text)
        text = PtBr.lettersInText(text)
        text = Punctuation.process(text, o.punctuation)
        return SPACES.replace(text, " ").trim()
    }

    fun process(input: String, o: Options): List<Chunk> {
        val text = normalize(input, o)
        if (text.isEmpty() || ONLY_SYMBOLS.matches(text)) return emptyList()
        val raw = when {
            o.pauses != Pauses.NATURAL -> clauses(text, o.pauses)
            !o.splitLong || text.length < SPLIT_MIN -> listOf(Chunk(text, 0, false))
            else -> sentences(text).map { Chunk(it, 0, false) }
        }
        return headStart(raw).mapNotNull { c -> forModel(c.text)?.let { c.copy(text = it) } }
    }

    /**
     * Resposta mais rápida em textos longos: o primeiro trecho é cortado numa frase
     * (ou, se não houver, numa vírgula) para tocar logo. Textos até ~140 caracteres
     * seguem inteiros: partir uma frase curta deixava a fala "picotada", com
     * entonação de fim de frase em cada pedaço.
     */
    private fun headStart(chunks: List<Chunk>): List<Chunk> {
        val first = chunks.firstOrNull() ?: return chunks
        val t = first.text
        if (t.length < 140) return chunks
        var cut = -1
        for (i in 30..minOf(110, t.length - 30)) if (t[i] in ".!?…" && t[i + 1] == ' ') { cut = i + 1; break }
        if (cut < 0) for (i in 40..minOf(100, t.length - 30)) if (t[i] in ",;:" && t[i + 1] == ' ') { cut = i + 1; break }
        if (cut < 0) return chunks
        val head = t.substring(0, cut).trim()
        val rest = t.substring(cut).trim()
        if (head.isEmpty() || rest.isEmpty()) return chunks
        return listOf(Chunk(head, 0, false), first.copy(text = rest)) + chunks.drop(1)
    }


    // caracteres de controle, metades soltas de emoji (surrogates) e uso privado:
    // podiam fazer a biblioteca do Phonon falhar ou travar ao varrer a tela/digitar
    private val UNSAFE = Regex("[\\p{Cc}\\p{Cs}\\p{Co}\\p{Cn}]")
    private val LONG_RUN = Regex("""[^\s]{41,}""")
    private val HAS_WORD = Regex("""[\p{L}\p{N}]""")

    /**
     * Última limpeza antes do modelo. Devolve null se não sobrar nada para falar.
     * - remove caracteres que o modelo não sabe tratar;
     * - quebra "palavras" enormes (links, códigos) em pedaços;
     * - termina frases curtas com ponto: palavras soltas como "Cancelar" ou uma
     *   letra soletrada às vezes saíam trocadas ("Cessalar", "Cesse"); com o ponto
     *   o modelo entende que é uma frase completa e pronuncia certo.
     */
    fun forModel(input: String): String? {
        var t = UNSAFE.replace(input, " ")
        t = LONG_RUN.replace(t) { m -> m.value.chunked(20).joinToString(" ") }
        t = SPACES.replace(t, " ").trim()
        if (!HAS_WORD.containsMatchIn(t)) return null
        val words = t.count { it == ' ' } + 1
        if (words <= 3 && t.last().isLetterOrDigit()) t += "."
        return t
    }

    /** Divide textos longos em frases (a primeira começa a tocar mais cedo). */
    private fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        var cur = StringBuilder()
        for (piece in SENTENCE_END.split(text)) {
            if (piece.isBlank()) continue
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(piece.trim())
            if (cur.length >= 40) { out.add(cur.toString()); cur = StringBuilder() }
        }
        if (cur.isNotEmpty()) {
            if (out.isNotEmpty() && cur.length < 15) out[out.size - 1] = out.last() + " " + cur
            else out.add(cur.toString())
        }
        return out.ifEmpty { listOf(text) }
    }

    /** Divide em orações e define a pausa depois de cada uma. */
    private fun clauses(text: String, p: Pauses): List<Chunk> = clauses(text, p.shortMs, p.longMs)

    /** shortMs/longMs: pausa depois de vírgula / de ponto. */

    private fun clauses(text: String, shortMs: Int, longMs: Int): List<Chunk> {
        val parts = CLAUSE.split(text).map { it.trim() }.filter { it.isNotEmpty() && !ONLY_SYMBOLS.matches(it) }
        if (parts.isEmpty()) return emptyList()
        return parts.mapIndexed { i, part ->
            val last = i == parts.size - 1
            val pause = when {
                last -> 0
                part.last() in ".!?…" -> longMs
                else -> shortMs
            }
            Chunk(part, pause, trimTail = !last)
        }
    }
}
