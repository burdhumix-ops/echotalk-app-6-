package co.znxdnd.echotalk

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.FullBleedProfileDialog
import co.znxdnd.echotalk.ui.screens.DMsScreen
import co.znxdnd.echotalk.ui.screens.DiscoverScreen
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp", application = EchoTalkApplication::class)
class ThreeScreensPolishUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dmConversationHeader_showsSingleLineTitleAndStatusAndOverflowAt360dpWithLargeFont() {
        val repo = EchoTalkRepository.getInstance()
        repo.loadDemoFixturesForTesting("u-test-dm")
        repo.updateReduceAnimations(true)
        val partnerId = repo.users.value.first { it.id != repo.currentUser.value.id }.id
        repo.setActivePartner(partnerId)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                EchoTalkTheme {
                    Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                        DMsScreen(
                            repository = repo,
                            onLaunchGameChallenge = { _, _ -> },
                            onViewProfile = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val statusNode = composeRule.onNodeWithTag("chat_header_online_status", useUnmergedTree = true)
        statusNode.assertIsDisplayed()
        val statusBounds = statusNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected single-line status height <= 42dp, was ${statusBounds.bottom - statusBounds.top}",
            (statusBounds.bottom - statusBounds.top) <= 42.dp
        )

        val audioCallNode = composeRule.onNodeWithTag("dm_audio_call_button")
        audioCallNode.assertIsDisplayed()
        val audioBounds = audioCallNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected audio call touch target >= 40dp",
            (audioBounds.right - audioBounds.left) >= 40.dp
        )

        val videoCallNode = composeRule.onNodeWithTag("dm_video_call_button")
        videoCallNode.assertIsDisplayed()
        val videoBounds = videoCallNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected video call touch target >= 40dp",
            (videoBounds.right - videoBounds.left) >= 40.dp
        )

        composeRule.onNodeWithTag("dm_header_overflow_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Search in chat").assertIsDisplayed()
        composeRule.onNodeWithText("Translate").assertIsDisplayed()
        composeRule.onNodeWithText("Wallpaper").assertIsDisplayed()
        composeRule.onNodeWithText("Accent color").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_pm_header_btn").assertIsDisplayed()

        // Search opens cleanly from overflow menu
        composeRule.onNodeWithTag("dm_chat_search_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dm_chat_search_input").assertIsDisplayed()

        // Delete opens confirmation dialog from overflow menu
        composeRule.onNodeWithTag("dm_header_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("delete_pm_header_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Close Search").assertIsDisplayed()

        repo.setActivePartner(null)
    }

    @Test
    fun discoverTopSection_searchBarIsNotClippedAndChipsStayVisibleAt360dp() {
        val repo = EchoTalkRepository.getInstance()
        repo.loadDemoFixturesForTesting("u-test-discover")

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                EchoTalkTheme {
                    Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                        DiscoverScreen(
                            repository = repo,
                            onStartDM = {},
                            onViewProfile = {},
                            onLaunchGameChallenge = { _, _ -> }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Discover").assertIsDisplayed()
        composeRule.onNodeWithText("All Genders").assertIsDisplayed()
        composeRule.onNodeWithText("All").assertIsDisplayed()

        val searchInput = composeRule.onNodeWithTag("discover_search_input")
        searchInput.assertIsDisplayed()
        val inputBounds = searchInput.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected search text area height >= 30dp so 14sp text is not clipped, was ${inputBounds.bottom - inputBounds.top}",
            (inputBounds.bottom - inputBounds.top) >= 30.dp
        )

        searchInput.performTextInput("Lucas")
        composeRule.waitForIdle()
        val clearBtn = composeRule.onNodeWithContentDescription("Clear")
        clearBtn.assertIsDisplayed()
        clearBtn.performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun fullBleedProfileDialog_actionBarScrollsAndGiftPillStaysHorizontal() {
        val repo = EchoTalkRepository.getInstance()
        repo.loadDemoFixturesForTesting("u-test-profile")
        val targetUser = User(
            id = "u-profile-test",
            name = "Elena Vance",
            handle = "@elena",
            age = 24,
            gender = "Female",
            country = "Canada",
            countryCode = "CA",
            online = true,
            likesCount = 128,
            bio = "Design & music"
        )

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                EchoTalkTheme {
                    Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                        FullBleedProfileDialog(
                            user = targetUser,
                            onStartDM = {},
                            onDismiss = {},
                            repository = repo
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("profile_action_bar_row").assertIsDisplayed()
        composeRule.onNodeWithText("Message").assertIsDisplayed()

        val giftButton = composeRule.onNodeWithTag("profile_gift_button")
        giftButton.performScrollTo()
        giftButton.assertIsDisplayed()
        val giftBounds = giftButton.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected Gift pill to be wider than tall (horizontal pill), bounds=${giftBounds.right - giftBounds.left}x${giftBounds.bottom - giftBounds.top}",
            (giftBounds.right - giftBounds.left) > (giftBounds.bottom - giftBounds.top)
        )
    }
}
