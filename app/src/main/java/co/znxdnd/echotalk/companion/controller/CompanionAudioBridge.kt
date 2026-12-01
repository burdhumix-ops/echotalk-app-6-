package co.znxdnd.echotalk.companion.controller

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import co.znxdnd.echotalk.audio.UiSoundManager
import co.znxdnd.echotalk.calling.CallController
import co.znxdnd.echotalk.companion.model.CompanionSoundEvent
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Lightweight, non-intrusive synchronized audio feedback engine for companion animations.
 * Respects independent companion sound controls, EchoTalks app sound settings,
 * active call sessions (never plays over active calls), and unit-test environments.
 */
object CompanionAudioBridge {

    private const val SAMPLE_RATE = 22050
    private val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastPlayedAtMs: Long = 0L

    private val tapBuffer by lazy { synthHarmonicRamp(540.0, 810.0, 65, 0.058, overtoneMix = 0.25) }
    private val waveBuffer by lazy { synthArpeggio(doubleArrayOf(587.33, 739.99, 880.0), 42, 0.055) }
    private val landBuffer by lazy { synthHarmonicRamp(190.0, 96.0, 72, 0.062, overtoneMix = 0.18) }
    private val stepBuffer by lazy { synthHarmonicRamp(240.0, 150.0, 32, 0.032, overtoneMix = 0.14) }
    private val surpriseBuffer by lazy { synthHarmonicRamp(460.0, 1020.0, 92, 0.060, overtoneMix = 0.30) }
    private val giggleBuffer by lazy { synthArpeggio(doubleArrayOf(659.25, 783.99, 987.77, 1174.66), 34, 0.048) }
    private val sighBuffer by lazy { synthHarmonicRamp(370.0, 220.0, 165, 0.036, overtoneMix = 0.12) }
    private val whooshBuffer by lazy { synthHarmonicRamp(720.0, 260.0, 130, 0.052, overtoneMix = 0.35) }
    private val boingBuffer by lazy { synthBoing(240.0, 620.0, 145, 0.065) }
    private val victoryBuffer by lazy { synthArpeggio(doubleArrayOf(523.25, 659.25, 783.99, 1046.50), 54, 0.058) }
    private val heartBuffer by lazy { synthArpeggio(doubleArrayOf(698.46, 880.0, 1046.50), 48, 0.048) }

    fun playCue(
        context: Context?,
        event: CompanionSoundEvent,
        companionSoundEnabled: Boolean
    ) {
        if (context == null || !companionSoundEnabled) return

        // Avoid audio playback inside JVM Robolectric harnesses
        val isTestRuntime = try {
            Class.forName("org.junit.Test")
            true
        } catch (_: Throwable) {
            false
        }
        if (isTestRuntime) return

        // Respect global EchoTalks sound settings and mute state
        val repoSettings = try {
            EchoTalkRepository.getInstance().settings.value
        } catch (_: Exception) {
            null
        }
        if (repoSettings != null && !repoSettings.notificationSound) return

        val isGlobalMuted = try {
            UiSoundManager.getInstance(context).isMuted.value
        } catch (_: Exception) {
            false
        }
        if (isGlobalMuted) return

        // Never interrupt incoming or active voice/video calls
        val isCallActive = try {
            val st = CallController.getInstance().uiState.value
            st.state.isActiveSession || st.isIncomingVisible || st.isModalVisible
        } catch (_: Exception) {
            false
        }
        if (isCallActive) return

        val now = System.currentTimeMillis()
        val cooldown = if (event == CompanionSoundEvent.FOOTSTEP) 220L else 180L
        if (now - lastPlayedAtMs < cooldown) return
        lastPlayedAtMs = now

        val pcm = when (event) {
            CompanionSoundEvent.TAP_BOUNCE -> tapBuffer
            CompanionSoundEvent.WAVE_CHIME -> waveBuffer
            CompanionSoundEvent.LANDING -> landBuffer
            CompanionSoundEvent.FOOTSTEP -> stepBuffer
            CompanionSoundEvent.SURPRISE_POP -> surpriseBuffer
            CompanionSoundEvent.GIGGLE_CHIME -> giggleBuffer
            CompanionSoundEvent.SLEEPY_SIGH -> sighBuffer
            CompanionSoundEvent.FLING_WHOOSH -> whooshBuffer
            CompanionSoundEvent.TRAMPOLINE_BOING -> boingBuffer
            CompanionSoundEvent.VICTORY_FANFARE -> victoryBuffer
            CompanionSoundEvent.HEART_CHIME -> heartBuffer
        }

        audioScope.launch {
            playPcmSafe(pcm)
        }
    }

    private fun playPcmSafe(samples: ShortArray) {
        var track: AudioTrack? = null
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(samples.size * 2)

            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(samples, 0, samples.size)
            track.play()
            val durMs = ((samples.size.toFloat() / SAMPLE_RATE) * 1000f).toLong().coerceAtLeast(40L)
            Thread.sleep(durMs + 30L)
        } catch (_: Throwable) {
            // Audio errors must never crash or interfere with the app
        } finally {
            try {
                track?.stop()
                track?.release()
            } catch (_: Throwable) {}
        }
    }

    private fun synthHarmonicRamp(
        startHz: Double,
        endHz: Double,
        durationMs: Int,
        peakGain: Double,
        overtoneMix: Double = 0.22
    ): ShortArray {
        val count = ((SAMPLE_RATE * durationMs) / 1000.0).toInt().coerceAtLeast(64)
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val frac = i.toDouble() / count
            val freq = startHz * (endHz / startHz).pow(frac)
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val attack = (frac / 0.10).coerceIn(0.0, 1.0)
            val decay = (1.0 - frac).pow(1.55)
            val wave = sin(phase) + overtoneMix * sin(phase * 2.0) + (overtoneMix * 0.35) * sin(phase * 3.0)
            val norm = 1.0 + overtoneMix * 1.35
            val sample = ((wave / norm) * peakGain * attack * decay * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i] = sample.toShort()
        }
        return out
    }

    private fun synthArpeggio(
        notesHz: DoubleArray,
        noteMs: Int,
        peakGain: Double
    ): ShortArray {
        val perNote = ((SAMPLE_RATE * noteMs) / 1000.0).toInt().coerceAtLeast(48)
        val total = perNote * notesHz.size
        val out = ShortArray(total)
        for (n in notesHz.indices) {
            val freq = notesHz[n]
            var phase = 0.0
            val offset = n * perNote
            for (i in 0 until perNote) {
                val frac = i.toDouble() / perNote
                phase += 2.0 * PI * freq / SAMPLE_RATE
                val attack = (frac / 0.14).coerceIn(0.0, 1.0)
                val decay = (1.0 - frac).pow(1.4)
                val tone = sin(phase) * 0.78 + sin(phase * 2.0) * 0.22
                val sample = (tone * peakGain * attack * decay * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[offset + i] = sample.toShort()
            }
        }
        return out
    }

    private fun synthBoing(
        baseHz: Double,
        peakHz: Double,
        durationMs: Int,
        peakGain: Double
    ): ShortArray {
        val count = ((SAMPLE_RATE * durationMs) / 1000.0).toInt().coerceAtLeast(64)
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val frac = i.toDouble() / count
            val springWobble = sin(frac * PI * 6.0) * (1.0 - frac) * 0.25
            val freq = (baseHz + (peakHz - baseHz) * frac.pow(0.65)) * (1.0 + springWobble)
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val attack = (frac / 0.06).coerceIn(0.0, 1.0)
            val decay = (1.0 - frac).pow(1.25)
            val wave = sin(phase) * 0.76 + sin(phase * 2.0) * 0.24
            val sample = (wave * peakGain * attack * decay * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i] = sample.toShort()
        }
        return out
    }
}
