package co.znxdnd.echotalk

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import co.znxdnd.echotalk.ui.components.VIEW_ONCE_DURATION_MS
import co.znxdnd.echotalk.ui.components.ViewOnceViewerDialog
import co.znxdnd.echotalk.ui.components.computeViewOnceRemainingMs
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = EchoTalkApplication::class)
class ViewOnceTimerPersistenceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun computeViewOnceRemainingMs_clampsToDeadlineWithoutResetting() {
        val start = 1_000_000L
        val deadline = start + VIEW_ONCE_DURATION_MS

        assertEquals(VIEW_ONCE_DURATION_MS, computeViewOnceRemainingMs(deadline, start))
        assertEquals(6_500L, computeViewOnceRemainingMs(deadline, start + 3_500L))
        assertEquals(0L, computeViewOnceRemainingMs(deadline, start + 15_000L))
    }

    @Test
    fun viewOnceViewerDialog_recompositionDoesNotResetTimerAndCloseBurnsExactlyOnce() {
        var burnCount = 0
        var dismissCount = 0
        var recomposeTrigger by mutableIntStateOf(0)

        composeRule.setContent {
            EchoTalkTheme {
                @Suppress("UNUSED_VARIABLE")
                val tick = recomposeTrigger
                ViewOnceViewerDialog(
                    senderName = "Elena",
                    mediaUrl = null,
                    durationMs = 8_000L,
                    onBurned = { burnCount++ },
                    onDismiss = { dismissCount++ }
                )
            }
        }

        composeRule.onNodeWithText("Elena").assertIsDisplayed()
        composeRule.onNodeWithTag("view_once_timer_label").assertIsDisplayed()

        // Force parent recomposition repeatedly; close must still burn exactly once
        recomposeTrigger = 1
        composeRule.waitForIdle()
        recomposeTrigger = 2
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("view_once_close_button").performClick()
        composeRule.waitForIdle()

        assertEquals(1, burnCount)
        assertEquals(1, dismissCount)
    }
}
