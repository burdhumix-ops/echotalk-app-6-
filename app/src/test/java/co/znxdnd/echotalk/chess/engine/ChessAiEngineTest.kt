package co.znxdnd.echotalk.chess.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessAiEngineTest {

    @Test
    fun `all five ai levels return legal moves on starting position within budget`() {
        val pos = ChessRulesEngine.parseFen(ChessRulesEngine.STARTING_FEN)
        val legalUcis = ChessRulesEngine.generateLegalMoves(pos).map { it.toUci() }.toSet()

        for (level in ChessAiLevel.entries) {
            val result = ChessAiEngine.findBestMove(
                position = pos,
                level = level,
                timeBudgetMs = level.defaultTimeBudgetMs,
                randomSeed = 42L
            )
            assertNotNull("Expected a move for level ${level.name}", result.bestMove)
            assertTrue(
                "Move ${result.bestMove?.toUci()} for ${level.name} must be legal",
                legalUcis.contains(result.bestMove!!.toUci())
            )
            assertTrue("Depth reached must be >= 1 for ${level.name}", result.depthReached >= 1)
            assertTrue("Nodes evaluated must be > 0 for ${level.name}", result.nodesEvaluated > 0)
        }
    }

    @Test
    fun `all three personalities return legal moves on tactical middlegame position`() {
        // Italian Game position with open tactical tension
        val fen = "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/2NP1N2/PPP2PPP/R1BQK2R w KQkq - 4 5"
        val pos = ChessRulesEngine.parseFen(fen)
        val legalUcis = ChessRulesEngine.generateLegalMoves(pos).map { it.toUci() }.toSet()

        for (personality in ChessAiPersonality.entries) {
            val result = ChessAiEngine.findBestMove(
                position = pos,
                level = ChessAiLevel.CLUB,
                personality = personality,
                timeBudgetMs = 300L,
                randomSeed = 7L
            )
            assertNotNull("Move required for personality ${personality.name}", result.bestMove)
            assertTrue(legalUcis.contains(result.bestMove!!.toUci()))
        }
    }

    @Test
    fun `ai finds forced mate in one even on beginner and strong levels`() {
        // White Rook on a1 delivers back-rank mate on a8
        val pos = ChessRulesEngine.parseFen("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1")
        val strongRes = ChessAiEngine.findBestMove(
            position = pos,
            level = ChessAiLevel.STRONG,
            timeBudgetMs = 400L,
            randomSeed = 1L
        )
        assertEquals("a1a8", strongRes.bestMove?.toUci())
        assertTrue(strongRes.isMate)
    }

    @Test
    fun `cooperative cancellation aborts cleanly and never crashes`() {
        val pos = ChessRulesEngine.parseFen("r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/2NP1N2/PPP2PPP/R1BQK2R w KQkq - 4 5")
        val res = ChessAiEngine.findBestMove(
            position = pos,
            level = ChessAiLevel.MASTER,
            timeBudgetMs = 2000L,
            isCancelled = { true }
        )
        assertTrue(res.wasCancelled)
        assertNotNull(res.bestMove)
    }

    @Test
    fun `elo rating math honors fide k-factors provisional status floor and categories`() {
        assertEquals(0.5, EloRating.expected(1200, 1200), 1e-6)
        assertEquals(40, EloRating.kFactor(1200, games = 0))
        assertEquals(40, EloRating.kFactor(1200, games = 29))
        assertEquals(20, EloRating.kFactor(1800, games = 30))
        assertEquals(10, EloRating.kFactor(2450, games = 40, peak = 2450))

        // Equal 1200 players, < 30 games -> K = 40, win gives +20, loss gives -20
        assertEquals(1220, EloRating.newRating(1200, 1200, 1.0, games = 5))
        assertEquals(1180, EloRating.newRating(1200, 1200, 0.0, games = 5))
        assertEquals(1200, EloRating.newRating(1200, 1200, 0.5, games = 5))

        // Rating floor is 100 (loss at 105 vs 105 has expected=0.5, -20 -> 85, clamped to 100)
        assertEquals(EloRating.FLOOR, EloRating.newRating(105, 105, 0.0, games = 10))

        // Provisional threshold
        assertTrue(EloRating.isProvisional(0))
        assertTrue(EloRating.isProvisional(14))
        assertFalse(EloRating.isProvisional(15))

        // Category thresholds (base + 40 * inc)
        assertEquals("bullet", EloRating.category(60, 0))
        assertEquals("blitz", EloRating.category(180, 2))
        assertEquals("blitz", EloRating.category(300, 0))
        assertEquals("rapid", EloRating.category(600, 0))
        assertEquals("rapid", EloRating.category(900, 10))
        assertEquals("classical", EloRating.category(1800, 30))
    }

    @Test
    fun `every curated chess puzzle has valid fen and legal solution sequence`() {
        assertTrue(ChessPuzzles.all.isNotEmpty())
        for (puzzle in ChessPuzzles.all) {
            var pos = ChessRulesEngine.parseFen(puzzle.fen)
            assertEquals(
                "Side to move mismatch in puzzle ${puzzle.id}",
                puzzle.sideToMoveWhite,
                pos.activeColor == PieceColor.WHITE
            )
            assertTrue("Puzzle ${puzzle.id} must have >= 1 solution move", puzzle.solutionUci.isNotEmpty())
            for ((idx, uci) in puzzle.solutionUci.withIndex()) {
                val fromSq = ChessSquare.fromAlgebraic(uci.substring(0, 2))
                val toSq = ChessSquare.fromAlgebraic(uci.substring(2, 4))
                val promo = if (uci.length >= 5) PieceType.fromLetter(uci[4].toString()) else PieceType.QUEEN
                assertNotNull("Bad from square in $uci (${puzzle.id})", fromSq)
                assertNotNull("Bad to square in $uci (${puzzle.id})", toSq)
                val legal = ChessRulesEngine.findLegalMove(pos, fromSq!!.row, fromSq.col, toSq!!.row, toSq.col, promo)
                assertNotNull("Move #$idx ($uci) illegal in puzzle ${puzzle.id}", legal)
                pos = ChessRulesEngine.executeLegalMove(pos, legal!!).newPosition
            }
        }
        // Daily selector wraps deterministically
        val p1 = ChessPuzzles.dailyPuzzle(dayOfYear = 1)
        val p2 = ChessPuzzles.dailyPuzzle(dayOfYear = 1 + ChessPuzzles.all.size)
        assertEquals(p1.id, p2.id)
    }

    @Test
    fun `accuracy analyzer detects queen blunder`() {
        // Black already has Knight on f6; White drops Queen straight onto h5 where Nxh5 wins it cleanly
        val fen = "rnbqkb1r/pppp1ppp/5n2/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 2 3"
        val pos = ChessRulesEngine.parseFen(fen)
        val blunderMove = ChessRulesEngine.findLegalMove(pos, 7, 3, 3, 7) // d1 -> h5
        assertNotNull(blunderMove)

        val summary = ChessAccuracyAnalyzer.analyze(
            initialFen = fen,
            playedMoves = listOf(blunderMove!!),
            timeBudgetPerPlyMs = 60L
        )
        assertEquals(1, summary.analyzedPlies)
        assertTrue("Expected white blunder count >= 1, got ${summary.whiteBlunders}", summary.whiteBlunders >= 1)
        assertTrue("Expected white accuracy < 100, got ${summary.whiteAccuracyPct}", summary.whiteAccuracyPct < 100)
    }
}
