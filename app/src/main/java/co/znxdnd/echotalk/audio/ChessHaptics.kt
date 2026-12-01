package co.znxdnd.echotalk.audio

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import co.znxdnd.echotalk.ui.components.EchoAnimations
import java.util.concurrent.atomic.AtomicInteger

/**
 * Dedicated chess haptics engine matching Section 6.2 & Section 4.
 * Honors master on/off toggle, intensity multiplier, Lite mode, battery saver,
 * and ensures zero vibrations when the app is backgrounded.
 */
class ChessHaptics(private val context: Context?) {

    enum class Event {
        SELECT,
        MOVE,
        CAPTURE,
        CHECK,
        CASTLE,
        PROMOTE,
        ILLEGAL,
        OPPONENT_MOVE,
        LOW_TIME,
        WIN,
        LOSS,
        DRAW
    }

    var enabled: Boolean = true
    var intensity: Float = 1.0f

    @Volatile
    var isAppInForeground: Boolean = true

    private val playCounter = AtomicInteger(0)

    @Volatile
    var lastPlayedEvent: Event? = null
        private set

    private val vibrator: Vibrator? by lazy {
        val ctx = context ?: return@lazy null
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    fun playCount(): Int = playCounter.get()

    fun isBatterySaverActive(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isPowerSaveMode == true
        }.getOrDefault(false)
    }

    fun play(
        e: Event,
        liteMode: Boolean = false,
        batterySaver: Boolean = isBatterySaverActive(),
        inForeground: Boolean = isAppInForeground
    ) {
        if (!enabled || liteMode || batterySaver || !inForeground) return
        val v = vibrator ?: return
        val hasVib = runCatching { v.hasVibrator() }.getOrDefault(false)
        if (!hasVib) return

        val steps = when (e) {
            Event.SELECT -> longArrayOf(10L) to intArrayOf(60)
            Event.MOVE -> longArrayOf(14L) to intArrayOf(110)
            Event.CAPTURE -> longArrayOf(22L, 30L, 18L) to intArrayOf(230, 0, 140)
            Event.CHECK -> longArrayOf(18L, 60L, 18L) to intArrayOf(200, 0, 200)
            Event.CASTLE -> longArrayOf(14L, 50L, 14L) to intArrayOf(120, 0, 120)
            Event.PROMOTE -> longArrayOf(10L, 30L, 14L, 30L, 20L) to intArrayOf(90, 0, 140, 0, 220)
            Event.ILLEGAL -> longArrayOf(10L, 40L, 10L) to intArrayOf(150, 0, 150)
            Event.OPPONENT_MOVE -> longArrayOf(10L) to intArrayOf(70)
            Event.LOW_TIME -> longArrayOf(8L) to intArrayOf(80)
            Event.WIN -> longArrayOf(20L, 50L, 20L, 50L, 40L) to intArrayOf(160, 0, 200, 0, 255)
            Event.LOSS -> longArrayOf(120L) to intArrayOf(90)
            Event.DRAW -> longArrayOf(30L, 80L, 30L) to intArrayOf(120, 0, 120)
        }

        val scale = intensity.coerceIn(0f, 1.5f)
        if (scale <= 0.01f) return
        val amps = IntArray(steps.second.size) { i ->
            if (steps.second[i] == 0) 0 else (steps.second[i] * scale).toInt().coerceIn(1, 255)
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createWaveform(steps.first, amps, -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(steps.first[0])
            }
            lastPlayedEvent = e
            playCounter.incrementAndGet()
        }
    }

    companion object {
        @Volatile
        private var instance: ChessHaptics? = null

        fun getInstance(context: Context? = null): ChessHaptics {
            return instance ?: synchronized(this) {
                instance ?: ChessHaptics(context?.applicationContext).also { instance = it }
            }
        }

        fun isSystemMotionReduced(context: Context?): Boolean {
            if (EchoAnimations.isMotionReduced()) return true
            val ctx = context ?: return false
            val scale = runCatching {
                Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
            }.getOrDefault(1.0f)
            return scale == 0f
        }
    }
}
