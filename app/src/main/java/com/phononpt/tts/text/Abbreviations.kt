package com.phononpt.tts.text

/**
 * Expansão de abreviaturas comuns em português (formais, unidades e internetês).
 * Só palavras inteiras são trocadas, para não estragar palavras maiores.
 */
object Abbreviations {

    // (abreviatura, por extenso, diferencia maiúsculas?)
    private val TABLE: List<Triple<String, String, Boolean>> = listOf(
        // formais (com ponto)
        Triple("Sr.", "senhor", true), Triple("Sra.", "senhora", true), Triple("Srta.", "senhorita", true),
        Triple("Srs.", "senhores", true), Triple("Dr.", "doutor", true), Triple("Dra.", "doutora", true),
        Triple("Drs.", "doutores", true), Triple("Prof.", "professor", true), Triple("Profa.", "professora", true),
        Triple("Exmo.", "excelentíssimo", true), Triple("Exma.", "excelentíssima", true), Triple("V.Sa.", "vossa senhoria", true),
        Triple("etc.", "etcétera", false), Triple("pág.", "página", false), Triple("págs.", "páginas", false),
        Triple("p. ex.", "por exemplo", false), Triple("tel.", "telefone", false), Triple("cel.", "celular", false),
        Triple("av.", "avenida", false), Triple("apto.", "apartamento", false), Triple("obs.", "observação", false),
        Triple("aprox.", "aproximadamente", false), Triple("máx.", "máximo", false), Triple("mín.", "mínimo", false),
        Triple("séc.", "século", false), Triple("cap.", "capítulo", false), Triple("vol.", "volume", false),
        Triple("depto.", "departamento", false), Triple("Ltda.", "limitada", true), Triple("S.A.", "esse á", true),
        Triple("nº", "número", false), Triple("n.º", "número", false), Triple("Nº", "número", true),
        // unidades (depois dos números já escritos por extenso)
        Triple("km/h", "quilômetros por hora", false), Triple("km", "quilômetros", true), Triple("kg", "quilos", true),
        Triple("cm", "centímetros", true), Triple("mm", "milímetros", true), Triple("ml", "mililitros", true),
        Triple("GB", "gigabytes", true), Triple("MB", "megabytes", true), Triple("KB", "kilobytes", true),
        Triple("TB", "terabytes", true), Triple("min", "minutos", true), Triple("seg", "segundos", true), Triple("Mbps", "megabits por segundo", true), Triple("GHz", "gigahertz", true),
        // internetês
        Triple("vc", "você", false), Triple("vcs", "vocês", false), Triple("tb", "também", false), Triple("tbm", "também", false),
        Triple("pq", "porque", false), Triple("hj", "hoje", false), Triple("obg", "obrigado", false), Triple("obgd", "obrigado", false),
        Triple("vlw", "valeu", false), Triple("blz", "beleza", false), Triple("msg", "mensagem", false), Triple("td", "tudo", false),
        Triple("tds", "todos", false), Triple("cmg", "comigo", false), Triple("ctz", "certeza", false), Triple("mto", "muito", false),
        Triple("sdds", "saudades", false), Triple("bjs", "beijos", false), Triple("abs", "abraços", false), Triple("qdo", "quando", false),
        Triple("qto", "quanto", false), Triple("tmj", "tamo junto", false), Triple("pfv", "por favor", false), Triple("pfvr", "por favor", false),
        Triple("dps", "depois", false), Triple("agr", "agora", false), Triple("fds", "fim de semana", false), Triple("q", "que", true),
    )

    private val RULES: List<Pair<Regex, String>> = TABLE.map { (abbr, full, caseSensitive) ->
        val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        // borda: não pode haver letra/dígito colado antes ou depois
        Regex("""(?<![\p{L}\p{N}])""" + Regex.escape(abbr) + """(?![\p{L}\p{N}])""", opts) to full
    }

    private val LAUGH_K = Regex("""(?<![\p{L}])[kK]{3,}(?![\p{L}])""")
    private val LAUGH_RS = Regex("""(?<![\p{L}])(?:rs){2,}(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val LAUGH_HA = Regex("""(?<![\p{L}])(?:ha|hah|he|hu){3,}h?(?![\p{L}])""", RegexOption.IGNORE_CASE)

    fun process(input: String): String {
        var text = input
        for ((re, full) in RULES) {
            if (re.containsMatchIn(text)) text = re.replace(text, Regex.escapeReplacement(full))
        }
        text = LAUGH_K.replace(text, "risos")
        text = LAUGH_RS.replace(text, "risos")
        text = LAUGH_HA.replace(text, "risos")
        return text
    }
}
