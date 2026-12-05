package com.phononpt.tts.ui

import android.os.Bundle
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.phononpt.tts.settings.Prefs
import com.phononpt.tts.text.DictEntry
import com.phononpt.tts.text.PronunciationDictionary
import org.json.JSONArray

/**
 * Dicionário de pronúncia: lista de trocas "texto -> como falar".
 * Toque numa entrada para editar ou excluir; o menu tem Adicionar, Importar e Exportar.
 */
class DictionaryActivity : AppCompatActivity() {

    private val entries = ArrayList<DictEntry>()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var empty: TextView

    private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            // limite de 2 MB: um arquivo enorme não trava nem enche a memória
            val text = contentResolver.openInputStream(uri)!!.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > 2 * 1024 * 1024) throw IllegalArgumentException("arquivo grande demais")
                }
                buf.toString("UTF-8")
            }
            val list = Prefs.dictFromJson(JSONArray(text))
            val known = entries.map { it.pattern to it.caseSensitive }.toSet()
            val added = list.filter { (it.pattern to it.caseSensitive) !in known }
            entries.addAll(added)
            save()
            toast("${added.size} entradas importadas")
        } catch (e: Exception) {
            toast("Arquivo inválido: ${e.message}")
        }
    }

    private val exporter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)!!.use {
                it.write(Prefs.dictToJson(entries).toString(2).toByteArray(Charsets.UTF_8))
            }
            toast("Dicionário exportado")
        } catch (e: Exception) {
            toast("Erro ao exportar: ${e.message}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Dicionário de pronúncia"
        entries.addAll(Prefs.dictionary(this))
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        empty = TextView(this).apply {
            text = "Nenhuma entrada. Use \"Adicionar\" no menu para criar a primeira."
            setPadding(48, 48, 48, 48)
            textSize = 18f
        }
        val listView = ListView(this)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, ArrayList())
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, pos, _ -> edit(pos) }
        root.addView(empty)
        root.addView(listView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        refresh()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "Adicionar").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        menu.add(0, 2, 1, "Importar")
        menu.add(0, 3, 2, "Exportar")
        menu.add(0, 4, 3, "Apagar tudo")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> edit(-1)
            2 -> importer.launch(arrayOf("application/json", "text/*", "*/*"))
            3 -> exporter.launch("dicionario-phonon-pt.json")
            4 -> AlertDialog.Builder(this).setMessage("Apagar todas as ${entries.size} entradas?")
                .setPositiveButton("Apagar") { _, _ -> entries.clear(); save() }
                .setNegativeButton("Cancelar", null).show()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun describe(e: DictEntry): String {
        val flags = buildList {
            if (!e.enabled) add("desativada")
            if (e.isRegex) add("expressão regular")
            else if (!e.wholeWord) add("parte de palavra")
            if (e.caseSensitive) add("diferencia maiúsculas")
        }
        return "${e.pattern} → ${e.replacement.ifEmpty { "(silêncio)" }}" + if (flags.isEmpty()) "" else " (${flags.joinToString(", ")})"
    }

    private fun refresh() {
        adapter.clear()
        adapter.addAll(entries.map(::describe))
        adapter.notifyDataSetChanged()
        empty.visibility = if (entries.isEmpty()) TextView.VISIBLE else TextView.GONE
    }

    private fun save() {
        Prefs.saveDictionary(this, entries.toList())
        refresh()
    }

    /** Diálogo de criar (pos = -1) ou editar uma entrada. */
    private fun edit(pos: Int) {
        val e = if (pos >= 0) entries[pos] else DictEntry("", "")
        val pad = 48
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        fun label(t: String) = TextView(this).apply { text = t; setPadding(0, 16, 0, 0) }
        val pattern = EditText(this).apply {
            setText(e.pattern); hint = "Texto original"; contentDescription = "Texto original"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val repl = EditText(this).apply {
            setText(e.replacement); hint = "Como deve ser falado"; contentDescription = "Como deve ser falado"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val whole = CheckBox(this).apply { text = "Só palavra inteira"; isChecked = e.wholeWord }
        val cs = CheckBox(this).apply { text = "Diferenciar maiúsculas e minúsculas"; isChecked = e.caseSensitive }
        val rx = CheckBox(this).apply { text = "Expressão regular (avançado)"; isChecked = e.isRegex }
        val en = CheckBox(this).apply { text = "Entrada ativada"; isChecked = e.enabled }
        box.addView(label("Texto original")); box.addView(pattern)
        box.addView(label("Como deve ser falado")); box.addView(repl)
        box.addView(whole); box.addView(cs); box.addView(rx); box.addView(en)

        val b = AlertDialog.Builder(this)
            .setTitle(if (pos >= 0) "Editar entrada" else "Nova entrada")
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton("Salvar", null)
            .setNegativeButton("Cancelar", null)
        if (pos >= 0) b.setNeutralButton("Excluir") { _, _ -> entries.removeAt(pos); save(); toast("Entrada excluída") }
        val dlg = b.show()
        // validação sem fechar o diálogo
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val p = pattern.text.toString()
            if (p.isEmpty()) { pattern.error = "Digite o texto original"; return@setOnClickListener }
            if (rx.isChecked) try { Regex(p) } catch (ex: Exception) {
                pattern.error = "Expressão regular inválida"; return@setOnClickListener
            }
            val ne = DictEntry(p, repl.text.toString(), cs.isChecked, whole.isChecked, rx.isChecked, en.isChecked)
            if (pos >= 0) entries[pos] = ne else entries.add(ne)
            save()
            // mostra o resultado da troca para conferir
            val sample = PronunciationDictionary(listOf(ne)).apply(p)
            toast("Salvo: \"$p\" será lido como \"$sample\"")
            dlg.dismiss()
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
}
