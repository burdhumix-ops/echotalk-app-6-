package co.znxdnd.echotalk.chess.engine

import co.znxdnd.echotalk.ui.screens.ChessBoardManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessRulesEngineTest {

    @Test
    fun perftFromStartingPositionMatchesStandardCountsUpToDepth4() {
        val start = ChessRulesEngine.parseFen(ChessRulesEngine.STARTING_FEN)
        assertEquals(20L, ChessRulesEngine.perft(start, 1))
        assertEquals(400L, ChessRulesEngine.perft(start, 2))
        assertEquals(8902L, ChessRulesEngine.perft(start, 3))
        assertEquals(197281L, ChessRulesEngine.perft(start, 4))
    }

    @Test
    fun castlingBlocksOutOfThroughAndIntoCheckAndAllowsB1AttackedQueenside() {
        // White can castle both ways when clear and unattacked
        val clear = ChessRulesEngine.parseFen("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertTrue(ChessRulesEngine.isValidMove(clear, 7, 4, 7, 6))
        assertTrue(ChessRulesEngine.isValidMove(clear, 7, 4, 7, 2))

        // Rook on f8 attacks f1 -> kingside castling through check illegal; queenside still legal
        val f1Attacked = ChessRulesEngine.parseFen("4kr2/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertFalse(ChessRulesEngine.isValidMove(f1Attacked, 7, 4, 7, 6))
        assertTrue(ChessRulesEngine.isValidMove(f1Attacked, 7, 4, 7, 2))

        // Rook on c8 attacks c1 -> queenside castling into check illegal
        val c1Attacked = ChessRulesEngine.parseFen("2r1k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertFalse(ChessRulesEngine.isValidMove(c1Attacked, 7, 4, 7, 2))

        // Rook on b8 attacks b1 -> queenside castling STILL legal (king does not traverse b1)
        val b1Attacked = ChessRulesEngine.parseFen("1r2k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertTrue(ChessRulesEngine.isValidMove(b1Attacked, 7, 4, 7, 2))

        // Rook on e8 puts White king in check -> neither castling is legal
        val inCheck = ChessRulesEngine.parseFen("4r1k1/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        assertFalse(ChessRulesEngine.isValidMove(inCheck, 7, 4, 7, 6))
        assertFalse(ChessRulesEngine.isValidMove(inCheck, 7, 4, 7, 2))
    }

    @Test
    fun capturingHomeCornerRookRevokesItsCastlingRight() {
        // Black bishop on f3 captures rook on h1 -> White loses K right, keeps Q right
        val pos = ChessRulesEngine.parseFen("4k3/8/8/8/8/5b2/8/R3K2R b KQ - 0 1")
        val res = ChessRulesEngine.applyMove(pos, 5, 5, 7, 7)
        assertNotNull(res)
        assertEquals("Q", res!!.newPosition.castlingRights)
        assertEquals("r", res.capturedPieceCode?.lowercase())
    }

    @Test
    fun enPassantWorksNormallyAndBlocksHorizontalAndDiagonalPins() {
        // Normal en passant: White on d5 captures Black pawn just pushed c7->c5 (ep square c6)
        val legalEp = ChessRulesEngine.parseFen("4k3/8/8/2pP4/8/8/8/4K3 w - c6 0 1")
        val legalRes = ChessRulesEngine.applyMove(legalEp, 3, 3, 2, 2)
        assertNotNull(legalRes)
        assertEquals("p", legalRes!!.capturedPieceCode)
        assertEquals("dxc6", legalRes.san)
        assertEquals("d5c6", legalRes.uci)
        assertEquals("", legalRes.newPosition.toBoardArray()[3][2]) // c5 pawn removed

        // Horizontal en passant pin: Black king on a4, pawns on d4 & e4, White rook on h4
        // Black e4xd3 leaves king on a4 exposed to Rh4 along rank 4 -> illegal
        val horizontalPin = ChessRulesEngine.parseFen("8/8/8/8/k2Pp2R/8/8/4K3 b - d3 0 1")
        assertFalse(ChessRulesEngine.isValidMove(horizontalPin, 4, 4, 5, 3))

        // Diagonal en passant pin: White bishop on a6, White pawn on c4, Black pawn on d4, Black king on e2
        // Black d4xc3 opens the a6-e2 diagonal onto Black king -> illegal
        val diagonalPin = ChessRulesEngine.parseFen("8/8/B7/8/2Pp4/8/4k3/4K3 b - c3 0 1")
        assertFalse(ChessRulesEngine.isValidMove(diagonalPin, 4, 3, 5, 2))
    }

    @Test
    fun pawnPromotionSupportsAllPiecesUciSanAndCheckmate() {
        val pos = ChessRulesEngine.parseFen("3r4/4Pk2/8/8/8/8/8/4K3 w - - 0 1")
        val legal = ChessRulesEngine.generateLegalMoves(pos).filter {
            it.fromRow == 1 && it.fromCol == 4 && it.toRow == 0 && it.toCol == 3
        }
        assertEquals(4, legal.size)
        assertEquals(setOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT), legal.mapNotNull { it.promotion }.toSet())

        val underpromo = ChessRulesEngine.applyMove(pos, 1, 4, 0, 3, PieceType.KNIGHT)
        assertNotNull(underpromo)
        assertEquals("exd8=N+", underpromo!!.san)
        assertEquals("e7d8n", underpromo.uci)
        assertTrue(underpromo.isCheck)
    }

    @Test
    fun detectsStalemateAndCheckmateCorrectly() {
        // Stalemate after Qf7 (Qf5 -> Qf7, unobstructed by Kg6)
        val beforeStalemate = ChessRulesEngine.parseFen("7k/8/6K1/5Q2/8/8/8/8 w - - 0 1")
        val stalemateRes = ChessRulesEngine.applyMove(beforeStalemate, 3, 5, 1, 5)
        assertNotNull(stalemateRes)
        assertTrue(stalemateRes!!.isStalemate)
        assertFalse(stalemateRes.isCheckmate)
        assertTrue(stalemateRes.isDraw)
        assertEquals(ChessGameOutcome.STALEMATE, stalemateRes.outcome)

        // Fool's mate -> Qh4#
        val recorder = ChessGameRecorder()
        assertNotNull(recorder.playUci("f2f3"))
        assertNotNull(recorder.playUci("e7e5"))
        assertNotNull(recorder.playUci("g2g4"))
        val mate = recorder.playUci("d8h4")
        assertNotNull(mate)
        assertTrue(mate!!.isCheckmate)
        assertEquals("Qh4#", mate.san)
        assertEquals(ChessGameOutcome.CHECKMATE_BLACK, recorder.outcome)
        assertNull(recorder.playUci("e2e3")) // Game finished -> no further moves
    }

    @Test
    fun fiftyMoveRuleTriggersAt100HalfmovesUnlessCheckmate() {
        val at99 = ChessRulesEngine.parseFen("7k/8/6K1/8/8/8/8/R7 w - - 99 70")
        val drawMove = ChessRulesEngine.applyMove(at99, 7, 0, 6, 0)
        assertNotNull(drawMove)
        assertTrue(drawMove!!.isFiftyMoveDraw)
        assertTrue(drawMove.isDraw)
        assertEquals(ChessGameOutcome.DRAW_FIFTY_MOVE, drawMove.outcome)

        // Same 99 halfmove clock, but Ra8# delivers checkmate -> checkmate wins over 50-move rule
        val mateOverDraw = ChessRulesEngine.applyMove(at99, 7, 0, 0, 0)
        assertNotNull(mateOverDraw)
        assertTrue(mateOverDraw!!.isCheckmate)
        assertFalse(mateOverDraw.isFiftyMoveDraw)
        assertEquals(ChessGameOutcome.CHECKMATE_WHITE, mateOverDraw.outcome)
    }

    @Test
    fun threefoldRepetitionTriggersAndRespectsEnPassantAvailability() {
        val recorder = ChessGameRecorder()
        val sequence = listOf("g1f3", "g8f6", "f3g1", "f6g8", "g1f3", "g8f6", "f3g1", "f6g8")
        sequence.forEach { uci ->
            assertNotNull("Expected move $uci to be legal", recorder.playUci(uci))
        }
        assertTrue(recorder.isThreefoldRepetition())
        assertEquals(ChessGameOutcome.DRAW_THREEFOLD_REPETITION, recorder.outcome)

        // FIDE ep nuance: Position 1 has legal en passant (dxe6), so it must NOT match Position 2/3 without ep
        val epRecorder = ChessGameRecorder("4k3/3p4/8/4P3/8/8/8/4K2N b - - 0 1")
        assertNotNull(epRecorder.playUci("d7d5")) // Visit 1 with legal ep (dxe6)
        assertNotNull(epRecorder.playUci("h1f2"))
        assertNotNull(epRecorder.playUci("e8d8"))
        assertNotNull(epRecorder.playUci("f2h1"))
        assertNotNull(epRecorder.playUci("d8e8")) // Visit 2 (no ep)
        assertEquals(ChessGameOutcome.ONGOING, epRecorder.outcome)
        assertNotNull(epRecorder.playUci("h1f2"))
        assertNotNull(epRecorder.playUci("e8d8"))
        assertNotNull(epRecorder.playUci("f2h1"))
        assertNotNull(epRecorder.playUci("d8e8")) // Visit 3 overall board, but only 2nd without ep!
        assertEquals(ChessGameOutcome.ONGOING, epRecorder.outcome)
    }

    @Test
    fun insufficientMaterialMatchesFideDeadPositionRules() {
        assertTrue(ChessRulesEngine.isInsufficientMaterial(ChessRulesEngine.parseFen("4k3/8/8/8/8/8/8/4K3 w - - 0 1")))
        assertTrue(ChessRulesEngine.isInsufficientMaterial(ChessRulesEngine.parseFen("4k3/8/8/8/8/8/3N4/4K3 w - - 0 1")))
        assertTrue(ChessRulesEngine.isInsufficientMaterial(ChessRulesEngine.parseFen("4k3/8/8/8/8/8/3B4/4K3 w - - 0 1")))
        // Same-color bishops (c1 dark square + f8 dark square -> both dark squares)
        assertTrue(ChessRulesEngine.isInsufficientMaterial(ChessRulesEngine.parseFen("5b1k/8/8/8/8/8/8/2B1K3 w - - 0 1")))

        // Opposite-color bishops (c1 dark, c8 light) -> mate still legally possible
        assertFalse(ChessRulesEngine.isInsufficientMaterial(ChessRulesEngine.parseFen("2b1k3/8/8/8/8/8/8/2B1K3 w - - 0 1")))
        // Two knights vs bare king -> helpmate exists under FIDE rules
        assertFalse(ChessRulesEngine.isInsufficientMaterial(ChessRulesEngine.parseFen("4k3/8/8/8/8/8/2NN4/4K3 w - - 0 1")))
        // Pawn present -> sufficient
        assertFalse(ChessRulesEngine.isInsufficientMaterial(ChessRulesEngine.parseFen("4k3/8/8/8/8/8/4P3/4K3 w - - 0 1")))
    }

    @Test
    fun resignAndDrawAgreementFinalizeGameAndBlockMoves() {
        val resignedRecorder = ChessGameRecorder()
        resignedRecorder.playUci("e2e4")
        val resignOutcome = resignedRecorder.resign(PieceColor.WHITE)
        assertEquals(ChessGameOutcome.RESIGNED_WHITE, resignOutcome)
        assertEquals("0-1", resignOutcome.pgnResult)
        assertNull(resignedRecorder.playUci("e7e5"))

        val drawRecorder = ChessGameRecorder()
        drawRecorder.playUci("d2d4")
        val drawOutcome = drawRecorder.acceptDrawByAgreement()
        assertEquals(ChessGameOutcome.DRAW_AGREEMENT, drawOutcome)
        assertEquals("1/2-1/2", drawOutcome.pgnResult)
        assertNull(drawRecorder.playUci("d7d5"))
    }

    @Test
    fun sanDisambiguationFenRoundTripAndPgnExport() {
        // Two white rooks on a1 and f1 with king on e2 can both move to d1 -> "Rad1"
        val unblocked = ChessRulesEngine.parseFen("4k3/8/8/8/8/8/4K3/R4R2 w - - 0 1")
        val moveRes = ChessRulesEngine.applyMove(unblocked, 7, 0, 7, 3)
        assertNotNull(moveRes)
        assertEquals("Rad1", moveRes!!.san)
        assertEquals("a1d1", moveRes.uci)

        // FEN round-trip
        val sampleFen = "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3"
        assertEquals(sampleFen, ChessRulesEngine.toFen(ChessRulesEngine.parseFen(sampleFen)))

        // PGN export on Scholar's Mate
        val recorder = ChessGameRecorder()
        listOf("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7").forEach {
            assertNotNull(recorder.playUci(it))
        }
        val pgn = recorder.exportPgn(whiteName = "Alice", blackName = "Bob")
        assertTrue(pgn.contains("[White \"Alice\"]"))
        assertTrue(pgn.contains("[Black \"Bob\"]"))
        assertTrue(pgn.contains("[Result \"1-0\"]"))
        assertTrue(pgn.contains("1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6 4. Qxf7# 1-0"))
    }

    @Test
    fun chess960GeneratesValidBackRanksAndSupportsCastling() {
        assertEquals(ChessRulesEngine.STARTING_FEN, Chess960.startingFen(Chess960.STANDARD_ID))

        for (id in listOf(0, 42, 319, 518, 959)) {
            val rank = Chess960.backRank(id)
            assertEquals(8, rank.length)
            assertEquals(1, rank.count { it == 'K' })
            assertEquals(2, rank.count { it == 'R' })
            assertEquals(2, rank.count { it == 'B' })
            assertEquals(1, rank.count { it == 'Q' })
            assertEquals(2, rank.count { it == 'N' })

            val kCol = rank.indexOf('K')
            val leftRook = rank.indexOf('R')
            val rightRook = rank.lastIndexOf('R')
            assertTrue("King must sit between rooks in ID $id ($rank)", kCol in (leftRook + 1) until rightRook)

            val b1 = rank.indexOf('B')
            val b2 = rank.lastIndexOf('B')
            assertTrue("Bishops must occupy opposite colors in ID $id ($rank)", (b1 % 2) != (b2 % 2))
        }

        // Test castling in a concrete Chess960 position (ID 0: BBQNNRKR -> White King on g1, Rooks on f1 & h1)
        val fen0 = Chess960.startingFen(0)
        val custom960 = ChessRulesEngine.parseFen("4k3/8/8/8/8/8/8/5RKR w HF - 0 1", isChess960 = true)
        // Queenside castling with rook on f1 -> king moves g1->c1, rook moves f1->d1 (squares c1..e1 must be clear)
        val queenside960 = ChessRulesEngine.applyMove(custom960, 7, 6, 7, 2)
        assertNotNull(queenside960)
        assertEquals("O-O-O", queenside960!!.san)
        assertEquals("K", queenside960.newPosition.toBoardArray()[7][2])
        assertEquals("R", queenside960.newPosition.toBoardArray()[7][3])

        // Recorder exports Variant & FEN headers for Chess960
        val rec960 = ChessGameRecorder(initialFen = fen0, isChess960 = true)
        val pgn960 = rec960.exportPgn()
        assertTrue(pgn960.contains("[Variant \"Chess960\"]"))
        assertTrue(pgn960.contains("[SetUp \"1\"]"))
        assertTrue(pgn960.contains("[FEN \"$fen0\"]"))
    }

    @Test
    fun chessBoardManagerFacadeHandlesMalformedFenSafely() {
        val fallback = ChessBoardManager.parseFen("not a valid fen at all")
        assertEquals(ChessBoardManager.STARTING_FEN, fallback.fen)
        assertEquals(20L, ChessBoardManager.perft(ChessBoardManager.STARTING_FEN, 1))
    }
}
