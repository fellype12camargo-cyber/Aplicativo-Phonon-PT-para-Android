package com.phononpt.tts.update

/**
 * Histórico de atualizações do Phonon PT, mostrado em "Atualizações > Novidades".
 * Cada versão nova entra no topo da lista, com a data e o que mudou.
 */
object UpdateLog {

    data class Release(val version: String, val date: String, val notes: List<String>)

    val RELEASES = listOf(
        Release("2.1.2", "04/12/2026", listOf(
            "Novo sistema de atualizações: histórico de novidades de cada versão e verificação de atualização.",
            "Otimização do volume: nova opção Normal 2, que não distorce. O ganho é limitado pelos picos da voz e um limitador suave evita estouro.",
            "Nova opção \"Clone sua voz na Gradium\": abre o Gradium Studio para a Clonagem Instantânea.",
            "Respostas mais rápidas ao varrer a tela e digitar: letras, números e palavras comuns saem do cache ainda mais cedo.",
        )),
        Release("2.0.1", "01/12/2026", listOf(
            "Emojis lidos pelos nomes oficiais do Unicode (CLDR) em português; bandeiras dizem o nome do país.",
            "Frases deixam de ser picotadas: sem pausas artificiais nas vírgulas e com reserva de áudio em textos longos.",
            "Início da fala mais rápido em textos longos.",
        )),
        Release("2.0", "", listOf(
            "Cache de áudio em disco e pré-geração de letras, números e palavras de teclado e navegação.",
            "Reforço de processador (Android 12+) contra o atraso que volta depois de alguns segundos.",
        )),
        Release("1.1.1", "", listOf(
            "Menos travamentos e resposta mais rápida; parada imediata da fala interrompida.",
            "Taxa de amostragem configurável, de automática até 96 kHz.",
        )),
        Release("1.1", "", listOf(
            "Correção de travamentos ao varrer a tela e digitar.",
            "Opções: mostrar ícone na tela inicial, TTS alternativo e API de TTS mais recente.",
        )),
        Release("1.0.2", "", listOf(
            "Troca de voz instantânea, também com Jieshuo, Prudence, Falador Ciata e outros leitores.",
            "Opção Otimização do volume e correção da letra S soletrada.",
        )),
    )

    fun text(): String = RELEASES.joinToString("\n\n") { r ->
        "Versão ${r.version}${if (r.date.isNotEmpty()) " (${r.date})" else ""}\n" + r.notes.joinToString("\n") { "• $it" }
    }
}
