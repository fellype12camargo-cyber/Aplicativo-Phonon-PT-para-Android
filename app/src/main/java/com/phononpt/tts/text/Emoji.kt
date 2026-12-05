package com.phononpt.tts.text

/**
 * Leitura de emoji em português.
 *
 * Os nomes seguem o padrão do Unicode CLDR em pt-BR para os emojis mais usados.
 * Emojis fora da tabela são falados como "emoji" (no modo "Ler o nome").
 * Tons de pele, seletores de variação e sequências unidas (ZWJ) são tratados.
 */
object Emoji {

    enum class Mode { NAME, GENERIC, IGNORE }

    private val NAMES: Map<String, String> = mapOf(
        // rostos
        "😀" to "rosto risonho", "😃" to "rosto risonho com olhos grandes", "😄" to "rosto risonho com olhos sorridentes",
        "😁" to "rosto radiante com olhos sorridentes", "😆" to "rosto risonho com olhos semicerrados", "😅" to "rosto risonho com gota de suor",
        "🤣" to "rolando no chão de rir", "😂" to "rosto chorando de rir", "🙂" to "rosto levemente sorridente",
        "🙃" to "rosto de cabeça para baixo", "😉" to "rosto piscando", "😊" to "rosto sorridente com olhos sorridentes",
        "😇" to "rosto sorridente com auréola", "🥰" to "rosto sorridente com corações", "😍" to "rosto sorridente com olhos de coração",
        "🤩" to "rosto deslumbrado", "😘" to "rosto mandando um beijo", "😗" to "rosto beijando", "😚" to "rosto beijando com olhos fechados",
        "😋" to "rosto saboreando comida", "😛" to "rosto mostrando a língua", "😜" to "rosto piscando e com língua para fora",
        "🤪" to "rosto bobo", "😝" to "rosto com olhos semicerrados e língua para fora", "🤑" to "rosto com cifrões",
        "🤗" to "rosto abraçando", "🤭" to "rosto com mão sobre a boca", "🤫" to "rosto pedindo silêncio", "🤔" to "rosto pensativo",
        "🤐" to "rosto com boca de zíper", "🤨" to "rosto com sobrancelha levantada", "😐" to "rosto neutro",
        "😑" to "rosto sem expressão", "😶" to "rosto sem boca", "😏" to "rosto com sorriso maroto", "😒" to "rosto aborrecido",
        "🙄" to "rosto revirando os olhos", "😬" to "rosto fazendo careta", "😮‍💨" to "rosto exalando", "🤥" to "rosto de mentiroso",
        "😌" to "rosto aliviado", "😔" to "rosto pensativo e triste", "😪" to "rosto sonolento", "🤤" to "rosto babando",
        "😴" to "rosto dormindo", "😷" to "rosto com máscara médica", "🤒" to "rosto com termômetro", "🤕" to "rosto com atadura na cabeça",
        "🤢" to "rosto nauseado", "🤮" to "rosto vomitando", "🤧" to "rosto espirrando", "🥵" to "rosto com calor", "🥶" to "rosto com frio",
        "🥴" to "rosto zonzo", "😵" to "rosto atordoado", "🤯" to "cabeça explodindo", "🤠" to "rosto com chapéu de caubói",
        "🥳" to "rosto festejando", "😎" to "rosto sorridente com óculos escuros", "🤓" to "rosto nerd", "🧐" to "rosto com monóculo",
        "😕" to "rosto confuso", "😟" to "rosto preocupado", "🙁" to "rosto levemente franzido", "☹" to "rosto franzido",
        "😮" to "rosto com boca aberta", "😯" to "rosto surpreso", "😲" to "rosto espantado", "😳" to "rosto ruborizado",
        "🥺" to "rosto implorando", "🥹" to "rosto segurando as lágrimas", "😦" to "rosto franzido com boca aberta",
        "😧" to "rosto angustiado", "😨" to "rosto amedrontado", "😰" to "rosto ansioso com gota de suor",
        "😥" to "rosto triste mas aliviado", "😢" to "rosto chorando", "😭" to "rosto chorando muito", "😱" to "rosto gritando de medo",
        "😖" to "rosto perplexo", "😣" to "rosto perseverante", "😞" to "rosto desapontado", "😓" to "rosto cabisbaixo com suor",
        "😩" to "rosto exausto", "😫" to "rosto cansado", "🥱" to "rosto bocejando", "😤" to "rosto bufando",
        "😡" to "rosto furioso", "😠" to "rosto zangado", "🤬" to "rosto xingando", "😈" to "rosto sorridente com chifres",
        "👿" to "rosto zangado com chifres", "💀" to "caveira", "☠" to "caveira e ossos cruzados", "💩" to "cocô",
        "🤡" to "rosto de palhaço", "👻" to "fantasma", "👽" to "alienígena", "🤖" to "robô", "🫠" to "rosto derretendo",
        "🫡" to "rosto fazendo continência", "🫢" to "rosto com olhos abertos e mão sobre a boca",
        // gestos e pessoas
        "👋" to "mão acenando", "🤚" to "dorso da mão levantado", "✋" to "mão levantada", "🖐" to "mão aberta",
        "🖖" to "saudação vulcana", "👌" to "sinal de ok", "🤌" to "dedos juntos", "✌" to "mão em v de vitória",
        "🤞" to "dedos cruzados", "🤟" to "gesto de te amo", "🤘" to "sinal de chifres", "🤙" to "sinal de me liga",
        "👈" to "indicador apontando para a esquerda", "👉" to "indicador apontando para a direita",
        "👆" to "indicador apontando para cima", "👇" to "indicador apontando para baixo", "☝" to "indicador apontando para cima",
        "👍" to "polegar para cima", "👎" to "polegar para baixo", "✊" to "punho levantado", "👊" to "punho fechado",
        "👏" to "mãos aplaudindo", "🙌" to "mãos para o alto", "👐" to "mãos abertas", "🤲" to "palmas unidas para cima",
        "🤝" to "aperto de mãos", "🙏" to "mãos juntas", "✍" to "mão escrevendo", "💪" to "bíceps flexionado",
        "🫶" to "mãos formando coração", "👀" to "olhos", "👁" to "olho", "👂" to "orelha", "👃" to "nariz", "👄" to "boca",
        "🧠" to "cérebro", "🫀" to "coração humano", "👶" to "bebê", "👦" to "menino", "👧" to "menina", "👨" to "homem",
        "👩" to "mulher", "🧑" to "pessoa", "👴" to "homem idoso", "👵" to "mulher idosa", "🙋" to "pessoa levantando a mão",
        "🤷" to "pessoa dando de ombros", "🤦" to "pessoa com a mão no rosto", "🙇" to "pessoa fazendo reverência",
        "💁" to "pessoa dando informação", "🙅" to "pessoa fazendo gesto de não", "🙆" to "pessoa fazendo gesto de ok",
        "🧑‍🦯" to "pessoa com bengala", "👨‍🦯" to "homem com bengala", "👩‍🦯" to "mulher com bengala",
        "🦮" to "cão-guia", "🦯" to "bengala", "🦽" to "cadeira de rodas manual", "♿" to "símbolo de cadeira de rodas",
        // corações e símbolos
        "❤" to "coração vermelho", "🧡" to "coração laranja", "💛" to "coração amarelo", "💚" to "coração verde",
        "💙" to "coração azul", "💜" to "coração roxo", "🖤" to "coração preto", "🤍" to "coração branco", "🤎" to "coração marrom",
        "🩷" to "coração rosa", "💔" to "coração partido", "❣" to "exclamação em forma de coração", "💕" to "dois corações",
        "💞" to "corações girando", "💓" to "coração batendo", "💗" to "coração crescendo", "💖" to "coração brilhante",
        "💘" to "coração com flecha", "💝" to "coração com fita", "❤‍🔥" to "coração em chamas", "💯" to "cem pontos",
        "💢" to "símbolo de raiva", "💥" to "colisão", "💫" to "tontura", "💦" to "gotas de suor", "💨" to "saindo correndo",
        "💬" to "balão de fala", "💭" to "balão de pensamento", "💤" to "zzz", "✨" to "brilhos", "⭐" to "estrela",
        "🌟" to "estrela brilhante", "🔥" to "fogo", "⚡" to "alta tensão", "✅" to "marca de seleção", "☑" to "caixa de seleção marcada",
        "✔" to "marca de seleção", "❌" to "x", "❎" to "botão x", "❗" to "ponto de exclamação", "❓" to "ponto de interrogação",
        "‼" to "dois pontos de exclamação", "⁉" to "exclamação e interrogação", "⚠" to "aviso", "🚫" to "proibido",
        "⛔" to "entrada proibida", "🔞" to "proibido para menores de dezoito", "🆗" to "botão ok", "🆕" to "botão novo",
        "🆓" to "botão grátis", "🔴" to "círculo vermelho", "🟠" to "círculo laranja", "🟡" to "círculo amarelo",
        "🟢" to "círculo verde", "🔵" to "círculo azul", "🟣" to "círculo roxo", "⚫" to "círculo preto", "⚪" to "círculo branco",
        "➡" to "seta para a direita", "⬅" to "seta para a esquerda", "⬆" to "seta para cima", "⬇" to "seta para baixo",
        "🔝" to "seta topo", "🔙" to "seta voltar", "🔄" to "setas em sentido anti-horário", "♻" to "símbolo de reciclagem",
        "©" to "direitos autorais", "®" to "marca registrada", "™" to "marca comercial",
        // natureza, comida, objetos
        "🌞" to "sol com rosto", "☀" to "sol", "🌙" to "lua crescente", "🌈" to "arco-íris", "☁" to "nuvem", "🌧" to "nuvem com chuva",
        "⛈" to "nuvem com raio e chuva", "❄" to "floco de neve", "🌊" to "onda", "🌹" to "rosa", "🌻" to "girassol", "🌸" to "flor de cerejeira",
        "🍀" to "trevo de quatro folhas", "🌱" to "muda", "🌳" to "árvore", "🌎" to "globo mostrando as Américas", "🌍" to "globo mostrando Europa e África",
        "🐶" to "rosto de cachorro", "🐕" to "cachorro", "🐱" to "rosto de gato", "🐈" to "gato", "🐭" to "rosto de rato",
        "🐰" to "rosto de coelho", "🦊" to "raposa", "🐻" to "urso", "🐼" to "panda", "🐨" to "coala", "🦁" to "leão",
        "🐮" to "rosto de vaca", "🐷" to "rosto de porco", "🐸" to "sapo", "🐵" to "rosto de macaco", "🙈" to "macaco que não vê",
        "🙉" to "macaco que não ouve", "🙊" to "macaco que não fala", "🐔" to "galinha", "🐧" to "pinguim", "🐦" to "pássaro",
        "🦋" to "borboleta", "🐝" to "abelha", "🐢" to "tartaruga", "🐍" to "cobra", "🐟" to "peixe", "🐬" to "golfinho", "🦄" to "unicórnio",
        "🍎" to "maçã vermelha", "🍌" to "banana", "🍉" to "melancia", "🍇" to "uvas", "🍓" to "morango", "🍍" to "abacaxi",
        "🥑" to "abacate", "🍕" to "pizza", "🍔" to "hambúrguer", "🍟" to "batata frita", "🌭" to "cachorro-quente",
        "🍿" to "pipoca", "🍰" to "fatia de bolo", "🎂" to "bolo de aniversário", "🍫" to "barra de chocolate", "🍦" to "sorvete de máquina",
        "☕" to "bebida quente", "🍺" to "caneca de cerveja", "🍻" to "canecas de cerveja brindando", "🍷" to "taça de vinho",
        "🥂" to "taças brindando", "🍾" to "garrafa com rolha estourando",
        "🎉" to "confete", "🎊" to "bola de confete", "🎁" to "presente embrulhado", "🎈" to "balão", "🎄" to "árvore de Natal",
        "🎃" to "abóbora de Halloween", "🎶" to "notas musicais", "🎵" to "nota musical", "🎤" to "microfone", "🎧" to "fone de ouvido",
        "🎮" to "videogame", "⚽" to "bola de futebol", "🏀" to "bola de basquete", "🏆" to "troféu", "🥇" to "medalha de ouro",
        "🥈" to "medalha de prata", "🥉" to "medalha de bronze",
        "📱" to "celular", "💻" to "notebook", "⌨" to "teclado", "🖥" to "computador de mesa", "🖨" to "impressora",
        "📷" to "câmera", "📞" to "fone do telefone", "☎" to "telefone", "🔋" to "pilha", "🔌" to "tomada elétrica",
        "💡" to "lâmpada", "🔦" to "lanterna", "📚" to "livros", "📖" to "livro aberto", "📝" to "memorando", "✏" to "lápis",
        "📌" to "tacha", "📎" to "clipe de papel", "📅" to "calendário", "📆" to "calendário de destacar", "⏰" to "despertador",
        "⌛" to "ampulheta", "⏳" to "ampulheta com areia escorrendo", "🔒" to "cadeado fechado", "🔓" to "cadeado aberto",
        "🔑" to "chave", "🔔" to "sino", "🔕" to "sino cortado", "📢" to "alto-falante", "📣" to "megafone", "✉" to "envelope",
        "📧" to "e-mail", "📩" to "envelope com seta", "📦" to "pacote", "🗑" to "lixeira", "🔍" to "lupa para a esquerda",
        "🔎" to "lupa para a direita", "⚙" to "engrenagem", "🛠" to "martelo e chave inglesa", "💰" to "saco de dinheiro",
        "💵" to "nota de dólar", "💳" to "cartão de crédito", "🏠" to "casa", "🏢" to "edifício comercial", "🏥" to "hospital",
        "🏫" to "escola", "🚗" to "carro", "🚌" to "ônibus", "🚲" to "bicicleta", "✈" to "avião", "🚀" to "foguete",
        "⏯" to "botão reproduzir ou pausar", "▶" to "botão reproduzir", "⏸" to "botão pausar", "⏹" to "botão parar",
        "🔊" to "alto-falante com volume alto", "🔇" to "alto-falante silenciado", "📍" to "alfinete redondo",
        "🇧🇷" to "bandeira do Brasil", "🇵🇹" to "bandeira de Portugal", "🇺🇸" to "bandeira dos Estados Unidos",
        "🇦🇷" to "bandeira da Argentina", "🏳‍🌈" to "bandeira do arco-íris",
    )

    private val SKIN_TONES = mapOf(
        0x1F3FB to "pele clara", 0x1F3FC to "pele morena clara", 0x1F3FD to "pele morena",
        0x1F3FE to "pele morena escura", 0x1F3FF to "pele escura",
    )

    private const val ZWJ = 0x200D
    private const val VS15 = 0xFE0E
    private const val VS16 = 0xFE0F
    private const val KEYCAP = 0x20E3

    private val MAX_KEY_CPS = NAMES.keys.maxOf { it.codePointCount(0, it.length) }

    private fun isEmojiCp(cp: Int): Boolean =
        cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
            cp in 0x2300..0x23FF || cp in 0x1F900..0x1F9FF || cp == 0x3030 || cp == 0x303D ||
            cp in 0x1F1E6..0x1F1FF || cp in 0x2190..0x21FF || cp == 0x00A9 || cp == 0x00AE ||
            cp == 0x2122 || cp == 0x203C || cp == 0x2049 || cp == 0x2139 || cp == 0x24C2 ||
            cp in 0x25AA..0x25FE || cp == 0x2934 || cp == 0x2935 || cp == 0x3297 || cp == 0x3299

    private fun clean(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (cp != VS15 && cp != VS16 && cp !in SKIN_TONES) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    /** Troca os emojis do texto conforme o modo escolhido. */
    fun process(text: String, mode: Mode): String {
        if (text.none { it.code >= 0x2190 || it == '©' || it == '®' }) return text
        val cps = text.codePoints().toArray()
        val out = StringBuilder()
        var i = 0
        var lastWasEmoji = false
        while (i < cps.size) {
            val cp = cps[i]
            // tecla: "1️⃣" -> "1"
            if (i + 1 < cps.size && (cps[i + 1] == KEYCAP || (cps[i + 1] == VS16 && i + 2 < cps.size && cps[i + 2] == KEYCAP)) &&
                (cp in '0'.code..'9'.code || cp == '#'.code || cp == '*'.code)) {
                out.appendCodePoint(cp)
                i += if (cps[i + 1] == KEYCAP) 2 else 3
                continue
            }
            if (!isEmojiCp(cp)) {
                out.appendCodePoint(cp)
                if (!Character.isWhitespace(cp)) lastWasEmoji = false
                i++
                continue
            }
            // junta a sequência completa: emoji + modificadores + ZWJ + emoji...
            var j = i + 1
            var tone: String? = null
            while (j < cps.size) {
                val c = cps[j]
                when {
                    c == VS15 || c == VS16 -> j++
                    c in SKIN_TONES -> { tone = SKIN_TONES[c]; j++ }
                    c == ZWJ && j + 1 < cps.size -> j += 2
                    c in 0xE0020..0xE007F -> j++                                      // bandeiras de regiões (tags)
                    cp in 0x1F1E6..0x1F1FF && j == i + 1 && c in 0x1F1E6..0x1F1FF -> j++  // bandeira
                    else -> break
                }
            }
            val seq = String(cps, i, j - i)
            val desc = describe(seq, tone, mode)
            if (desc.isNotEmpty()) {
                // vários emojis seguidos ganham uma pausa curta entre si
                if (lastWasEmoji) {
                    while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1)
                    out.append(',')
                }
                out.append(' ').append(desc).append(' ')
                lastWasEmoji = true
            }
            i = j
        }
        return out.toString().replace(Regex(" {2,}"), " ").trim()
    }

    private fun describe(seq: String, tone: String?, mode: Mode): String {
        if (mode == Mode.IGNORE) return ""
        if (mode == Mode.GENERIC) return "emoji"
        val official = EmojiData.names
        // 1) lista oficial do Unicode (CLDR), com o tom de pele já incluído se existir
        if (official.isNotEmpty()) official[EmojiData.normalize(seq)]?.let { return it }
        val key = clean(seq)
        // 2) bandeiras: país (duas letras) ou região (sequência de tags)
        val cps = key.codePoints().toArray()
        if (cps.size == 2 && cps.all { it in 0x1F1E6..0x1F1FF }) {
            val code = String(CharArray(2) { ('A'.code + cps[it] - 0x1F1E6).toChar() })
            FlagNames.flag(code)?.let { return it }
            return "bandeira"
        }
        if (cps.isNotEmpty() && cps[0] == 0x1F3F4 && cps.any { it in 0xE0020..0xE007F }) {
            val tag = cps.filter { c -> c in 0xE0061..0xE007A }.map { c -> ('a'.code + c - 0xE0061).toChar() }.joinToString("")
            FlagNames.subdivision(tag)?.let { return it }
            return "bandeira"
        }
        // 3) emoji sem tom de pele na lista oficial + o tom dito à parte
        if (official.isNotEmpty()) official[EmojiData.normalize(key)]?.let { return withTone(it, tone) }
        // 4) tabela interna
        NAMES[key]?.let { return withTone(it, tone) }
        // sequência ZWJ desconhecida: lê as partes
        val zwj = String(Character.toChars(ZWJ))
        if (key.contains(zwj)) {
            val parts = key.split(zwj).mapNotNull { official[EmojiData.normalize(it)] ?: NAMES[it] }
            if (parts.isNotEmpty()) return withTone(parts.joinToString(" "), tone)
        }
        return "emoji"
    }

    private fun withTone(name: String, tone: String?) = if (tone != null) "$name: $tone" else name
}
