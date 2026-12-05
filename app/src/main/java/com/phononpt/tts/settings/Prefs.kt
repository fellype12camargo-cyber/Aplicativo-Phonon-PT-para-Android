package com.phononpt.tts.settings

import android.content.Context
import com.phononpt.tts.text.DictEntry
import com.phononpt.tts.text.Emoji
import com.phononpt.tts.text.Punctuation
import com.phononpt.tts.text.TextProcessor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Configurações guardadas num arquivo JSON simples.
 *
 * O motor de voz roda num processo separado (":engine") e a tela de
 * configurações no processo principal; por isso as duas partes leem o mesmo
 * arquivo e o motor relê quando a data de modificação muda (custo quase zero).
 */
object Prefs {

    // --- perfis de desempenho (mesma ideia do add-on do NVDA) ---
    // q4k não existe no Android; os perfis rápidos usam q8 com mais núcleos.
    data class Profile(val id: String, val label: String, val quality: String?, val threads: String?, val priority: String?, val prebuffer: String?)

    val PROFILES = listOf(
        Profile("max", "Máximo desempenho (menor atraso)", "q8", "auto", "urgent", "auto"),
        Profile("fast", "Rápido", "q8", "auto", "high", "auto"),
        Profile("balanced", "Equilibrado", "q8", "auto", "high", "auto"),
        Profile("quality", "Qualidade máxima", "f32", "auto", "high", "200"),
        Profile("eco", "Economia de energia", "q8", "half", "normal", "auto"),
        Profile("custom", "Personalizado", null, null, null, null),
    )
    const val DEFAULT_PROFILE = "balanced"

    val QUALITIES = linkedMapOf(
        "q8" to "Equilibrado (q8, recomendado)",
        "f32" to "Máxima qualidade (f32, usa mais CPU)",
    )
    val PRIORITIES = linkedMapOf(
        "normal" to "Normal",
        "high" to "Alta (áudio)",
        "urgent" to "Máxima (áudio urgente)",
    )
    val PREBUFFERS = linkedMapOf(
        "auto" to "Automático (ajusta à velocidade do aparelho)",
        "0" to "Nenhum (menor atraso, pode engasgar)",
        "100" to "100 ms", "200" to "200 ms", "400" to "400 ms", "800" to "800 ms",
        "whole" to "Frase inteira (sem engasgos, mais atraso)",
    )

    /** Otimização do volume: valor = volume desejado (RMS da fala); "off" = desligada. */
    val LOUDNESS = linkedMapOf(
        "off" to "Desligada (volume original da voz)",
        "normal" to "Normal 1 (igual às vozes do Google)",
        "normal2" to "Normal 2 (sem distorção: ganho limitado pelos picos)",
        "high" to "Alta (para ambientes barulhentos)",
    )
    fun loudnessTarget(id: String): Float = when (id) { "normal" -> 0.16f; "normal2" -> -0.14f /* negativo = modo sem distorção */; "high" -> 0.22f; else -> 0f }

    /** Taxa de amostragem da saída. O modelo gera 24 kHz; "auto" entrega assim, sem reamostrar. */
    val SAMPLE_RATES = linkedMapOf(
        "auto" to "Automática (24 kHz, a da voz; mais rápida)",
        "16000" to "16 kHz", "22050" to "22,05 kHz", "24000" to "24 kHz", "32000" to "32 kHz",
        "44100" to "44,1 kHz", "48000" to "48 kHz", "88200" to "88,2 kHz", "96000" to "96 kHz",
    )
    fun outputRate(id: String): Int = id.toIntOrNull()?.takeIf { it in 8000..192000 } ?: 24000

    /** Velocidade, tom e volume: "speech" = o mesmo que a da fala (o que o leitor de tela pede). */
    const val FOLLOW = "speech"
    const val CUSTOM = "custom"

    data class Settings(
        val voice: String = "",
        // velocidade, tom, volume
        val rateMode: String = FOLLOW, val ratePercent: Int = 100, val rateBoost: Boolean = false,
        val pitchMode: String = FOLLOW, val pitchPercent: Int = 100,
        val volumeMode: String = FOLLOW, val volumePercent: Int = 100,
        val loudness: String = "off",
        // pacote do motor de voz usado quando o Phonon não consegue falar ("" = desligado)
        val fallbackEngine: String = "",
        // marcadores de trecho falado (onRangeStart) e recursos de voz no formato novo
        val modernApi: Boolean = false,
        val sampleRate: String = "auto",
        // página de atualizações, aberta no navegador por "Verificar atualização"
        val updateUrl: String = "",
        // desempenho
        val profile: String = DEFAULT_PROFILE,
        val quality: String = "q8",
        val threads: String = "auto",   // "auto", "half" ou um número
        val priority: String = "high",
        // anti-engasgo
        val prebuffer: String = "auto",
        val trimSilence: Boolean = true,
        val splitLong: Boolean = true,
        // texto
        val emoji: String = "NAME",
        val punctuation: String = "NONE",
        val numbers: String = "WORDS",
        val pauses: String = "NATURAL",
        val abbreviations: Boolean = true,
        val dictionaryEnabled: Boolean = true,
        // muda quando vozes são importadas/removidas (o motor recarrega)
        val voicesStamp: Long = 0,
    ) {
        fun textOptions(dict: com.phononpt.tts.text.PronunciationDictionary) = TextProcessor.Options(
            emoji = enumOr(emoji, Emoji.Mode.NAME),
            punctuation = enumOr(punctuation, Punctuation.Level.NONE),
            numbers = enumOr(numbers, TextProcessor.Numbers.WORDS),
            pauses = enumOr(pauses, TextProcessor.Pauses.NATURAL),
            abbreviations = abbreviations,
            splitLong = splitLong,
            dictionary = dict,
        )
    }

    inline fun <reified T : Enum<T>> enumOr(name: String, def: T): T =
        try { enumValueOf<T>(name) } catch (_: Exception) { def }

    private const val FILE = "settings.json"
    private const val DICT_FILE = "dictionary.json"

    private var cached: Settings? = null
    private var dictCache: List<DictEntry>? = null
    private var dictStamp = -1L

    fun file(ctx: Context) = File(ctx.filesDir, FILE)
    fun dictFile(ctx: Context) = File(ctx.filesDir, DICT_FILE)

    /** Lê as configurações (relê só se o arquivo mudou). */
    private var cachedText: String? = null

    /**
     * Lê as configurações. O arquivo é pequeno (~1 KB), então é relido sempre e só
     * reinterpretado se o conteúdo mudou. (Comparar só a data falhava quando duas
     * mudanças aconteciam no mesmo segundo, e a nova voz não era percebida.)
     */
    @Synchronized
    fun get(ctx: Context): Settings {
        val f = file(ctx)
        val text = try { if (f.exists()) f.readText() else "" } catch (_: Exception) { cachedText ?: "" }
        cached?.let { if (text == cachedText) return it }
        val s = try {
            if (text.isNotEmpty()) fromJson(JSONObject(text)) else Settings()
        } catch (_: Exception) {
            Settings()
        }
        cached = s
        cachedText = text
        return s
    }

    @Synchronized
    fun update(ctx: Context, change: (Settings) -> Settings) {
        val s = change(get(ctx))
        val text = toJson(s).toString(2)
        writeAtomic(file(ctx), text)
        cached = s
        cachedText = text
    }

    @Synchronized
    fun dictionary(ctx: Context): List<DictEntry> {
        val f = dictFile(ctx)
        val stamp = if (f.exists()) f.lastModified() xor f.length() else 0L
        dictCache?.let { if (stamp == dictStamp) return it }
        val list = try {
            if (f.exists()) dictFromJson(JSONArray(f.readText())) else emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        dictCache = list
        dictStamp = stamp
        return list
    }

    @Synchronized
    fun saveDictionary(ctx: Context, entries: List<DictEntry>) {
        writeAtomic(dictFile(ctx), dictToJson(entries).toString(2))
        dictCache = entries
        val f = dictFile(ctx)
        dictStamp = f.lastModified() xor f.length()
    }

    fun dictToJson(entries: List<DictEntry>) = JSONArray().apply {
        for (e in entries) put(JSONObject().apply {
            put("pattern", e.pattern); put("replacement", e.replacement)
            put("caseSensitive", e.caseSensitive); put("wholeWord", e.wholeWord)
            put("isRegex", e.isRegex); put("enabled", e.enabled)
        })
    }

    fun dictFromJson(a: JSONArray): List<DictEntry> = (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        val p = o.optString("pattern")
        if (p.isEmpty()) null else DictEntry(
            p, o.optString("replacement"), o.optBoolean("caseSensitive", false),
            o.optBoolean("wholeWord", true), o.optBoolean("isRegex", false), o.optBoolean("enabled", true),
        )
    }

    /** Aplica os valores de um perfil pronto. */
    fun applyProfile(s: Settings, id: String): Settings {
        val p = PROFILES.firstOrNull { it.id == id } ?: return s
        if (p.quality == null) return s.copy(profile = id)
        return s.copy(profile = id, quality = p.quality, threads = p.threads!!, priority = p.priority!!, prebuffer = p.prebuffer!!)
    }

    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
    }

    private fun toJson(s: Settings) = JSONObject().apply {
        put("voice", s.voice)
        put("rateMode", s.rateMode); put("ratePercent", s.ratePercent); put("rateBoost", s.rateBoost)
        put("pitchMode", s.pitchMode); put("pitchPercent", s.pitchPercent)
        put("volumeMode", s.volumeMode); put("volumePercent", s.volumePercent); put("loudness", s.loudness)
        put("fallbackEngine", s.fallbackEngine); put("modernApi", s.modernApi); put("sampleRate", s.sampleRate); put("updateUrl", s.updateUrl)
        put("profile", s.profile); put("quality", s.quality); put("threads", s.threads); put("priority", s.priority)
        put("prebuffer", s.prebuffer); put("trimSilence", s.trimSilence); put("splitLong", s.splitLong)
        put("emoji", s.emoji); put("punctuation", s.punctuation); put("numbers", s.numbers)
        put("pauses", s.pauses); put("abbreviations", s.abbreviations); put("dictionaryEnabled", s.dictionaryEnabled)
        put("voicesStamp", s.voicesStamp)
    }

    private fun fromJson(o: JSONObject): Settings {
        val d = Settings()
        return Settings(
            voice = o.optString("voice", d.voice),
            rateMode = o.optString("rateMode", d.rateMode), ratePercent = o.optInt("ratePercent", d.ratePercent),
            rateBoost = o.optBoolean("rateBoost", d.rateBoost),
            pitchMode = o.optString("pitchMode", d.pitchMode), pitchPercent = o.optInt("pitchPercent", d.pitchPercent),
            volumeMode = o.optString("volumeMode", d.volumeMode), volumePercent = o.optInt("volumePercent", d.volumePercent),
            loudness = o.optString("loudness", d.loudness).takeIf { it in LOUDNESS } ?: d.loudness,
            fallbackEngine = o.optString("fallbackEngine", d.fallbackEngine).takeIf { it.length < 200 } ?: "",
            modernApi = o.optBoolean("modernApi", d.modernApi),
            sampleRate = o.optString("sampleRate", d.sampleRate).takeIf { it in SAMPLE_RATES } ?: d.sampleRate,
            profile = o.optString("profile", d.profile), quality = o.optString("quality", d.quality),
            threads = o.optString("threads", d.threads), priority = o.optString("priority", d.priority),
            prebuffer = o.optString("prebuffer", d.prebuffer), trimSilence = o.optBoolean("trimSilence", d.trimSilence),
            splitLong = o.optBoolean("splitLong", d.splitLong),
            emoji = o.optString("emoji", d.emoji), punctuation = o.optString("punctuation", d.punctuation),
            numbers = o.optString("numbers", d.numbers), pauses = o.optString("pauses", d.pauses),
            abbreviations = o.optBoolean("abbreviations", d.abbreviations),
            dictionaryEnabled = o.optBoolean("dictionaryEnabled", d.dictionaryEnabled),
            voicesStamp = o.optLong("voicesStamp", 0),
            updateUrl = o.optString("updateUrl", d.updateUrl).takeIf { it.length < 500 } ?: "",
        )
    }
}
