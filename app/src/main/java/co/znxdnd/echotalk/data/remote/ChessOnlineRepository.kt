package co.znxdnd.echotalk.data.remote

import android.util.Log
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.UUID

enum class ChessTimeControlPreset(
    val id: String,
    val label: String,
    val category: String,
    val baseSeconds: Int,
    val incrementSeconds: Int
) {
    BULLET_1_0("bullet_1_0", "1+0 Bullet", "bullet", 60, 0),
    BLITZ_3_2("blitz_3_2", "3+2 Blitz", "blitz", 180, 2),
    BLITZ_5_0("blitz_5_0", "5+0 Blitz", "blitz", 300, 0),
    RAPID_10_0("rapid_10_0", "10+0 Rapid", "rapid", 600, 0),
    RAPID_15_10("rapid_15_10", "15+10 Rapid", "rapid", 900, 10),
    NO_CLOCK("no_clock", "No Clock", "classical", 0, 0);

    companion object {
        val onlinePresets: List<ChessTimeControlPreset>
            get() = listOf(BULLET_1_0, BLITZ_3_2, BLITZ_5_0, RAPID_10_0, RAPID_15_10)

        fun fromId(id: String?): ChessTimeControlPreset =
            entries.firstOrNull { it.id == id } ?: BLITZ_5_0
    }
}

@Serializable
data class ChessRatingDto(
    @SerialName("user_id") val userId: String,
    val category: String,
    val rating: Int = 1200,
    val peak: Int = 1200,
    val games: Int = 0,
    val wins: Int = 0,
    val draws: Int = 0,
    val losses: Int = 0,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class ChessGameDto(
    val id: String,
    @SerialName("white_id") val whiteId: String,
    @SerialName("black_id") val blackId: String,
    val category: String = "blitz",
    @SerialName("base_seconds") val baseSeconds: Int = 300,
    @SerialName("increment_seconds") val incrementSeconds: Int = 0,
    val rated: Boolean = true,
    @SerialName("is_chess960") val isChess960: Boolean = false,
    val status: String = "active",
    val result: String? = null,
    @SerialName("end_reason") val endReason: String? = null,
    val fen: String = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
    val ply: Int = 0,
    @SerialName("white_ms") val whiteMs: Int = 300_000,
    @SerialName("black_ms") val blackMs: Int = 300_000,
    @SerialName("turn_started_at") val turnStartedAt: String? = null,
    @SerialName("draw_offered_by") val drawOfferedBy: String? = null,
    @SerialName("winner_rating_delta") val winnerRatingDelta: Int? = null,
    @SerialName("loser_rating_delta") val loserRatingDelta: Int? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("finished_at") val finishedAt: String? = null
)

@Serializable
data class ChessMoveDto(
    @SerialName("game_id") val gameId: String,
    val ply: Int,
    @SerialName("move_id") val moveId: String,
    @SerialName("player_id") val playerId: String,
    val uci: String,
    val san: String,
    @SerialName("fen_after") val fenAfter: String,
    @SerialName("white_ms") val whiteMs: Int,
    @SerialName("black_ms") val blackMs: Int,
    @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class ChessChallengeDto(
    val id: String,
    val kind: String = "friend",
    @SerialName("from_user") val fromUser: String,
    @SerialName("to_user") val toUser: String? = null,
    @SerialName("room_id") val roomId: String? = null,
    val code: String? = null,
    val category: String = "blitz",
    @SerialName("base_seconds") val baseSeconds: Int = 300,
    @SerialName("inc_seconds") val incSeconds: Int = 0,
    @SerialName("color_pref") val colorPref: String = "random",
    @SerialName("is_chess960") val isChess960: Boolean = false,
    val status: String = "pending",
    @SerialName("game_id") val gameId: String? = null,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("created_at") val createdAt: String? = null
)

data class JoinQueueResponse(
    val matched: Boolean,
    val queued: Boolean = false,
    val game: ChessGameDto? = null,
    val category: String = "blitz",
    val rating: Int = 1200,
    val joinedAtIso: String? = null
)

data class SubmitMoveServerResponse(
    val ok: Boolean,
    val san: String? = null,
    val fen: String? = null,
    val ply: Int? = null,
    val game: ChessGameDto? = null,
    val error: String? = null
)

data class PendingChessNavigation(
    val challengeId: String? = null,
    val challengeCode: String? = null,
    val gameId: String? = null,
    val opponentName: String? = null
)

/**
 * Authoritative Supabase Online Chess client repository.
 * Client database queries are strictly SELECT-only; all mutations call Supabase Edge Functions.
 * Chess moves are NEVER queued into OfflineQueueManager.
 */
class ChessOnlineRepository private constructor() {

    companion object {
        private const val TAG = "ChessOnlineRepo"

        @Volatile
        private var instance: ChessOnlineRepository? = null

        fun getInstance(): ChessOnlineRepository {
            return instance ?: synchronized(this) {
                instance ?: ChessOnlineRepository().also { instance = it }
            }
        }

        fun queueWindowForElapsedSeconds(elapsedSec: Long): Int {
            val steps = (elapsedSec.coerceAtLeast(0L) / 15L).toInt()
            return minOf(400, 100 + steps * 100)
        }

        fun parseChallengeCodeFromUri(uriString: String?): String? {
            if (uriString.isNullOrBlank()) return null
            val clean = uriString.trim()
            val idx = clean.indexOf("code=", ignoreCase = true)
            if (idx >= 0) {
                val raw = clean.substring(idx + 5).substringBefore("&").trim().uppercase()
                if (raw.length in 4..10) return raw
            }
            if (clean.length in 4..8 && clean.all { it.isLetterOrDigit() }) {
                return clean.uppercase()
            }
            return null
        }

        fun buildChallengeShareLink(code: String): String = "echotalk://chess/join?code=${code.uppercase()}"
    }

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = SupabaseClientProvider.json

    @Volatile
    var serverClockOffsetMs: Long = 0L
        private set

    private val _isReconnecting = MutableStateFlow(false)
    val isReconnecting: StateFlow<Boolean> = _isReconnecting.asStateFlow()

    private val _pendingNavigation = MutableStateFlow<PendingChessNavigation?>(null)
    val pendingNavigation: StateFlow<PendingChessNavigation?> = _pendingNavigation.asStateFlow()

    fun setPendingNavigation(nav: PendingChessNavigation?) {
        _pendingNavigation.value = nav
    }

    fun clearPendingNavigation() {
        _pendingNavigation.value = null
    }

    fun currentUserId(): String? {
        SupabaseClientProvider.getClientOrNull() ?: return null
        return runCatching { SupabaseSocialRepository.getInstance().currentUid() }.getOrNull()
    }

    private suspend fun resolveUserId(): String? {
        return currentUserId()
    }

    fun parseIsoMs(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
    }

    fun computeLiveClockRemainingMs(game: ChessGameDto, nowLocalMs: Long = System.currentTimeMillis()): Pair<Int, Int> {
        if (game.status != "active") return game.whiteMs.coerceAtLeast(0) to game.blackMs.coerceAtLeast(0)
        val startedMs = parseIsoMs(game.turnStartedAt) ?: return game.whiteMs to game.blackMs
        val adjustedNow = nowLocalMs + serverClockOffsetMs
        val elapsed = (adjustedNow - startedMs).coerceAtLeast(0L).toInt()
        return if ((game.ply % 2) == 0) {
            (game.whiteMs - elapsed).coerceAtLeast(0) to game.blackMs.coerceAtLeast(0)
        } else {
            game.whiteMs.coerceAtLeast(0) to (game.blackMs - elapsed).coerceAtLeast(0)
        }
    }

    private suspend fun invokeFunctionJson(functionName: String, body: JsonElement): Result<JsonObject> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Online backend is not configured."))
            runCatching {
                val resp = client.functions.invoke(function = functionName, body = body)
                val raw = resp.bodyAsText()
                val obj = json.parseToJsonElement(raw).jsonObject
                obj["server_time_ms"]?.jsonPrimitive?.content?.toLongOrNull()?.let { srvMs ->
                    serverClockOffsetMs = srvMs - System.currentTimeMillis()
                }
                val err = obj["error"]?.jsonPrimitive?.content
                if (!err.isNullOrBlank()) {
                    throw IllegalStateException(err)
                }
                obj
            }.onFailure {
                Log.w(TAG, "Edge function $functionName note: ${it.message}")
            }
        }

    suspend fun fetchRatings(userId: String? = null): Result<List<ChessRatingDto>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = userId ?: resolveUserId()
            ?: return@withContext Result.failure(IllegalStateException("Sign in to view online ratings"))
        runCatching {
            client.postgrest.from("chess_ratings")
                .select { filter { eq("user_id", uid) } }
                .decodeList<ChessRatingDto>()
        }
    }

    suspend fun fetchGame(gameId: String): Result<ChessGameDto?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        runCatching {
            client.postgrest.from("chess_games")
                .select {
                    filter { eq("id", gameId) }
                    limit(1)
                }
                .decodeSingleOrNull<ChessGameDto>()
        }
    }

    suspend fun fetchMoves(gameId: String): Result<List<ChessMoveDto>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        runCatching {
            client.postgrest.from("chess_moves")
                .select {
                    filter { eq("game_id", gameId) }
                    order("ply", Order.ASCENDING)
                }
                .decodeList<ChessMoveDto>()
        }
    }

    suspend fun fetchChallengeById(challengeId: String): Result<ChessChallengeDto?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        runCatching {
            client.postgrest.from("chess_challenges")
                .select {
                    filter { eq("id", challengeId) }
                    limit(1)
                }
                .decodeSingleOrNull<ChessChallengeDto>()
        }
    }

    suspend fun fetchIncomingFriendChallenges(): Result<List<ChessChallengeDto>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = resolveUserId() ?: return@withContext Result.success(emptyList())
        runCatching {
            client.postgrest.from("chess_challenges")
                .select {
                    filter {
                        eq("to_user", uid)
                        eq("status", "pending")
                    }
                    order("created_at", Order.DESCENDING)
                    limit(10)
                }
                .decodeList<ChessChallengeDto>()
        }
    }

    suspend fun checkOwnActiveGame(): Result<ChessGameDto?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = resolveUserId() ?: return@withContext Result.success(null)
        runCatching {
            client.postgrest.from("chess_games")
                .select {
                    filter {
                        eq("status", "active")
                        or {
                            eq("white_id", uid)
                            eq("black_id", uid)
                        }
                    }
                    order("created_at", Order.DESCENDING)
                    limit(1)
                }
                .decodeSingleOrNull<ChessGameDto>()
        }
    }

    suspend fun joinQueue(
        baseSeconds: Int,
        incSeconds: Int,
        deviceHash: String? = null
    ): Result<JoinQueueResponse> {
        val payload = json.parseToJsonElement(
            """{"base_seconds":$baseSeconds,"inc_seconds":$incSeconds,"device_hash":${if (deviceHash != null) "\"$deviceHash\"" else "null"}}"""
        )
        return invokeFunctionJson("join_queue", payload).map { obj ->
            val matched = obj["matched"]?.jsonPrimitive?.content == "true"
            val queued = obj["queued"]?.jsonPrimitive?.content == "true"
            val game = obj["game"]?.let { json.decodeFromJsonElement(ChessGameDto.serializer(), it) }
            val cat = obj["category"]?.jsonPrimitive?.content ?: "blitz"
            val rating = obj["rating"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1200
            val joinedAt = obj["joined_at"]?.jsonPrimitive?.content
            JoinQueueResponse(matched, queued, game, cat, rating, joinedAt)
        }
    }

    suspend fun leaveQueue(): Result<Unit> {
        val payload = json.parseToJsonElement("{}")
        return invokeFunctionJson("leave_queue", payload).map { Unit }
    }

    suspend fun submitMove(
        gameId: String,
        uci: String,
        moveId: String = UUID.randomUUID().toString()
    ): Result<SubmitMoveServerResponse> {
        val payload = json.parseToJsonElement(
            """{"game_id":"$gameId","uci":"$uci","move_id":"$moveId"}"""
        )
        return invokeFunctionJson("submit_move", payload).map { obj ->
            val game = obj["game"]?.let { runCatching { json.decodeFromJsonElement(ChessGameDto.serializer(), it) }.getOrNull() }
            SubmitMoveServerResponse(
                ok = obj["ok"]?.jsonPrimitive?.content == "true" || obj["idempotent"]?.jsonPrimitive?.content == "true",
                san = obj["san"]?.jsonPrimitive?.content,
                fen = obj["fen"]?.jsonPrimitive?.content,
                ply = obj["ply"]?.jsonPrimitive?.content?.toIntOrNull(),
                game = game
            )
        }
    }

    suspend fun resign(gameId: String): Result<Unit> {
        val payload = json.parseToJsonElement("""{"game_id":"$gameId"}""")
        return invokeFunctionJson("resign", payload).map { Unit }
    }

    suspend fun offerDraw(gameId: String): Result<Unit> {
        val payload = json.parseToJsonElement("""{"game_id":"$gameId"}""")
        return invokeFunctionJson("offer_draw", payload).map { Unit }
    }

    suspend fun acceptDraw(gameId: String): Result<Unit> {
        val payload = json.parseToJsonElement("""{"game_id":"$gameId"}""")
        return invokeFunctionJson("accept_draw", payload).map { Unit }
    }

    suspend fun claimTimeout(gameId: String): Result<Unit> {
        val payload = json.parseToJsonElement("""{"game_id":"$gameId"}""")
        return invokeFunctionJson("claim_timeout", payload).map { Unit }
    }

    suspend fun abortGame(gameId: String): Result<Unit> {
        val payload = json.parseToJsonElement("""{"game_id":"$gameId"}""")
        return invokeFunctionJson("abort", payload).map { Unit }
    }

    suspend fun reportGame(gameId: String, reason: String): Result<Unit> {
        val escaped = reason.replace("\"", "'")
        val payload = json.parseToJsonElement("""{"game_id":"$gameId","reason":"$escaped"}""")
        return invokeFunctionJson("report_game", payload).map { Unit }
    }

    suspend fun createChallenge(
        kind: String,
        toUserId: String? = null,
        roomId: String? = null,
        baseSeconds: Int = 300,
        incSeconds: Int = 0,
        colorPref: String = "random",
        isChess960: Boolean = false
    ): Result<ChessChallengeDto> {
        val toJson = if (toUserId.isNullOrBlank()) "null" else "\"$toUserId\""
        val roomJson = if (roomId.isNullOrBlank()) "null" else "\"$roomId\""
        val payload = json.parseToJsonElement(
            """{"kind":"$kind","to_user":$toJson,"room_id":$roomJson,"base_seconds":$baseSeconds,"inc_seconds":$incSeconds,"color_pref":"$colorPref","is_chess960":$isChess960}"""
        )
        return invokeFunctionJson("create_challenge", payload).map { obj ->
            val chEl = obj["challenge"] ?: throw IllegalStateException("Missing challenge payload")
            json.decodeFromJsonElement(ChessChallengeDto.serializer(), chEl)
        }
    }

    suspend fun acceptOrDeclineChallenge(
        challengeId: String? = null,
        code: String? = null,
        action: String = "accept"
    ): Result<Pair<ChessChallengeDto?, ChessGameDto?>> {
        val idJson = if (challengeId.isNullOrBlank()) "null" else "\"$challengeId\""
        val codeJson = if (code.isNullOrBlank()) "null" else "\"${code.trim().uppercase()}\""
        val payload = json.parseToJsonElement(
            """{"challenge_id":$idJson,"code":$codeJson,"action":"$action"}"""
        )
        return invokeFunctionJson("accept_challenge", payload).map { obj ->
            val ch = obj["challenge"]?.let { runCatching { json.decodeFromJsonElement(ChessChallengeDto.serializer(), it) }.getOrNull() }
            val gm = obj["game"]?.let { runCatching { json.decodeFromJsonElement(ChessGameDto.serializer(), it) }.getOrNull() }
            ch to gm
        }
    }

    fun observeGameRealtime(gameId: String): Flow<ChessGameDto?> = callbackFlow {
        val client = SupabaseClientProvider.getClientOrNull()
        if (client == null || gameId.isBlank()) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }

        _isReconnecting.value = false
        fetchGame(gameId).getOrNull()?.let { trySend(it) }

        val ch = client.realtime.channel("chess-game-$gameId")
        val job = launch {
            try {
                val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "chess_games"
                }
                launch {
                    flow.collect { action ->
                        val record = when (action) {
                            is PostgresAction.Insert -> action.record
                            is PostgresAction.Update -> action.record
                            else -> null
                        } ?: return@collect
                        runCatching {
                            val dto = json.decodeFromString(ChessGameDto.serializer(), record.toString())
                            if (dto.id == gameId) {
                                _isReconnecting.value = false
                                trySend(dto)
                            }
                        }
                    }
                }
                ch.subscribe()
            } catch (e: Exception) {
                Log.w(TAG, "Realtime chess game channel issue: ${e.message}")
                _isReconnecting.value = true
            }
        }

        awaitClose {
            job.cancel()
            ioScope.launch { runCatching { ch.unsubscribe() } }
        }
    }

    fun observeMovesRealtime(gameId: String): Flow<List<ChessMoveDto>> = callbackFlow {
        val client = SupabaseClientProvider.getClientOrNull()
        if (client == null || gameId.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }

        var current = fetchMoves(gameId).getOrDefault(emptyList())
        trySend(current)

        val ch = client.realtime.channel("chess-moves-$gameId")
        val job = launch {
            try {
                val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "chess_moves"
                }
                launch {
                    flow.collect { action ->
                        val record = (action as? PostgresAction.Insert)?.record ?: return@collect
                        runCatching {
                            val dto = json.decodeFromString(ChessMoveDto.serializer(), record.toString())
                            if (dto.gameId == gameId && current.none { it.ply == dto.ply }) {
                                current = (current + dto).sortedBy { it.ply }
                                trySend(current)
                            }
                        }
                    }
                }
                ch.subscribe()
            } catch (e: Exception) {
                Log.w(TAG, "Realtime chess moves issue: ${e.message}")
            }
        }

        awaitClose {
            job.cancel()
            ioScope.launch { runCatching { ch.unsubscribe() } }
        }
    }

    fun observeUserGamesRealtime(userId: String): Flow<ChessGameDto> = callbackFlow {
        val client = SupabaseClientProvider.getClientOrNull()
        if (client == null || userId.isBlank()) {
            awaitClose { }
            return@callbackFlow
        }
        val ch = client.realtime.channel("chess-user-games-$userId")
        val job = launch {
            try {
                val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "chess_games"
                }
                launch {
                    flow.collect { action ->
                        val record = when (action) {
                            is PostgresAction.Insert -> action.record
                            is PostgresAction.Update -> action.record
                            else -> null
                        } ?: return@collect
                        runCatching {
                            val dto = json.decodeFromString(ChessGameDto.serializer(), record.toString())
                            if ((dto.whiteId == userId || dto.blackId == userId) && dto.status == "active") {
                                trySend(dto)
                            }
                        }
                    }
                }
                ch.subscribe()
            } catch (e: Exception) {
                Log.w(TAG, "User games realtime warning: ${e.message}")
            }
        }
        awaitClose {
            job.cancel()
            ioScope.launch { runCatching { ch.unsubscribe() } }
        }
    }
}
