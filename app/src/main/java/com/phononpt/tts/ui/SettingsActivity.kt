package com.phononpt.tts.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.speech.tts.TextToSpeech
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import com.phononpt.tts.engine.FallbackTts
import com.phononpt.tts.R
import com.phononpt.tts.engine.ModelStore
import com.phononpt.tts.engine.PowerGovernor
import com.phononpt.tts.settings.Prefs
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * Tela de configurações. Abre pelo ícone de engrenagem ao lado do "Phonon PT"
 * em Configurações > Acessibilidade > Saída de texto para fala (o app não tem
 * ícone na gaveta de apps).
 */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings_title)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(android.R.id.content, SettingsFragment()).commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {

        private val ctx: Context get() = requireContext()
        private val s: Prefs.Settings get() = Prefs.get(ctx)
        private var tts: TextToSpeech? = null

        private val pickVoice = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) askVoiceName(uri)
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            build()
        }

        override fun onDestroy() {
            tts?.shutdown()
            super.onDestroy()
        }

        // ------------------------------------------------------------ montagem

        private fun build() {
            val screen = preferenceManager.createPreferenceScreen(ctx)
            preferenceScreen = screen
            val cur = s

            // Voz
            val voz = category(screen, "Voz")
            val voices = ModelStore.voices(ctx)
            voz.addPreference(list("voice", "Voz",
                voices.associateWith { it + if (it in ModelStore.importedVoices(ctx)) " (importada)" else "" },
                cur.voice.ifEmpty { voices.firstOrNull() ?: "" }) { v ->
                Prefs.update(ctx) { it.copy(voice = v) }
            })
            voz.addPreference(action("Clone sua voz na Gradium",
                "Abre o Gradium Studio no navegador, na Clonagem Instantânea. Depois, importe aqui o arquivo da voz") { openUrl(CLONE_URL) })
            voz.addPreference(action("Importar voz", "Escolha um arquivo .safetensors de voz do Phonon") {
                pickVoice.launch(arrayOf("*/*"))
            })
            voz.addPreference(action("Remover voz importada", null) { removeVoiceDialog() })
            voz.addPreference(action("Testar a voz", "Fala uma frase com as configurações atuais") { testVoice() })

            // Velocidade, tom e volume
            val vtv = category(screen, "Velocidade, tom e volume")
            val modes = linkedMapOf(Prefs.FOLLOW to "O mesmo que a da fala (recomendado)", Prefs.CUSTOM to "Porcentagem personalizada")
            val rateP = list("ratePercent", "Velocidade personalizada", percents(50, 400, 10), cur.ratePercent.toString()) { v ->
                Prefs.update(ctx) { it.copy(ratePercent = v.toInt()) }
            }
            val pitchP = list("pitchPercent", "Tom personalizado", percents(50, 200, 5), cur.pitchPercent.toString()) { v ->
                Prefs.update(ctx) { it.copy(pitchPercent = v.toInt()) }
            }
            val volP = list("volumePercent", "Volume personalizado", percents(10, 150, 10), cur.volumePercent.toString()) { v ->
                Prefs.update(ctx) { it.copy(volumePercent = v.toInt()) }
            }
            vtv.addPreference(list("rateMode", "Velocidade", modes, cur.rateMode) { v ->
                Prefs.update(ctx) { it.copy(rateMode = v) }; rateP.isVisible = v == Prefs.CUSTOM
            })
            vtv.addPreference(rateP.also { it.isVisible = cur.rateMode == Prefs.CUSTOM })
            vtv.addPreference(switch("rateBoost", "Aumento especial de velocidade",
                "Permite falar até 4 vezes mais rápido", cur.rateBoost) { v -> Prefs.update(ctx) { it.copy(rateBoost = v) } })
            vtv.addPreference(list("pitchMode", "Tom", modes, cur.pitchMode) { v ->
                Prefs.update(ctx) { it.copy(pitchMode = v) }; pitchP.isVisible = v == Prefs.CUSTOM
            })
            vtv.addPreference(pitchP.also { it.isVisible = cur.pitchMode == Prefs.CUSTOM })
            vtv.addPreference(list("volumeMode", "Volume", modes, cur.volumeMode) { v ->
                Prefs.update(ctx) { it.copy(volumeMode = v) }; volP.isVisible = v == Prefs.CUSTOM
            })
            vtv.addPreference(volP.also { it.isVisible = cur.volumeMode == Prefs.CUSTOM })
            // taxa de amostragem da saída (o modelo gera 24 kHz; acima disso é reamostrado)
            vtv.addPreference(list("sampleRate", "Taxa de amostragem", Prefs.SAMPLE_RATES, cur.sampleRate) { v ->
                Prefs.update(ctx) { it.copy(sampleRate = v) }
            })
            // deixa todas as vozes no mesmo volume, alto e claro como as do Google
            vtv.addPreference(list("loudness", "Otimização do volume", Prefs.LOUDNESS, cur.loudness) { v ->
                Prefs.update(ctx) { it.copy(loudness = v) }
            })

            // Desempenho
            val des = category(screen, "Desempenho")
            des.addPreference(list("profile", "Perfil de desempenho",
                Prefs.PROFILES.associate { it.id to it.label }, cur.profile) { v ->
                val before = s
                Prefs.update(ctx) { Prefs.applyProfile(it, v) }
                afterPerformanceChange(before)
                refreshValues()   // mostra os valores do perfil
            })
            val quals = ModelStore.qualities(ctx).ifEmpty { listOf("q8") }
            des.addPreference(list("quality", "Modo do modelo", Prefs.QUALITIES.filterKeys { it in quals }, cur.quality) { v ->
                Prefs.update(ctx) { it.copy(quality = v, profile = "custom") }; refreshValues()
            })
            val total = Runtime.getRuntime().availableProcessors()
            val threadOpts = linkedMapOf(
                "auto" to "Automático (${PowerGovernor.threadsFor("auto")}, só núcleos de desempenho)",
                "half" to "Metade (${PowerGovernor.threadsFor("half")})",
            ).apply { for (n in 1..total) put(n.toString(), "$n") }
            des.addPreference(list("threads", "Processadores lógicos", threadOpts, cur.threads) { v ->
                val before = s
                Prefs.update(ctx) { it.copy(threads = v, profile = "custom") }
                afterPerformanceChange(before); refreshValues()
            })
            des.addPreference(list("priority", "Prioridade do processamento", Prefs.PRIORITIES, cur.priority) { v ->
                Prefs.update(ctx) { it.copy(priority = v, profile = "custom") }; refreshValues()
            })

            // Anti-engasgo
            val ant = category(screen, "Anti-engasgo")
            ant.addPreference(list("prebuffer", "Buffer antes de tocar", Prefs.PREBUFFERS, cur.prebuffer) { v ->
                Prefs.update(ctx) { it.copy(prebuffer = v, profile = "custom") }; refreshValues()
            })
            ant.addPreference(switch("trimSilence", "Cortar silêncio do início e do fim",
                "A fala começa mais cedo", cur.trimSilence) { v -> Prefs.update(ctx) { it.copy(trimSilence = v) } })
            ant.addPreference(switch("splitLong", "Dividir textos longos em frases",
                "A primeira frase começa a tocar enquanto as outras são geradas", cur.splitLong) { v ->
                Prefs.update(ctx) { it.copy(splitLong = v) }
            })

            // Texto
            val tex = category(screen, "Leitura do texto")
            tex.addPreference(list("emoji", "Leitura de emojis", linkedMapOf(
                "NAME" to "Ler o nome do emoji", "GENERIC" to "Dizer apenas \"emoji\"", "IGNORE" to "Não ler emojis"),
                cur.emoji) { v -> Prefs.update(ctx) { it.copy(emoji = v) } })
            tex.addPreference(list("punctuation", "Pontuação", linkedMapOf(
                "NONE" to "Nenhuma", "SOME" to "Alguma", "MOST" to "Maioria", "ALL" to "Toda"),
                cur.punctuation) { v -> Prefs.update(ctx) { it.copy(punctuation = v) } })
            tex.addPreference(list("numbers", "Processamento de números", linkedMapOf(
                "WORDS" to "Por extenso (inclui horas e datas)", "DIGITS" to "Dígito por dígito", "OFF" to "Deixar a voz decidir"),
                cur.numbers) { v -> Prefs.update(ctx) { it.copy(numbers = v) } })
            tex.addPreference(list("pauses", "Pausas de entonação", linkedMapOf(
                "NATURAL" to "Naturais (a voz decide)", "SHORT" to "Curtas", "MEDIUM" to "Médias", "LONG" to "Longas"),
                cur.pauses) { v -> Prefs.update(ctx) { it.copy(pauses = v) } })
            tex.addPreference(switch("abbreviations", "Expandir abreviaturas",
                "Sr., Dr., km, vc, kkk...", cur.abbreviations) { v -> Prefs.update(ctx) { it.copy(abbreviations = v) } })
            tex.addPreference(switch("dictionaryEnabled", "Usar o dicionário de pronúncia", null, cur.dictionaryEnabled) { v ->
                Prefs.update(ctx) { it.copy(dictionaryEnabled = v) }
            })
            tex.addPreference(action("Dicionário de pronúncia", "${Prefs.dictionary(ctx).size} entradas") {
                startActivity(Intent(ctx, DictionaryActivity::class.java))
            }.also { it.key = "dictionary" })

            // Geral e compatibilidade
            val ger = category(screen, "Geral e compatibilidade")
            ger.addPreference(switch("launcherIcon", "Mostrar ícone na tela inicial",
                "Coloca o Phonon PT na gaveta de apps para abrir estas configurações", isLauncherIconOn()) { v ->
                setLauncherIcon(v)
            })
            val engines = linkedMapOf("" to "Desligado").apply { putAll(FallbackTts.installedEngines(ctx)) }
            val curAlt = if (cur.fallbackEngine in engines) cur.fallbackEngine else ""
            ger.addPreference(list("fallbackEngine", "Utilizar um TTS alternativo", engines, curAlt) { v ->
                Prefs.update(ctx) { it.copy(fallbackEngine = v) }
                if (v.isNotEmpty()) toast("Se a voz do Phonon travar, demorar para carregar ou falhar, a fala sai por ${engines[v]}")
            })
            ger.addPreference(switch("modernApi", "Suportar a mais recente API de TTS",
                "Informa ao leitor de tela e aos apps o trecho que está sendo falado (Android 8 ou mais novo) e os recursos da voz. Desligue se algum app antigo se comportar mal",
                cur.modernApi) { v -> Prefs.update(ctx) { it.copy(modernApi = v) } })

            // Atualizações
            val atu = category(screen, "Atualizações")
            atu.addPreference(action("Novidades e histórico de atualizações", "Versão instalada: ${installedVersion()}") { showUpdateLog() })
            atu.addPreference(action("Verificar atualização", "Abre a página de atualizações no navegador") { checkUpdate() })
            atu.addPreference(action("Endereço da página de atualizações",
                if (cur.updateUrl.isEmpty()) "Ainda não definido" else cur.updateUrl) { editUpdateUrl() }
                .also { it.key = "updateUrl" })

            // Ferramentas
            val fer = category(screen, "Ferramentas")
            fer.addPreference(action("Diagnóstico", "Informações para resolver problemas") { showDiagnostics() })
            fer.addPreference(action("Reiniciar o motor de voz", "Aplica mudanças de processadores lógicos") { restartEngine(true) })
            fer.addPreference(action("Sobre e licenças", null) { showAbout() })
        }

        private companion object { const val CLONE_URL = "https://studio.gradium.ai/" }

        override fun onResume() {
            super.onResume()
            // atualiza o número de entradas do dicionário sem remontar a tela (mantém o foco do leitor de tela)
            findPreference<Preference>("updateUrl")?.summary = s.updateUrl.ifEmpty { "Ainda não definido" }
            findPreference<Preference>("dictionary")?.summary = "${Prefs.dictionary(ctx).size} entradas"
        }

        /** Atualiza os valores mostrados sem remontar a tela. */
        private fun refreshValues() {
            val cur = s
            fun set(key: String, v: String) { findPreference<ListPreference>(key)?.let { if (it.value != v) it.value = v } }
            set("profile", cur.profile); set("quality", cur.quality); set("threads", cur.threads)
            set("priority", cur.priority); set("prebuffer", cur.prebuffer)
        }

        // ------------------------------------------------------------ ações

        private val launcherAlias get() = android.content.ComponentName(ctx, "com.phononpt.tts.ui.LauncherAlias")

        private fun isLauncherIconOn(): Boolean =
            ctx.packageManager.getComponentEnabledSetting(launcherAlias) ==
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        /** Liga ou desliga o atalho na gaveta de apps (desligado por padrão). */
        private fun setLauncherIcon(on: Boolean) {
            try {
                ctx.packageManager.setComponentEnabledSetting(launcherAlias,
                    if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP)
                toast(if (on) "Ícone adicionado à tela inicial" else "Ícone removido da tela inicial")
            } catch (e: Exception) {
                toast("Não foi possível mudar o ícone: ${e.message}")
            }
        }

        private fun afterPerformanceChange(before: Prefs.Settings) {
            val now = s
            if (PowerGovernor.threadsFor(before.threads) != PowerGovernor.threadsFor(now.threads)) restartEngine(false)
        }

        /** O número de threads só muda reiniciando o processo do motor. */
        private fun restartEngine(announce: Boolean) {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            var killed = false
            for (p in am.runningAppProcesses ?: emptyList()) {
                if (p.processName.endsWith(":engine")) { Process.killProcess(p.pid); killed = true }
            }
            if (announce || killed) toast(if (killed) "Motor de voz reiniciado" else "O motor já estava parado; as mudanças valem na próxima fala")
        }

        private fun testVoice() {
            tts?.shutdown()
            tts = TextToSpeech(ctx, { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.speak("Olá! Esta é a voz Phonon PT. Hoje é dia 28/11/2026, são 21:30 😀.",
                        TextToSpeech.QUEUE_FLUSH, null, "teste")
                } else toast("Não foi possível iniciar o motor de voz")
            }, ctx.packageName)
        }

        private fun askVoiceName(uri: Uri) {
            val input = EditText(ctx).apply { hint = "Nome da voz"; contentDescription = "Nome da voz" }
            AlertDialog.Builder(ctx).setTitle("Nome da nova voz").setView(input)
                .setPositiveButton("Importar") { _, _ ->
                    thread {
                        val msg = try {
                            val name = ModelStore.importVoice(ctx, uri, input.text.toString())
                            Prefs.update(ctx) { it.copy(voice = name, voicesStamp = System.currentTimeMillis()) }
                            "Voz \"$name\" importada"
                        } catch (e: Exception) { "Erro: ${e.message}" }
                        activity?.runOnUiThread { toast(msg); build() }
                    }
                }
                .setNegativeButton("Cancelar", null).show()
        }

        private fun removeVoiceDialog() {
            val imported = ModelStore.importedVoices(ctx)
            if (imported.isEmpty()) { toast("Nenhuma voz importada"); return }
            AlertDialog.Builder(ctx).setTitle("Remover voz").setItems(imported.toTypedArray()) { _, i ->
                val name = imported[i]
                AlertDialog.Builder(ctx).setMessage("Remover a voz \"$name\"?")
                    .setPositiveButton("Remover") { _, _ ->
                        ModelStore.removeVoice(ctx, name)
                        Prefs.update(ctx) { it.copy(voice = if (it.voice == name) "" else it.voice, voicesStamp = System.currentTimeMillis()) }
                        toast("Voz removida"); build()
                    }.setNegativeButton("Cancelar", null).show()
            }.setNegativeButton("Fechar", null).show()
        }

        private fun showDiagnostics() {
            val f = File(ctx.filesDir, "diag.json")
            val sb = StringBuilder()
            val cur = s
            sb.append("Perfil: ").append(Prefs.PROFILES.firstOrNull { it.id == cur.profile }?.label).append('\n')
            sb.append("Modo do modelo: ").append(cur.quality).append('\n')
            sb.append("Processadores lógicos: ").append(PowerGovernor.threadsFor(cur.threads))
                .append(" de ").append(Runtime.getRuntime().availableProcessors()).append('\n')
            sb.append("Modos disponíveis: ").append(ModelStore.qualities(ctx).joinToString()).append('\n')
            if (f.exists()) try {
                val o = JSONObject(f.readText())
                sb.append("\nMotor (última atualização):\n")
                sb.append("Biblioteca: ").append(o.optString("variante")).append('\n')
                sb.append(o.optString("cpu")).append('\n')
                sb.append("Threads em uso: ").append(o.optInt("threads")).append('\n')
                sb.append("Núcleos de desempenho: ").append(o.optInt("nucleosDesempenho")).append('\n')
                sb.append("Modelo carregado: ").append(if (o.optBoolean("modeloCarregado")) "sim" else "não").append('\n')
                if (!o.isNull("velocidade")) sb.append("Velocidade de geração: %.1f× o tempo real\n".format(o.optDouble("velocidade")))
                sb.append("Economia de bateria ativa: ").append(if (o.optBoolean("economia")) "sim" else "não").append('\n')
                sb.append("Vozes: ").append(o.optString("vozes")).append('\n')
                val err = o.optString("erro")
                if (err.isNotEmpty()) sb.append("Último erro: ").append(err).append('\n')
            } catch (_: Exception) {}
            else sb.append("\nO motor ainda não foi usado. Toque em \"Testar a voz\" e abra o diagnóstico de novo.")
            val text = sb.toString()
            AlertDialog.Builder(ctx).setTitle("Diagnóstico").setMessage(text)
                .setPositiveButton("Fechar", null)
                .setNeutralButton("Compartilhar") { _, _ ->
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, text), "Compartilhar diagnóstico"))
                }.show()
        }

        private fun installedVersion(): String = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
        } catch (_: Exception) { "?" }

        private fun openUrl(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) { toast("Não encontrei um navegador para abrir o endereço") }
        }

        private fun showUpdateLog() {
            AlertDialog.Builder(ctx).setTitle("Novidades — versão instalada ${installedVersion()}")
                .setMessage(com.phononpt.tts.update.UpdateLog.text())
                .setPositiveButton("Fechar", null).show()
        }

        private fun checkUpdate() {
            val url = s.updateUrl
            if (url.isEmpty()) { editUpdateUrl(); return }
            toast("Abrindo a página de atualizações. Versão instalada: ${installedVersion()}")
            openUrl(url)
        }

        private fun editUpdateUrl() {
            val box = EditText(ctx).apply {
                setText(s.updateUrl); hint = "https://..."
                inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
                contentDescription = "Endereço da página de atualizações"
            }
            AlertDialog.Builder(ctx).setTitle("Endereço da página de atualizações")
                .setMessage("O app não usa a internet por conta própria. \"Verificar atualização\" abre este endereço no navegador, onde você vê a versão mais nova e baixa o arquivo. Versão instalada: ${installedVersion()}.")
                .setView(box)
                .setPositiveButton("Salvar") { _, _ ->
                    val v = box.text.toString().trim()
                    if (v.isEmpty() || (v.startsWith("https://") && v.length < 500)) {
                        Prefs.update(ctx) { it.copy(updateUrl = v) }
                        findPreference<Preference>("updateUrl")?.summary = v.ifEmpty { "Ainda não definido" }
                        toast(if (v.isEmpty()) "Endereço removido" else "Endereço salvo. Toque em Verificar atualização")
                    } else toast("Use um endereço que comece com https://")
                }
                .setNegativeButton("Cancelar", null).show()
        }

        private fun showAbout() {
            AlertDialog.Builder(ctx).setTitle("Phonon PT").setMessage(getString(R.string.about_text))
                .setPositiveButton("Fechar", null).show()
        }

        private fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()

        // ------------------------------------------------------------ fábricas de preferências

        private fun category(screen: PreferenceScreen, title: String) =
            PreferenceCategory(ctx).also { it.title = title; it.isIconSpaceReserved = false; screen.addPreference(it) }

        private fun list(key: String, title: String, entries: Map<String, String>, value: String, onChange: (String) -> Unit) =
            ListPreference(ctx).apply {
                this.key = key
                this.title = title
                isPersistent = false
                isIconSpaceReserved = false
                dialogTitle = title
                this.entries = entries.values.toTypedArray()
                entryValues = entries.keys.toTypedArray()
                this.value = if (value in entries.keys) value else entries.keys.firstOrNull()
                summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
                setOnPreferenceChangeListener { _, v -> onChange(v as String); true }
            }

        private fun switch(key: String, title: String, summary: String?, value: Boolean, onChange: (Boolean) -> Unit) =
            SwitchPreferenceCompat(ctx).apply {
                this.key = key
                this.title = title
                this.summary = summary
                isPersistent = false
                isIconSpaceReserved = false
                isChecked = value
                setOnPreferenceChangeListener { _, v -> onChange(v as Boolean); true }
            }

        private fun action(title: String, summary: String?, onClick: () -> Unit) =
            Preference(ctx).apply {
                this.title = title
                this.summary = summary
                isPersistent = false
                isIconSpaceReserved = false
                setOnPreferenceClickListener { onClick(); true }
            }

        private fun percents(from: Int, to: Int, step: Int) =
            linkedMapOf<String, String>().apply { for (p in from..to step step) put(p.toString(), "$p%") }
    }
}
