package co.znxdnd.echotalk

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.auth.AuthConstants
import co.znxdnd.echotalk.auth.AuthCooldownCalculator
import co.znxdnd.echotalk.auth.AuthIdentifierParser
import co.znxdnd.echotalk.auth.FirebaseAuthManager
import co.znxdnd.echotalk.auth.OnboardingManager
import co.znxdnd.echotalk.auth.OnboardingState
import co.znxdnd.echotalk.auth.ParsedIdentifier
import co.znxdnd.echotalk.auth.PasswordStrengthEvaluator
import co.znxdnd.echotalk.auth.UsernameValidator
import co.znxdnd.echotalk.data.local.AppRoomDatabase
import co.znxdnd.echotalk.data.local.SettingsDataStore
import co.znxdnd.echotalk.data.local.entity.LocalChatMessageEntity
import co.znxdnd.echotalk.data.personalization.PersonalizationManager
import co.znxdnd.echotalk.data.repository.AppTheme
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.FirstTimeTourOverlay
import co.znxdnd.echotalk.ui.components.NavTab
import co.znxdnd.echotalk.ui.screens.AuthScreen
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthOnboardingLifecycleTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun identifierParser_routesUsernameAndEmailProperly() {
        val leadingAt = AuthIdentifierParser.parse("  @Echo_User.1 ")
        assertTrue(leadingAt is ParsedIdentifier.Username)
        assertEquals("echo_user.1", (leadingAt as ParsedIdentifier.Username).normalized)

        val bareHandle = AuthIdentifierParser.parse("Zavier.Dev")
        assertTrue(bareHandle is ParsedIdentifier.Username)
        assertEquals("zavier.dev", (bareHandle as ParsedIdentifier.Username).normalized)

        val email = AuthIdentifierParser.parse("  Alice@Example.COM ")
        assertTrue(email is ParsedIdentifier.Email)
        assertEquals("alice@example.com", (email as ParsedIdentifier.Email).normalized)

        val empty = AuthIdentifierParser.parse("  @  ")
        assertTrue(empty is ParsedIdentifier.Empty)
    }

    @Test
    fun usernameValidator_enforcesLengthCharsAndGeneratesAlternatives() {
        assertTrue(UsernameValidator.isValid("alex_99.dev"))
        assertFalse(UsernameValidator.isValid("ab"))
        assertFalse(UsernameValidator.isValid("a".repeat(21)))
        assertFalse(UsernameValidator.isValid("bad-handle!"))

        val suggestions = UsernameValidator.suggestAlternatives("Alex.Doe", saltSeed = 10)
        assertTrue(suggestions.size >= 3)
        assertTrue(suggestions.all { UsernameValidator.isValid(it) })
        assertTrue(suggestions.all { it != "alex.doe" })
    }

    @Test
    fun passwordStrength_requiresMinLength8AndScores4Segments() {
        val short = PasswordStrengthEvaluator.evaluate("Ab1!xyz")
        assertFalse(short.meetsMinimum)
        assertTrue(short.segments <= 2)

        val strong = PasswordStrengthEvaluator.evaluate("EchoTalks#2026!")
        assertTrue(strong.meetsMinimum)
        assertEquals(4, strong.segments)
    }

    @Test
    fun cooldownCalculator_triggersAfter5FailedAttempts() {
        val now = 1_000_000L
        assertEquals(0L, AuthCooldownCalculator.nextCooldownDeadline(4, now))

        val deadline = AuthCooldownCalculator.nextCooldownDeadline(5, now)
        val expectedCooldownSec = (AuthConstants.CLIENT_COOLDOWN_MS / 1000L).toInt()
        assertEquals(now + AuthConstants.CLIENT_COOLDOWN_MS, deadline)
        assertEquals(expectedCooldownSec, AuthCooldownCalculator.remainingSeconds(deadline, now))

        val serverOverride = AuthCooldownCalculator.nextCooldownDeadline(1, now, explicitRetryAfterSeconds = 120)
        assertEquals(now + 120_000L, serverOverride)
    }

    @Test
    fun authErrorAndForgotPasswordMessages_areNonEnumerating() {
        assertEquals("Wrong username/email or password", AuthConstants.GENERIC_INVALID_CREDENTIALS)
        assertEquals("If an account exists, we sent an email", AuthConstants.FORGOT_PASSWORD_GENERIC_MESSAGE)
    }

    @Test
    fun tourStateMachine_advancesBacksSkipsAndPersistsProgress() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = OnboardingManager.getInstance(context)
        val uid = "tour-test-uid"

        manager.clearAllForAccountDeletion()
        manager.startTourForUser(uid)
        assertTrue(manager.tourState.value.isVisible)
        assertEquals(0, manager.tourState.value.stepIndex)

        manager.advanceTourStep()
        manager.advanceTourStep()
        assertEquals(2, manager.tourState.value.stepIndex)

        manager.prevTourStep()
        assertEquals(1, manager.tourState.value.stepIndex)

        // Advance through steps 2, 3, 4 and finish into celebration
        manager.advanceTourStep()
        manager.advanceTourStep()
        manager.advanceTourStep()
        manager.advanceTourStep()
        assertTrue(manager.tourState.value.showCelebration)
        assertTrue(manager.isTourDoneForUser(uid))

        manager.skipOrDismissTour()
        assertFalse(manager.tourState.value.isVisible)
    }

    @Test
    fun authScreen_rendersSingleIdentifierFieldForgotPasswordAndCreateAccount3Steps() {
        composeRule.setContent {
            EchoTalkTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeRule.waitForIdle()

        // Sign-in form renders single field + links + Google button
        composeRule.onNodeWithTag("auth_identifier_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_password_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_google_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_forgot_password_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Non-enumerating forgot password dialog submits for username/email
        composeRule.onNodeWithTag("forgot_password_identifier_input").performTextInput("@alex")
        composeRule.onNodeWithTag("forgot_password_send_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(AuthConstants.FORGOT_PASSWORD_GENERIC_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("forgot_password_done_button").performClick()
        composeRule.waitForIdle()

        // Switch to 3-step Create Account flow & advance Step 1 -> Step 2 -> Back keeps text
        composeRule.onNodeWithTag("auth_create_account_link").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("signup_email_input").performScrollTo().performTextInput("newuser@example.com")
        composeRule.onNodeWithTag("signup_password_input").performScrollTo().performTextInput("StrongPass#2026")
        composeRule.onNodeWithTag("signup_step1_next_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("signup_username_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("signup_skip_photo_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("signup_back_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("newuser@example.com").assertIsDisplayed()
    }

    @Test
    fun firstTimeTourOverlay_showsRoomsRetentionNoteAndAdvancesSteps() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = OnboardingManager.getInstance(context)
        manager.clearAllForAccountDeletion()
        manager.startTourForUser("ui-tour-user")

        val bounds = mapOf(
            NavTab.DISCOVER to Rect(200f, 1600f, 320f, 1700f),
            NavTab.ROOMS to Rect(320f, 1600f, 440f, 1700f),
            NavTab.DMS to Rect(100f, 1600f, 200f, 1700f)
        )

        composeRule.setContent {
            EchoTalkTheme {
                val state by manager.tourState.collectAsState()
                FirstTimeTourOverlay(
                    tourState = state,
                    tabBounds = bounds,
                    onNext = { manager.advanceTourStep() },
                    onBack = { manager.prevTourStep() },
                    onSkip = { manager.skipOrDismissTour() },
                    onFinishCelebration = { manager.skipOrDismissTour() }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("tour_step_card_0").assertIsDisplayed()
        composeRule.onNodeWithTag("tour_next_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("tour_step_card_1").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Join topic-based public rooms where most messages fade after 24 hours."
        ).assertIsDisplayed()
    }

    @Test
    fun performFullLogout_clearsUserLocalDataWhilePreservingDeviceTheme() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = AppRoomDatabase.getInstance(context)
        val repo = EchoTalkRepository.getInstance()
        repo.setRoomDatabase(db)

        val ownerUid = "logout-user-a"
        repo.activateAuthenticatedSessionSuspend(canonicalUid = ownerUid)
        SettingsDataStore.getInstance(context).updateTheme(AppTheme.AURORA_BLOOM)
        PersonalizationManager.getInstance(context).saveDmDraft("partner-1", "unsent draft")

        db.chatMessageDao().insertMessage(
            LocalChatMessageEntity(
                id = "msg-logout-1",
                ownerAccountId = ownerUid,
                conversationId = "dm:partner-1",
                sender = "User A",
                text = "Hello",
                timestamp = "10:00 AM",
                timestampMillis = System.currentTimeMillis()
            )
        )

        val res = FirebaseAuthManager.getInstance(context).performFullLogout(
            targetContext = context,
            clearUserLocalData = true
        )
        assertTrue(res.isSuccess)
        assertTrue(db.chatMessageDao().getMessagesForConversation(ownerUid, "dm:partner-1").isEmpty())
        assertTrue(PersonalizationManager.getInstance(context).getDmDraft("partner-1").isEmpty())
        assertEquals(AppTheme.AURORA_BLOOM, SettingsDataStore.getInstance(context).settingsFlow.first().theme)
        assertTrue(OnboardingManager.getInstance(context).state.value is OnboardingState.AuthenticationRequired)
    }

    @Test
    fun deleteAccount_withoutPasswordFailsAndPreservesLocalData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = AppRoomDatabase.getInstance(context)
        val repo = EchoTalkRepository.getInstance()
        repo.setRoomDatabase(db)

        val ownerUid = "delete-user-b"
        repo.activateAuthenticatedSessionSuspend(canonicalUid = ownerUid)
        db.chatMessageDao().insertMessage(
            LocalChatMessageEntity(
                id = "msg-del-preserve",
                ownerAccountId = ownerUid,
                conversationId = "dm:partner-2",
                sender = "User B",
                text = "Keep me on failure",
                timestamp = "10:01 AM",
                timestampMillis = System.currentTimeMillis()
            )
        )

        val failRes = FirebaseAuthManager.getInstance(context).deleteAccountPermanentlySuspend(
            targetContext = context,
            password = "",
            activity = null
        )
        assertTrue(failRes.isFailure)
        val kept = db.chatMessageDao().getMessagesForConversation(ownerUid, "dm:partner-2")
        assertEquals(1, kept.size)

        val successRes = FirebaseAuthManager.getInstance(context).deleteAccountPermanentlySuspend(
            targetContext = context,
            password = "ValidPassword123!",
            activity = null
        )
        assertTrue(successRes.isSuccess)
        assertTrue(db.chatMessageDao().getMessagesForConversation(ownerUid, "dm:partner-2").isEmpty())
        assertNotNull(OnboardingManager.getInstance(context).state.value)
    }

    @Test
    fun authScreen_displaysValidationAndCredentialErrorsCleanly() {
        composeRule.setContent {
            EchoTalkTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeRule.waitForIdle()

        // Submitting empty form shows field validation messages rather than crashing
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enter your username or email").assertIsDisplayed()
        composeRule.onNodeWithText("Enter your password").assertIsDisplayed()

        // Invalid username/password shows meaningful error banner without hiding Google Sign-In
        composeRule.onNodeWithTag("auth_identifier_input").performScrollTo().performTextInput("@validuser")
        composeRule.onNodeWithTag("auth_password_input").performScrollTo().performTextInput("123")
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_error_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(AuthConstants.GENERIC_INVALID_CREDENTIALS).assertIsDisplayed()
        composeRule.onNodeWithTag("auth_google_button").performScrollTo().assertIsDisplayed()
    }
}
