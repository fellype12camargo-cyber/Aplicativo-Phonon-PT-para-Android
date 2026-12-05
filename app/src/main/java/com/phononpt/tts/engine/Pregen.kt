package com.phononpt.tts.engine

/**
 * Frases geradas com antecedência (uma vez por voz, guardadas no cache de áudio):
 * tudo que aparece ao digitar e as palavras que os leitores de tela (TalkBack,
 * Jieshuo, Prudence, Falador Ciata...) repetem ao varrer a tela.
 */
object Pregen {
    private val letters = ('a'..'z').map { it.toString() } + ('A'..'Z').map { it.toString() } +
        listOf("ç", "Ç", "á", "é", "í", "ó", "ú", "â", "ê", "ô", "ã", "õ", "à")
    private val digits = ('0'..'9').map { it.toString() }
    private val symbols = listOf(".", ",", "?", "!", "@", "#", "$", "%", "&", "*", "(", ")", "-", "_",
        "+", "=", "/", ":", ";", "\"", "'", " ")
    private val words = listOf(
        // teclado e edição
        "Espaço", "Apagar", "Excluir", "Enter", "Nova linha", "Shift", "Maiúsculas", "Símbolos",
        "Emoji", "Ponto", "Vírgula", "Selecionado", "Copiado", "Colado", "Recortado", "Sem texto",
        "Campo de edição", "Caixa de edição", "Editando", "Teclado", "Ocultar teclado",
        // papéis e estados
        "Botão", "Link", "Título", "Imagem", "Sem rótulo", "Caixa de seleção", "Marcado", "Não marcado",
        "Desmarcado", "Ativado", "Desativado", "Ligado", "Desligado", "Interruptor", "Guia", "Lista",
        "Menu", "Menu suspenso", "Controle deslizante", "Expandido", "Recolhido", "Desabilitado",
        "Botão de opção", "Fim da lista", "Início da lista", "Em", "de",
        // dicas e navegação
        "Toque duas vezes para ativar", "Toque duas vezes e mantenha pressionado",
        "Toque duas vezes para alternar", "Toque duas vezes para editar", "Toque duas vezes para selecionar",
        "Voltar", "Início", "Tela inicial", "Recentes", "Apps recentes", "Notificações",
        "Configurações rápidas", "Mais opções", "Pesquisar", "Fechar", "Cancelar", "OK", "Sim", "Não",
        "Enviar", "Salvar", "Abrir", "Compartilhar", "Ajuda", "Configurações", "Mensagem", "Mensagens",
        "Desbloquear", "Tela bloqueada", "Rolagem", "Página", "Janela", "Alerta", "Carregando",
        // aparelho
        "Wi-Fi", "Bluetooth", "Bateria", "Modo avião", "Lanterna", "Volume", "Hora", "Data",
        "Telefone", "Câmera", "Galeria", "WhatsApp", "Contatos", "Chamada", "Desligar",
    )

    // combinações que os leitores de tela falam inteiras ("Cancelar, botão"): como a frase vai
    // inteira ao modelo (sem pausas artificiais), ela precisa estar pronta no cache
    private val roles = listOf("Cancelar", "OK", "Voltar", "Salvar", "Enviar", "Fechar", "Abrir", "Pesquisar",
        "Configurações", "Mais opções", "Sim", "Não", "Compartilhar", "Excluir", "Editar", "Menu", "Início", "Ajuda")
    private val combos = roles.map { "$it, botão" } + listOf(
        "Ligado, interruptor", "Desligado, interruptor", "Marcado, caixa de seleção", "Não marcado, caixa de seleção",
        "Wi-Fi, ativado", "Bluetooth, ativado", "Wi-Fi, desativado", "Bluetooth, desativado",
        "Campo de edição, vazio", "Pesquisar, campo de edição", "Imagem, botão", "Sem rótulo, botão",
        "Segunda-feira", "Terça-feira", "Quarta-feira", "Quinta-feira", "Sexta-feira", "Sábado", "Domingo",
        "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho", "Julho", "Agosto", "Setembro", "Outubro",
        "Novembro", "Dezembro",
    ) + (10..31).map { it.toString() } + listOf("40", "50", "60", "70", "80", "90", "100")

    /** Textos brutos a gerar (passam pelo mesmo processamento das falas normais). */
    val phrases: List<String> = letters + digits + symbols + words + combos
}
