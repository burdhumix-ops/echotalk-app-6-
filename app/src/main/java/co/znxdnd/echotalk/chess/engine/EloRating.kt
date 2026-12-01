package co.znxdnd.echotalk.chess.engine

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin FIDE-style Elo rating & time-control category helper (Section 6.1).
 * No Android/Compose dependencies.
 */
object EloRating {
    const val START = 1200
    const val FLOOR = 100
    const val PROVISIONAL_GAMES = 15

    fun expected(a: Int, b: Int): Double = 1.0 / (1.0 + 10.0.pow((b - a) / 400.0))

    fun kFactor(rating: Int, games: Int, peak: Int = rating): Int = when {
        games < 30 -> 40
        peak >= 2400 -> 10
        else -> 20
    }

    /**
     * Computes updated rating after a game.
     * [score] = 1.0 for win, 0.5 for draw, 0.0 for loss.
     */
    fun newRating(
        current: Int,
        opponent: Int,
        score: Double,
        games: Int,
        peak: Int = current,
        kMultiplier: Double = 1.0
    ): Int {
        val k = kFactor(current, games, peak) * kMultiplier
        val updated = (current + k * (score - expected(current, opponent))).roundToInt()
        return maxOf(FLOOR, updated)
    }

    /**
     * Classifies a time control using total expected duration = baseSeconds + 40 * incrementSeconds.
     */
    fun category(baseSec: Int, incSec: Int): String {
        val total = baseSec + 40 * incSec
        return when {
            total < 180 -> "bullet"
            total < 480 -> "blitz"
            total < 1500 -> "rapid"
            else -> "classical"
        }
    }

    fun isProvisional(games: Int): Boolean = games < PROVISIONAL_GAMES
}
