package co.znxdnd.echotalk

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.auth.AuthConstants
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.remote.SupabaseAuthService
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.PublicGroupChatMessageItem
import co.znxdnd.echotalk.ui.components.TelegramChatBubble
import co.znxdnd.echotalk.ui.screens.vault.VaultCaseDetail
import co.znxdnd.echotalk.ui.screens.vault.VaultCaseScreenContent
import co.znxdnd.echotalk.ui.screens.vault.VaultCaseSummary
import co.znxdnd.echotalk.ui.screens.vault.VaultContextEntry
import co.znxdnd.echotalk.ui.screens.vault.VaultDecisionConfirmDialog
import co.znxdnd.echotalk.ui.screens.vault.VaultFormatters
import co.znxdnd.echotalk.ui.screens.vault.VaultPendingAction
import co.znxdnd.echotalk.ui.screens.vault.VaultQueueScreenContent
import co.znxdnd.echotalk.ui.screens.vault.VaultReasonCodes
import co.znxdnd.echotalk.ui.screens.vault.VaultSubjectSummary
import co.znxdnd.echotalk.ui.screens.vault.VaultUiState
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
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
@Config(sdk = [36], qualifiers = "w400dp-h900dp", application = EchoTalkApplication::class)
class SafetyVaultTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        EchoTalkRepository.getInstance().updateReduceAnimations(true)
    }

    @Test
    fun reasonCodesList_matchesMigrationCheckConstraintAndFiltersReportable() {
        val expected = setOf(
            "harassment",
            "hate_speech",
            "threats_violence",
            "sexual_explicit",
            "graphic_violence",
            "self_harm",
            "scam_impersonation",
            "spam_abuse",
            "csam",
            "no_violation"
        )
        assertEquals(expected, VaultReasonCodes.VALID_CODES)
        assertFalse(VaultReasonCodes.REPORTABLE.any { it.code == "no_violation" })
        assertFalse(VaultReasonCodes.REPORTABLE.any { it.code == "csam" })
    }

    @Test
    fun buildContextWindow_limitsToUpToFiveBeforeAndFiveAfterPlainText() {
        val messages = (1..15).map { idx ->
            ChatMessage(
                id = "m$idx",
                sender = if (idx % 2 == 0) "Alice" else "Bob",
                text = "Message #$idx",
                timestamp = "12:${idx.toString().padStart(2, '0')}"
            )
        }
        val window = VaultFormatters.buildContextWindow(messages, "m8")
        assertEquals(10, window.size)
        assertFalse(window.any { it.text == "Message #8" })
        assertEquals("Message #3", window.first().text)
        assertEquals("Message #13", window.last().text)
    }

    @Test
    fun sortCases_ordersBySeverityThenOldestAge_andFormatsRelativeAge() {
        val lowOld = VaultCaseSummary(
            id = "c-low",
            severity = "low",
            createdAt = "2026-12-01T00:00:00Z"
        )
        val highNew = VaultCaseSummary(
            id = "c-high-new",
            severity = "high",
            createdAt = "2026-12-03T02:00:00Z"
        )
        val highOld = VaultCaseSummary(
            id = "c-high-old",
            severity = "high",
            createdAt = "2026-12-02T10:00:00Z"
        )
        val med = VaultCaseSummary(
            id = "c-med",
            severity = "medium",
            createdAt = "2026-12-01T12:00:00Z"
        )
        val sorted = VaultFormatters.sortCases(listOf(lowOld, highNew, med, highOld))
        assertEquals(listOf("c-high-old", "c-high-new", "c-med", "c-low"), sorted.map { it.id })

        val baseMs = VaultFormatters.parseIsoEpochMillis("2026-12-03T12:00:00Z")!!
        assertEquals("just now", VaultFormatters.formatRelativeAge("2026-12-03T11:59:35Z", baseMs))
        assertEquals("15m ago", VaultFormatters.formatRelativeAge("2026-12-03T11:45:00Z", baseMs))
        assertEquals("3h ago", VaultFormatters.formatRelativeAge("2026-12-03T09:00:00Z", baseMs))
        assertEquals("2d ago", VaultFormatters.formatRelativeAge("2026-12-01T12:00:00Z", baseMs))
    }

    @Test
    fun edgeLoginFailure_disabledOrBlockedAccount_returnsPlainUnavailableMessage() {
        val authService = SupabaseAuthService.getInstance(ApplicationProvider.getApplicationContext())
        val err403 = authService.parseEdgeFunctionFailure(
            statusCode = 403,
            bodyText = """{"code":"account_unavailable","error":"This account is unavailable. Contact support."}"""
        )
        assertTrue(err403 is SecurityException)
        assertEquals(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE, err403.message)

        val errBodyCode = authService.parseEdgeFunctionFailure(
            statusCode = 401,
            bodyText = """{"error":"account_unavailable: permanently_blocked"}"""
        )
        assertEquals(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE, errBodyCode.message)
    }

    @Test
    fun vaultQueueScreen_showsEmptyMessageAndCollapsedPendingCount() {
        var toggled = false
        composeRule.setContent {
            EchoTalkTheme {
                VaultQueueScreenContent(
                    uiState = VaultUiState(
                        reviewerRole = "reviewer",
                        pendingCount = 12,
                        filterExpanded = false,
                        cases = emptyList()
                    ),
                    onSelectTab = {},
                    onToggleFilter = { toggled = true },
                    onSelectCategory = {},
                    onSelectStatus = {},
                    onRefresh = {},
                    onOpenCase = {},
                    onClose = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nothing waiting. Nice work.").assertIsDisplayed()
        composeRule.onNodeWithText("12 pending").assertIsDisplayed()
        composeRule.onNodeWithTag("vault_filter_toggle").performClick()
        assertTrue(toggled)
    }

    @Test
    fun vaultCaseScreen_csamNeverDisplayed_andFooterShown() {
        val csamCase = VaultCaseDetail(
            id = "case-csam-1",
            source = "image_classifier",
            category = "csam",
            reasonCode = "csam",
            status = "legal_report_pending",
            severity = "high",
            itemKind = "image",
            itemRef = "hash-only:abc123",
            itemSha256 = "0123456789abcdef0123456789abcdef",
            isCsam = true,
            subjectSummary = VaultSubjectSummary(username = "suspect_user", accountState = "permanently_blocked")
        )
        composeRule.setContent {
            EchoTalkTheme {
                VaultCaseScreenContent(
                    uiState = VaultUiState(
                        reviewerRole = "senior_reviewer",
                        activeCase = csamCase
                    ),
                    currentUserId = "reviewer-1",
                    onBack = {},
                    onRevealItem = {},
                    onExecuteDecision = { _, _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vault_csam_blocked_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vault_tap_to_review_button").assertDoesNotExist()
        composeRule.onNodeWithTag("vault_revealed_image").assertDoesNotExist()
        composeRule.onNodeWithText("Viewing is logged.").assertIsDisplayed()
        composeRule.onNodeWithText("Permanent block • Needs a second reviewer").assertIsDisplayed()
    }

    @Test
    fun vaultCaseScreen_imageTapToReviewAndDecisionNoteValidation() {
        var revealClicked = false
        val imageCase = VaultCaseDetail(
            id = "case-img-1",
            source = "image_classifier",
            category = "sexual_explicit",
            reasonCode = "sexual_explicit",
            status = "pending",
            severity = "high",
            itemKind = "image",
            itemRef = "sender/chat_1.jpg",
            context = listOf(VaultContextEntry(sender = "Sender", text = "Earlier text", createdAt = "")),
            isCsam = false,
            subjectSummary = VaultSubjectSummary(username = "sender_handle", accountAgeDays = 40, priorWarnings = 1, accountState = "active")
        )
        composeRule.setContent {
            EchoTalkTheme {
                VaultCaseScreenContent(
                    uiState = VaultUiState(
                        reviewerRole = "reviewer",
                        activeCase = imageCase
                    ),
                    currentUserId = "reviewer-1",
                    onBack = {},
                    onRevealItem = { revealClicked = true },
                    onExecuteDecision = { _, _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vault_tap_to_review_button").assertIsDisplayed().performClick()
        assertTrue(revealClicked)
        composeRule.onNodeWithText("Earlier text", substring = true).assertIsDisplayed()
    }

    @Test
    fun vaultDecisionConfirmDialog_requiresNonEmptyNote() {
        var submittedNote: String? = null
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                EchoTalkTheme {
                    VaultDecisionConfirmDialog(
                        action = VaultPendingAction.WARNING,
                        initialReasonCode = "harassment",
                        isSubmitting = false,
                        errorMessage = null,
                        onDismiss = {},
                        onConfirm = { _, note -> submittedNote = note }
                    )
                }
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("vault_decision_confirm_button").assertIsNotEnabled()
            composeRule.onNodeWithTag("vault_decision_note_input").performTextInput("Confirmed harassment in thread")
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag("vault_decision_confirm_button").assertIsEnabled().performClick()
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("Confirmed harassment in thread", submittedNote)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun recipientBlurAndSafetyRemoval_renderCorrectlyInDmAndRoom() {
        val blurredImg = ChatMessage(
            id = "dm-blur-1",
            sender = "OtherUser",
            text = "Photo",
            timestamp = "10:00",
            isDoodle = true,
            mediaUrl = "https://example.com/photo.jpg",
            safetyBlurred = true,
            safetyRemoved = false
        )
        val removedImg = blurredImg.copy(id = "room-rem-1", safetyRemoved = true)

        composeRule.setContent {
            EchoTalkTheme {
                androidx.compose.foundation.layout.Column {
                    TelegramChatBubble(
                        message = blurredImg,
                        isMe = false,
                        bubbleColor = Color.Blue,
                        displayedText = blurredImg.text,
                        onLongPress = {},
                        onTap = {},
                        onViewOnceClick = {},
                        onLaunchGame = { _, _ -> },
                        isFirstInGroup = true,
                        isLastInGroup = true
                    )
                    PublicGroupChatMessageItem(
                        message = removedImg,
                        isFirstInGroup = true,
                        isLastInGroup = true,
                        isHighlighted = false,
                        allMessages = listOf(removedImg),
                        currentUserName = "MeUser",
                        onReply = {},
                        onReact = { _, _ -> },
                        onDelete = {},
                        onJumpToMessage = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bubble_safety_view_button", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bubble_safety_view_button", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("room_safety_removed_text", useUnmergedTree = true).assertIsDisplayed()
    }
}
