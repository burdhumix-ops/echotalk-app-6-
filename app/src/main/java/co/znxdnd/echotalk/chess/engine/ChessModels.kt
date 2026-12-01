package co.znxdnd.echotalk.chess.engine

import java.util.Locale
import kotlin.random.Random

/**
 * Pure Kotlin chess domain models.
 * Zero Android, Compose, or framework dependencies.
 */
enum class PieceColor(val fenChar: String) {
    WHITE("w"),
    BLACK("b");

    fun opposite(): PieceColor = if (this == WHITE) BLACK else WHITE

    companion object {
        fun fromFen(token: String): PieceColor =
            if (token.trim().lowercase(Locale.ROOT) == "b") BLACK else WHITE
    }
}

enum class PieceType(val upperLetter: String, val sanLetter: String, val materialPoints: Int) {
    PAWN("P", "", 1),
    KNIGHT("N", "N", 3),
    BISHOP("B", "B", 3),
    ROOK("R", "R", 5),
    QUEEN("Q", "Q", 9),
    KING("K", "K", 0);

    fun toCode(color: PieceColor): String =
        if (color == PieceColor.WHITE) upperLetter else upperLetter.lowercase(Locale.ROOT)

    companion object {
        fun fromLetter(letter: String?): PieceType? = when (letter?.trim()?.uppercase(Locale.ROOT)) {
            "P" -> PAWN
            "N" -> KNIGHT
            "B" -> BISHOP
            "R" -> ROOK
            "Q" -> QUEEN
            "K" -> KING
            else -> null
        }
    }
}

data class ChessSquare(val row: Int, val col: Int) {
    val isValid: Boolean get() = row in 0..7 && col in 0..7

    fun toAlgebraic(): String {
        if (!isValid) return "-"
        val file = ('a'.code + col).toChar()
        val rank = 8 - row
        return "$file$rank"
    }

    companion object {
        fun fromAlgebraic(sq: String?): ChessSquare? {
            if (sq == null || sq.length != 2) return null
            val file = sq[0].lowercaseChar()
            val rank = sq[1].digitToIntOrNull() ?: return null
            val col = file.code - 'a'.code
            val row = 8 - rank
            return if (row in 0..7 && col in 0..7) ChessSquare(row, col) else null
        }
    }
}

data class ChessMove(
    val fromRow: Int,
    val fromCol: Int,
    val toRow: Int,
    val toCol: Int,
    val promotion: PieceType? = null,
    val isCastling: Boolean = false,
    val castlingRookFromCol: Int = -1,
    val castlingRookToCol: Int = -1,
    val isEnPassant: Boolean = false
) {
    fun toUci(): String {
        val from = ChessSquare(fromRow, fromCol).toAlgebraic()
        val to = ChessSquare(toRow, toCol).toAlgebraic()
        val promo = promotion?.upperLetter?.lowercase(Locale.ROOT).orEmpty()
        return "$from$to$promo"
    }
}

enum class ChessGameOutcome(
    val isFinished: Boolean,
    val isDraw: Boolean,
    val pgnResult: String,
    val reasonLabel: String
) {
    ONGOING(false, false, "*", "In progress"),
    CHECKMATE_WHITE(true, false, "1-0", "White wins by checkmate"),
    CHECKMATE_BLACK(true, false, "0-1", "Black wins by checkmate"),
    STALEMATE(true, true, "1/2-1/2", "Draw by stalemate"),
    DRAW_FIFTY_MOVE(true, true, "1/2-1/2", "Draw by fifty-move rule"),
    DRAW_THREEFOLD_REPETITION(true, true, "1/2-1/2", "Draw by threefold repetition"),
    DRAW_INSUFFICIENT_MATERIAL(true, true, "1/2-1/2", "Draw by insufficient material"),
    DRAW_AGREEMENT(true, true, "1/2-1/2", "Draw by agreement"),
    RESIGNED_WHITE(true, false, "0-1", "White resigned"),
    RESIGNED_BLACK(true, false, "1-0", "Black resigned")
}

/**
 * Compact flat-array chess position used inside the pure rules engine.
 * Piece encoding in [squares]:
 * 0 = empty, +1..+6 = White (P, N, B, R, Q, K), -1..-6 = Black (p, n, b, r, q, k).
 */
data class ChessPosition(
    val squares: IntArray,
    val activeColor: PieceColor,
    val castlingRights: String,
    val enPassantTarget: String,
    val halfmoveClock: Int,
    val fullmoveNumber: Int,
    val isChess960: Boolean = false
) {
    fun toBoardArray(): Array<Array<String>> {
        return Array(8) { r ->
            Array(8) { c ->
                ChessRulesEngine.intToPieceCode(squares[r * 8 + c])
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChessPosition) return false
        return activeColor == other.activeColor &&
            castlingRights == other.castlingRights &&
            enPassantTarget == other.enPassantTarget &&
            halfmoveClock == other.halfmoveClock &&
            fullmoveNumber == other.fullmoveNumber &&
            isChess960 == other.isChess960 &&
            squares.contentEquals(other.squares)
    }

    override fun hashCode(): Int {
        var result = squares.contentHashCode()
        result = 31 * result + activeColor.hashCode()
        result = 31 * result + castlingRights.hashCode()
        result = 31 * result + enPassantTarget.hashCode()
        result = 31 * result + halfmoveClock
        result = 31 * result + fullmoveNumber
        result = 31 * result + isChess960.hashCode()
        return result
    }
}

data class EngineMoveResult(
    val newPosition: ChessPosition,
    val move: ChessMove,
    val capturedPieceCode: String?,
    val san: String,
    val uci: String,
    val isCheck: Boolean,
    val isCheckmate: Boolean,
    val isStalemate: Boolean,
    val isFiftyMoveDraw: Boolean,
    val isInsufficientMaterial: Boolean,
    val outcome: ChessGameOutcome
) {
    val isDraw: Boolean get() = outcome.isDraw
}

data class RecordedChessMove(
    val ply: Int,
    val san: String,
    val uci: String,
    val fenAfter: String,
    val capturedPieceCode: String?,
    val isCheck: Boolean,
    val isCheckmate: Boolean
)

/**
 * Tracks a complete game's move history, threefold-repetition counts, resignation,
 * draw-by-agreement, and FIDE PGN export without mutating external UI state.
 */
class ChessGameRecorder(
    initialFen: String = ChessRulesEngine.STARTING_FEN,
    val isChess960: Boolean = false
) {
    val initialPosition: ChessPosition = ChessRulesEngine.parseFen(initialFen, isChess960 = isChess960)
    val initialFenString: String = ChessRulesEngine.toFen(initialPosition)

    var currentPosition: ChessPosition = initialPosition
        private set

    var outcome: ChessGameOutcome = ChessRulesEngine.evaluateTerminalOutcome(initialPosition, repetitionCount = 1)
        private set

    private val _moves = mutableListOf<RecordedChessMove>()
    val moves: List<RecordedChessMove> get() = _moves.toList()

    private val repetitionCounts = mutableMapOf<String, Int>().apply {
        val key = ChessRulesEngine.positionRepetitionKey(initialPosition)
        this[key] = 1
    }

    fun currentRepetitionCount(): Int {
        val key = ChessRulesEngine.positionRepetitionKey(currentPosition)
        return repetitionCounts[key] ?: 0
    }

    fun isThreefoldRepetition(): Boolean = currentRepetitionCount() >= 3

    fun playMove(
        fromRow: Int,
        fromCol: Int,
        toRow: Int,
        toCol: Int,
        promotion: PieceType? = PieceType.QUEEN
    ): EngineMoveResult? {
        if (outcome.isFinished) return null
        val result = ChessRulesEngine.applyMove(currentPosition, fromRow, fromCol, toRow, toCol, promotion)
            ?: return null

        currentPosition = result.newPosition
        val repKey = ChessRulesEngine.positionRepetitionKey(currentPosition)
        val count = (repetitionCounts[repKey] ?: 0) + 1
        repetitionCounts[repKey] = count

        val finalOutcome = when {
            result.outcome.isFinished -> result.outcome
            count >= 3 -> ChessGameOutcome.DRAW_THREEFOLD_REPETITION
            else -> ChessGameOutcome.ONGOING
        }
        outcome = finalOutcome

        val updatedResult = result.copy(outcome = finalOutcome)
        _moves.add(
            RecordedChessMove(
                ply = _moves.size + 1,
                san = updatedResult.san,
                uci = updatedResult.uci,
                fenAfter = ChessRulesEngine.toFen(updatedResult.newPosition),
                capturedPieceCode = updatedResult.capturedPieceCode,
                isCheck = updatedResult.isCheck,
                isCheckmate = updatedResult.isCheckmate
            )
        )
        return updatedResult
    }

    fun playUci(uci: String): EngineMoveResult? {
        val clean = uci.trim()
        if (clean.length < 4) return null
        val fromSq = ChessSquare.fromAlgebraic(clean.substring(0, 2)) ?: return null
        val toSq = ChessSquare.fromAlgebraic(clean.substring(2, 4)) ?: return null
        val promo = if (clean.length >= 5) PieceType.fromLetter(clean[4].toString()) else PieceType.QUEEN
        return playMove(fromSq.row, fromSq.col, toSq.row, toSq.col, promo)
    }

    fun resign(resigningColor: PieceColor): ChessGameOutcome {
        if (outcome.isFinished) return outcome
        outcome = if (resigningColor == PieceColor.WHITE) {
            ChessGameOutcome.RESIGNED_WHITE
        } else {
            ChessGameOutcome.RESIGNED_BLACK
        }
        return outcome
    }

    fun acceptDrawByAgreement(): ChessGameOutcome {
        if (outcome.isFinished) return outcome
        outcome = ChessGameOutcome.DRAW_AGREEMENT
        return outcome
    }

    fun exportPgn(
        whiteName: String = "White",
        blackName: String = "Black",
        event: String = "EchoTalks Chess",
        site: String = "EchoTalks",
        date: String = "????.??.??"
    ): String {
        return ChessRulesEngine.exportPgn(
            movesSan = _moves.map { it.san },
            outcome = outcome,
            initialFen = initialFenString,
            whiteName = whiteName,
            blackName = blackName,
            event = event,
            site = site,
            date = date,
            isChess960 = isChess960 || initialPosition.isChess960
        )
    }
}

/**
 * Scharnagl Chess960 starting-position generator (IDs 0..959; 518 = classic setup).
 */
object Chess960 {
    const val STANDARD_ID = 518

    private val lightCols = intArrayOf(1, 3, 5, 7)
    private val darkCols = intArrayOf(0, 2, 4, 6)
    private val knightCombinations = arrayOf(
        intArrayOf(0, 1),
        intArrayOf(0, 2),
        intArrayOf(0, 3),
        intArrayOf(0, 4),
        intArrayOf(1, 2),
        intArrayOf(1, 3),
        intArrayOf(1, 4),
        intArrayOf(2, 3),
        intArrayOf(2, 4),
        intArrayOf(3, 4)
    )

    fun backRank(positionId: Int = Random.nextInt(960)): String {
        val id = ((positionId % 960) + 960) % 960
        val rank = CharArray(8) { '.' }

        val n2 = id / 4
        val b1 = id % 4
        rank[lightCols[b1]] = 'B'

        val n3 = n2 / 4
        val b2 = n2 % 4
        rank[darkCols[b2]] = 'B'

        val n4 = n3 / 6
        val qIdx = n3 % 6
        var emptyIdx = 0
        for (c in 0..7) {
            if (rank[c] == '.') {
                if (emptyIdx == qIdx) {
                    rank[c] = 'Q'
                    break
                }
                emptyIdx++
            }
        }

        val knightPair = knightCombinations[n4.coerceIn(0, 9)]
        val emptyBeforeKnights = mutableListOf<Int>()
        for (c in 0..7) {
            if (rank[c] == '.') emptyBeforeKnights.add(c)
        }
        rank[emptyBeforeKnights[knightPair[0]]] = 'N'
        rank[emptyBeforeKnights[knightPair[1]]] = 'N'

        val remaining = mutableListOf<Int>()
        for (c in 0..7) {
            if (rank[c] == '.') remaining.add(c)
        }
        rank[remaining[0]] = 'R'
        rank[remaining[1]] = 'K'
        rank[remaining[2]] = 'R'

        return String(rank)
    }

    fun startingFen(positionId: Int = Random.nextInt(960)): String {
        val id = ((positionId % 960) + 960) % 960
        if (id == STANDARD_ID) return ChessRulesEngine.STARTING_FEN

        val whiteRank = backRank(id)
        val blackRank = whiteRank.lowercase(Locale.ROOT)

        // X-FEN / Shredder-FEN castling files (e.g., "HAha")
        val rookCols = whiteRank.indices.filter { whiteRank[it] == 'R' }
        val kingCol = whiteRank.indexOf('K')
        val rightRookFile = ('A'.code + rookCols.last { it > kingCol }).toChar()
        val leftRookFile = ('A'.code + rookCols.first { it < kingCol }).toChar()
        val castling = "$rightRookFile$leftRookFile${rightRookFile.lowercaseChar()}${leftRookFile.lowercaseChar()}"

        return "$blackRank/pppppppp/8/8/8/8/PPPPPPPP/$whiteRank w $castling - 0 1"
    }
}
