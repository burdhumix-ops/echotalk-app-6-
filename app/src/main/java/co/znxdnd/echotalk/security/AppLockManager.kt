package co.znxdnd.echotalk.security

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64

/**
 * AppLockManager:
 * Client-side privacy passcode guard for EchoTalks.
 * Stores only salted SHA-256 digests in local SharedPreferences (never plaintext PINs)
 * and uses constant-time comparison with progressive lockout after repeated wrong attempts.
 */
class AppLockManager private constructor(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _isPinEnabled = MutableStateFlow(hasStoredPin())
    val isPinEnabled: StateFlow<Boolean> = _isPinEnabled.asStateFlow()

    private val _lockOnBackground = MutableStateFlow(
        prefs.getBoolean(KEY_LOCK_ON_BACKGROUND, true)
    )
    val lockOnBackground: StateFlow<Boolean> = _lockOnBackground.asStateFlow()

    private val _pinLength = MutableStateFlow(
        prefs.getInt(KEY_PIN_LENGTH, DEFAULT_PIN_LENGTH).coerceIn(MIN_PIN_LENGTH, MAX_PIN_LENGTH)
    )
    val pinLength: StateFlow<Int> = _pinLength.asStateFlow()

    private val _isLocked = MutableStateFlow(hasStoredPin())
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _failedAttempts = MutableStateFlow(0)
    val failedAttempts: StateFlow<Int> = _failedAttempts.asStateFlow()

    private val _lockoutUntilMs = MutableStateFlow(0L)
    val lockoutUntilMs: StateFlow<Long> = _lockoutUntilMs.asStateFlow()

    @Volatile
    private var backgroundedAtMs: Long = 0L

    private fun hasStoredPin(): Boolean {
        val hash = prefs.getString(KEY_PIN_HASH, null)
        val salt = prefs.getString(KEY_PIN_SALT, null)
        return !hash.isNullOrBlank() && !salt.isNullOrBlank()
    }

    fun setPin(rawPin: String): Boolean {
        val normalized = rawPin.trim()
        if (normalized.length !in MIN_PIN_LENGTH..MAX_PIN_LENGTH || !normalized.all { it.isDigit() }) {
            return false
        }
        val saltBytes = ByteArray(16)
        SecureRandom().nextBytes(saltBytes)
        val saltB64 = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        val digestB64 = computeSaltedHash(normalized, saltBytes)

        prefs.edit()
            .putString(KEY_PIN_SALT, saltB64)
            .putString(KEY_PIN_HASH, digestB64)
            .putInt(KEY_PIN_LENGTH, normalized.length)
            .apply()

        _pinLength.value = normalized.length
        _isPinEnabled.value = true
        _failedAttempts.value = 0
        _lockoutUntilMs.value = 0L
        _isLocked.value = false
        return true
    }

    fun verifyPin(rawPin: String, nowMs: Long = System.currentTimeMillis()): PinVerifyResult {
        if (!hasStoredPin()) {
            _isLocked.value = false
            return PinVerifyResult.Success
        }
        val until = _lockoutUntilMs.value
        if (nowMs < until) {
            val remainingSec = (((until - nowMs) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PinVerifyResult.LockedOut(remainingSec)
        }

        val normalized = rawPin.trim()
        val matches = checkPinMatches(normalized)
        if (matches) {
            _failedAttempts.value = 0
            _lockoutUntilMs.value = 0L
            _isLocked.value = false
            return PinVerifyResult.Success
        }

        val nextAttempts = _failedAttempts.value + 1
        _failedAttempts.value = nextAttempts
        return if (nextAttempts >= MAX_ATTEMPTS_BEFORE_COOLDOWN) {
            val cooldownMs = COOLDOWN_MS
            _lockoutUntilMs.value = nowMs + cooldownMs
            _failedAttempts.value = 0
            PinVerifyResult.LockedOut((cooldownMs / 1000L).toInt())
        } else {
            PinVerifyResult.WrongPin(MAX_ATTEMPTS_BEFORE_COOLDOWN - nextAttempts)
        }
    }

    fun verifyWithoutUnlocking(rawPin: String): Boolean {
        if (!hasStoredPin()) return false
        return checkPinMatches(rawPin.trim())
    }

    fun disablePin(currentPin: String): Boolean {
        if (hasStoredPin() && !checkPinMatches(currentPin.trim())) {
            return false
        }
        clearPinInternal()
        return true
    }

    fun setLockOnBackground(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOCK_ON_BACKGROUND, enabled).apply()
        _lockOnBackground.value = enabled
    }

    fun lockNow() {
        if (_isPinEnabled.value) {
            _isLocked.value = true
        }
    }

    fun onAppBackgrounded(nowMs: Long = System.currentTimeMillis()) {
        if (_isPinEnabled.value && _lockOnBackground.value) {
            backgroundedAtMs = nowMs
        }
    }

    fun onAppForegrounded(nowMs: Long = System.currentTimeMillis()) {
        val bgAt = backgroundedAtMs
        backgroundedAtMs = 0L
        if (_isPinEnabled.value && _lockOnBackground.value && bgAt > 0L) {
            if ((nowMs - bgAt) >= BACKGROUND_GRACE_MS) {
                _isLocked.value = true
            }
        }
    }

    private fun clearPinInternal() {
        prefs.edit()
            .remove(KEY_PIN_SALT)
            .remove(KEY_PIN_HASH)
            .remove(KEY_PIN_LENGTH)
            .apply()
        _isPinEnabled.value = false
        _isLocked.value = false
        _failedAttempts.value = 0
        _lockoutUntilMs.value = 0L
        _pinLength.value = DEFAULT_PIN_LENGTH
        backgroundedAtMs = 0L
    }

    fun resetForTesting() {
        prefs.edit().clear().apply()
        _isPinEnabled.value = false
        _isLocked.value = false
        _lockOnBackground.value = true
        _failedAttempts.value = 0
        _lockoutUntilMs.value = 0L
        _pinLength.value = DEFAULT_PIN_LENGTH
        backgroundedAtMs = 0L
    }

    private fun checkPinMatches(candidate: String): Boolean {
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val expectedB64 = prefs.getString(KEY_PIN_HASH, null) ?: return false
        return try {
            val saltBytes = Base64.decode(saltB64, Base64.NO_WRAP)
            val expectedBytes = Base64.decode(expectedB64, Base64.NO_WRAP)
            val candidateB64 = computeSaltedHash(candidate, saltBytes)
            val candidateBytes = Base64.decode(candidateB64, Base64.NO_WRAP)
            MessageDigest.isEqual(expectedBytes, candidateBytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun computeSaltedHash(pin: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest.digest(), Base64.NO_WRAP)
    }

    sealed class PinVerifyResult {
        data object Success : PinVerifyResult()
        data class WrongPin(val remainingAttempts: Int) : PinVerifyResult()
        data class LockedOut(val secondsRemaining: Int) : PinVerifyResult()
    }

    companion object {
        private const val PREFS_NAME = "echotalk_applock_prefs"
        private const val KEY_PIN_HASH = "pin_digest_v1"
        private const val KEY_PIN_SALT = "pin_salt_v1"
        private const val KEY_PIN_LENGTH = "pin_length_v1"
        private const val KEY_LOCK_ON_BACKGROUND = "lock_on_background_v1"

        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 6
        const val DEFAULT_PIN_LENGTH = 4
        const val MAX_ATTEMPTS_BEFORE_COOLDOWN = 5
        const val COOLDOWN_MS = 15_000L
        const val BACKGROUND_GRACE_MS = 1_500L

        @Volatile
        private var instance: AppLockManager? = null

        fun getInstance(context: Context): AppLockManager {
            return instance ?: synchronized(this) {
                instance ?: AppLockManager(context).also { instance = it }
            }
        }
    }
}
