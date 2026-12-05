package com.phononpt.tts.engine

import com.phononpt.tts.settings.Prefs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Converte velocidade, tom e volume (do leitor de tela ou das configurações)
 * nos fatores do processamento de áudio, sempre dentro de limites seguros.
 *
 * "O mesmo que a da fala" segue o que o leitor de tela pede (TalkBack, Jieshuo,
 * Prudence...), com os valores limitados e suavizados para a voz nunca "quebrar".
 */
object SpeechParams {

    data class Params(val stretch: Float, val pitch: Float, val volume: Float)

    const val MIN_SPEED = 0.5
    const val MAX_SPEED = 2.5         // normal
    const val MAX_SPEED_BOOST = 4.0   // aumento especial de velocidade
    const val PITCH_SEMITONES = 6.0   // meia oitava para cima ou para baixo, como no add-on

    /**
     * @param sysRate velocidade pedida pelo Android (100 = normal)
     * @param sysPitch tom pedido pelo Android (100 = normal)
     * @param sysVolume volume pedido (0..1, padrão 1)
     */
    fun compute(s: Prefs.Settings, sysRate: Int, sysPitch: Int, sysVolume: Float): Params {
        // velocidade
        var speed = if (s.rateMode == Prefs.CUSTOM) s.ratePercent / 100.0 else sysRate.coerceAtLeast(1) / 100.0
        if (s.rateBoost && speed > 1.0) speed = 1.0 + (speed - 1.0) * 1.5
        val maxSpeed = if (s.rateBoost) MAX_SPEED_BOOST else MAX_SPEED
        speed = softLimit(speed, MIN_SPEED, maxSpeed)

        // tom: 50% = 6 semitons abaixo, 100% = natural, 200% = 6 semitons acima
        // (a faixa toda do leitor de tela vira meia oitava, em passos suaves)
        val ratio = if (s.pitchMode == Prefs.CUSTOM) s.pitchPercent / 100.0 else sysPitch.coerceAtLeast(1) / 100.0
        val semis = (PITCH_SEMITONES * ln(ratio) / ln(2.0)).coerceIn(-PITCH_SEMITONES, PITCH_SEMITONES)
        val pitch = 2.0.pow(semis / 12.0)

        // volume
        val vol = if (s.volumeMode == Prefs.CUSTOM) s.volumePercent / 100f else sysVolume
        return Params(snap(speed).toFloat(), snap(pitch).toFloat(), vol.coerceIn(0f, 1.5f))
    }

    /** Fatores muito perto de 1 viram 1, e o processamento de áudio é desligado (menos CPU). */
    private fun snap(x: Double) = if (kotlin.math.abs(x - 1.0) < 0.02) 1.0 else x

    /** Limite suave: aproxima do máximo sem pular de repente. */
    private fun softLimit(x: Double, lo: Double, hi: Double): Double {
        if (x <= lo) return lo
        val knee = hi * 0.8
        if (x <= knee) return x
        val over = x - knee
        val room = hi - knee
        return knee + room * (1.0 - kotlin.math.exp(-over / room))
    }
}
