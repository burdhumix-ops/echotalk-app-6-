package co.znxdnd.echotalk.chess.engine

import kotlin.math.abs
import kotlin.random.Random

enum class ChessAiLevel(
    val label: String,
    val ratingEstimate: Int,
    val maxDepth: Int,
    val defaultTimeBudgetMs: Long,
    val blunderChance: Double,
    val maxMistakeDropCp: Int,
    val noiseCp: Int
) {
    BEGINNER("Beginner", 750, maxDepth = 1, defaultTimeBudgetMs = 150L, blunderChance = 0.35, maxMistakeDropCp = 260, noiseCp = 120),
    CASUAL("Casual", 1100, maxDepth = 2, defaultTimeBudgetMs = 300L, blunderChance = 0.16, maxMistakeDropCp = 110, noiseCp = 45),
    CLUB("Club", 1450, maxDepth = 3, defaultTimeBudgetMs = 550L, blunderChance = 0.0, maxMistakeDropCp = 25, noiseCp = 12),
    STRONG("Strong", 1800, maxDepth = 4, defaultTimeBudgetMs = 900L, blunderChance = 0.0, maxMistakeDropCp = 0, noiseCp = 0),
    MASTER("Master", 2150, maxDepth = 6, defaultTimeBudgetMs = 1400L, blunderChance = 0.0, maxMistakeDropCp = 0, noiseCp = 0);

    companion object {
        fun fromNameOrDepth(name: String?, depth: Int = 3): ChessAiLevel {
            if (!name.isNullOrBlank()) {
                entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) || it.label.equals(name.trim(), ignoreCase = true) }
                    ?.let { return it }
            }
            return when {
                depth <= 1 -> BEGINNER
                depth == 2 -> CASUAL
                depth == 3 -> CLUB
                depth == 4 -> STRONG
                else -> MASTER
            }
        }
    }
}

enum class ChessAiPersonality(
    val label: String,
    val subtitle: String,
    val attackWeight: Double,
    val kingSafetyWeight: Double,
    val centerControlWeight: Double,
    val knightBonus: Int,
    val bishopBonus: Int
) {
    AGGRESSIVE(
        label = "Aggressive",
        subtitle = "Seeks attacks, open files & king pressure",
        attackWeight = 1.35,
        kingSafetyWeight = 0.85,
        centerControlWeight = 1.15,
        knightBonus = 8,
        bishopBonus = 12
    ),
    DEFENSIVE(
        label = "Defensive",
        subtitle = "Prioritizes king shelter, pawn chains & solid endgames",
        attackWeight = 0.80,
        kingSafetyWeight = 1.45,
        centerControlWeight = 0.95,
        knightBonus = 0,
        bishopBonus = 6
    ),
    TRICKY(
        label = "Tricky",
        subtitle = "Favors tactical forks, knight outposts & sharp counterplay",
        attackWeight = 1.20,
        kingSafetyWeight = 1.0,
        centerControlWeight = 1.25,
        knightBonus = 18,
        bishopBonus = 4
    );

    companion object {
        fun fromName(name: String?): ChessAiPersonality {
            if (name.isNullOrBlank()) return AGGRESSIVE
            return entries.firstOrNull {
                it.name.equals(name.trim(), ignoreCase = true) || it.label.equals(name.trim(), ignoreCase = true)
            } ?: AGGRESSIVE
        }
    }
}

data class ChessAiSearchResult(
    val bestMove: ChessMove?,
    val evaluationCp: Int,
    val nodesEvaluated: Int,
    val durationMs: Long,
    val depthReached: Int,
    val isMate: Boolean = false,
    val wasCancelled: Boolean = false
)

/**
 * Pure-Kotlin tournament AI engine using Iterative Deepening Alpha-Beta,
 * MVV-LVA capture ordering + 2 Killer moves + PST delta ordering,
 * Quiescence search, Zobrist-keyed bounded Transposition Table,
 * cooperative cancellation, and realistic level + personality shaping.
 */
object ChessAiEngine {
    private const val INF = 500_000
    private const val MATE_SCORE = 100_000
    private const val MAX_QUIESCENCE_PLY = 6
    private const val MAX_TT_SIZE = 16_384
    private const val EXACT = 0
    private const val LOWER_BOUND = 1
    private const val UPPER_BOUND = 2

    private class SearchAbortedException : RuntimeException()

    private data class TTEntry(
        val depth: Int,
        val score: Int,
        val flag: Int,
        val bestMoveKey: Int
    )

    private class SearchContext(
        val deadlineMs: Long,
        val maxNodes: Int,
        val personality: ChessAiPersonality,
        val isCancelled: () -> Boolean
    ) {
        var nodes: Int = 0
        val tt = LinkedHashMap<Long, TTEntry>(4096, 0.75f, true)
        val killers = Array(32) { IntArray(2) { -1 } }

        fun checkLimits() {
            nodes++
            if (nodes >= maxNodes) throw SearchAbortedException()
            if ((nodes and 127) == 0) {
                if (isCancelled() || System.currentTimeMillis() >= deadlineMs) {
                    throw SearchAbortedException()
                }
            }
        }

        fun storeKiller(ply: Int, moveKey: Int) {
            if (ply < 0 || ply >= killers.size) return
            if (killers[ply][0] != moveKey) {
                killers[ply][1] = killers[ply][0]
                killers[ply][0] = moveKey
            }
        }

        fun putTT(hash: Long, entry: TTEntry) {
            if (tt.size >= MAX_TT_SIZE) {
                val it = tt.entries.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            tt[hash] = entry
        }
    }

    private data class PieceInfo(val type: PieceType, val color: PieceColor)

    private fun pieceInfoAt(pos: ChessPosition, r: Int, c: Int): PieceInfo? {
        val v = pos.squares[r * 8 + c]
        if (v == 0) return null
        val color = if (v > 0) PieceColor.WHITE else PieceColor.BLACK
        val type = when (abs(v)) {
            1 -> PieceType.PAWN
            2 -> PieceType.KNIGHT
            3 -> PieceType.BISHOP
            4 -> PieceType.ROOK
            5 -> PieceType.QUEEN
            6 -> PieceType.KING
            else -> return null
        }
        return PieceInfo(type, color)
    }

    private val zobristPieceKeys: LongArray by lazy {
        val rng = Random(0x5EED_C4E55L)
        LongArray(64 * 13) { rng.nextLong() }
    }

    private fun positionHash(pos: ChessPosition): Long {
        var h = if (pos.activeColor == PieceColor.WHITE) 0x13579BDF2468ACE0L else 0L
        for (idx in 0 until 64) {
            val v = pos.squares[idx]
            if (v != 0) {
                val pIdx = if (v > 0) v else (6 + abs(v))
                h = h xor zobristPieceKeys[idx * 13 + pIdx]
            }
        }
        h = h xor (pos.castlingRights.hashCode().toLong() shl 17)
        h = h xor (pos.enPassantTarget.hashCode().toLong() shl 3)
        return h
    }

    private fun moveKey(move: ChessMove): Int {
        val promo = when (move.promotion) {
            PieceType.QUEEN -> 1
            PieceType.ROOK -> 2
            PieceType.BISHOP -> 3
            PieceType.KNIGHT -> 4
            else -> 0
        }
        return (move.fromRow shl 12) or (move.fromCol shl 9) or (move.toRow shl 6) or (move.toCol shl 3) or promo
    }

    private fun pieceValue(type: PieceType): Int = when (type) {
        PieceType.PAWN -> 100
        PieceType.KNIGHT -> 320
        PieceType.BISHOP -> 335
        PieceType.ROOK -> 500
        PieceType.QUEEN -> 900
        PieceType.KING -> 20_000
    }

    private val pawnPst = arrayOf(
        intArrayOf(0, 0, 0, 0, 0, 0, 0, 0),
        intArrayOf(50, 50, 50, 55, 55, 50, 50, 50),
        intArrayOf(12, 14, 22, 32, 32, 22, 14, 12),
        intArrayOf(6, 8, 14, 28, 28, 14, 8, 6),
        intArrayOf(0, 2, 8, 22, 22, 8, 2, 0),
        intArrayOf(5, -4, -8, 2, 2, -8, -4, 5),
        intArrayOf(6, 10, 10, -20, -20, 10, 10, 6),
        intArrayOf(0, 0, 0, 0, 0, 0, 0, 0)
    )

    private val knightPst = arrayOf(
        intArrayOf(-50, -40, -30, -30, -30, -30, -40, -50),
        intArrayOf(-40, -20, 0, 4, 4, 0, -20, -40),
        intArrayOf(-30, 4, 12, 16, 16, 12, 4, -30),
        intArrayOf(-30, 6, 16, 22, 22, 16, 6, -30),
        intArrayOf(-30, 4, 16, 22, 22, 16, 4, -30),
        intArrayOf(-30, 6, 12, 16, 16, 12, 6, -30),
        intArrayOf(-40, -20, 0, 6, 6, 0, -20, -40),
        intArrayOf(-50, -40, -30, -30, -30, -30, -40, -50)
    )

    private val bishopPst = arrayOf(
        intArrayOf(-20, -10, -10, -10, -10, -10, -10, -20),
        intArrayOf(-10, 0, 0, 0, 0, 0, 0, -10),
        intArrayOf(-10, 0, 8, 12, 12, 8, 0, -10),
        intArrayOf(-10, 6, 8, 12, 12, 8, 6, -10),
        intArrayOf(-10, 0, 12, 12, 12, 12, 0, -10),
        intArrayOf(-10, 10, 10, 10, 10, 10, 10, -10),
        intArrayOf(-10, 8, 0, 0, 0, 0, 8, -10),
        intArrayOf(-20, -10, -10, -10, -10, -10, -10, -20)
    )

    private val rookPst = arrayOf(
        intArrayOf(0, 0, 0, 0, 0, 0, 0, 0),
        intArrayOf(8, 14, 14, 14, 14, 14, 14, 8),
        intArrayOf(-4, 0, 0, 0, 0, 0, 0, -4),
        intArrayOf(-4, 0, 0, 0, 0, 0, 0, -4),
        intArrayOf(-4, 0, 0, 0, 0, 0, 0, -4),
        intArrayOf(-4, 0, 0, 0, 0, 0, 0, -4),
        intArrayOf(-4, 0, 0, 0, 0, 0, 0, -4),
        intArrayOf(0, 0, 4, 8, 8, 4, 0, 0)
    )

    private val queenPst = arrayOf(
        intArrayOf(-20, -10, -10, -5, -5, -10, -10, -20),
        intArrayOf(-10, 0, 0, 0, 0, 0, 0, -10),
        intArrayOf(-10, 0, 6, 6, 6, 6, 0, -10),
        intArrayOf(-5, 0, 6, 8, 8, 6, 0, -5),
        intArrayOf(0, 0, 6, 8, 8, 6, 0, -5),
        intArrayOf(-10, 6, 6, 6, 6, 6, 0, -10),
        intArrayOf(-10, 0, 6, 0, 0, 0, 0, -10),
        intArrayOf(-20, -10, -10, -5, -5, -10, -10, -20)
    )

    private val kingOpeningPst = arrayOf(
        intArrayOf(-30, -40, -40, -50, -50, -40, -40, -30),
        intArrayOf(-30, -40, -40, -50, -50, -40, -40, -30),
        intArrayOf(-30, -40, -40, -50, -50, -40, -40, -30),
        intArrayOf(-30, -40, -40, -50, -50, -40, -40, -30),
        intArrayOf(-20, -30, -30, -40, -40, -30, -30, -20),
        intArrayOf(-10, -20, -20, -20, -20, -20, -20, -10),
        intArrayOf(20, 22, 4, 0, 0, 4, 22, 20),
        intArrayOf(20, 32, 12, 0, 0, 12, 32, 20)
    )

    private val kingEndgamePst = arrayOf(
        intArrayOf(-50, -30, -25, -20, -20, -25, -30, -50),
        intArrayOf(-30, -15, -5, 5, 5, -5, -15, -30),
        intArrayOf(-25, -5, 20, 30, 30, 20, -5, -25),
        intArrayOf(-20, 5, 30, 42, 42, 30, 5, -20),
        intArrayOf(-20, 5, 30, 42, 42, 30, 5, -20),
        intArrayOf(-25, -5, 20, 30, 30, 20, -5, -25),
        intArrayOf(-30, -20, 0, 5, 5, 0, -20, -30),
        intArrayOf(-50, -30, -25, -20, -20, -25, -30, -50)
    )

    /**
     * Evaluates position from White's perspective in centipawns (+ good for White, - good for Black).
     */
    fun evaluatePositionWhitePerspective(
        pos: ChessPosition,
        personality: ChessAiPersonality = ChessAiPersonality.AGGRESSIVE
    ): Int {
        var score = 0
        var queens = 0
        var minorsMajors = 0
        var whiteBishops = 0
        var blackBishops = 0
        var wKingR = -1
        var wKingC = -1
        var bKingR = -1
        var bKingC = -1

        for (r in 0..7) {
            for (c in 0..7) {
                val p = pieceInfoAt(pos, r, c) ?: continue
                when (p.type) {
                    PieceType.QUEEN -> queens++
                    PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT -> minorsMajors++
                    else -> Unit
                }
                if (p.type == PieceType.BISHOP) {
                    if (p.color == PieceColor.WHITE) whiteBishops++ else blackBishops++
                } else if (p.type == PieceType.KING) {
                    if (p.color == PieceColor.WHITE) {
                        wKingR = r; wKingC = c
                    } else {
                        bKingR = r; bKingC = c
                    }
                }
            }
        }
        val isEndgame = queens == 0 || (queens <= 2 && minorsMajors <= 2)

        for (r in 0..7) {
            for (c in 0..7) {
                val p = pieceInfoAt(pos, r, c) ?: continue
                val tableR = if (p.color == PieceColor.WHITE) r else 7 - r
                var pst = when (p.type) {
                    PieceType.PAWN -> pawnPst[tableR][c]
                    PieceType.KNIGHT -> knightPst[tableR][c] + personality.knightBonus
                    PieceType.BISHOP -> bishopPst[tableR][c] + personality.bishopBonus
                    PieceType.ROOK -> rookPst[tableR][c]
                    PieceType.QUEEN -> queenPst[tableR][c]
                    PieceType.KING -> {
                        val baseKing = if (isEndgame) kingEndgamePst[tableR][c] else kingOpeningPst[tableR][c]
                        (baseKing * personality.kingSafetyWeight).toInt()
                    }
                }
                // Center control emphasis
                if (r in 2..5 && c in 2..5 && p.type != PieceType.KING) {
                    pst = (pst * personality.centerControlWeight).toInt()
                }
                // Advancement bonus for non-king pieces weighted by aggression
                if (p.type != PieceType.KING && p.type != PieceType.PAWN) {
                    val advanceRank = if (p.color == PieceColor.WHITE) (7 - r) else r
                    if (advanceRank >= 4) {
                        pst += (advanceRank * 3 * personality.attackWeight).toInt()
                    }
                }
                val pieceScore = pieceValue(p.type) + pst
                if (p.color == PieceColor.WHITE) score += pieceScore else score -= pieceScore
            }
        }

        // Bishop pair bonus
        if (whiteBishops >= 2) score += 30
        if (blackBishops >= 2) score -= 30

        // Pawn shield around castled kings in middlegame
        if (!isEndgame) {
            if (wKingR == 7) {
                for (dc in -1..1) {
                    val fc = (wKingC + dc).coerceIn(0, 7)
                    val shield = pieceInfoAt(pos, 6, fc)
                    if (shield?.type == PieceType.PAWN && shield.color == PieceColor.WHITE) {
                        score += (12 * personality.kingSafetyWeight).toInt()
                    }
                }
            }
            if (bKingR == 0) {
                for (dc in -1..1) {
                    val fc = (bKingC + dc).coerceIn(0, 7)
                    val shield = pieceInfoAt(pos, 1, fc)
                    if (shield?.type == PieceType.PAWN && shield.color == PieceColor.BLACK) {
                        score -= (12 * personality.kingSafetyWeight).toInt()
                    }
                }
            }
        }

        return score
    }

    private fun scoreMoveForOrdering(
        pos: ChessPosition,
        move: ChessMove,
        ttMoveKey: Int,
        killer0: Int,
        killer1: Int
    ): Int {
        val key = moveKey(move)
        if (key == ttMoveKey) return 1_000_000

        val target = pieceInfoAt(pos, move.toRow, move.toCol)
        val attacker = pieceInfoAt(pos, move.fromRow, move.fromCol)
        var score = 0

        if (target != null) {
            score += 500_000 + 10 * pieceValue(target.type) - pieceValue(attacker?.type ?: PieceType.PAWN)
        } else if (move.isEnPassant) {
            score += 500_000 + 900
        }

        if (move.promotion != null) {
            score += 400_000 + pieceValue(move.promotion)
        }

        if (target == null && !move.isEnPassant) {
            if (key == killer0) score += 300_000
            else if (key == killer1) score += 250_000
        }

        if (attacker != null) {
            val srcR = if (attacker.color == PieceColor.WHITE) move.fromRow else 7 - move.fromRow
            val dstR = if (attacker.color == PieceColor.WHITE) move.toRow else 7 - move.toRow
            val pstDelta = when (attacker.type) {
                PieceType.PAWN -> pawnPst[dstR][move.toCol] - pawnPst[srcR][move.fromCol]
                PieceType.KNIGHT -> knightPst[dstR][move.toCol] - knightPst[srcR][move.fromCol]
                PieceType.BISHOP -> bishopPst[dstR][move.toCol] - bishopPst[srcR][move.fromCol]
                PieceType.ROOK -> rookPst[dstR][move.toCol] - rookPst[srcR][move.fromCol]
                PieceType.QUEEN -> queenPst[dstR][move.toCol] - queenPst[srcR][move.fromCol]
                PieceType.KING -> 0
            }
            score += pstDelta
        }
        return score
    }

    private fun quiescence(
        pos: ChessPosition,
        alpha: Int,
        beta: Int,
        qPly: Int,
        ctx: SearchContext
    ): Int {
        ctx.checkLimits()

        val sideSign = if (pos.activeColor == PieceColor.WHITE) 1 else -1
        val standPat = sideSign * evaluatePositionWhitePerspective(pos, ctx.personality)

        if (standPat >= beta) return beta
        var localAlpha = maxOf(alpha, standPat)
        if (qPly >= MAX_QUIESCENCE_PLY) return localAlpha

        val tacticalMoves = ChessRulesEngine.generateLegalMoves(pos)
            .filter { move ->
                pieceInfoAt(pos, move.toRow, move.toCol) != null || move.isEnPassant || move.promotion != null
            }
            .sortedByDescending { move ->
                scoreMoveForOrdering(pos, move, -1, -1, -1)
            }

        for (move in tacticalMoves) {
            val outcome = ChessRulesEngine.executeLegalMove(pos, move)
            val score = -quiescence(outcome.newPosition, -beta, -localAlpha, qPly + 1, ctx)
            if (score >= beta) return beta
            if (score > localAlpha) localAlpha = score
        }
        return localAlpha
    }

    private fun negamax(
        pos: ChessPosition,
        depth: Int,
        ply: Int,
        alpha: Int,
        beta: Int,
        ctx: SearchContext
    ): Int {
        ctx.checkLimits()

        if (pos.halfmoveClock >= 100 || ChessRulesEngine.isInsufficientMaterial(pos)) {
            return 0
        }

        val hash = positionHash(pos)
        val ttEntry = ctx.tt[hash]
        if (ttEntry != null && ttEntry.depth >= depth) {
            when (ttEntry.flag) {
                EXACT -> return ttEntry.score
                LOWER_BOUND -> if (ttEntry.score >= beta) return ttEntry.score
                UPPER_BOUND -> if (ttEntry.score <= alpha) return ttEntry.score
            }
        }

        if (depth <= 0) {
            return quiescence(pos, alpha, beta, 0, ctx)
        }

        val legalMoves = ChessRulesEngine.generateLegalMoves(pos)
        if (legalMoves.isEmpty()) {
            return if (ChessRulesEngine.isKingInCheck(pos, pos.activeColor)) {
                -MATE_SCORE + ply
            } else {
                0
            }
        }

        val killer0 = if (ply < ctx.killers.size) ctx.killers[ply][0] else -1
        val killer1 = if (ply < ctx.killers.size) ctx.killers[ply][1] else -1
        val ttMove = ttEntry?.bestMoveKey ?: -1

        val ordered = legalMoves.sortedByDescending { move ->
            scoreMoveForOrdering(pos, move, ttMove, killer0, killer1)
        }

        var localAlpha = alpha
        val origAlpha = alpha
        var bestScore = -INF
        var bestMoveKeyFound = -1

        for (move in ordered) {
            val outcome = ChessRulesEngine.executeLegalMove(pos, move)
            val score = -negamax(outcome.newPosition, depth - 1, ply + 1, -beta, -localAlpha, ctx)
            if (score > bestScore) {
                bestScore = score
                bestMoveKeyFound = moveKey(move)
            }
            if (score > localAlpha) {
                localAlpha = score
            }
            if (localAlpha >= beta) {
                val isQuiet = pieceInfoAt(pos, move.toRow, move.toCol) == null && !move.isEnPassant && move.promotion == null
                if (isQuiet) {
                    ctx.storeKiller(ply, moveKey(move))
                }
                break
            }
        }

        val flag = when {
            bestScore <= origAlpha -> UPPER_BOUND
            bestScore >= beta -> LOWER_BOUND
            else -> EXACT
        }
        ctx.putTT(hash, TTEntry(depth, bestScore, flag, bestMoveKeyFound))
        return bestScore
    }

    /**
     * Runs iterative deepening alpha-beta + quiescence search up to [level].maxDepth and [timeBudgetMs].
     * Returns evaluation in centipawns from White's perspective (for UI compatibility).
     */
    fun findBestMove(
        position: ChessPosition,
        level: ChessAiLevel = ChessAiLevel.CLUB,
        personality: ChessAiPersonality = ChessAiPersonality.AGGRESSIVE,
        timeBudgetMs: Long = level.defaultTimeBudgetMs,
        maxDepthOverride: Int? = null,
        maxNodes: Int = 120_000,
        randomSeed: Long? = null,
        isCancelled: () -> Boolean = { false }
    ): ChessAiSearchResult {
        val startMs = System.currentTimeMillis()
        val legalMoves = ChessRulesEngine.generateLegalMoves(position)
        if (legalMoves.isEmpty()) {
            return ChessAiSearchResult(
                bestMove = null,
                evaluationCp = 0,
                nodesEvaluated = 0,
                durationMs = 0L,
                depthReached = 0
            )
        }
        if (legalMoves.size == 1) {
            val single = legalMoves.first()
            val nextPos = ChessRulesEngine.executeLegalMove(position, single).newPosition
            val evalW = evaluatePositionWhitePerspective(nextPos, personality)
            return ChessAiSearchResult(
                bestMove = single,
                evaluationCp = evalW,
                nodesEvaluated = 1,
                durationMs = System.currentTimeMillis() - startMs,
                depthReached = 1
            )
        }

        val targetMaxDepth = (maxDepthOverride ?: level.maxDepth).coerceIn(1, 8)
        val rng = if (randomSeed != null) Random(randomSeed) else Random.Default
        val deadline = startMs + timeBudgetMs.coerceAtLeast(30L)
        val ctx = SearchContext(deadline, maxNodes, personality, isCancelled)

        var bestMoveSoFar: ChessMove = legalMoves.first()
        var bestScoreSideToMove = 0
        var completedDepth = 0
        var rootCandidates: List<Pair<ChessMove, Int>> = legalMoves.map { it to 0 }
        var aborted = false

        val sideSign = if (position.activeColor == PieceColor.WHITE) 1 else -1

        try {
            for (d in 1..targetMaxDepth) {
                if (isCancelled() || (d > 1 && System.currentTimeMillis() >= deadline)) {
                    aborted = isCancelled()
                    break
                }
                val prevBestKey = moveKey(bestMoveSoFar)
                val orderedRoot = legalMoves.sortedByDescending { move ->
                    scoreMoveForOrdering(position, move, if (d > 1) prevBestKey else -1, -1, -1)
                }

                var iterBestMove = orderedRoot.first()
                var iterBestScore = -INF
                var alpha = -INF
                val beta = INF
                val scoredThisDepth = ArrayList<Pair<ChessMove, Int>>(orderedRoot.size)

                for (move in orderedRoot) {
                    val outcome = ChessRulesEngine.executeLegalMove(position, move)
                    val score = -negamax(outcome.newPosition, d - 1, 1, -beta, -alpha, ctx)
                    scoredThisDepth.add(move to score)
                    if (score > iterBestScore) {
                        iterBestScore = score
                        iterBestMove = move
                    }
                    if (score > alpha) {
                        alpha = score
                    }
                }

                bestMoveSoFar = iterBestMove
                bestScoreSideToMove = iterBestScore
                rootCandidates = scoredThisDepth
                completedDepth = d

                if (abs(iterBestScore) >= MATE_SCORE - 100) {
                    break
                }
            }
        } catch (_: SearchAbortedException) {
            aborted = isCancelled()
        }

        // Human-like mistake / imperfection injection for BEGINNER and CASUAL levels
        var chosenMove = bestMoveSoFar
        var chosenScoreSideToMove = bestScoreSideToMove
        val isForcedMate = abs(bestScoreSideToMove) >= MATE_SCORE - 100
        if (!isForcedMate && completedDepth >= 1 && rootCandidates.size > 1) {
            if (level.blunderChance > 0.0 && rng.nextDouble() < level.blunderChance) {
                val acceptableFloor = bestScoreSideToMove - level.maxMistakeDropCp
                val mistakes = rootCandidates.filter { (m, s) ->
                    m != bestMoveSoFar && s >= acceptableFloor && s < bestScoreSideToMove - 15
                }
                val pool = if (mistakes.isNotEmpty()) {
                    mistakes
                } else {
                    rootCandidates.filter { it.first != bestMoveSoFar }.sortedByDescending { it.second }.take(3)
                }
                if (pool.isNotEmpty()) {
                    val picked = pool[rng.nextInt(pool.size)]
                    chosenMove = picked.first
                    chosenScoreSideToMove = picked.second
                }
            } else if (level.noiseCp > 0) {
                val closeMoves = rootCandidates.filter { (_, s) -> s >= bestScoreSideToMove - level.noiseCp }
                if (closeMoves.size > 1) {
                    val picked = closeMoves[rng.nextInt(closeMoves.size)]
                    chosenMove = picked.first
                    chosenScoreSideToMove = picked.second
                }
            }
        }

        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        return ChessAiSearchResult(
            bestMove = chosenMove,
            evaluationCp = sideSign * chosenScoreSideToMove,
            nodesEvaluated = ctx.nodes,
            durationMs = elapsed,
            depthReached = completedDepth.coerceAtLeast(1),
            isMate = abs(chosenScoreSideToMove) >= MATE_SCORE - 100,
            wasCancelled = aborted
        )
    }
}
