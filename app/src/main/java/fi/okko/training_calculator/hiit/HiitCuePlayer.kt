package fi.okko.training_calculator.hiit

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Vibration + sound for HIIT cues. Tones play on STREAM_MUSIC at max generator volume
 * with transient-may-duck audio focus so playing music dips under the beep — the old
 * STREAM_NOTIFICATION/volume-80 beep was inaudible over music. Degrades to
 * vibration-only when the tone generator can't be created, and sound-only without a
 * vibrator.
 */
class HiitCuePlayer(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager: AudioManager? = appContext.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator? = appContext.getSystemService(Vibrator::class.java)
    private val toneGenerator: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 100)
    } catch (e: RuntimeException) {
        null
    }

    private val focusRequest: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
        } else {
            null
        }

    fun play(cue: HiitCueEvent, scope: CoroutineScope) {
        val tone: Int
        val toneMillis: Int
        val vibratePattern: LongArray
        when (cue) {
            HiitCueEvent.CountdownTick -> {
                tone = ToneGenerator.TONE_PROP_BEEP
                toneMillis = 200
                vibratePattern = longArrayOf(0, 120)
            }
            HiitCueEvent.PhaseChange -> {
                tone = ToneGenerator.TONE_PROP_BEEP2
                toneMillis = 450
                vibratePattern = longArrayOf(0, 150, 100, 150)
            }
            HiitCueEvent.Finished -> {
                tone = ToneGenerator.TONE_CDMA_ABBR_ALERT
                toneMillis = 800
                vibratePattern = longArrayOf(0, 600)
            }
        }
        vibrate(vibratePattern)
        val generator = toneGenerator ?: return
        scope.launch {
            requestFocus()
            try {
                generator.startTone(tone, toneMillis)
                delay(toneMillis + 100L)
            } finally {
                abandonFocus()
            }
        }
    }

    private fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    private fun requestFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.requestAudioFocus(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    fun release() {
        toneGenerator?.release()
    }
}
