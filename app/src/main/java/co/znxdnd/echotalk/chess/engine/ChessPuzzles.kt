package co.znxdnd.echotalk.chess.engine

import java.util.Calendar
import kotlin.math.abs

data class ChessPuzzle(
    val id: String,
    val title: String,
    val theme: String,
    val rating: Int,
    val fen: String,
    val solutionUci: List<String>,
    val sideToMoveWhite: Boolean
)

data class ChessGameAccuracySummary(
    val whiteAccuracyPct: Int,
    val blackAccuracyPct: Int,
    val whiteBlunders: Int,
    val whiteMistakes: Int,
    val whiteInaccuracies: Int,
    val blackBlunders: Int,
    val blackMistakes: Int,
    val blackInaccuracies: Int,
    val analyzedPlies: Int
)

/**
 * Curated offline daily chess puzzles + fast pure-Kotlin post-game accuracy analyzer.
 */
object ChessPuzzles {

    val all: List<ChessPuzzle> = listOf(
        ChessPuzzle(
            id = "puzzle_back_rank_1",
            title = "Back-Rank Deliverance",
            theme = "Back Rank Mate",
            rating = 950,
            fen = "6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1",
            solutionUci = listOf("a1a8"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_smother_queen_mate",
            title = "Corner Queen Finish",
            theme = "Mate in 1",
            rating = 880,
            fen = "5rk1/5ppp/8/8/8/5Q2/5PPP/6K1 w - - 0 1",
            solutionUci = listOf("f3a8"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_royal_fork",
            title = "Knight's Royal Fork",
            theme = "Fork",
            rating = 1120,
            fen = "r3k3/8/8/3N4/8/8/8/4K3 w q - 0 1",
            solutionUci = listOf("d5c7"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_queen_knight_battery",
            title = "F7 Assault",
            theme = "Mate in 1",
            rating = 820,
            fen = "r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 0 1",
            solutionUci = listOf("h5f7"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_skewer_rook",
            title = "Diagonal Skewer",
            theme = "Skewer",
            rating = 1240,
            fen = "4k3/8/8/2r5/8/8/5B2/4K3 w - - 0 1",
            solutionUci = listOf("f2c5"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_arabian_mate",
            title = "Arabian Finale",
            theme = "Checkmate Pattern",
            rating = 1320,
            fen = "6k1/8/5N2/8/8/8/8/4K2R w - - 0 1",
            solutionUci = listOf("h1h8"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_black_backrank",
            title = "Shadow on Rank 1",
            theme = "Mate in 1",
            rating = 990,
            fen = "6k1/5ppp/8/8/8/8/5PPP/3r2K1 b - - 0 1",
            solutionUci = listOf("d1e1"),
            sideToMoveWhite = false
        ),
        ChessPuzzle(
            id = "puzzle_mate_in_two_sacrifice",
            title = "Corridor Breakthrough",
            theme = "Mate in 2",
            rating = 1480,
            fen = "3rk2r/5ppp/8/8/8/8/5PPP/R2Q2K1 w k - 0 1",
            solutionUci = listOf("d1d8", "e8d8", "a1a8"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_double_rook_mate",
            title = "Ladder Closure",
            theme = "Ladder Mate",
            rating = 910,
            fen = "4k3/1R6/8/8/8/8/R7/4K3 w - - 0 1",
            solutionUci = listOf("a2a8"),
            sideToMoveWhite = true
        ),
        ChessPuzzle(
            id = "puzzle_promotion_finish",
            title = "Ascension Strike",
            theme = "Promotion Tactic",
            rating = 1150,
            fen = "6k1/4P3/6K1/8/8/8/8/8 w - - 0 1",
            solutionUci = listOf("e7e8q"),
            sideToMoveWhite = true
        )
    )

    fun dailyPuzzle(dayOfYear: Int = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)): ChessPuzzle {
        val idx = abs(dayOfYear) % all.size
        return all[idx]
    }
}

object ChessAccuracyAnalyzer {
    /**
     * Evaluates played plies starting from [initialFen] using fast shallow search to classify
     * inaccuracies (>=55cp loss), mistakes (>=120cp loss), and blunders (>=250cp loss).
     */
    fun analyze(
        initialFen: String,
        playedMoves: List<ChessMove>,
        timeBudgetPerPlyMs: Long = 35L
    ): ChessGameAccuracySummary {
        if (playedMoves.isEmpty()) {
            return ChessGameAccuracySummary(100, 100, 0, 0, 0, 0, 0, 0, 0)
        }
        var current = ChessRulesEngine.parseFen(initialFen)
        var wLossSum = 0.0
        var bLossSum = 0.0
        var wCount = 0
        var bCount = 0
        var wBlunders = 0
        var wMistakes = 0
        var wInaccuracies = 0
        var bBlunders = 0
        var bMistakes = 0
        var bInaccuracies = 0

        val cappedPlies = playedMoves.take(60)
        for (move in cappedPlies) {
            val isWhiteTurn = current.activeColor == PieceColor.WHITE
            val best = ChessAiEngine.findBestMove(
                position = current,
                level = ChessAiLevel.STRONG,
                timeBudgetMs = timeBudgetPerPlyMs,
                maxDepthOverride = 2
            )
            val legalMove = ChessRulesEngine.findLegalMove(current, move.fromRow, move.fromCol, move.toRow, move.toCol, move.promotion)
                ?: continue
            val outcome = ChessRulesEngine.executeLegalMove(current, legalMove)
            val bestEvalW = best.evaluationCp
            val playedEvalW = when {
                outcome.outcome == ChessGameOutcome.CHECKMATE_WHITE -> 100_000
                outcome.outcome == ChessGameOutcome.CHECKMATE_BLACK -> -100_000
                outcome.outcome.isFinished -> 0
                else -> ChessAiEngine.findBestMove(
                    position = outcome.newPosition,
                    level = ChessAiLevel.STRONG,
                    timeBudgetMs = timeBudgetPerPlyMs,
                    maxDepthOverride = 2
                ).evaluationCp
            }
            val cpLoss = if (legalMove == best.bestMove) {
                0
            } else if (isWhiteTurn) {
                (bestEvalW - playedEvalW).coerceIn(0, 800)
            } else {
                (playedEvalW - bestEvalW).coerceIn(0, 800)
            }

            if (isWhiteTurn) {
                wCount++
                wLossSum += cpLoss
                when {
                    cpLoss >= 250 -> wBlunders++
                    cpLoss >= 120 -> wMistakes++
                    cpLoss >= 55 -> wInaccuracies++
                }
            } else {
                bCount++
                bLossSum += cpLoss
                when {
                    cpLoss >= 250 -> bBlunders++
                    cpLoss >= 120 -> bMistakes++
                    cpLoss >= 55 -> bInaccuracies++
                }
            }
            current = outcome.newPosition
        }

        fun toAccuracyPct(lossSum: Double, count: Int): Int {
            if (count == 0) return 100
            val avgLoss = lossSum / count
            return (100.0 - avgLoss * 0.22).toInt().coerceIn(35, 100)
        }

        return ChessGameAccuracySummary(
            whiteAccuracyPct = toAccuracyPct(wLossSum, wCount),
            blackAccuracyPct = toAccuracyPct(bLossSum, bCount),
            whiteBlunders = wBlunders,
            whiteMistakes = wMistakes,
            whiteInaccuracies = wInaccuracies,
            blackBlunders = bBlunders,
            blackMistakes = bMistakes,
            blackInaccuracies = bInaccuracies,
            analyzedPlies = wCount + bCount
        )
    }
}
