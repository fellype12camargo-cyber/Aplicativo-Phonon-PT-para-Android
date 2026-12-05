package com.phononpt.tts.text

/**
 * Correções de pronúncia embutidas (palavras que o modelo Phonon lê errado).
 * Rodam depois do dicionário do usuário, que sempre tem prioridade.
 * O acento só serve para indicar à voz a vogal aberta; não muda o que o usuário vê.
 */
object Corrections {

    private val TABLE: List<Pair<String, String>> = listOf(
        "modo" to "módo",
        "modos" to "módos",
        // algumas vozes liam "Cessalar"; o acento marca a sílaba forte
        "cancelar" to "cancelár",
    )

    private val RULES = TABLE.map { (w, r) ->
        Regex("""(?<![\p{L}\p{N}])""" + Regex.escape(w) + """(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE) to r
    }

    fun apply(input: String): String {
        var t = input
        for ((re, r) in RULES) if (re.containsMatchIn(t)) t = re.replace(t, r)
        return t
    }
}
