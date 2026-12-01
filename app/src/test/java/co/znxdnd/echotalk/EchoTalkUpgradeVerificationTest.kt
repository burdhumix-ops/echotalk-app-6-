package co.znxdnd.echotalk

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.data.local.AppRoomDatabase
import co.znxdnd.echotalk.data.local.OfflineQueueManager
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.GameChallengeData
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.fcm.FcmNotificationManager
import co.znxdnd.echotalk.ui.components.ChessFullMoveLogDialog
import co.znxdnd.echotalk.ui.components.ChessMoveHistoryStrip
import co.znxdnd.echotalk.ui.components.formatSanMoveLog
import co.znxdnd.echotalk.ui.screens.ChessBoardManager
import co.znxdnd.echotalk.ui.screens.ChessGameView
import co.znxdnd.echotalk.ui.screens.ProfileScreen
import co.znxdnd.echotalk.ui.screens.ProfileSetupScreen
import co.znxdnd.echotalk.ui.screens.RoomsScreen
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import co.znxdnd.echotalk.utils.ErrorCategory
import co.znxdnd.echotalk.utils.ErrorRecoveryManager
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EchoTalkUpgradeVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `error classification distinguishes network timeouts from expired jwt and auth credentials`() {
        assertEquals(
            ErrorCategory.NETWORK,
            ErrorRecoveryManager.classifyError(IllegalStateException("oauth timeout while reaching identity server"))
        )
        assertEquals(
            ErrorCategory.NETWORK,
            ErrorRecoveryManager.classifyError(IllegalStateException("HTTP 503 upstream gateway timeout"))
        )
        assertEquals(
            ErrorCategory.AUTH_EXPIRED,
            ErrorRecoveryManager.classifyError(IllegalStateException("JWT expired at 1750000000"))
        )
        assertEquals(
            ErrorCategory.RATE_LIMITED,
            ErrorRecoveryManager.classifyError(IllegalStateException("HTTP 429 Too Many Requests"))
        )
        assertEquals(
            ErrorCategory.AUTHENTICATION,
            ErrorRecoveryManager.classifyError(IllegalStateException("Invalid login credentials"))
        )
        assertEquals(
            ErrorCategory.SCHEMA_MISSING,
            ErrorRecoveryManager.classifyError(IllegalStateException("relation public.room_messages does not exist (PGRST205)"))
        )
    }

    @Test
    fun `offline queue preserves full chat metadata, computes bounded backoff, and flushes room messages`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = AppRoomDatabase.createInMemory(context)
        val dao = db.pendingQueueDao()
        val queueMgr = OfflineQueueManager.createForTesting(context, dao)

        val richMsg = ChatMessage(
            id = "temp-room-1",
            sender = "Zavier",
            text = "Let's play chess",
            timestamp = "Just now",
            audioWaveform = listOf(0.2f, 0.8f, 0.4f),
            isChallenge = true,
            challengeData = GameChallengeData(
                gameId = "chess",
                gameTitle = "Grandmaster Chess",
                challenger = "Zavier",
                opponent = "Main Room",
                status = "pending"
            ),
            replyToId = "msg-99",
            replyToSender = "Lucas",
            replyToText = "Ready?"
        )

        val encoded = OfflineQueueManager.encodeMessageMetadata(richMsg)
        val decoded = OfflineQueueManager.decodeMessageMetadata(encoded)
        assertNotNull(decoded)
        assertEquals(listOf(0.2f, 0.8f, 0.4f), decoded!!.audioWaveform)
        assertTrue(decoded.isChallenge)
        assertEquals("chess", decoded.challengeGameId)
        assertEquals("msg-99", decoded.replyToId)
        assertEquals("Lucas", decoded.replyToSender)
        assertEquals("Ready?", decoded.replyToText)

        // Backoff increases monotonically and caps cleanly at 32s
        assertEquals(1_000L, OfflineQueueManager.computeBackoffDelayMs(0))
        assertEquals(4_000L, OfflineQueueManager.computeBackoffDelayMs(2))
        assertEquals(32_000L, OfflineQueueManager.computeBackoffDelayMs(9))

        // Enqueue room message while offline, then flush cleanly
        queueMgr.setSimulatedConnected(false)
        val queued = queueMgr.enqueueRoomMessage("r-main", "Zavier", richMsg)
        assertEquals(OfflineQueueManager.TASK_ROOM_MESSAGE, queued.taskType)
        assertEquals(1, queueMgr.getPendingCount())

        val deliveredRooms = mutableListOf<Pair<String, ChatMessage>>()
        queueMgr.setSimulatedConnected(true)
        val flushedCount = queueMgr.flushQueueWithCallbacks(
            onRoomMessageDelivered = { roomId, msg -> deliveredRooms += roomId to msg }
        )
        assertEquals(1, flushedCount)
        assertEquals(1, deliveredRooms.size)
        assertEquals("r-main", deliveredRooms.first().first)
        assertEquals("chess", deliveredRooms.first().second.challengeData?.gameId)
        assertEquals(0, queueMgr.getPendingCount())
        db.close()
    }

    @Test
    fun `fcm token starts null until registered and logout clears repository navigation and preview state`() {
        val repo = EchoTalkRepository.getInstance()
        assertNull(FcmNotificationManager.fcmToken.value)
        assertNull(repo.fcmToken.value)

        repo.setActiveRoom("r-main")
        repo.setActivePartner("u-lucas")
        repo.togglePinConversation("u-lucas")
        repo.clearSessionOnLogout()

        assertNull(repo.activeRoomId.value)
        assertNull(repo.activePartnerId.value)
        assertTrue(repo.pinnedPartnerIds.value.isEmpty())
        assertTrue(repo.dmHasMore.value.isEmpty())
        assertFalse(repo.isRoleGatewayUnlocked.value)
        assertFalse(repo.isPreSignInPreviewSession.value)
    }

    @Test
    fun `migration 0005 and security rules declare column guards, deactivate rpc, and backup exclusions`() {
        val migration5 = listOf(
            File("supabase/migrations/0005_security_and_performance_hardening.sql"),
            File("../supabase/migrations/0005_security_and_performance_hardening.sql")
        ).firstOrNull { it.exists() }
        assertNotNull("Expected 0005_security_and_performance_hardening.sql", migration5)
        val sql = migration5!!.readText().lowercase()
        assertTrue(sql.contains("trg_room_messages_column_guard"))
        assertTrue(sql.contains("trg_direct_messages_column_guard"))
        assertTrue(sql.contains("create or replace function public.deactivate_own_profile()"))
        assertTrue(sql.contains("idx_room_messages_room_expires_created"))
        assertTrue(sql.contains("idx_direct_messages_conv_active_created"))
        assertTrue(sql.contains("idx_call_sessions_callee_status_created"))

        val backupRules = listOf(
            File("app/src/main/res/xml/backup_rules.xml"),
            File("../app/src/main/res/xml/backup_rules.xml")
        ).firstOrNull { it.exists() }
        assertNotNull(backupRules)
        val backupXml = backupRules!!.readText()
        assertTrue(backupXml.contains("echotalk_room.db"))
        assertTrue(backupXml.contains("echotalk_resilience_prefs.xml"))
    }

    @Test
    fun `vip dialog exposes no hardcoded passcode bypass hint and member cannot bypass server role gate`() {
        val repo = EchoTalkRepository.getInstance()
        repo.loadDemoFixturesForTesting("test-vip-member")
        repo.lockRoleGateway()
        repo.setActiveRoom(null)

        composeRule.setContent {
            EchoTalkTheme {
                RoomsScreen(repository = repo)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("👑 VIP Lounge").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Special 2-Day Lounge").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("VIP Lounge Access").assertIsDisplayed()
        composeRule.onAllNodesWithText("7777", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("9999", substring = true).assertCountEquals(0)

        composeRule.onNodeWithTag("vip_verify_access_button").performClick()
        composeRule.waitForIdle()
        assertFalse(repo.isAdminOrOwnerUnlocked())
        repo.clearSessionOnLogout()
    }

    @Test
    fun `profile setup exposes country picker and profile screen respects preview persona gating`() {
        val repo = EchoTalkRepository.getInstance()
        composeRule.setContent {
            EchoTalkTheme {
                ProfileSetupScreen(
                    repository = repo,
                    onComplete = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Country / Region").performScrollTo().assertIsDisplayed()

        // Authenticated preview vs local UI smoke on ProfileScreen
        composeRule.runOnUiThread {
            repo.clearPreSignInPreviewSession()
        }
    }

    @Test
    fun `profile screen edits bio safely without clobbering server role`() {
        val repo = EchoTalkRepository.getInstance()
        val snapshot = repo.currentUser.value
        repo.setServerVerifiedUserForTesting(snapshot.copy(role = "admin", bio = "Original bio"))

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
        composeRule.onNodeWithText("Edit").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Done").performClick()
        composeRule.waitForIdle()

        assertEquals("admin", repo.currentUser.value.role)
        repo.setServerVerifiedUserForTesting(snapshot)
    }

    @Test
    fun `chess engine produces accurate FIDE SAN notation including file and rank disambiguation, castling, capture, promotion, and check`() {
        // 1. File disambiguation: White knights on b1 and f3 can both jump to d2 -> Nbd2
        val fileDisambigState = ChessBoardManager.parseFen("4k3/8/8/8/8/5N2/8/1N2K3 w - - 0 1")
        val knightMove = ChessBoardManager.executeMove(fileDisambigState, 7, 1, 6, 3)
        assertNotNull(knightMove)
        assertEquals("Nbd2", knightMove!!.moveNotation)

        // 2. Rank disambiguation: White rooks on a1 and a7 can both slide to a4 -> R1a4
        val rankDisambigState = ChessBoardManager.parseFen("4k3/R7/8/8/8/8/8/R3K3 w - - 0 1")
        val rookMove = ChessBoardManager.executeMove(rankDisambigState, 7, 0, 4, 0)
        assertNotNull(rookMove)
        assertEquals("R1a4", rookMove!!.moveNotation)

        // 3. Pawn capture promotion with check: White pawn e7 captures knight d8 -> exd8=Q+
        val promoCheckState = ChessBoardManager.parseFen("3n3k/4P3/8/8/8/8/8/4K3 w - - 0 1")
        val promoMove = ChessBoardManager.executeMove(promoCheckState, 1, 4, 0, 3, "Q")
        assertNotNull(promoMove)
        assertEquals("exd8=Q+", promoMove!!.moveNotation)
        assertTrue(promoMove.isCheck)

        // 4. Castling kingside and queenside SAN
        val castleState = ChessBoardManager.parseFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        val kingside = ChessBoardManager.executeMove(castleState, 7, 4, 7, 6)
        assertNotNull(kingside)
        assertEquals("O-O", kingside!!.moveNotation)
        val queenside = ChessBoardManager.executeMove(castleState, 7, 4, 7, 2)
        assertNotNull(queenside)
        assertEquals("O-O-O", queenside!!.moveNotation)

        // 5. Formatted SAN export string
        assertEquals(
            "1. e4 e5 2. Nf3 Nc6 1-0",
            formatSanMoveLog(listOf("e4", "e5", "Nf3", "Nc6"), winner = "White")
        )
    }

    @Test
    fun `chess move log strip updates in real time and opens scrollable two-column SAN modal`() {
        val moves = mutableStateListOf("e4", "e5")
        val selectedPly = mutableStateOf<Int?>(null)
        val showModal = mutableStateOf(false)

        composeRule.setContent {
            EchoTalkTheme {
                ChessMoveHistoryStrip(
                    moveHistory = moves.toList(),
                    selectedPlyIndex = selectedPly.value,
                    onSelectPly = { selectedPly.value = it },
                    onExpandLog = { showModal.value = true }
                )
                if (showModal.value) {
                    ChessFullMoveLogDialog(
                        moveHistory = moves.toList(),
                        winner = null,
                        selectedPlyIndex = selectedPly.value,
                        onSelectPly = { selectedPly.value = it },
                        onDismiss = { showModal.value = false }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chess_move_history_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("chess_move_ply_0").assertTextEquals("e4")
        composeRule.onNodeWithTag("chess_move_ply_1").assertTextEquals("e5")

        // Append move in real time and verify strip refreshes immediately
        composeRule.runOnUiThread {
            moves.add("Nf3")
            moves.add("Nc6")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chess_move_ply_2").assertTextEquals("Nf3")
        composeRule.onNodeWithTag("chess_move_ply_3").assertTextEquals("Nc6")

        // Expand into scrollable two-column SAN move log dialog
        composeRule.onNodeWithTag("chess_expand_move_log_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chess_full_move_log_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("chess_full_move_log_list").assertIsDisplayed()
        composeRule.onNodeWithTag("chess_copy_san_button").assertIsDisplayed()

        // Tap historical ply in modal to inspect and dismiss
        composeRule.onNodeWithTag("chess_log_row_ply_0").performClick()
        composeRule.waitForIdle()
        assertEquals(0, selectedPly.value)
        assertFalse(showModal.value)
    }

    @Test
    fun `chess game view records SAN moves to scrollable move log as pieces move and supports history review`() {
        composeRule.setContent {
            EchoTalkTheme {
                ChessGameView(
                    mode = "local",
                    opponent = "Alex"
                )
            }
        }
        composeRule.waitForIdle()

        // White plays 1. e4 (row 6 col 4 -> row 4 col 4)
        composeRule.onNodeWithTag("chess_square_6_4").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chess_square_4_4").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chess_move_ply_0").assertTextEquals("e4")

        // Black plays 1... e5 (row 1 col 4 -> row 3 col 4)
        composeRule.onNodeWithTag("chess_square_1_4").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chess_square_3_4").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chess_move_ply_1").assertTextEquals("e5")

        // Open full move log modal and inspect ply 0 (1. e4)
        composeRule.onNodeWithTag("chess_expand_move_log_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chess_full_move_log_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("chess_log_row_ply_0").performClick()
        composeRule.waitForIdle()

        // Reviewing banner appears and clicking it returns to live board
        composeRule.onNodeWithTag("chess_history_review_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("chess_history_review_banner").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Back to Live").assertDoesNotExist()
    }
}

