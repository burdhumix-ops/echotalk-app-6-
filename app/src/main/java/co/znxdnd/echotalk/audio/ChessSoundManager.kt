package co.znxdnd.echotalk.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import co.znxdnd.echotalk.utils.ResilienceGuardian
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * ChessSoundManager: Acoustic feedback engine for EchoTalks Chess.
 * Quiet/muted by default so chess stays serene until enabled in Chess Settings or toggled on-board.
 * Uses multiple pitch-varied synthesized buffers per event so consecutive moves sound organic.
 */
class ChessSoundManager private constructor(private val context: Context? = null) {

    enum class SoundEvent {
        SELECT,
        MOVE,
        CAPTURE,
        CASTLE,
        CHECK,
        PROMOTE,
        ILLEGAL,
        OPPONENT_MOVE,
        LOW_TIME,
        WIN,
        LOSS,
        DRAW
    }

    companion object {
        private const val TAG = "ChessSoundManager"
        private const val SAMPLE_RATE = 44100

        @Volatile
        private var instance: ChessSoundManager? = null

        fun getInstance(context: Context? = null): ChessSoundManager {
            return instance ?: synchronized(this) {
                instance ?: ChessSoundManager(context?.applicationContext).also { instance = it }
            }
        }

        fun playMove(context: Context? = null) = getInstance(context).playMoveSound()
        fun playCapture(context: Context? = null) = getInstance(context).playCaptureSound()
        fun playGameOver(isWin: Boolean, context: Context? = null) = getInstance(context).playGameEndSound(isWin)
        fun playEvent(event: SoundEvent, context: Context? = null) = getInstance(context).playEventSound(event)
    }

    // Quiet/muted by default as specified by Prompt 4
    private val isMutedState = AtomicBoolean(true)
    private val audioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + ResilienceGuardian.safeScopeExceptionHandler(TAG)
    )

    private val selectBuffers: List<ShortArray> by lazy {
        listOf(0.96, 1.0, 1.05).map { pitch -> generateTone(28, 420.0 * pitch, 520.0 * pitch, 0.04) }
    }
    private val moveBuffers: List<ShortArray> by lazy {
        listOf(0.94, 1.0, 1.06).map { pitch -> generateChessMoveTone(pitch) }
    }
    private val captureBuffers: List<ShortArray> by lazy {
        listOf(0.93, 1.0, 1.07).map { pitch -> generateChessCaptureTone(pitch) }
    }
    private val castleBuffers: List<ShortArray> by lazy {
        listOf(0.95, 1.02).map { pitch -> generateDoubleStepTone(pitch) }
    }
    private val checkBuffers: List<ShortArray> by lazy {
        listOf(0.97, 1.03).map { pitch -> generateCheckAlertTone(pitch) }
    }
    private val promoteBuffers: List<ShortArray> by lazy {
        listOf(1.0, 1.04).map { pitch -> generatePromoteTone(pitch) }
    }
    private val illegalBuffers: List<ShortArray> by lazy {
        listOf(1.0).map { generateTone(45, 220.0, 165.0, 0.055) }
    }
    private val opponentMoveBuffers: List<ShortArray> by lazy {
        listOf(0.95, 1.0, 1.04).map { pitch -> generateTone(40, 480.0 * pitch, 560.0 * pitch, 0.055) }
    }
    private val lowTimeBuffers: List<ShortArray> by lazy {
        listOf(1.0).map { generateTone(32, 880.0, 780.0, 0.045) }
    }
    private val winBuffer: ShortArray by lazy { generateChessWinTone() }
    private val lossBuffer: ShortArray by lazy { generateChessLossTone() }
    private val drawBuffer: ShortArray by lazy { generateChessDrawTone() }

    private fun generateTone(
        totalMs: Int,
        startFreq: Double,
        endFreq: Double,
        peakGain: Double
    ): ShortArray {
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt().coerceAtLeast(1)
        val buffer = ShortArray(numSamples)
        var phase = 0.0
        val totalSec = totalMs / 1000.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = (t / totalSec).coerceIn(0.0, 1.0)
            val freq = startFreq + (endFreq - startFreq) * progress
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val attack = (progress * 8.0).coerceAtMost(1.0)
            val env = peakGain * attack * (1.0 - progress)
            buffer[i] = (sin(phase) * env * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    private fun generateChessMoveTone(pitch: Double = 1.0): ShortArray {
        val totalMs = 45
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = (560.0 + (710.0 - 560.0) * (t / 0.045)) * pitch
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val gain = 0.07 * (1.0 - (t / 0.045))
            buffer[i] = (sin(phase) * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    private fun generateChessCaptureTone(pitch: Double = 1.0): ShortArray {
        val totalMs = 68
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase1 = 0.0
        var phase2 = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq1 = (240.0 * pitch) * (120.0 / 240.0).pow(t / 0.068)
            val freq2 = (1080.0 * pitch) * (400.0 / 1080.0).pow(t / 0.068)
            phase1 += 2.0 * PI * freq1 / SAMPLE_RATE
            phase2 += 2.0 * PI * freq2 / SAMPLE_RATE
            val gain = 0.09 * (1.0 - (t / 0.068))
            buffer[i] = ((sin(phase1) * 0.72 + sin(phase2) * 0.28) * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    private fun generateDoubleStepTone(pitch: Double): ShortArray {
        val first = generateChessMoveTone(pitch)
        val gap = ShortArray((SAMPLE_RATE * 0.035).toInt())
        val second = generateChessMoveTone(pitch * 1.08)
        return first + gap + second
    }

    private fun generateCheckAlertTone(pitch: Double): ShortArray {
        val totalMs = 150
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = (if (t < 0.07) 780.0 else 980.0) * pitch
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = 0.075 * (1.0 - (t / 0.15))
            buffer[i] = (sin(phase) * env * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    private fun generatePromoteTone(pitch: Double): ShortArray {
        val totalMs = 210
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = when {
                t < 0.07 -> 523.25
                t < 0.14 -> 659.25
                else -> 783.99
            } * pitch
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = 0.08 * (1.0 - (t / 0.21) * 0.45)
            buffer[i] = (sin(phase) * env * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    private fun generateChessWinTone(): ShortArray {
        val totalMs = 350
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = when {
                t < 0.09 -> 523.25
                t < 0.18 -> 659.25
                t < 0.27 -> 783.99
                else -> 1046.50
            }
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val localT = (t % 0.09) / 0.09
            val env = 0.08 * (1.0 - localT * 0.5)
            buffer[i] = (sin(phase) * env * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    private fun generateChessLossTone(): ShortArray {
        val totalMs = 300
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = when {
                t < 0.10 -> 440.0
                t < 0.20 -> 330.0
                else -> 220.0
            }
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val localT = (t % 0.10) / 0.10
            val env = 0.07 * (1.0 - localT * 0.5)
            buffer[i] = (sin(phase) * env * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    private fun generateChessDrawTone(): ShortArray {
        val totalMs = 240
        val numSamples = (SAMPLE_RATE * (totalMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase = 0.0
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = if (t < 0.12) 440.0 else 440.0
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = 0.06 * (1.0 - (t / 0.24) * 0.6)
            buffer[i] = (sin(phase) * env * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return buffer
    }

    fun playEventSound(event: SoundEvent) {
        val chosen = when (event) {
            SoundEvent.SELECT -> selectBuffers.random()
            SoundEvent.MOVE -> moveBuffers.random()
            SoundEvent.CAPTURE -> captureBuffers.random()
            SoundEvent.CASTLE -> castleBuffers.random()
            SoundEvent.CHECK -> checkBuffers.random()
            SoundEvent.PROMOTE -> promoteBuffers.random()
            SoundEvent.ILLEGAL -> illegalBuffers.random()
            SoundEvent.OPPONENT_MOVE -> opponentMoveBuffers.random()
            SoundEvent.LOW_TIME -> lowTimeBuffers.random()
            SoundEvent.WIN -> winBuffer
            SoundEvent.LOSS -> lossBuffer
            SoundEvent.DRAW -> drawBuffer
        }
        playPcmBuffer(chosen)
    }

    fun playMoveSound() {
        playPcmBuffer(moveBuffers[Random.nextInt(moveBuffers.size)])
    }

    fun playCaptureSound() {
        playPcmBuffer(captureBuffers[Random.nextInt(captureBuffers.size)])
    }

    fun playGameEndSound(isWin: Boolean) {
        playPcmBuffer(if (isWin) winBuffer else lossBuffer)
    }

    fun isMuted(): Boolean = isMutedState.get()

    fun setMuted(muted: Boolean) {
        isMutedState.set(muted)
    }

    fun toggleMute(): Boolean {
        val next = !isMutedState.get()
        isMutedState.set(next)
        return next
    }

    private fun playPcmBuffer(buffer: ShortArray) {
        if (isMutedState.get()) return
        audioScope.launch {
            try {
                val bufferSize = buffer.size * 2
                val audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                audioTrack.write(buffer, 0, buffer.size)
                audioTrack.play()

                val durationMs = (buffer.size * 1000L) / SAMPLE_RATE + 40L
                delay(durationMs)
                try {
                    audioTrack.stop()
                    audioTrack.release()
                } catch (_: Exception) {}
            } catch (e: Throwable) {
                Log.d(TAG, "ChessSoundManager playback note: ${e.message}")
            }
        }
    }
}
