package co.znxdnd.echotalk.ui.screens

import co.znxdnd.echotalk.chess.engine.Chess960
import co.znxdnd.echotalk.chess.engine.ChessAiEngine
import co.znxdnd.echotalk.chess.engine.ChessAiLevel
import co.znxdnd.echotalk.chess.engine.ChessAiPersonality
import co.znxdnd.echotalk.chess.engine.ChessGameOutcome
import co.znxdnd.echotalk.chess.engine.ChessGameRecorder
import co.znxdnd.echotalk.chess.engine.ChessPosition
import co.znxdnd.echotalk.chess.engine.ChessRulesEngine
import co.znxdnd.echotalk.chess.engine.PieceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * ChessBoardState: Comprehensive state snapshot represented by and synchronized with a FEN string.
 */
data class ChessBoardState(
    val fen: String,
    val board: Array<Array<String>>,
    val activeColor: String, // "w" or "b"
    val castlingRights: String, // "KQkq", "-", etc.
    val enPassantTarget: String, // "-", "e3", etc.
    val halfmoveClock: Int,
    val fullmoveNumber: Int,
    val isCheck: Boolean = false,
    val isCheckmate: Boolean = false,
    val isStalemate: Boolean = false,
    val isChess960: Boolean = false,
    val isInsufficientMaterial: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as ChessBoardState
        return fen == other.fen
    }

    override fun hashCode(): Int {
        return fen.hashCode()
    }
}

/**
 * ChessMoveResult: Outcome of an executed move on the chess board.
 */
data class ChessMoveResult(
    val newState: ChessBoardState,
    val capturedPiece: String?,
    val moveNotation: String,
    val isCheck: Boolean,
    val isCheckmate: Boolean,
    val isDraw: Boolean,
    val uci: String = "",
    val isStalemate: Boolean = false,
    val isInsufficientMaterial: Boolean = false,
    val isFiftyMoveDraw: Boolean = false
)

/**
 * ChessBoardManager: Crash-safe facade over the pure Kotlin [ChessRulesEngine] package.
 * Preserves existing public API for Arcade, ChessArenaComponents, and existing unit tests.
 */
object ChessBoardManager {

    const val STARTING_FEN = ChessRulesEngine.STARTING_FEN

    val pieceSymbols = mapOf(
        "K" to "♔", "Q" to "♕", "R" to "♖", "B" to "♗", "N" to "♘", "P" to "♙",
        "k" to "♚", "q" to "♛", "r" to "♜", "b" to "♝", "n" to "♞", "p" to "♟"
    )

    private fun toChessBoardState(position: ChessPosition, fenOverride: String? = null): ChessBoardState {
        val board = position.toBoardArray()
        val legalExist = ChessRulesEngine.generateLegalMoves(position).isNotEmpty()
        val inCheck = ChessRulesEngine.isKingInCheck(position, position.activeColor)
        val insufficient = ChessRulesEngine.isInsufficientMaterial(position)
        val canonicalFen = fenOverride?.takeIf { it.isNotBlank() } ?: ChessRulesEngine.toFen(position)
        return ChessBoardState(
            fen = canonicalFen,
            board = board,
            activeColor = position.activeColor.fenChar,
            castlingRights = position.castlingRights,
            enPassantTarget = position.enPassantTarget,
            halfmoveClock = position.halfmoveClock,
            fullmoveNumber = position.fullmoveNumber,
            isCheck = inCheck,
            isCheckmate = inCheck && !legalExist,
            isStalemate = !inCheck && !legalExist,
            isChess960 = position.isChess960,
            isInsufficientMaterial = insufficient
        )
    }

    private fun stateToPosition(state: ChessBoardState): ChessPosition {
        return ChessRulesEngine.fromBoardArray(
            board = state.board,
            activeColor = state.activeColor,
            castlingRights = state.castlingRights,
            enPassantTarget = state.enPassantTarget,
            halfmoveClock = state.halfmoveClock,
            fullmoveNumber = state.fullmoveNumber,
            isChess960 = state.isChess960
        )
    }

    /**
     * Parses a standard 6-field FEN string (or Chess960 X-FEN) into a ChessBoardState.
     */
    fun parseFen(fen: String = STARTING_FEN): ChessBoardState {
        return runCatching {
            val pos = ChessRulesEngine.parseFen(fen)
            toChessBoardState(pos, fenOverride = ChessRulesEngine.toFen(pos))
        }.getOrElse {
            val fallback = ChessRulesEngine.parseFen(STARTING_FEN)
            toChessBoardState(fallback, fenOverride = STARTING_FEN)
        }
    }

    /**
     * Converts a 2D board array and game state variables into a standard FEN string.
     */
    fun toFen(
        board: Array<Array<String>>,
        activeColor: String,
        castlingRights: String = "KQkq",
        enPassantTarget: String = "-",
        halfmoveClock: Int = 0,
        fullmoveNumber: Int = 1
    ): String {
        return runCatching {
            val pos = ChessRulesEngine.fromBoardArray(
                board = board,
                activeColor = activeColor,
                castlingRights = castlingRights,
                enPassantTarget = enPassantTarget,
                halfmoveClock = halfmoveClock,
                fullmoveNumber = fullmoveNumber
            )
            ChessRulesEngine.toFen(pos)
        }.getOrDefault(STARTING_FEN)
    }

    /**
     * Generates an optional Chess960 starting FEN (or standard FEN for ID 518).
     */
    fun generateChess960Fen(positionId: Int = Random.nextInt(960)): String {
        return runCatching { Chess960.startingFen(positionId) }.getOrDefault(STARTING_FEN)
    }

    /**
     * Checks if a move is legal according to FIDE chess rules and current state.
     */
    fun isValidMove(
        state: ChessBoardState,
        fromR: Int,
        fromC: Int,
        toR: Int,
        toC: Int
    ): Boolean {
        return runCatching {
            ChessRulesEngine.isValidMove(stateToPosition(state), fromR, fromC, toR, toC)
        }.getOrDefault(false)
    }

    fun isPathClear(board: Array<Array<String>>, fromR: Int, fromC: Int, toR: Int, toC: Int): Boolean {
        return runCatching {
            val pos = ChessRulesEngine.fromBoardArray(board, "w")
            ChessRulesEngine.isPathClear(pos.squares, fromR, fromC, toR, toC)
        }.getOrDefault(false)
    }

    /**
     * Checks if moving from (fromR, fromC) to (toR, toC) is a legal pawn promotion move.
     */
    fun needsPawnPromotion(
        state: ChessBoardState,
        fromR: Int,
        fromC: Int,
        toR: Int,
        toC: Int
    ): Boolean {
        return runCatching {
            ChessRulesEngine.needsPawnPromotion(stateToPosition(state), fromR, fromC, toR, toC)
        }.getOrDefault(false)
    }

    /**
     * Computes total remaining standard piece material points (P=1, N=3, B=3, R=5, Q=9) for (White, Black).
     */
    fun computeMaterialScore(board: Array<Array<String>>): Pair<Int, Int> {
        return runCatching {
            val pos = ChessRulesEngine.fromBoardArray(board, "w")
            ChessRulesEngine.computeMaterialScore(pos.squares)
        }.getOrDefault(0 to 0)
    }

    /**
     * Converts an ISO 3166-1 alpha-2 country code (e.g., "US", "JP", "CA") to a Unicode flag emoji.
     */
    fun countryCodeToFlagEmoji(countryCode: String): String {
        val clean = countryCode.trim().uppercase()
        if (clean.length != 2 || !clean[0].isLetter() || !clean[1].isLetter()) return "🌍"
        val first = Character.codePointAt(clean, 0) - 'A'.code + 0x1F1E6
        val second = Character.codePointAt(clean, 1) - 'A'.code + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    /**
     * Executes a move on the board state, returning a rich ChessMoveResult with updated FEN, SAN, and UCI.
     */
    fun executeMove(
        state: ChessBoardState,
        fromR: Int,
        fromC: Int,
        toR: Int,
        toC: Int,
        promotionPiece: String = "Q"
    ): ChessMoveResult? {
        return runCatching {
            val promoType = PieceType.fromLetter(promotionPiece) ?: PieceType.QUEEN
            val result = ChessRulesEngine.applyMove(
                position = stateToPosition(state),
                fromR = fromR,
                fromC = fromC,
                toR = toR,
                toC = toC,
                promotion = promoType
            ) ?: return null

            val newState = toChessBoardState(result.newPosition)
            ChessMoveResult(
                newState = newState,
                capturedPiece = result.capturedPieceCode,
                moveNotation = result.san,
                isCheck = result.isCheck,
                isCheckmate = result.isCheckmate,
                isDraw = result.isDraw,
                uci = result.uci,
                isStalemate = result.isStalemate,
                isInsufficientMaterial = result.isInsufficientMaterial,
                isFiftyMoveDraw = result.isFiftyMoveDraw
            )
        }.getOrNull()
    }

    fun isKingInCheck(board: Array<Array<String>>, isWhite: Boolean): Boolean {
        return runCatching {
            val pos = ChessRulesEngine.fromBoardArray(board, if (isWhite) "w" else "b")
            ChessRulesEngine.isKingInCheck(pos.squares, isWhite)
        }.getOrDefault(false)
    }

    fun isInsufficientMaterial(state: ChessBoardState): Boolean {
        return runCatching {
            ChessRulesEngine.isInsufficientMaterial(stateToPosition(state))
        }.getOrDefault(false)
    }

    fun isFiftyMoveDraw(state: ChessBoardState): Boolean {
        return state.halfmoveClock >= 100 && !state.isCheckmate
    }

    fun getAllLegalMoves(state: ChessBoardState): List<Pair<Pair<Int, Int>, Pair<Int, Int>>> {
        return runCatching {
            val legal = ChessRulesEngine.generateLegalMoves(stateToPosition(state))
            // Collapse duplicate promotion targets to preserve distinct (from -> to) square pairs
            legal.distinctBy { Triple(it.fromRow, it.fromCol, it.toRow * 8 + it.toCol) }
                .map { Pair(Pair(it.fromRow, it.fromCol), Pair(it.toRow, it.toCol)) }
        }.getOrDefault(emptyList())
    }

    fun perft(fen: String = STARTING_FEN, depth: Int): Long {
        return runCatching {
            ChessRulesEngine.perft(ChessRulesEngine.parseFen(fen), depth)
        }.getOrDefault(0L)
    }

    fun createGameRecorder(
        initialFen: String = STARTING_FEN,
        isChess960: Boolean = false
    ): ChessGameRecorder {
        return runCatching {
            ChessGameRecorder(initialFen = initialFen, isChess960 = isChess960)
        }.getOrElse {
            ChessGameRecorder(initialFen = STARTING_FEN, isChess960 = false)
        }
    }

    fun exportPgn(
        movesSan: List<String>,
        winner: String? = null,
        initialFen: String = STARTING_FEN,
        whiteName: String = "White",
        blackName: String = "Black",
        event: String = "EchoTalks Chess",
        isChess960: Boolean = false
    ): String {
        return runCatching {
            val outcome = when {
                winner == null -> ChessGameOutcome.ONGOING
                winner.contains("White", ignoreCase = true) -> ChessGameOutcome.CHECKMATE_WHITE
                winner.contains("Black", ignoreCase = true) -> ChessGameOutcome.CHECKMATE_BLACK
                winner.contains("Draw", ignoreCase = true) -> ChessGameOutcome.DRAW_AGREEMENT
                else -> ChessGameOutcome.ONGOING
            }
            ChessRulesEngine.exportPgn(
                movesSan = movesSan,
                outcome = outcome,
                initialFen = initialFen,
                whiteName = whiteName,
                blackName = blackName,
                event = event,
                isChess960 = isChess960
            )
        }.getOrDefault("")
    }

    /**
     * AI Search Result: contains the best calculated move alongside mobile telemetry metrics
     * (nodes evaluated, time elapsed, depth reached, and position evaluation).
     */
    data class AiSearchResult(
        val bestMove: Pair<Pair<Int, Int>, Pair<Int, Int>>?,
        val evaluation: Int,
        val nodesEvaluated: Int,
        val durationMs: Long,
        val depthReached: Int,
        val isCheckmate: Boolean = false
    )

    fun evaluateBoard(state: ChessBoardState): Int {
        val pos = runCatching { ChessRulesEngine.parseFen(state.fen, isChess960 = state.isChess960) }
            .getOrNull() ?: return 0
        return ChessAiEngine.evaluatePositionWhitePerspective(pos)
    }

    fun minimax(
        state: ChessBoardState,
        depth: Int,
        alpha: Int,
        beta: Int,
        isMaximizing: Boolean
    ): Int {
        val pos = runCatching { ChessRulesEngine.parseFen(state.fen, isChess960 = state.isChess960) }
            .getOrNull() ?: return evaluateBoard(state)
        val res = ChessAiEngine.findBestMove(
            position = pos,
            level = ChessAiLevel.fromNameOrDepth(null, depth),
            maxDepthOverride = depth.coerceAtLeast(1),
            timeBudgetMs = 600L
        )
        return res.evaluationCp
    }

    fun findBestMoveOptimized(
        state: ChessBoardState,
        depth: Int = 3,
        timeBudgetMs: Long = 750L,
        maxNodesBudget: Int = 80000,
        level: ChessAiLevel = ChessAiLevel.fromNameOrDepth(null, depth),
        personality: ChessAiPersonality = ChessAiPersonality.AGGRESSIVE,
        isCancelled: () -> Boolean = { false }
    ): AiSearchResult {
        val pos = runCatching { ChessRulesEngine.parseFen(state.fen, isChess960 = state.isChess960) }
            .getOrNull() ?: return AiSearchResult(null, 0, 0, 0L, 0)
        val res = ChessAiEngine.findBestMove(
            position = pos,
            level = level,
            personality = personality,
            timeBudgetMs = timeBudgetMs,
            maxDepthOverride = level.maxDepth.coerceAtLeast(1),
            maxNodes = maxNodesBudget,
            isCancelled = isCancelled
        )
        val movePair = res.bestMove?.let { (it.fromRow to it.fromCol) to (it.toRow to it.toCol) }
        return AiSearchResult(
            bestMove = movePair,
            evaluation = res.evaluationCp,
            nodesEvaluated = res.nodesEvaluated,
            durationMs = res.durationMs,
            depthReached = res.depthReached,
            isCheckmate = res.isMate
        )
    }

    suspend fun findBestMoveAsync(
        state: ChessBoardState,
        depth: Int = 3,
        timeBudgetMs: Long = 750L,
        level: ChessAiLevel = ChessAiLevel.fromNameOrDepth(null, depth),
        personality: ChessAiPersonality = ChessAiPersonality.AGGRESSIVE
    ): AiSearchResult = withContext(Dispatchers.Default) {
        val ctx = currentCoroutineContext()
        findBestMoveOptimized(
            state = state,
            depth = depth,
            timeBudgetMs = timeBudgetMs.coerceAtLeast(level.defaultTimeBudgetMs),
            level = level,
            personality = personality,
            isCancelled = { !ctx.isActive }
        )
    }

    fun findBestMove(state: ChessBoardState, depth: Int = 3): Pair<Pair<Int, Int>, Pair<Int, Int>>? {
        return findBestMoveOptimized(state, depth).bestMove
    }
}
