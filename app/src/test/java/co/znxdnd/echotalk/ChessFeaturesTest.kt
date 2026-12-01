package co.znxdnd.echotalk

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.audio.ChessHaptics
import co.znxdnd.echotalk.audio.ChessSoundManager
import co.znxdnd.echotalk.chess.engine.ChessRulesEngine
import co.znxdnd.echotalk.data.remote.ChessGameDto
import co.znxdnd.echotalk.data.remote.ChessOnlineRepository
import co.znxdnd.echotalk.data.remote.RoomMessageDto
import co.znxdnd.echotalk.data.remote.SupabaseMappers.toDomain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChessFeaturesTest {

    @Test
    fun `chess haptics suppresses playback when disabled liteMode batterySaver or backgrounded`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val haptics = ChessHaptics(context)
        val baseline = haptics.playCount()

        haptics.enabled = false
        haptics.play(ChessHaptics.Event.MOVE, liteMode = false, batterySaver = false, inForeground = true)
        assertEquals(baseline, haptics.playCount())

        haptics.enabled = true
        haptics.play(ChessHaptics.Event.CAPTURE, liteMode = true, batterySaver = false, inForeground = true)
        assertEquals(baseline, haptics.playCount())

        haptics.play(ChessHaptics.Event.CHECK, liteMode = false, batterySaver = true, inForeground = true)
        assertEquals(baseline, haptics.playCount())

        haptics.play(ChessHaptics.Event.WIN, liteMode = false, batterySaver = false, inForeground = false)
        assertEquals(baseline, haptics.playCount())
    }

    @Test
    fun `chess sound manager defaults muted and toggles cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sound = ChessSoundManager.getInstance(context)
        sound.setMuted(true)
        assertTrue(sound.isMuted())

        assertFalse(sound.toggleMute())
        assertFalse(sound.isMuted())

        assertTrue(sound.toggleMute())
        assertTrue(sound.isMuted())
    }

    @Test
    fun `online repository queue rating window expands 100 every 15s up to 400`() {
        assertEquals(100, ChessOnlineRepository.queueWindowForElapsedSeconds(0))
        assertEquals(100, ChessOnlineRepository.queueWindowForElapsedSeconds(14))
        assertEquals(200, ChessOnlineRepository.queueWindowForElapsedSeconds(15))
        assertEquals(300, ChessOnlineRepository.queueWindowForElapsedSeconds(30))
        assertEquals(400, ChessOnlineRepository.queueWindowForElapsedSeconds(45))
        assertEquals(400, ChessOnlineRepository.queueWindowForElapsedSeconds(90))
    }

    @Test
    fun `online repository parses challenge deep links and codes cleanly`() {
        assertEquals("ABC123", ChessOnlineRepository.parseChallengeCodeFromUri("echotalk://chess/join?code=AbC123"))
        assertEquals("XYZ9", ChessOnlineRepository.parseChallengeCodeFromUri("echotalk://chess/join?code=xyz9&src=push"))
        assertEquals("PLAY99", ChessOnlineRepository.parseChallengeCodeFromUri("play99"))
        assertEquals("echotalk://chess/join?code=AB12CD", ChessOnlineRepository.buildChallengeShareLink("ab12cd"))
        assertNull(ChessOnlineRepository.parseChallengeCodeFromUri(""))
        assertNull(ChessOnlineRepository.parseChallengeCodeFromUri("x"))
    }

    @Test
    fun `online repository computes live clock remaining accurately for active and finished games`() {
        val repo = ChessOnlineRepository.getInstance()
        val nowMs = 1_700_000_000_000L
        val turnStarted = Instant.ofEpochMilli(nowMs - 12_500L).toString()

        val whiteTurnGame = ChessGameDto(
            id = "g1",
            whiteId = "u1",
            blackId = "u2",
            status = "active",
            fen = ChessRulesEngine.STARTING_FEN,
            ply = 0,
            whiteMs = 300_000,
            blackMs = 300_000,
            turnStartedAt = turnStarted
        )
        val (wRem, bRem) = repo.computeLiveClockRemainingMs(whiteTurnGame, nowLocalMs = nowMs)
        assertEquals(287_500, wRem)
        assertEquals(300_000, bRem)

        val finishedGame = whiteTurnGame.copy(status = "finished", whiteMs = 180_000, blackMs = 210_000)
        val (fw, fb) = repo.computeLiveClockRemainingMs(finishedGame, nowLocalMs = nowMs)
        assertEquals(180_000, fw)
        assertEquals(210_000, fb)
    }

    @Test
    fun `room message dto parses embedded chess open challenge marker`() {
        val dto = RoomMessageDto(
            id = "m1",
            roomId = "room_general",
            senderId = "u_alice",
            senderName = "Alice",
            content = "[echotalk:chess_open:ch-123|3+2 Blitz] Who wants a blitz match?"
        )
        val msg = dto.toDomain()
        assertTrue(msg.isChallenge)
        assertNotNull(msg.challengeData)
        assertEquals("ch-123", msg.challengeData!!.challengeId)
        assertEquals("3+2 Blitz", msg.challengeData!!.timeControlLabel)
        assertEquals("open_room", msg.challengeData!!.kind)
        assertEquals("Who wants a blitz match?", msg.text)
    }

    @Test
    fun `supabase chess online migration and edge functions exist`() {
        // Locate repo root whether tests run from /app/applet or /app/applet/app
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val root = if (File(cwd, "supabase").exists()) cwd else cwd.parentFile ?: cwd

        val migration = File(root, "supabase/migrations/0006_chess_online_backend.sql")
        assertTrue("Expected 0006_chess_online_backend.sql at ${migration.absolutePath}", migration.exists())
        val sql = migration.readText()
        assertTrue(sql.contains("chess_ratings"))
        assertTrue(sql.contains("chess_queue"))
        assertTrue(sql.contains("chess_games"))
        assertTrue(sql.contains("chess_moves"))
        assertTrue(sql.contains("chess_challenges"))

        val expectedFunctions = listOf(
            "join_queue",
            "leave_queue",
            "submit_move",
            "resign",
            "offer_draw",
            "accept_draw",
            "claim_timeout",
            "abort",
            "create_challenge",
            "accept_challenge",
            "report_game",
            "send-push-notification"
        )
        for (fn in expectedFunctions) {
            val idx = File(root, "supabase/functions/$fn/index.ts")
            assertTrue("Expected Edge Function $fn/index.ts at ${idx.absolutePath}", idx.exists())
        }
    }
}
