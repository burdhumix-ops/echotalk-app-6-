package co.znxdnd.echotalk

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.repository.AppTheme
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.screens.DMsScreen
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import co.znxdnd.echotalk.utils.RateLimiter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OwnerPreviewUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        val repo = EchoTalkRepository.getInstance()
        repo.exitOwnerPreview()
        repo.clearSessionOnLogout()
        RateLimiter.resetForTesting()
    }

    @After
    fun tearDown() {
        val repo = EchoTalkRepository.getInstance()
        repo.exitOwnerPreview()
        repo.clearSessionOnLogout()
        RateLimiter.resetForTesting()
    }

    @Test
    fun `dms screen renders privacy shield during owner preview mode and exits preview cleanly`() {
        val repo = EchoTalkRepository.getInstance()
        val owner = User(
            id = "u-zavier-owner",
            name = "Zavier",
            handle = "@zavier",
            role = "owner",
            isOfficialOwner = true,
            isVerified = true
        )
        val target = User(
            id = "u-elena",
            name = "Elena Rostova",
            handle = "@elena",
            role = "member"
        )
        repo.setServerVerifiedUserForTesting(owner)
        repo.setUsersForTesting(listOf(owner, target))
        assertTrue(repo.startOwnerPreviewAsUser(target, AppTheme.MIDNIGHT_SLATE).isSuccess)

        composeRule.setContent {
            EchoTalkTheme {
                DMsScreen(
                    repository = repo,
                    onLaunchGameChallenge = { _, _ -> },
                    onViewProfile = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("preview_dm_privacy_shield").assertIsDisplayed()
        composeRule.onNodeWithText("Private Messages Protected").assertIsDisplayed()
        composeRule.onNodeWithTag("dm_shield_exit_preview_button").performClick()
        composeRule.waitForIdle()

        assertFalse(repo.isOwnerPreviewActive())
        assertEquals("@zavier", repo.currentUser.value.handle)
    }
}
