package com.phononpt.tts.text

/**
 * Números, datas, horas e letras em português do Brasil, por extenso.
 *
 * O normalizador interno do Phonon lia "105" como "cem cinco" e "200" como
 * "dois cem"; por isso tudo é escrito por extenso antes de chegar ao modelo.
 * Mesmas regras do add-on do NVDA (ptbr.py), portadas para Kotlin.
 */
object PtBr {

    private val UNITS = arrayOf(
        "zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove",
        "dez", "onze", "doze", "treze", "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove"
    )
    private val TENS = arrayOf("", "", "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa")
    private val HUNDREDS = arrayOf(
        "", "cento", "duzentos", "trezentos", "quatrocentos", "quinhentos",
        "seiscentos", "setecentos", "oitocentos", "novecentos"
    )
    private val DIGITS = arrayOf("zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove")

    private fun unit(n: Int, fem: Boolean) = when {
        fem && n == 1 -> "uma"
        fem && n == 2 -> "duas"
        else -> UNITS[n]
    }

    private fun below1000(n: Int, fem: Boolean): String {
        if (n < 20) return unit(n, fem)
        if (n < 100) {
            val t = n / 10; val u = n % 10
            return TENS[t] + if (u == 0) "" else " e " + unit(u, fem)
        }
        if (n == 100) return "cem"
        val h = n / 100; val rest = n % 100
        var word = HUNDREDS[h]
        if (fem && h >= 2) word = word.dropLast(2) + "as"  // duzentas, trezentas...
        return word + if (rest == 0) "" else " e " + below1000(rest, fem)
    }

    private val SCALES = listOf(
        Triple(1_000_000_000_000L, "trilhão", "trilhões"),
        Triple(1_000_000_000L, "bilhão", "bilhões"),
        Triple(1_000_000L, "milhão", "milhões"),
        Triple(1_000L, "mil", "mil"),
    )

    /** Inteiro por extenso (até 999 trilhões). fem = true para "uma", "duas", "duzentas". */
    fun numberToWords(value: Long, fem: Boolean = false): String {
        if (value < 0) return "menos " + numberToWords(-value, fem)
        if (value < 1000) return below1000(value.toInt(), fem)
        if (value >= 1_000_000_000_000_000L) return digitsToWords(value.toString())
        val groups = ArrayList<Pair<Long, String>>()
        var rest = value
        for ((scale, sing, plur) in SCALES) {
            val g = rest / scale
            rest %= scale
            if (g == 0L) continue
            val txt = if (scale == 1000L) {
                if (g == 1L) "mil" else below1000(g.toInt(), fem) + " mil"
            } else {
                if (g == 1L) "um $sing" else below1000(g.toInt(), false) + " " + plur
            }
            groups.add(g to txt)
        }
        if (rest > 0) groups.add(rest to below1000(rest.toInt(), fem))
        if (groups.size == 1) return groups[0].second
        // "e" antes do último grupo quando ele é < 100 ou centena redonda
        val (lastVal, lastTxt) = groups.last()
        val joiner = if (lastVal < 100 || lastVal % 100 == 0L) " e " else " "
        return groups.dropLast(1).joinToString(" ") { it.second } + joiner + lastTxt
    }

    fun numberToWords(value: Int, fem: Boolean = false) = numberToWords(value.toLong(), fem)

    fun digitsToWords(digits: String): String =
        digits.filter { it.isDigit() }.map { DIGITS[it - '0'] }.joinToString(" ")

    // ---------------------------------------------------------------- ordinais

    private val ORD_UNITS = arrayOf("", "primeiro", "segundo", "terceiro", "quarto", "quinto", "sexto", "sétimo", "oitavo", "nono")
    private val ORD_TENS = arrayOf("", "décimo", "vigésimo", "trigésimo", "quadragésimo", "quinquagésimo",
        "sexagésimo", "septuagésimo", "octogésimo", "nonagésimo")
    private val ORD_HUNDREDS = arrayOf("", "centésimo", "ducentésimo", "trecentésimo", "quadringentésimo", "quingentésimo",
        "sexcentésimo", "septingentésimo", "octingentésimo", "noningentésimo")

    fun ordinalToWords(value: Int, fem: Boolean = false): String {
        if (value <= 0 || value >= 10000) return numberToWords(value, fem)
        var n = value
        val parts = ArrayList<Pair<String, Boolean>>()  // (palavra, flexiona no feminino?)
        val th = n / 1000; n %= 1000
        if (th > 0) {
            if (th > 1) parts.add(numberToWords(th) to false)
            parts.add("milésimo" to true)
        }
        val h = n / 100; n %= 100
        val t = n / 10; val u = n % 10
        if (h > 0) parts.add(ORD_HUNDREDS[h] to true)
        if (t > 0) parts.add(ORD_TENS[t] to true)
        if (u > 0) parts.add(ORD_UNITS[u] to true)
        return parts.joinToString(" ") { (w, flex) -> if (fem && flex) w.dropLast(1) + "a" else w }
    }

    // ---------------------------------------------------------------- letras

    val LETTERS: Map<Char, String> = mapOf(
        'a' to "á", 'b' to "bê", 'c' to "cê", 'd' to "dê", 'e' to "é", 'f' to "éfe", 'g' to "gê",
        'h' to "agá", 'i' to "í", 'j' to "jóta", 'k' to "cá", 'l' to "éle", 'm' to "ême",
        'n' to "êne", 'o' to "ó", 'p' to "pê", 'q' to "quê", 'r' to "érre", 's' to "éssi",
        't' to "tê", 'u' to "ú", 'v' to "vê", 'w' to "dáblio", 'x' to "xís", 'y' to "ípsilon",
        'z' to "zê",
        'á' to "á agudo", 'é' to "é agudo", 'í' to "í agudo", 'ó' to "ó agudo", 'ú' to "ú agudo",
        'â' to "á circunflexo", 'ê' to "ê circunflexo", 'ô' to "ô circunflexo",
        'ã' to "á til", 'õ' to "ó til", 'à' to "á crase", 'ü' to "ú trema", 'ç' to "cê cedilha",
        'ñ' to "êne til",
    )

    private val SINGLE_LETTER = Regex("""^(?:(maiúscul[oa])\s+)?(\p{L})(?:\s+(maiúscul[oa]))?[\s.,;:!?]*$""", RegexOption.IGNORE_CASE)

    // letra com "maiúsculo" no meio de um texto maior ("S maiúsculo. Toque duas vezes...")
    private val LETTER_CAP_AFTER = Regex("""(?<![\p{L}\p{N}])(\p{L})\s+(maiúscul[oa])(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val LETTER_CAP_BEFORE = Regex("""(?<![\p{L}])(maiúscul[oa])\s+(\p{L})(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    // consoante maiúscula sozinha ("Tecla S", "letra B"): vogais ficam de fora porque
    // "A", "E", "O" e "É" são palavras em português
    private val LONE_CAP_CONSONANT = Regex("""(?<![\p{L}\p{N}.'’-])([BCDFGHJKLMNPQRSTVWXYZÇ])(?![\p{L}\p{N}'’]|\.\p{L})""")

    /** Troca letras soltas dentro de um texto pelo nome delas (rode depois das abreviaturas). */
    fun lettersInText(input: String): String {
        var t = LETTER_CAP_AFTER.replace(input) { m ->
            LETTERS[m.groupValues[1].lowercase()[0]]?.let { "$it maiúsculo" } ?: m.value
        }
        t = LETTER_CAP_BEFORE.replace(t) { m ->
            LETTERS[m.groupValues[2].lowercase()[0]]?.let { "$it maiúsculo" } ?: m.value
        }
        t = LONE_CAP_CONSONANT.replace(t) { m -> LETTERS[m.value.lowercase()[0]] ?: m.value }
        return t
    }

    /** Letra sozinha ("R", "R maiúsculo") pelo nome; null se não for o caso. */
    fun singleLetter(text: String): String? {
        val m = SINGLE_LETTER.matchEntire(text.trim()) ?: return null
        val name = LETTERS[m.groupValues[2].lowercase()[0]] ?: return null
        val cap = m.groupValues[1].ifEmpty { m.groupValues[3] }
        return if (cap.isNotEmpty()) "$name maiúsculo" else name
    }

    // ---------------------------------------------------------------- hora e data

    private val MONTHS = arrayOf("", "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho",
        "agosto", "setembro", "outubro", "novembro", "dezembro")

    private val DATE_RE = Regex("""(?<![\d/])(\d{1,2})/(\d{1,2})/(\d{4}|\d{2})(?![\d/])""")
    private val TIME_RE = Regex("""(?<![\d:])([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?(?![\d:])""")

    private fun hoursWords(h: Int, mi: Int, s: Int?): String {
        val sb = StringBuilder(numberToWords(h, fem = true)).append(if (h == 1) " hora" else " horas")
        if (mi > 0) sb.append(" e ").append(numberToWords(mi)).append(if (mi == 1) " minuto" else " minutos")
        if (s != null && s > 0) sb.append(" e ").append(numberToWords(s)).append(if (s == 1) " segundo" else " segundos")
        return sb.toString()
    }

    fun normalizeDateTime(input: String): String {
        var text = DATE_RE.replace(input) { m ->
            val day = m.groupValues[1].toInt(); val month = m.groupValues[2].toInt()
            val yearRaw = m.groupValues[3]
            if (day !in 1..31 || month !in 1..12) return@replace m.value
            var y = yearRaw.toInt()
            if (yearRaw.length == 2) y += if (y < 70) 2000 else 1900
            val dayWords = if (day == 1) "primeiro" else numberToWords(day)
            "$dayWords de ${MONTHS[month]} de ${numberToWords(y)}"
        }
        text = TIME_RE.replace(text) { m ->
            hoursWords(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].ifEmpty { null }?.toInt())
        }
        return text
    }

    // ---------------------------------------------------------------- números em geral

    private const val NUM = """\d{1,3}(?:\.\d{3})+(?:,\d+)?|\d+(?:[.,]\d+)?"""
    private val CURRENCY_RE = Regex("""(R\$|US\$|\$|€)\s?($NUM)(?!\d)""")
    private val PERCENT_RE = Regex("""(?<![\d.,])($NUM)\s?%""")
    private val ORDINAL_RE = Regex("""(?<![\d.,])(\d{1,4})\s?([ºª°]|\.º|\.ª)(?!\w)""")
    private val HOURS_RE = Regex("""(?<![\d.,])(\d{1,2})h(?:([0-5]\d)(?:min)?)?(?![a-zA-Z])""")
    private val VERSION_RE = Regex("""(?<![\d.,])\d+(?:\.\d+){2,}(?!\d)""")
    private val RANGE_RE = Regex("""(?<![\d.,\-])(\d+)-(\d+)(?![\d\-])""")
    private val NEG_RE = Regex("""(?:(?<=^)|(?<=[\s(\[=:]))[-−–](?=\d)""")
    private val NUMBER_RE = Regex("""(?<![\d.,])($NUM)(?!\d)""")
    private val THOUSANDS_RE = Regex("""\d{1,3}(?:\.\d{3})+""")
    private val SPACES_RE = Regex("""[ \t]{2,}""")
    private val DIGIT_RUN = Regex("""\d+""")

    private val CURRENCY_NAMES = mapOf(
        "R$" to ("real" to "reais"), "US$" to ("dólar" to "dólares"),
        "$" to ("dólar" to "dólares"), "€" to ("euro" to "euros"),
    )

    private fun intWords(raw: String, fem: Boolean = false): String {
        val digits = raw.replace(".", "")
        if (digits.length > 1 && digits.startsWith("0")) return digitsToWords(digits)
        if (digits.length > 15) return digitsToWords(digits)
        return numberToWords(digits.toLong(), fem)
    }

    private fun decimalPart(dec: String) =
        if (dec.startsWith("0") || dec.length > 3) digitsToWords(dec) else numberToWords(dec.toInt())

    private fun numberText(raw: String): String {
        if (',' in raw) {
            val (i, d) = raw.split(",", limit = 2)
            return intWords(i) + " vírgula " + decimalPart(d)
        }
        if (THOUSANDS_RE.matches(raw)) return intWords(raw)
        if ('.' in raw) {
            val (i, d) = raw.split(".", limit = 2)
            return intWords(i) + " ponto " + decimalPart(d)
        }
        return intWords(raw)
    }

    private fun currency(m: MatchResult): String {
        val (sing, plur) = CURRENCY_NAMES.getValue(m.groupValues[1])
        val raw = m.groupValues[2]
        val intPart: String
        val cents: String
        when {
            ',' in raw -> raw.split(",", limit = 2).let { intPart = it[0]; cents = it[1] }
            Regex("""\d+\.\d{2}""").matches(raw) -> raw.split(".").let { intPart = it[0]; cents = it[1] }
            else -> { intPart = raw; cents = "" }
        }
        val value = intPart.replace(".", "").ifEmpty { "0" }.toLong()
        if (cents.length > 2) return numberText(raw) + " " + plur
        val parts = ArrayList<String>()
        if (value > 0 || cents.isEmpty()) parts.add("${numberToWords(value)} ${if (value == 1L) sing else plur}")
        if (cents.isNotEmpty()) {
            val c = cents.padEnd(2, '0').toInt()
            if (c > 0) parts.add("${numberToWords(c)} ${if (c == 1) "centavo" else "centavos"}")
        }
        return parts.joinToString(" e ")
    }

    private fun versionText(raw: String): String =
        if (THOUSANDS_RE.matches(raw)) raw else raw.split(".").joinToString(" ponto ") { intWords(it) }

    private fun rangeText(m: MatchResult): String {
        val a = m.groupValues[1]; val b = m.groupValues[2]
        return if (a.length >= 5 || b.length >= 5 || a.startsWith("0") || b.startsWith("0"))
            digitsToWords(a) + ", " + digitsToWords(b)  // telefone, CEP, código
        else intWords(a) + " a " + intWords(b)          // intervalo: "10-20"
    }

    /** Põe espaço quando o número estava grudado em letras ("MP3", "4K"). */
    private fun spaced(m: MatchResult, words: String): String {
        val src = m.range
        val s = sourceRef
        var out = words
        if (src.first > 0 && s[src.first - 1].isLetter()) out = " $out"
        if (src.last + 1 < s.length && s[src.last + 1].isLetter()) out = "$out "
        return out
    }

    // texto da passada atual (usado por spaced)
    private var sourceRef: CharSequence = ""

    private fun replaceSpaced(re: Regex, text: String, f: (MatchResult) -> String): String {
        sourceRef = text
        return re.replace(text) { m -> spaced(m, f(m)) }
    }

    @Synchronized
    fun normalizeNumbers(input: String): String {
        var text = CURRENCY_RE.replace(input) { currency(it) }
        text = PERCENT_RE.replace(text) { numberText(it.groupValues[1]) + " por cento" }
        text = ORDINAL_RE.replace(text) { m ->
            ordinalToWords(m.groupValues[1].toInt(), fem = 'ª' in m.groupValues[2])
        }
        text = HOURS_RE.replace(text) { m ->
            hoursWords(m.groupValues[1].toInt(), m.groupValues[2].ifEmpty { "0" }.toInt(), null)
        }
        text = replaceSpaced(VERSION_RE, text) { versionText(it.value) }
        text = replaceSpaced(RANGE_RE, text) { rangeText(it) }
        text = NEG_RE.replace(text, "menos ")
        text = replaceSpaced(NUMBER_RE, text) { numberText(it.groupValues[1]) }
        return SPACES_RE.replace(text, " ")
    }

    /** Modo "algarismo por algarismo": 2026 -> "dois zero dois seis". */
    @Synchronized
    fun digitsMode(input: String): String {
        val out = replaceSpaced(DIGIT_RUN, input) { digitsToWords(it.value) }
        return SPACES_RE.replace(out, " ")
    }
}
