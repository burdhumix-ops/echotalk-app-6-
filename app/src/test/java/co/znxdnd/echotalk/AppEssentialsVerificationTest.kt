package co.znxdnd.echotalk

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.security.AppLockManager
import co.znxdnd.echotalk.ui.components.AppLockScreenOverlay
import co.znxdnd.echotalk.ui.components.ConfigurePrivacyPinDialog
import co.znxdnd.echotalk.ui.components.PublicGroupChatComposer
import co.znxdnd.echotalk.ui.screens.ProfileScreen
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import co.znxdnd.echotalk.utils.ResilienceGuardian
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppEssentialsVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var appLockManager: AppLockManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        appLockManager = AppLockManager.getInstance(context)
        appLockManager.resetForTesting()
    }

    @After
    fun tearDown() {
        appLockManager.resetForTesting()
    }

    @Test
    fun appLockManager_setsVerifiesLocksAndDisablesPinSafely() {
        assertFalse(appLockManager.isPinEnabled.value)
        assertFalse(appLockManager.isLocked.value)

        // Invalid short or non-digit PIN rejected
        assertFalse(appLockManager.setPin("12"))
        assertFalse(appLockManager.setPin("abcd"))

        // Valid 4-digit PIN accepted
        assertTrue(appLockManager.setPin("2580"))
        assertTrue(appLockManager.isPinEnabled.value)
        assertFalse(appLockManager.isLocked.value)

        // Manual lock
        appLockManager.lockNow()
        assertTrue(appLockManager.isLocked.value)

        // Wrong PIN decrements remaining attempts
        val wrong1 = appLockManager.verifyPin("1111", nowMs = 10_000L)
        assertTrue(wrong1 is AppLockManager.PinVerifyResult.WrongPin)
        assertEquals(4, (wrong1 as AppLockManager.PinVerifyResult.WrongPin).remainingAttempts)
        assertTrue(appLockManager.isLocked.value)

        // Correct PIN unlocks
        val ok = appLockManager.verifyPin("2580", nowMs = 11_000L)
        assertEquals(AppLockManager.PinVerifyResult.Success, ok)
        assertFalse(appLockManager.isLocked.value)

        // Disabling with wrong PIN fails; with right PIN succeeds
        assertFalse(appLockManager.disablePin("9999"))
        assertTrue(appLockManager.isPinEnabled.value)
        assertTrue(appLockManager.disablePin("2580"))
        assertFalse(appLockManager.isPinEnabled.value)
        assertFalse(appLockManager.isLocked.value)
    }

    @Test
    fun appLockManager_enforcesCooldownAfterMaxWrongAttemptsAndBackgroundLock() {
        assertTrue(appLockManager.setPin("4321"))
        appLockManager.lockNow()

        var baseMs = 50_000L
        repeat(AppLockManager.MAX_ATTEMPTS_BEFORE_COOLDOWN - 1) {
            val res = appLockManager.verifyPin("0000", nowMs = baseMs)
            assertTrue(res is AppLockManager.PinVerifyResult.WrongPin)
            baseMs += 100L
        }

        val lockout = appLockManager.verifyPin("0000", nowMs = baseMs)
        assertTrue(lockout is AppLockManager.PinVerifyResult.LockedOut)

        // Even correct PIN is rejected while cooldown active
        val blockedEvenCorrect = appLockManager.verifyPin("4321", nowMs = baseMs + 2_000L)
        assertTrue(blockedEvenCorrect is AppLockManager.PinVerifyResult.LockedOut)

        // After cooldown expires, correct PIN unlocks
        val unlockedAfterCooldown = appLockManager.verifyPin(
            "4321",
            nowMs = baseMs + AppLockManager.COOLDOWN_MS + 100L
        )
        assertEquals(AppLockManager.PinVerifyResult.Success, unlockedAfterCooldown)
        assertFalse(appLockManager.isLocked.value)

        // Background grace check
        appLockManager.setLockOnBackground(true)
        appLockManager.onAppBackgrounded(nowMs = 100_000L)
        appLockManager.onAppForegrounded(nowMs = 105_000L)
        assertTrue(appLockManager.isLocked.value)
    }

    @Test
    fun appLockOverlay_unlocksWhenCorrectPinDigitsEntered() {
        assertTrue(appLockManager.setPin("1357"))
        appLockManager.lockNow()
        assertTrue(appLockManager.isLocked.value)

        composeRule.setContent {
            EchoTalkTheme {
                AppLockScreenOverlay(
                    appLockManager = appLockManager,
                    userName = "Alex"
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pin_lock_overlay").assertIsDisplayed()

        // Enter wrong PIN 1111
        repeat(4) {
            composeRule.onNodeWithTag("pin_digit_1").performClick()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pin_error_text").assertIsDisplayed()
        assertTrue(appLockManager.isLocked.value)

        // Enter correct PIN 1357
        composeRule.onNodeWithTag("pin_digit_1").performClick()
        composeRule.onNodeWithTag("pin_digit_3").performClick()
        composeRule.onNodeWithTag("pin_digit_5").performClick()
        composeRule.onNodeWithTag("pin_digit_7").performClick()
        composeRule.waitForIdle()

        assertFalse(appLockManager.isLocked.value)
    }

    @Test
    fun configurePrivacyPinDialog_savesValidNewPin() {
        var savedPin: String? = null
        composeRule.setContent {
            EchoTalkTheme {
                ConfigurePrivacyPinDialog(
                    isPinCurrentlyEnabled = false,
                    onVerifyCurrentPin = { false },
                    onSaveNewPin = { savedPin = it },
                    onDisablePin = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pin_new_input").performTextInput("7890")
        composeRule.onNodeWithTag("pin_confirm_input").performTextInput("7890")
        composeRule.onNodeWithTag("pin_save_btn").performClick()
        composeRule.waitForIdle()

        assertEquals("7890", savedPin)
    }

    @Test
    fun publicGroupChatComposer_showsDoodleButtonAndTriggersCallback() {
        var doodleClicked = false
        composeRule.setContent {
            EchoTalkTheme {
                PublicGroupChatComposer(
                    text = "",
                    onTextChange = {},
                    onSend = {},
                    replyingTo = null,
                    onCancelReply = {},
                    isLocked = false,
                    onOpenDoodle = { doodleClicked = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("public_room_doodle_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("public_room_doodle_btn").performClick()
        composeRule.waitForIdle()

        assertTrue(doodleClicked)
    }

    @Test
    fun repositorySendRoomMessage_supportsDoodlePayload() {
        val repo = EchoTalkRepository.getInstance()
        val firstRoom = repo.rooms.value.firstOrNull { !it.locked && it.isOpen }
            ?: return
        val beforeCount = firstRoom.messages.size

        val sent = repo.sendRoomMessage(
            roomId = firstRoom.id,
            text = "Doodle Artwork (4 strokes)",
            isDoodle = true,
            mediaUrl = "/tmp/sample_doodle.png",
            isViewOnce = false
        )
        assertTrue(sent)

        val updatedRoom = repo.rooms.value.first { it.id == firstRoom.id }
        assertEquals(beforeCount + 1, updatedRoom.messages.size)
        val latest = updatedRoom.messages.last()
        assertTrue(latest.isDoodle)
        assertEquals("/tmp/sample_doodle.png", latest.mediaUrl)
    }

    @Test
    fun resilienceGuardian_diagnosticSummaryIncludesAppMetadataAndClearsCrashNote() {
        val prefs = context.getSharedPreferences("echotalk_resilience_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("last_crash_message", "IllegalStateException: simulated").commit()

        val summary = ResilienceGuardian.buildDiagnosticSummary(context)
        assertTrue(summary.contains("EchoTalks Diagnostics"))
        assertTrue(summary.contains("IllegalStateException: simulated"))

        ResilienceGuardian.clearLastCrashSummary(context)
        assertNull(ResilienceGuardian.getLastCrashSummary(context))
    }

    @Test
    fun profileScreen_exposesCopyHandleAndShareInviteButtons() {
        val repo = EchoTalkRepository.getInstance()
        composeRule.setContent {
            EchoTalkTheme {
                ProfileScreen(
                    repository = repo,
                    onOpenVault = {},
                    onOpenSoundscapes = {},
                    onTriggerBackdoor = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_copy_handle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_share_button")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
