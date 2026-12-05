package com.phononpt.tts.engine

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.util.Log
import java.io.File

/**
 * Reforço de processador do Android 12+ (PerformanceHintManager), sem permissão.
 *
 * O motor de voz trabalha em rajadas curtas (uma fala, silêncio, outra fala). Nesses
 * intervalos o Android baixa a frequência do processador e, na fala seguinte, demora
 * para subir de novo: a primeira fala é rápida e, depois de alguns segundos, o atraso
 * volta. Com uma "sessão de dica" o motor avisa o sistema quanto tempo cada trecho
 * deveria levar e quanto levou; o Android então mantém os núcleos certos acordados
 * só durante a fala (não gasta bateria no silêncio).
 */
class PerfBoost(private val ctx: Context) {

    companion object {
        private const val TARGET_NS = 20_000_000L   // 20 ms por "unidade de trabalho"
        private const val WANTED_RATIO = 3.0        // queremos gerar ~3x mais rápido que a fala

        /** Threads do processo neste momento. */
        fun threadIds(): Set<Int> =
            File("/proc/self/task").list()?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()
    }

    private var session: Any? = null       // PerformanceHintManager.Session (API 31+)
    private var tids: IntArray = IntArray(0)

    val active: Boolean get() = session != null

    /** Cria (ou recria) a sessão com as threads de cálculo do modelo + a thread da fala. */
    @Synchronized
    fun attach(poolThreads: Collection<Int>, synthThread: Int) {
        if (Build.VERSION.SDK_INT < 31) return
        val want = (poolThreads + synthThread).filter { it > 0 }.distinct().sorted().toIntArray()
        if (want.contentEquals(tids) && session != null) return
        close()
        try {
            val pm = ctx.getSystemService(Context.PERFORMANCE_HINT_SERVICE) as? PerformanceHintManager ?: return
            session = pm.createHintSession(want, TARGET_NS)
            tids = want
            Log.i("PhononPT", "reforço de processador ativo (${want.size} threads)")
        } catch (t: Throwable) {
            Log.e("PhononPT", "reforço de processador indisponível: ${t.message}")
            session = null
        }
    }

    /** Começo de uma fala: pede o processador "acordado" já, antes do primeiro cálculo. */
    fun kick() = report(TARGET_NS * 2)

    /** Depois de cada trecho: informa quanto o cálculo levou em relação ao ideal. */
    fun record(audioSec: Float, genSec: Float, stretch: Float) {
        if (audioSec <= 0.05f || genSec <= 0f) return
        val ratio = audioSec * stretch / genSec          // vezes mais rápido que a fala normal
        val actual = (TARGET_NS * (WANTED_RATIO * stretch / ratio)).toLong()
        report(actual.coerceIn(TARGET_NS / 4, TARGET_NS * 8))
    }

    private fun report(ns: Long) {
        if (Build.VERSION.SDK_INT < 31) return
        val s = session as? PerformanceHintManager.Session ?: return
        try { s.reportActualWorkDuration(ns) } catch (_: Throwable) {}
    }

    @Synchronized
    fun close() {
        if (Build.VERSION.SDK_INT >= 31) {
            try { (session as? PerformanceHintManager.Session)?.close() } catch (_: Throwable) {}
        }
        session = null
        tids = IntArray(0)
    }
}
