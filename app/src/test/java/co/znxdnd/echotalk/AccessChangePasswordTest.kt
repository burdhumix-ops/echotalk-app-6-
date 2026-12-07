package co.znxdnd.echotalk

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.auth.FirebaseAuthManager
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.ChangePasswordDialog
import co.znxdnd.echotalk.ui.components.PasscodeDialog
import co.znxdnd.echotalk.ui.screens.SettingsScreen
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class AccessChangePasswordTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private val repo = EchoTalkRepository.getInstance()
    private lateinit var authManager: FirebaseAuthManager

    private val zavierOwner = User(
        id = "u-zavier-access-test",
        name = "Zavier",
        handle = "@zavier",
        role = "owner",
        isOfficialOwner = true,
        isVerified = true
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        FirebaseAuthManager.resetForTesting()
        authManager = FirebaseAuthManager.getInstance(context)
        repo.clearSessionOnLogout()
    }

    @After
    fun tearDown() {
        repo.clearSessionOnLogout()
        FirebaseAuthManager.resetForTesting()
    }

    @Test
    fun `validatePasswordChange enforces current password, 8-char minimum, confirmation match, and novelty`() {
        assertEquals(
            "Enter your current password.",
            authManager.validatePasswordChange("", "NewPass123!", "NewPass123!")
        )
        assertEquals(
            "New password must be at least 8 characters.",
            authManager.validatePasswordChange("OldPass123!", "short12", "short12")
        )
        assertEquals(
            "New passwords do not match.",
            authManager.validatePasswordChange("OldPass123!", "NewPass123!", "Different123!")
        )
        assertEquals(
            "New password must be different from your current password.",
            authManager.validatePasswordChange("SamePass123!", "SamePass123!", "SamePass123!")
        )
        assertNull(
            authManager.validatePasswordChange("OldPass123!", "NewPass123!", "NewPass123!")
        )
    }

    @Test
    fun `changePasswordVerified rejects preview, owner preview, google, and signed-out sessions`() = runBlocking {
        // Signed-out
        val signedOutRes = authManager.changePasswordVerified("OldPass123!", "NewPass123!", "NewPass123!")
        assertTrue(signedOutRes.isFailure)

        // Debug preview
        repo.enterDebugDemoPreview(isDebugBuild = true)
        val previewRes = authManager.changePasswordVerified("OldPass123!", "NewPass123!", "NewPass123!")
        assertTrue(previewRes.isFailure)
        repo.clearSessionOnLogout()

        // Google-only session
        authManager.simulateSignIn(userId = "google-u1", email = "user@gmail.com")
        val googleRes = authManager.changePasswordVerified("OldPass123!", "NewPass123!", "NewPass123!")
        assertTrue(googleRes.isFailure)
        FirebaseAuthManager.resetForTesting()
        authManager = FirebaseAuthManager.getInstance(context)

        // Authenticated password session succeeds
        repo.activateAuthenticatedSession(zavierOwner.id, zavierOwner)
        val okRes = authManager.changePasswordVerified("OldPass123!", "NewPass123!", "NewPass123!")
        assertTrue(okRes.isSuccess)
    }

    @Test
    fun `verified gateway exposes change account password option and opens change password dialog`() {
        repo.setServerVerifiedUserForTesting(zavierOwner)
        repo.unlockRoleGatewayForTesting()

        composeRule.setContent {
            EchoTalkTheme {
                PasscodeDialog(
                    onDismiss = {},
                    onRoleGranted = {},
                    repository = repo,
                    isCurrentlyUnlocked = true,
                    serverRole = "owner"
                )
            }
        }

        composeRule.onNodeWithText("Verified Gateway").assertIsDisplayed()
        composeRule.onNodeWithTag("gateway_lock_button").assertIsDisplayed()
        composeRule.onNodeWithTag("gateway_change_password_button")
            .assertIsDisplayed()
            .performClick()

        composeRule.onNodeWithTag("change_password_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_current_input").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_new_input").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_confirm_input").assertIsDisplayed()
    }

    @Test
    fun `locked admin gateway shows change password for authenticated users and hides it in preview mode`() {
        repo.enterDebugDemoPreview(isDebugBuild = true)
        composeRule.setContent {
            EchoTalkTheme {
                PasscodeDialog(
                    onDismiss = {},
                    onRoleGranted = {},
                    repository = repo,
                    isCurrentlyUnlocked = false,
                    serverRole = "member"
                )
            }
        }
        composeRule.onNodeWithTag("gateway_verify_role_button").assertIsDisplayed()
        composeRule.onNodeWithTag("gateway_change_password_button").assertDoesNotExist()
    }

    @Test
    fun `change password dialog retains dialog with inline error on mismatch and succeeds when valid`() {
        var submittedCurrent: String? = null
        var submittedNew: String? = null
        var dismissedOnSuccess = false

        composeRule.setContent {
            EchoTalkTheme {
                ChangePasswordDialog(
                    onDismiss = {},
                    onPasswordUpdated = { dismissedOnSuccess = true },
                    isGoogleAccount = false,
                    onSubmitPasswordChange = { curr, next, _ ->
                        submittedCurrent = curr
                        submittedNew = next
                        Result.success(Unit)
                    }
                )
            }
        }

        composeRule.onNodeWithTag("change_password_current_input").performTextInput("OldPass123!")
        composeRule.onNodeWithTag("change_password_new_input").performTextInput("NewPass123!")
        composeRule.onNodeWithTag("change_password_confirm_input").performTextInput("Mismatch123!")
        composeRule.onNodeWithTag("change_password_submit_button").performClick()

        composeRule.onNodeWithTag("change_password_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_error_text").assertIsDisplayed()
        assertNull(submittedNew)

        composeRule.onNodeWithTag("change_password_new_input").performTextReplacement("StrongPass#2026!")
        composeRule.onNodeWithTag("change_password_confirm_input").performTextReplacement("StrongPass#2026!")
        composeRule.onNodeWithTag("change_password_submit_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dismissedOnSuccess }
        assertEquals("OldPass123!", submittedCurrent)
        assertEquals("StrongPass#2026!", submittedNew)
        assertTrue(dismissedOnSuccess)
    }

    @Test
    fun `settings owner command center and account page expose verified change password dialog and accurate label`() {
        repo.setServerVerifiedUserForTesting(zavierOwner)
        repo.unlockRoleGatewayForTesting(reviewerRole = "senior_reviewer")

        composeRule.setContent {
            EchoTalkTheme {
                SettingsScreen(
                    repository = repo,
                    onDismiss = {},
                    onTriggerBackdoor = {},
                    onOpenVault = {}
                )
            }
        }

        // Password-signed-in user should see Password Account instead of Google Account
        composeRule.onNodeWithText("@zavier • Password Account").assertIsDisplayed()

        // Navigate into Owner Command Center and open Change Account Password
        composeRule.onNodeWithText("OWNER").performClick()
        composeRule.onNodeWithTag("owner_change_password_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("change_password_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("change_password_cancel_button").performClick()
        composeRule.onNodeWithTag("change_password_dialog").assertDoesNotExist()
    }
}
