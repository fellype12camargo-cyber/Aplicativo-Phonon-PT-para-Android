package com.phononpt.tts.text

/**
 * Nomes de países e territórios em português (CLDR, mesma fonte do Unicode), usados
 * para falar "bandeira: Brasil" mesmo quando a lista oficial de emojis não está
 * disponível. Gerado automaticamente.
 */
object FlagNames {
    private val NAMES: Map<String, String> = mapOf(
        "AC" to "Ilha de Ascensão", "AD" to "Andorra", "AE" to "Emirados Árabes Unidos", "AF" to "Afeganistão", "AG" to "Antígua e Barbuda",
        "AI" to "Anguila", "AL" to "Albânia", "AM" to "Armênia", "AO" to "Angola", "AQ" to "Antártida",
        "AR" to "Argentina", "AS" to "Samoa Americana", "AT" to "Áustria", "AU" to "Austrália", "AW" to "Aruba",
        "AX" to "Ilhas Aland", "AZ" to "Azerbaijão", "BA" to "Bósnia e Herzegovina", "BB" to "Barbados", "BD" to "Bangladesh",
        "BE" to "Bélgica", "BF" to "Burquina Faso", "BG" to "Bulgária", "BH" to "Barein", "BI" to "Burundi",
        "BJ" to "Benin", "BL" to "São Bartolomeu", "BM" to "Bermudas", "BN" to "Brunei", "BO" to "Bolívia",
        "BQ" to "Países Baixos Caribenhos", "BR" to "Brasil", "BS" to "Bahamas", "BT" to "Butão", "BV" to "Ilha Bouvet",
        "BW" to "Botsuana", "BY" to "Bielorrússia", "BZ" to "Belize", "CA" to "Canadá", "CC" to "Ilhas Cocos (Keeling)",
        "CD" to "Congo - Kinshasa", "CF" to "República Centro-Africana", "CG" to "República do Congo", "CH" to "Suíça", "CI" to "Costa do Marfim",
        "CK" to "Ilhas Cook", "CL" to "Chile", "CM" to "Camarões", "CN" to "China", "CO" to "Colômbia",
        "CP" to "Ilha de Clipperton", "CR" to "Costa Rica", "CU" to "Cuba", "CV" to "Cabo Verde", "CW" to "Curaçao",
        "CX" to "Ilha Christmas", "CY" to "Chipre", "CZ" to "Tchéquia", "DE" to "Alemanha", "DG" to "Diego Garcia",
        "DJ" to "Djibuti", "DK" to "Dinamarca", "DM" to "Dominica", "DO" to "República Dominicana", "DZ" to "Argélia",
        "EA" to "Ceuta e Melilla", "EC" to "Equador", "EE" to "Estônia", "EG" to "Egito", "EH" to "Saara Ocidental",
        "ER" to "Eritreia", "ES" to "Espanha", "ET" to "Etiópia", "EZ" to "zona do euro", "FI" to "Finlândia",
        "FJ" to "Fiji", "FK" to "Ilhas Malvinas", "FM" to "Micronésia", "FO" to "Ilhas Faroé", "FR" to "França",
        "GA" to "Gabão", "GB" to "Reino Unido", "GD" to "Granada", "GE" to "Geórgia", "GF" to "Guiana Francesa",
        "GG" to "Guernsey", "GH" to "Gana", "GI" to "Gibraltar", "GL" to "Groenlândia", "GM" to "Gâmbia",
        "GN" to "Guiné", "GP" to "Guadalupe", "GQ" to "Guiné Equatorial", "GR" to "Grécia", "GS" to "Ilhas Geórgia do Sul e Sandwich do Sul",
        "GT" to "Guatemala", "GU" to "Guam", "GW" to "Guiné-Bissau", "GY" to "Guiana", "HK" to "Hong Kong, RAE da China",
        "HM" to "Ilhas Heard e McDonald", "HN" to "Honduras", "HR" to "Croácia", "HT" to "Haiti", "HU" to "Hungria",
        "IC" to "Ilhas Canárias", "ID" to "Indonésia", "IE" to "Irlanda", "IL" to "Israel", "IM" to "Ilha de Man",
        "IN" to "Índia", "IO" to "Território Britânico do Oceano Índico", "IQ" to "Iraque", "IR" to "Irã", "IS" to "Islândia",
        "IT" to "Itália", "JE" to "Jersey", "JM" to "Jamaica", "JO" to "Jordânia", "JP" to "Japão",
        "KE" to "Quênia", "KG" to "Quirguistão", "KH" to "Camboja", "KI" to "Quiribati", "KM" to "Comores",
        "KN" to "São Cristóvão e Névis", "KP" to "Coreia do Norte", "KR" to "Coreia do Sul", "KW" to "Kuwait", "KY" to "Ilhas Cayman",
        "KZ" to "Cazaquistão", "LA" to "Laos", "LB" to "Líbano", "LC" to "Santa Lúcia", "LI" to "Liechtenstein",
        "LK" to "Sri Lanka", "LR" to "Libéria", "LS" to "Lesoto", "LT" to "Lituânia", "LU" to "Luxemburgo",
        "LV" to "Letônia", "LY" to "Líbia", "MA" to "Marrocos", "MC" to "Mônaco", "MD" to "Moldávia",
        "ME" to "Montenegro", "MF" to "São Martinho", "MG" to "Madagascar", "MH" to "Ilhas Marshall", "MK" to "Macedônia do Norte",
        "ML" to "Mali", "MM" to "Mianmar (Birmânia)", "MN" to "Mongólia", "MO" to "Macau, RAE da China", "MP" to "Ilhas Marianas do Norte",
        "MQ" to "Martinica", "MR" to "Mauritânia", "MS" to "Montserrat", "MT" to "Malta", "MU" to "Maurício",
        "MV" to "Maldivas", "MW" to "Malaui", "MX" to "México", "MY" to "Malásia", "MZ" to "Moçambique",
        "NA" to "Namíbia", "NC" to "Nova Caledônia", "NE" to "Níger", "NF" to "Ilha Norfolk", "NG" to "Nigéria",
        "NI" to "Nicarágua", "NL" to "Países Baixos", "NO" to "Noruega", "NP" to "Nepal", "NR" to "Nauru",
        "NU" to "Niue", "NZ" to "Nova Zelândia", "OM" to "Omã", "PA" to "Panamá", "PE" to "Peru",
        "PF" to "Polinésia Francesa", "PG" to "Papua-Nova Guiné", "PH" to "Filipinas", "PK" to "Paquistão", "PL" to "Polônia",
        "PM" to "São Pedro e Miquelão", "PN" to "Ilhas Pitcairn", "PR" to "Porto Rico", "PS" to "Territórios palestinos", "PT" to "Portugal",
        "PW" to "Palau", "PY" to "Paraguai", "QA" to "Catar", "RE" to "Reunião", "RO" to "Romênia",
        "RS" to "Sérvia", "RU" to "Rússia", "RW" to "Ruanda", "SA" to "Arábia Saudita", "SB" to "Ilhas Salomão",
        "SC" to "Seicheles", "SD" to "Sudão", "SE" to "Suécia", "SG" to "Singapura", "SH" to "Santa Helena",
        "SI" to "Eslovênia", "SJ" to "Svalbard e Jan Mayen", "SK" to "Eslováquia", "SL" to "Serra Leoa", "SM" to "San Marino",
        "SN" to "Senegal", "SO" to "Somália", "SR" to "Suriname", "SS" to "Sudão do Sul", "ST" to "São Tomé e Príncipe",
        "SV" to "El Salvador", "SX" to "Sint Maarten", "SY" to "Síria", "SZ" to "Essuatíni", "TA" to "Tristão da Cunha",
        "TC" to "Ilhas Turcas e Caicos", "TD" to "Chade", "TF" to "Territórios Franceses do Sul", "TG" to "Togo", "TH" to "Tailândia",
        "TJ" to "Tadjiquistão", "TK" to "Tokelau", "TL" to "Timor-Leste", "TM" to "Turcomenistão", "TN" to "Tunísia",
        "TO" to "Tonga", "TR" to "Turquia", "TT" to "Trinidad e Tobago", "TV" to "Tuvalu", "TW" to "Taiwan",
        "TZ" to "Tanzânia", "UA" to "Ucrânia", "UG" to "Uganda", "UM" to "Ilhas Menores Distantes dos EUA", "US" to "Estados Unidos",
        "UY" to "Uruguai", "UZ" to "Uzbequistão", "VA" to "Cidade do Vaticano", "VC" to "São Vicente e Granadinas", "VE" to "Venezuela",
        "VG" to "Ilhas Virgens Britânicas", "VI" to "Ilhas Virgens Americanas", "VN" to "Vietnã", "VU" to "Vanuatu", "WF" to "Wallis e Futuna",
        "WS" to "Samoa", "XA" to "Pseudossotaques", "XB" to "Pseudobidirecional", "XK" to "Kosovo", "YE" to "Iêmen",
        "YT" to "Mayotte", "ZA" to "África do Sul", "ZM" to "Zâmbia", "ZW" to "Zimbábue", "EU" to "União Europeia",
        "UN" to "Nações Unidas",
    )

    /** Bandeira de duas letras (ex.: "BR") -> "bandeira: Brasil"; null se desconhecida. */
    fun flag(code: String): String? = NAMES[code.uppercase()]?.let { "bandeira: $it" }

    /** Bandeiras de regiões (sequência de tags: gbeng, gbsct, gbwls). */
    fun subdivision(tag: String): String? = when (tag.lowercase()) {
        "gbeng" -> "bandeira: Inglaterra"
        "gbsct" -> "bandeira: Escócia"
        "gbwls" -> "bandeira: País de Gales"
        else -> null
    }
}
