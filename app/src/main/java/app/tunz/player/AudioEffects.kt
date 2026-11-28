package app.tunz.player

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import app.tunz.data.settings.AppSettings
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Égaliseur (préréglages du système) et normalisation simple du volume
 * (LoudnessEnhancer : remonte un peu les morceaux enregistrés trop bas).
 */
@Singleton
class AudioEffects @Inject constructor() {
    private var sessionId = 0
    private var equalizer: Equalizer? = null
    private var loudness: LoudnessEnhancer? = null

    /** Noms des préréglages disponibles sur ce téléphone. */
    var presetNames: List<String> = emptyList()
        private set

    fun apply(audioSessionId: Int, s: AppSettings) {
        if (audioSessionId <= 0) return
        if (audioSessionId != sessionId) {
            release()
            sessionId = audioSessionId
        }
        runCatching {
            if (s.equalizerEnabled) {
                val eq = equalizer ?: Equalizer(0, audioSessionId).also { equalizer = it }
                presetNames = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) }
                if (eq.numberOfPresets > 0) eq.usePreset(s.equalizerPreset.coerceIn(0, eq.numberOfPresets - 1).toShort())
                eq.enabled = true
            } else {
                equalizer?.enabled = false
            }
        }.onFailure { Log.w(TAG, "Égaliseur indisponible", it) }
        runCatching {
            if (s.normalizeVolume) {
                val le = loudness ?: LoudnessEnhancer(audioSessionId).also { loudness = it }
                le.setTargetGain(400) // +4 dB
                le.enabled = true
            } else {
                loudness?.enabled = false
            }
        }.onFailure { Log.w(TAG, "Normalisation indisponible", it) }
    }

    /** Liste des préréglages sans dépendre d'une lecture en cours. */
    fun queryPresetNames(): List<String> {
        if (presetNames.isNotEmpty()) return presetNames
        return runCatching {
            val eq = Equalizer(0, 0)
            val names = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) }
            eq.release()
            names
        }.getOrDefault(emptyList()).also { presetNames = it }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { loudness?.release() }
        equalizer = null
        loudness = null
    }

    companion object {
        private const val TAG = "TunzFx"
    }
}
