package co.znxdnd.echotalk.chess.engine

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin FIDE-compliant chess rules engine (no Android or Compose imports).
 * Supports standard chess, optional Chess960 starting positions, Perft move generation,
 * SAN & UCI notation, FEN import/export, PGN export, threefold repetition,
 * fifty-move rule, and insufficient material detection.
 */
object ChessRulesEngine {

    const val STARTING_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    private const val EMPTY = 0
    private const val W_PAWN = 1
    private const val W_KNIGHT = 2
    private const val W_BISHOP = 3
    private const val W_ROOK = 4
    private const val W_QUEEN = 5
    private const val W_KING = 6

    private const val B_PAWN = -1
    private const val B_KNIGHT = -2
    private const val B_BISHOP = -3
    private const val B_ROOK = -4
    private const val B_QUEEN = -5
    private const val B_KING = -6

    private val FILES = charArrayOf('a', 'b', 'c', 'd', 'e', 'f', 'g', 'h')

    private val KNIGHT_OFFSETS = arrayOf(
        intArrayOf(-2, -1), intArrayOf(-2, 1),
        intArrayOf(-1, -2), intArrayOf(-1, 2),
        intArrayOf(1, -2), intArrayOf(1, 2),
        intArrayOf(2, -1), intArrayOf(2, 1)
    )

    private val KING_OFFSETS = arrayOf(
        intArrayOf(-1, -1), intArrayOf(-1, 0), intArrayOf(-1, 1),
        intArrayOf(0, -1), intArrayOf(0, 1),
        intArrayOf(1, -1), intArrayOf(1, 0), intArrayOf(1, 1)
    )

    private val BISHOP_DIRS = arrayOf(
        intArrayOf(-1, -1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(1, 1)
    )

    private val ROOK_DIRS = arrayOf(
        intArrayOf(-1, 0), intArrayOf(1, 0), intArrayOf(0, -1), intArrayOf(0, 1)
    )

    private val QUEEN_DIRS = BISHOP_DIRS + ROOK_DIRS

    fun pieceCodeToInt(code: String): Int = when (code) {
        "P" -> W_PAWN
        "N" -> W_KNIGHT
        "B" -> W_BISHOP
        "R" -> W_ROOK
        "Q" -> W_QUEEN
        "K" -> W_KING
        "p" -> B_PAWN
        "n" -> B_KNIGHT
        "b" -> B_BISHOP
        "r" -> B_ROOK
        "q" -> B_QUEEN
        "k" -> B_KING
        else -> EMPTY
    }

    fun intToPieceCode(value: Int): String = when (value) {
        W_PAWN -> "P"
        W_KNIGHT -> "N"
        W_BISHOP -> "B"
        W_ROOK -> "R"
        W_QUEEN -> "Q"
        W_KING -> "K"
        B_PAWN -> "p"
        B_KNIGHT -> "n"
        B_BISHOP -> "b"
        B_ROOK -> "r"
        B_QUEEN -> "q"
        B_KING -> "k"
        else -> ""
    }

    private fun intToPieceType(value: Int): PieceType? = when (abs(value)) {
        1 -> PieceType.PAWN
        2 -> PieceType.KNIGHT
        3 -> PieceType.BISHOP
        4 -> PieceType.ROOK
        5 -> PieceType.QUEEN
        6 -> PieceType.KING
        else -> null
    }

    fun parseFen(fen: String = STARTING_FEN, isChess960: Boolean? = null): ChessPosition {
        val parts = fen.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require(parts.size in 2..6) { "Invalid FEN field count: ${parts.size}" }

        val placement = parts[0]
        val colorToken = parts[1].lowercase(Locale.ROOT)
        require(colorToken == "w" || colorToken == "b") { "Invalid FEN active color: ${parts[1]}" }
        val activeColor = PieceColor.fromFen(colorToken)

        val castlingRaw = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "-"
        require(castlingRaw == "-" || castlingRaw.all { it in "KQkqABCDEFGHabcdefgh" }) {
            "Invalid FEN castling rights: $castlingRaw"
        }

        val enPassantRaw = parts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: "-"
        require(enPassantRaw == "-" || ChessSquare.fromAlgebraic(enPassantRaw) != null) {
            "Invalid FEN en passant square: $enPassantRaw"
        }

        val halfmoveToken = parts.getOrNull(4)
        val halfmove = if (halfmoveToken != null) {
            halfmoveToken.toIntOrNull()?.takeIf { it >= 0 }
                ?: throw IllegalArgumentException("Invalid FEN halfmove clock: $halfmoveToken")
        } else 0

        val fullmoveToken = parts.getOrNull(5)
        val fullmove = if (fullmoveToken != null) {
            fullmoveToken.toIntOrNull()?.takeIf { it >= 1 }
                ?: throw IllegalArgumentException("Invalid FEN fullmove number: $fullmoveToken")
        } else 1

        val squares = IntArray(64)
        val ranks = placement.split("/")
        require(ranks.size == 8) { "Invalid FEN rank count: ${ranks.size}" }
        for (r in 0 until 8) {
            var c = 0
            for (ch in ranks[r]) {
                if (ch in '1'..'8') {
                    c += ch - '0'
                } else {
                    val code = pieceCodeToInt(ch.toString())
                    require(code != EMPTY) { "Invalid FEN piece character: '$ch'" }
                    require(c < 8) { "FEN rank $r exceeds 8 files" }
                    squares[r * 8 + c] = code
                    c++
                }
            }
            require(c == 8) { "FEN rank $r has $c files instead of 8" }
        }

        val detected960 = isChess960 ?: detectChess960(squares, castlingRaw)

        return ChessPosition(
            squares = squares,
            activeColor = activeColor,
            castlingRights = castlingRaw,
            enPassantTarget = enPassantRaw,
            halfmoveClock = halfmove,
            fullmoveNumber = fullmove,
            isChess960 = detected960
        )
    }

    private fun detectChess960(squares: IntArray, castling: String): Boolean {
        if (castling == "-") return false
        for (ch in castling) {
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'H' && upper != 'K' && upper != 'Q') {
                return true
            }
            if ((ch == 'K' || ch == 'Q') && squares[7 * 8 + 4] != W_KING) {
                if ((0..7).any { squares[7 * 8 + it] == W_KING }) return true
            }
            if ((ch == 'k' || ch == 'q') && squares[4] != B_KING) {
                if ((0..7).any { squares[it] == B_KING }) return true
            }
        }
        return false
    }

    fun fromBoardArray(
        board: Array<Array<String>>,
        activeColor: String,
        castlingRights: String = "KQkq",
        enPassantTarget: String = "-",
        halfmoveClock: Int = 0,
        fullmoveNumber: Int = 1,
        isChess960: Boolean = false
    ): ChessPosition {
        val squares = IntArray(64)
        for (r in 0..7) {
            val row = board.getOrNull(r) ?: continue
            for (c in 0..7) {
                squares[r * 8 + c] = pieceCodeToInt(row.getOrNull(c).orEmpty())
            }
        }
        val cleanCastling = castlingRights.ifBlank { "-" }
        return ChessPosition(
            squares = squares,
            activeColor = PieceColor.fromFen(activeColor),
            castlingRights = cleanCastling,
            enPassantTarget = enPassantTarget.ifBlank { "-" },
            halfmoveClock = halfmoveClock.coerceAtLeast(0),
            fullmoveNumber = fullmoveNumber.coerceAtLeast(1),
            isChess960 = isChess960 || detectChess960(squares, cleanCastling)
        )
    }

    fun toFen(position: ChessPosition): String {
        val sb = StringBuilder(64)
        for (r in 0..7) {
            var emptyCount = 0
            for (c in 0..7) {
                val piece = position.squares[r * 8 + c]
                if (piece == EMPTY) {
                    emptyCount++
                } else {
                    if (emptyCount > 0) {
                        sb.append(emptyCount)
                        emptyCount = 0
                    }
                    sb.append(intToPieceCode(piece))
                }
            }
            if (emptyCount > 0) sb.append(emptyCount)
            if (r < 7) sb.append('/')
        }
        sb.append(' ').append(position.activeColor.fenChar)
        sb.append(' ').append(position.castlingRights.ifBlank { "-" })
        sb.append(' ').append(position.enPassantTarget.ifBlank { "-" })
        sb.append(' ').append(position.halfmoveClock)
        sb.append(' ').append(position.fullmoveNumber)
        return sb.toString()
    }

    fun isPathClear(squares: IntArray, fromR: Int, fromC: Int, toR: Int, toC: Int): Boolean {
        val dr = (toR - fromR).coerceIn(-1, 1)
        val dc = (toC - fromC).coerceIn(-1, 1)
        var curR = fromR + dr
        var curC = fromC + dc
        while (curR != toR || curC != toC) {
            if (curR !in 0..7 || curC !in 0..7) return false
            if (squares[curR * 8 + curC] != EMPTY) return false
            curR += dr
            curC += dc
        }
        return true
    }

    fun isKingInCheck(position: ChessPosition, color: PieceColor = position.activeColor): Boolean =
        isKingInCheck(position.squares, color == PieceColor.WHITE)

    fun isKingInCheck(squares: IntArray, isWhiteKing: Boolean): Boolean {
        val targetKing = if (isWhiteKing) W_KING else B_KING
        var kingR = -1
        var kingC = -1
        for (idx in 0 until 64) {
            if (squares[idx] == targetKing) {
                kingR = idx / 8
                kingC = idx % 8
                break
            }
        }
        if (kingR == -1) return false
        return isSquareAttacked(squares, kingR, kingC, byWhite = !isWhiteKing)
    }

    fun isSquareAttacked(squares: IntArray, targetR: Int, targetC: Int, byWhite: Boolean): Boolean {
        // Pawn attacks
        val attackerPawn = if (byWhite) W_PAWN else B_PAWN
        val pawnSourceRow = if (byWhite) targetR + 1 else targetR - 1
        if (pawnSourceRow in 0..7) {
            if (targetC - 1 >= 0 && squares[pawnSourceRow * 8 + targetC - 1] == attackerPawn) return true
            if (targetC + 1 <= 7 && squares[pawnSourceRow * 8 + targetC + 1] == attackerPawn) return true
        }

        // Knight attacks
        val attackerKnight = if (byWhite) W_KNIGHT else B_KNIGHT
        for (offset in KNIGHT_OFFSETS) {
            val r = targetR + offset[0]
            val c = targetC + offset[1]
            if (r in 0..7 && c in 0..7 && squares[r * 8 + c] == attackerKnight) return true
        }

        // King attacks
        val attackerKing = if (byWhite) W_KING else B_KING
        for (offset in KING_OFFSETS) {
            val r = targetR + offset[0]
            val c = targetC + offset[1]
            if (r in 0..7 && c in 0..7 && squares[r * 8 + c] == attackerKing) return true
        }

        // Bishop / Queen diagonal rays
        val attackerBishop = if (byWhite) W_BISHOP else B_BISHOP
        val attackerQueen = if (byWhite) W_QUEEN else B_QUEEN
        for (dir in BISHOP_DIRS) {
            var r = targetR + dir[0]
            var c = targetC + dir[1]
            while (r in 0..7 && c in 0..7) {
                val p = squares[r * 8 + c]
                if (p != EMPTY) {
                    if (p == attackerBishop || p == attackerQueen) return true
                    break
                }
                r += dir[0]
                c += dir[1]
            }
        }

        // Rook / Queen orthogonal rays
        val attackerRook = if (byWhite) W_ROOK else B_ROOK
        for (dir in ROOK_DIRS) {
            var r = targetR + dir[0]
            var c = targetC + dir[1]
            while (r in 0..7 && c in 0..7) {
                val p = squares[r * 8 + c]
                if (p != EMPTY) {
                    if (p == attackerRook || p == attackerQueen) return true
                    break
                }
                r += dir[0]
                c += dir[1]
            }
        }

        return false
    }

    /**
     * Generates all pseudo-legal moves for the active side, then filters to strictly legal moves.
     * Promotions generate 4 distinct moves (Q, R, B, N) for FIDE & Perft accuracy.
     */
    fun generateLegalMoves(position: ChessPosition): List<ChessMove> {
        val isWhite = position.activeColor == PieceColor.WHITE
        val squares = position.squares
        val result = ArrayList<ChessMove>(48)
        val epSq = ChessSquare.fromAlgebraic(position.enPassantTarget)

        for (idx in 0 until 64) {
            val piece = squares[idx]
            if (piece == EMPTY) continue
            if ((piece > 0) != isWhite) continue

            val fromR = idx / 8
            val fromC = idx % 8

            when (abs(piece)) {
                1 -> generatePawnMoves(position, fromR, fromC, isWhite, epSq, result)
                2 -> generateStepMoves(squares, fromR, fromC, isWhite, KNIGHT_OFFSETS, result)
                3 -> generateSlidingMoves(squares, fromR, fromC, isWhite, BISHOP_DIRS, result)
                4 -> generateSlidingMoves(squares, fromR, fromC, isWhite, ROOK_DIRS, result)
                5 -> generateSlidingMoves(squares, fromR, fromC, isWhite, QUEEN_DIRS, result)
                6 -> {
                    generateStepMoves(squares, fromR, fromC, isWhite, KING_OFFSETS, result)
                    generateCastlingMoves(position, fromR, fromC, isWhite, result)
                }
            }
        }
        return result
    }

    private fun generatePawnMoves(
        position: ChessPosition,
        fromR: Int,
        fromC: Int,
        isWhite: Boolean,
        epSq: ChessSquare?,
        out: MutableList<ChessMove>
    ) {
        val squares = position.squares
        val dir = if (isWhite) -1 else 1
        val startRank = if (isWhite) 6 else 1
        val promoRank = if (isWhite) 0 else 7
        val oneR = fromR + dir
        if (oneR !in 0..7) return

        // Single push
        if (squares[oneR * 8 + fromC] == EMPTY) {
            addPawnMoveWithPromotions(position, fromR, fromC, oneR, fromC, isWhite, promoRank, isEp = false, out = out)

            // Double push from initial rank
            if (fromR == startRank) {
                val twoR = fromR + dir * 2
                if (squares[twoR * 8 + fromC] == EMPTY) {
                    tryAddLegalMove(
                        position,
                        ChessMove(fromR, fromC, twoR, fromC),
                        isWhite,
                        out
                    )
                }
            }
        }

        // Captures (standard and en passant)
        for (dc in intArrayOf(-1, 1)) {
            val toC = fromC + dc
            if (toC !in 0..7) continue
            val target = squares[oneR * 8 + toC]
            if (target != EMPTY && (target > 0) != isWhite) {
                addPawnMoveWithPromotions(position, fromR, fromC, oneR, toC, isWhite, promoRank, isEp = false, out = out)
            } else if (target == EMPTY && epSq != null && epSq.row == oneR && epSq.col == toC) {
                // Only legal en passant if enemy pawn actually sits beside us
                val capturedPawn = squares[fromR * 8 + toC]
                val expectedEnemyPawn = if (isWhite) B_PAWN else W_PAWN
                if (capturedPawn == expectedEnemyPawn) {
                    tryAddLegalMove(
                        position,
                        ChessMove(fromR, fromC, oneR, toC, isEnPassant = true),
                        isWhite,
                        out
                    )
                }
            }
        }
    }

    private fun addPawnMoveWithPromotions(
        position: ChessPosition,
        fromR: Int,
        fromC: Int,
        toR: Int,
        toC: Int,
        isWhite: Boolean,
        promoRank: Int,
        isEp: Boolean,
        out: MutableList<ChessMove>
    ) {
        if (toR == promoRank) {
            for (promo in arrayOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)) {
                tryAddLegalMove(
                    position,
                    ChessMove(fromR, fromC, toR, toC, promotion = promo, isEnPassant = isEp),
                    isWhite,
                    out
                )
            }
        } else {
            tryAddLegalMove(
                position,
                ChessMove(fromR, fromC, toR, toC, isEnPassant = isEp),
                isWhite,
                out
            )
        }
    }

    private fun generateStepMoves(
        squares: IntArray,
        fromR: Int,
        fromC: Int,
        isWhite: Boolean,
        offsets: Array<IntArray>,
        out: MutableList<ChessMove>
    ) {
        for (offset in offsets) {
            val toR = fromR + offset[0]
            val toC = fromC + offset[1]
            if (toR !in 0..7 || toC !in 0..7) continue
            val dest = squares[toR * 8 + toC]
            if (dest != EMPTY && (dest > 0) == isWhite) continue
            val move = ChessMove(fromR, fromC, toR, toC)
            if (isLegalAfterMove(squares, move, isWhite)) {
                out.add(move)
            }
        }
    }

    private fun generateSlidingMoves(
        squares: IntArray,
        fromR: Int,
        fromC: Int,
        isWhite: Boolean,
        dirs: Array<IntArray>,
        out: MutableList<ChessMove>
    ) {
        for (dir in dirs) {
            var toR = fromR + dir[0]
            var toC = fromC + dir[1]
            while (toR in 0..7 && toC in 0..7) {
                val dest = squares[toR * 8 + toC]
                if (dest != EMPTY) {
                    if ((dest > 0) != isWhite) {
                        val move = ChessMove(fromR, fromC, toR, toC)
                        if (isLegalAfterMove(squares, move, isWhite)) {
                            out.add(move)
                        }
                    }
                    break
                }
                val move = ChessMove(fromR, fromC, toR, toC)
                if (isLegalAfterMove(squares, move, isWhite)) {
                    out.add(move)
                }
                toR += dir[0]
                toC += dir[1]
            }
        }
    }

    private data class CastlingOption(
        val rightChar: Char,
        val rookCol: Int,
        val kingDestCol: Int,
        val rookDestCol: Int
    )

    private fun resolveCastlingOptions(
        position: ChessPosition,
        kingRow: Int,
        kingCol: Int,
        isWhite: Boolean
    ): List<CastlingOption> {
        val rights = position.castlingRights
        if (rights == "-" || rights.isBlank()) return emptyList()
        val expectedRook = if (isWhite) W_ROOK else B_ROOK
        val homeRank = if (isWhite) 7 else 0
        if (kingRow != homeRank) return emptyList()

        val options = mutableListOf<CastlingOption>()
        for (ch in rights) {
            val matchesSide = if (isWhite) ch.isUpperCase() else ch.isLowerCase()
            if (!matchesSide) continue

            val upper = ch.uppercaseChar()
            when (upper) {
                'K' -> {
                    val rookCol = if (position.isChess960) {
                        (kingCol + 1..7).lastOrNull { position.squares[homeRank * 8 + it] == expectedRook } ?: -1
                    } else 7
                    if (rookCol in 0..7 && position.squares[homeRank * 8 + rookCol] == expectedRook) {
                        options.add(CastlingOption(ch, rookCol, 6, 5))
                    }
                }
                'Q' -> {
                    val rookCol = if (position.isChess960) {
                        (0 until kingCol).firstOrNull { position.squares[homeRank * 8 + it] == expectedRook } ?: -1
                    } else 0
                    if (rookCol in 0..7 && position.squares[homeRank * 8 + rookCol] == expectedRook) {
                        options.add(CastlingOption(ch, rookCol, 2, 3))
                    }
                }
                in 'A'..'H' -> {
                    val rookCol = upper.code - 'A'.code
                    if (rookCol != kingCol && position.squares[homeRank * 8 + rookCol] == expectedRook) {
                        val kingside = rookCol > kingCol
                        options.add(
                            CastlingOption(
                                rightChar = ch,
                                rookCol = rookCol,
                                kingDestCol = if (kingside) 6 else 2,
                                rookDestCol = if (kingside) 5 else 3
                            )
                        )
                    }
                }
            }
        }
        return options
    }

    private fun generateCastlingMoves(
        position: ChessPosition,
        kingRow: Int,
        kingCol: Int,
        isWhite: Boolean,
        out: MutableList<ChessMove>
    ) {
        val options = resolveCastlingOptions(position, kingRow, kingCol, isWhite)
        if (options.isEmpty()) return

        val squares = position.squares
        // Cannot castle out of check
        if (isSquareAttacked(squares, kingRow, kingCol, byWhite = !isWhite)) return

        for (opt in options) {
            val minClear = min(min(kingCol, opt.kingDestCol), min(opt.rookCol, opt.rookDestCol))
            val maxClear = max(max(kingCol, opt.kingDestCol), max(opt.rookCol, opt.rookDestCol))

            var blocked = false
            for (c in minClear..maxClear) {
                if (c == kingCol || c == opt.rookCol) continue
                if (squares[kingRow * 8 + c] != EMPTY) {
                    blocked = true
                    break
                }
            }
            if (blocked) continue

            // King cannot pass through OR land on an attacked square
            val kStepStart = min(kingCol, opt.kingDestCol)
            val kStepEnd = max(kingCol, opt.kingDestCol)
            var passesThroughCheck = false
            for (c in kStepStart..kStepEnd) {
                if (isSquareAttacked(squares, kingRow, c, byWhite = !isWhite)) {
                    passesThroughCheck = true
                    break
                }
            }
            if (passesThroughCheck) continue

            // Final sanity check after moving king + rook (covers edge pins in Chess960)
            val candidate = ChessMove(
                fromRow = kingRow,
                fromCol = kingCol,
                toRow = kingRow,
                toCol = opt.kingDestCol,
                isCastling = true,
                castlingRookFromCol = opt.rookCol,
                castlingRookToCol = opt.rookDestCol
            )
            if (isLegalAfterMove(squares, candidate, isWhite)) {
                out.add(candidate)
            }
        }
    }

    private fun tryAddLegalMove(
        position: ChessPosition,
        move: ChessMove,
        isWhite: Boolean,
        out: MutableList<ChessMove>
    ) {
        if (isLegalAfterMove(position.squares, move, isWhite)) {
            out.add(move)
        }
    }

    private fun isLegalAfterMove(squares: IntArray, move: ChessMove, isWhite: Boolean): Boolean {
        val copy = squares.copyOf()
        applyRawSquares(copy, move, isWhite)
        return !isKingInCheck(copy, isWhite)
    }

    private fun applyRawSquares(squares: IntArray, move: ChessMove, isWhite: Boolean) {
        val movingPiece = squares[move.fromRow * 8 + move.fromCol]

        if (move.isEnPassant) {
            squares[move.fromRow * 8 + move.toCol] = EMPTY
        }

        if (move.isCastling) {
            val rookPiece = squares[move.fromRow * 8 + move.castlingRookFromCol]
            squares[move.fromRow * 8 + move.fromCol] = EMPTY
            squares[move.fromRow * 8 + move.castlingRookFromCol] = EMPTY
            squares[move.toRow * 8 + move.toCol] = movingPiece
            squares[move.toRow * 8 + move.castlingRookToCol] = rookPiece
            return
        }

        squares[move.fromRow * 8 + move.fromCol] = EMPTY
        squares[move.toRow * 8 + move.toCol] = if (move.promotion != null) {
            pieceCodeToInt(move.promotion.toCode(if (isWhite) PieceColor.WHITE else PieceColor.BLACK))
        } else {
            movingPiece
        }
    }

    fun findLegalMove(
        position: ChessPosition,
        fromR: Int,
        fromC: Int,
        toR: Int,
        toC: Int,
        promotion: PieceType? = PieceType.QUEEN
    ): ChessMove? {
        if (fromR !in 0..7 || fromC !in 0..7 || toR !in 0..7 || toC !in 0..7) return null
        val isWhite = position.activeColor == PieceColor.WHITE
        val movingPiece = position.squares[fromR * 8 + fromC]
        if (movingPiece == EMPTY || (movingPiece > 0) != isWhite) return null

        val legalMoves = generateLegalMoves(position)
        val exact = legalMoves.firstOrNull { m ->
            m.fromRow == fromR && m.fromCol == fromC && m.toRow == toR && m.toCol == toC &&
                (m.promotion == null || m.promotion == (promotion ?: PieceType.QUEEN))
        }
        if (exact != null) return exact

        // In Chess960, UI clicks on the castling rook square also unambiguously identify that castling move
        if (position.isChess960 && abs(movingPiece) == W_KING && fromR == toR) {
            return legalMoves.firstOrNull { m ->
                m.isCastling && m.fromRow == fromR && m.fromCol == fromC && m.castlingRookFromCol == toC
            }
        }
        return null
    }

    fun isValidMove(position: ChessPosition, fromR: Int, fromC: Int, toR: Int, toC: Int): Boolean {
        return findLegalMove(position, fromR, fromC, toR, toC) != null
    }

    fun needsPawnPromotion(position: ChessPosition, fromR: Int, fromC: Int, toR: Int, toC: Int): Boolean {
        if (fromR !in 0..7 || fromC !in 0..7 || toR !in 0..7 || toC !in 0..7) return false
        val piece = position.squares[fromR * 8 + fromC]
        val isPromo = (piece == W_PAWN && toR == 0) || (piece == B_PAWN && toR == 7)
        if (!isPromo) return false
        return isValidMove(position, fromR, fromC, toR, toC)
    }

    fun applyMove(
        position: ChessPosition,
        fromR: Int,
        fromC: Int,
        toR: Int,
        toC: Int,
        promotion: PieceType? = PieceType.QUEEN
    ): EngineMoveResult? {
        val move = findLegalMove(position, fromR, fromC, toR, toC, promotion) ?: return null
        return executeLegalMove(position, move)
    }

    fun executeLegalMove(position: ChessPosition, move: ChessMove): EngineMoveResult {
        val isWhite = position.activeColor == PieceColor.WHITE
        val movingInt = position.squares[move.fromRow * 8 + move.fromCol]
        val movingCode = intToPieceCode(movingInt)
        val movingType = intToPieceType(movingInt) ?: PieceType.PAWN

        val capturedCode: String? = when {
            move.isEnPassant -> intToPieceCode(position.squares[move.fromRow * 8 + move.toCol]).ifEmpty { null }
            move.isCastling -> null
            else -> intToPieceCode(position.squares[move.toRow * 8 + move.toCol]).ifEmpty { null }
        }

        val nextSquares = position.squares.copyOf()
        applyRawSquares(nextSquares, move, isWhite)

        // Update castling rights (handles king move, rook move, AND capturing a rook on its home corner)
        val newCastling = updateCastlingRights(position, move)

        // Update en passant target square on double pawn push
        val newEnPassant = if (movingType == PieceType.PAWN && abs(move.toRow - move.fromRow) == 2) {
            val epRow = if (isWhite) move.fromRow - 1 else move.fromRow + 1
            "${FILES[move.fromCol]}${8 - epRow}"
        } else {
            "-"
        }

        // Halfmove clock resets on pawn move or capture
        val newHalfmove = if (movingType == PieceType.PAWN || capturedCode != null) 0 else position.halfmoveClock + 1
        val nextColor = position.activeColor.opposite()
        val newFullmove = if (position.activeColor == PieceColor.BLACK) position.fullmoveNumber + 1 else position.fullmoveNumber

        val newPosition = ChessPosition(
            squares = nextSquares,
            activeColor = nextColor,
            castlingRights = newCastling,
            enPassantTarget = newEnPassant,
            halfmoveClock = newHalfmove,
            fullmoveNumber = newFullmove,
            isChess960 = position.isChess960
        )

        val nextLegalMoves = generateLegalMoves(newPosition)
        val nextInCheck = isKingInCheck(newPosition, nextColor)
        val isCheckmate = nextInCheck && nextLegalMoves.isEmpty()
        val isStalemate = !nextInCheck && nextLegalMoves.isEmpty()
        val isFiftyMove = !isCheckmate && newHalfmove >= 100
        val isInsufficient = !isCheckmate && isInsufficientMaterial(newPosition)

        val outcome = when {
            isCheckmate -> if (isWhite) ChessGameOutcome.CHECKMATE_WHITE else ChessGameOutcome.CHECKMATE_BLACK
            isStalemate -> ChessGameOutcome.STALEMATE
            isFiftyMove -> ChessGameOutcome.DRAW_FIFTY_MOVE
            isInsufficient -> ChessGameOutcome.DRAW_INSUFFICIENT_MATERIAL
            else -> ChessGameOutcome.ONGOING
        }

        val san = buildSan(
            positionBefore = position,
            move = move,
            movingType = movingType,
            isCapture = capturedCode != null,
            nextInCheck = nextInCheck,
            isCheckmate = isCheckmate
        )

        return EngineMoveResult(
            newPosition = newPosition,
            move = move,
            capturedPieceCode = capturedCode,
            san = san,
            uci = move.toUci(),
            isCheck = nextInCheck,
            isCheckmate = isCheckmate,
            isStalemate = isStalemate,
            isFiftyMoveDraw = isFiftyMove,
            isInsufficientMaterial = isInsufficient,
            outcome = outcome
        )
    }

    private fun updateCastlingRights(position: ChessPosition, move: ChessMove): String {
        if (position.castlingRights == "-" || position.castlingRights.isBlank()) return "-"
        val movingInt = position.squares[move.fromRow * 8 + move.fromCol]
        val isWhite = movingInt > 0
        val movingType = intToPieceType(movingInt)
        val rights = StringBuilder()

        for (ch in position.castlingRights) {
            val chIsWhite = ch.isUpperCase()
            val upper = ch.uppercaseChar()
            val homeRow = if (chIsWhite) 7 else 0

            // King moved -> drop all rights of moving side
            if (movingType == PieceType.KING && chIsWhite == isWhite) continue

            // Resolve the rook column represented by this castling character
            val rookColForRight = when (upper) {
                'K' -> if (position.isChess960) {
                    val kingCol = findKingColOnRow(position.squares, homeRow, chIsWhite)
                    if (kingCol >= 0) (kingCol + 1..7).lastOrNull {
                        position.squares[homeRow * 8 + it] == (if (chIsWhite) W_ROOK else B_ROOK)
                    } ?: -1 else -1
                } else 7
                'Q' -> if (position.isChess960) {
                    val kingCol = findKingColOnRow(position.squares, homeRow, chIsWhite)
                    if (kingCol >= 0) (0 until kingCol).firstOrNull {
                        position.squares[homeRow * 8 + it] == (if (chIsWhite) W_ROOK else B_ROOK)
                    } ?: -1 else -1
                } else 0
                in 'A'..'H' -> upper.code - 'A'.code
                else -> -1
            }

            // Drop if that rook moved from its home square OR was captured on its home square
            if (rookColForRight >= 0) {
                if (move.fromRow == homeRow && move.fromCol == rookColForRight) continue
                if (move.toRow == homeRow && move.toCol == rookColForRight) continue
            }

            rights.append(ch)
        }

        return if (rights.isEmpty()) "-" else rights.toString()
    }

    private fun findKingColOnRow(squares: IntArray, row: Int, isWhite: Boolean): Int {
        val target = if (isWhite) W_KING else B_KING
        for (c in 0..7) {
            if (squares[row * 8 + c] == target) return c
        }
        return -1
    }

    private fun buildSan(
        positionBefore: ChessPosition,
        move: ChessMove,
        movingType: PieceType,
        isCapture: Boolean,
        nextInCheck: Boolean,
        isCheckmate: Boolean
    ): String {
        val checkSuffix = when {
            isCheckmate -> "#"
            nextInCheck -> "+"
            else -> ""
        }

        if (move.isCastling) {
            val base = if (move.toCol == 6) "O-O" else "O-O-O"
            return "$base$checkSuffix"
        }

        val toSq = "${FILES[move.toCol]}${8 - move.toRow}"
        val promoSuffix = move.promotion?.let { "=${it.upperLetter}" }.orEmpty()

        if (movingType == PieceType.PAWN) {
            val prefix = if (isCapture) "${FILES[move.fromCol]}x" else ""
            return "$prefix$toSq$promoSuffix$checkSuffix"
        }

        val pieceLetter = movingType.sanLetter
        val captureMarker = if (isCapture) "x" else ""
        var disambiguation = ""

        if (movingType != PieceType.KING) {
            val legalMoves = generateLegalMoves(positionBefore)
            val movingCode = positionBefore.squares[move.fromRow * 8 + move.fromCol]
            val ambiguousOrigins = legalMoves.filter { other ->
                (other.fromRow != move.fromRow || other.fromCol != move.fromCol) &&
                    other.toRow == move.toRow &&
                    other.toCol == move.toCol &&
                    positionBefore.squares[other.fromRow * 8 + other.fromCol] == movingCode
            }
            if (ambiguousOrigins.isNotEmpty()) {
                val shareFile = ambiguousOrigins.any { it.fromCol == move.fromCol }
                val shareRank = ambiguousOrigins.any { it.fromRow == move.fromRow }
                disambiguation = when {
                    !shareFile -> FILES[move.fromCol].toString()
                    !shareRank -> (8 - move.fromRow).toString()
                    else -> "${FILES[move.fromCol]}${8 - move.fromRow}"
                }
            }
        }

        return "$pieceLetter$disambiguation$captureMarker$toSq$promoSuffix$checkSuffix"
    }

    /**
     * FIDE insufficient material draw check (dead positions where checkmate is impossible):
     * - K vs K
     * - K+N vs K
     * - K+B vs K
     * - K+B+... vs K+B+... where all bishops are on same-colored squares
     */
    fun isInsufficientMaterial(position: ChessPosition): Boolean {
        var whiteKnights = 0
        var blackKnights = 0
        var whiteLightBishops = 0
        var whiteDarkBishops = 0
        var blackLightBishops = 0
        var blackDarkBishops = 0

        for (idx in 0 until 64) {
            val p = position.squares[idx]
            if (p == EMPTY || abs(p) == W_KING) continue
            val r = idx / 8
            val c = idx % 8
            val isLightSquare = (r + c) % 2 == 0
            when (p) {
                W_PAWN, B_PAWN, W_ROOK, B_ROOK, W_QUEEN, B_QUEEN -> return false
                W_KNIGHT -> whiteKnights++
                B_KNIGHT -> blackKnights++
                W_BISHOP -> if (isLightSquare) whiteLightBishops++ else whiteDarkBishops++
                B_BISHOP -> if (isLightSquare) blackLightBishops++ else blackDarkBishops++
            }
        }

        val totalKnights = whiteKnights + blackKnights
        val lightBishops = whiteLightBishops + blackLightBishops
        val darkBishops = whiteDarkBishops + blackDarkBishops
        val totalBishops = lightBishops + darkBishops
        val totalMinor = totalKnights + totalBishops

        if (totalMinor == 0) return true // K vs K
        if (totalMinor == 1) return true // KN vs K or KB vs K
        if (totalKnights == 0 && (lightBishops == 0 || darkBishops == 0)) {
            // Only same-colored bishops exist on the board (e.g., KB vs kb on same color)
            return true
        }
        return false
    }

    /**
     * Canonical position key for FIDE threefold repetition:
     * Piece placement + active color + castling rights + legal en passant capture availability.
     */
    fun positionRepetitionKey(position: ChessPosition): String {
        val sb = StringBuilder(72)
        for (idx in 0 until 64) {
            val p = position.squares[idx]
            sb.append(if (p == EMPTY) '.' else intToPieceCode(p))
        }
        sb.append('|').append(position.activeColor.fenChar)
        sb.append('|').append(position.castlingRights.ifBlank { "-" })

        // FIDE rule: en passant target only differentiates positions if an ep capture is actually legal
        val epSq = ChessSquare.fromAlgebraic(position.enPassantTarget)
        val hasLegalEp = if (epSq != null) {
            generateLegalMoves(position).any { it.isEnPassant }
        } else false
        sb.append('|').append(if (hasLegalEp) position.enPassantTarget else "-")
        return sb.toString()
    }

    fun evaluateTerminalOutcome(
        position: ChessPosition,
        repetitionCount: Int = 1
    ): ChessGameOutcome {
        val legalMoves = generateLegalMoves(position)
        val inCheck = isKingInCheck(position, position.activeColor)
        return when {
            inCheck && legalMoves.isEmpty() -> {
                if (position.activeColor == PieceColor.WHITE) ChessGameOutcome.CHECKMATE_BLACK
                else ChessGameOutcome.CHECKMATE_WHITE
            }
            !inCheck && legalMoves.isEmpty() -> ChessGameOutcome.STALEMATE
            position.halfmoveClock >= 100 -> ChessGameOutcome.DRAW_FIFTY_MOVE
            repetitionCount >= 3 -> ChessGameOutcome.DRAW_THREEFOLD_REPETITION
            isInsufficientMaterial(position) -> ChessGameOutcome.DRAW_INSUFFICIENT_MATERIAL
            else -> ChessGameOutcome.ONGOING
        }
    }

    /**
     * Fast Perft node counter for move-generator correctness verification.
     */
    fun perft(position: ChessPosition, depth: Int): Long {
        if (depth <= 0) return 1L
        val moves = generateLegalMoves(position)
        if (depth == 1) return moves.size.toLong()

        val isWhite = position.activeColor == PieceColor.WHITE
        val nextColor = position.activeColor.opposite()
        var nodes = 0L

        for (move in moves) {
            val nextSquares = position.squares.copyOf()
            applyRawSquares(nextSquares, move, isWhite)
            val movingInt = position.squares[move.fromRow * 8 + move.fromCol]
            val movingType = intToPieceType(movingInt) ?: PieceType.PAWN
            val newCastling = updateCastlingRights(position, move)
            val newEp = if (movingType == PieceType.PAWN && abs(move.toRow - move.fromRow) == 2) {
                val epRow = if (isWhite) move.fromRow - 1 else move.fromRow + 1
                "${FILES[move.fromCol]}${8 - epRow}"
            } else "-"

            val child = ChessPosition(
                squares = nextSquares,
                activeColor = nextColor,
                castlingRights = newCastling,
                enPassantTarget = newEp,
                halfmoveClock = 0,
                fullmoveNumber = position.fullmoveNumber,
                isChess960 = position.isChess960
            )
            nodes += perft(child, depth - 1)
        }
        return nodes
    }

    fun computeMaterialScore(squares: IntArray): Pair<Int, Int> {
        var whiteScore = 0
        var blackScore = 0
        for (p in squares) {
            if (p == EMPTY) continue
            val pts = intToPieceType(p)?.materialPoints ?: 0
            if (p > 0) whiteScore += pts else blackScore += pts
        }
        return Pair(whiteScore, blackScore)
    }

    fun formatSanMoveText(movesSan: List<String>, pgnResult: String? = null): String {
        if (movesSan.isEmpty()) return pgnResult?.takeIf { it != "*" }.orEmpty()
        val pairs = movesSan.chunked(2)
        val body = pairs.mapIndexed { idx, pair ->
            val moveNum = idx + 1
            val white = pair.getOrNull(0).orEmpty()
            val black = pair.getOrNull(1)
            if (!black.isNullOrBlank()) "$moveNum. $white $black" else "$moveNum. $white"
        }.joinToString(" ")
        return if (!pgnResult.isNullOrBlank() && pgnResult != "*") "$body $pgnResult" else body
    }

    fun exportPgn(
        movesSan: List<String>,
        outcome: ChessGameOutcome = ChessGameOutcome.ONGOING,
        initialFen: String = STARTING_FEN,
        whiteName: String = "White",
        blackName: String = "Black",
        event: String = "EchoTalks Chess",
        site: String = "EchoTalks",
        date: String = "????.??.??",
        isChess960: Boolean = false
    ): String {
        val sb = StringBuilder()
        fun tag(name: String, value: String) {
            val sanitized = value.replace("\"", "'")
            sb.append('[').append(name).append(" \"").append(sanitized).append("\"]\n")
        }

        tag("Event", event)
        tag("Site", site)
        tag("Date", date)
        tag("Round", "-")
        tag("White", whiteName.ifBlank { "White" })
        tag("Black", blackName.ifBlank { "Black" })
        tag("Result", outcome.pgnResult)
        if (isChess960) {
            tag("Variant", "Chess960")
        }
        if (initialFen.trim() != STARTING_FEN) {
            tag("SetUp", "1")
            tag("FEN", initialFen.trim())
        }
        sb.append('\n')
        val moveBody = formatSanMoveText(movesSan, outcome.pgnResult)
        sb.append(if (moveBody.isNotBlank()) moveBody else outcome.pgnResult)
        return sb.toString()
    }
}
