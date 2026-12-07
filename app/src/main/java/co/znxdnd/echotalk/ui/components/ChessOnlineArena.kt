package co.znxdnd.echotalk.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.znxdnd.echotalk.audio.ChessHaptics
import co.znxdnd.echotalk.audio.ChessSoundManager
import co.znxdnd.echotalk.chess.engine.ChessAccuracyAnalyzer
import co.znxdnd.echotalk.chess.engine.ChessGameAccuracySummary
import co.znxdnd.echotalk.chess.engine.ChessMove
import co.znxdnd.echotalk.chess.engine.ChessRulesEngine
import co.znxdnd.echotalk.chess.engine.ChessSquare
import co.znxdnd.echotalk.chess.engine.EloRating
import co.znxdnd.echotalk.chess.engine.PieceType
import co.znxdnd.echotalk.data.remote.ChessChallengeDto
import co.znxdnd.echotalk.data.remote.ChessGameDto
import co.znxdnd.echotalk.data.remote.ChessMoveDto
import co.znxdnd.echotalk.data.remote.ChessOnlineRepository
import co.znxdnd.echotalk.data.remote.ChessRatingDto
import co.znxdnd.echotalk.data.remote.ChessTimeControlPreset
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.screens.ChessBoardManager
import co.znxdnd.echotalk.ui.screens.ChessBoardState
import co.znxdnd.echotalk.utils.EchoHapticManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private enum class OnlineArenaPhase {
    LOBBY,
    QUEUEING,
    MATCH
}

private data class OnlinePendingPromo(
    val fromR: Int,
    val fromC: Int,
    val toR: Int,
    val toC: Int,
    val isWhite: Boolean
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChessOnlineArenaView(
    repository: EchoTalkRepository,
    boardMaterial: ChessBoardMaterial,
    pieceSet: ChessPieceSet,
    animationSpeed: ChessAnimationSpeed,
    premovesEnabled: Boolean,
    liteMode: Boolean,
    onFallbackToAi: () -> Unit,
    onFallbackToPuzzle: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }
    val chessHaptics = remember(context) { ChessHaptics.getInstance(context) }
    val soundMgr = remember(context) { ChessSoundManager.getInstance(context) }
    val onlineRepo = remember { ChessOnlineRepository.getInstance() }

    val currentUser by repository.currentUser.collectAsState()
    val allUsers by repository.users.collectAsState()
    val isPreviewSession by repository.isPreSignInPreviewSession.collectAsState()
    val appSettings by repository.settings.collectAsState()
    val isReconnecting by onlineRepo.isReconnecting.collectAsState()
    val pendingNavigation by onlineRepo.pendingNavigation.collectAsState()

    val myUserId = onlineRepo.currentUserId()
    val isOnlineAvailable = SupabaseConfig.isNetworkEnabled && !isPreviewSession && !myUserId.isNullOrBlank()

    var phase by remember { mutableStateOf(OnlineArenaPhase.LOBBY) }
    var selectedPreset by remember { mutableStateOf(ChessTimeControlPreset.BLITZ_5_0) }
    var ratings by remember { mutableStateOf<List<ChessRatingDto>>(emptyList()) }
    var incomingChallenges by remember { mutableStateOf<List<ChessChallengeDto>>(emptyList()) }
    var resumeableGame by remember { mutableStateOf<ChessGameDto?>(null) }
    var activeInviteChallenge by remember { mutableStateOf<ChessChallengeDto?>(null) }
    var joinCodeInput by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    // Queue state
    var queueElapsedSec by remember { mutableLongStateOf(0L) }
    var queueTimeoutChoiceShown by remember { mutableStateOf(false) }

    // Active online match state
    var activeGameId by remember { mutableStateOf<String?>(null) }
    var liveGame by remember { mutableStateOf<ChessGameDto?>(null) }
    var liveMoves by remember { mutableStateOf<List<ChessMoveDto>>(emptyList()) }
    var optimisticFen by remember { mutableStateOf<String?>(null) }
    var optimisticPly by remember { mutableIntStateOf(-1) }
    var selectedSquare by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var premoveFrom by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var premoveTo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pendingPromo by remember { mutableStateOf<OnlinePendingPromo?>(null) }
    var isBoardFlippedOverride by remember { mutableStateOf<Boolean?>(null) }
    var inspectedPly by remember { mutableStateOf<Int?>(null) }
    var showFullMoveLog by remember { mutableStateOf(false) }
    var showResignConfirm by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var reportReason by remember { mutableStateOf("") }
    var showAnalyticsDialog by remember { mutableStateOf(false) }
    var accuracySummary by remember { mutableStateOf<ChessGameAccuracySummary?>(null) }
    var whiteDisplayMs by remember { mutableLongStateOf(300_000L) }
    var blackDisplayMs by remember { mutableLongStateOf(300_000L) }
    var lowTimeWarnedWhite by remember { mutableStateOf(false) }
    var lowTimeWarnedBlack by remember { mutableStateOf(false) }
    var lastNotifiedPly by remember { mutableIntStateOf(-1) }
    var lastEndedGameId by remember { mutableStateOf<String?>(null) }
    var timeoutClaimSentForPly by remember { mutableIntStateOf(-1) }

    fun refreshLobby() {
        if (!isOnlineAvailable) return
        scope.launch {
            onlineRepo.fetchRatings().onSuccess { ratings = it }
            onlineRepo.fetchIncomingFriendChallenges().onSuccess { incomingChallenges = it }
            onlineRepo.checkOwnActiveGame().onSuccess { resumeableGame = it }
        }
    }

    LaunchedEffect(isOnlineAvailable, phase) {
        if (isOnlineAvailable && phase == OnlineArenaPhase.LOBBY) {
            refreshLobby()
        }
    }

    // Consume deep links / FCM notifications / challenge navigation
    LaunchedEffect(pendingNavigation, isOnlineAvailable) {
        val nav = pendingNavigation ?: return@LaunchedEffect
        if (!isOnlineAvailable) return@LaunchedEffect
        onlineRepo.clearPendingNavigation()
        when {
            !nav.gameId.isNullOrBlank() -> {
                activeGameId = nav.gameId
                phase = OnlineArenaPhase.MATCH
            }
            !nav.challengeId.isNullOrBlank() -> {
                val ch = onlineRepo.fetchChallengeById(nav.challengeId).getOrNull()
                if (ch != null && ch.gameId != null) {
                    activeGameId = ch.gameId
                    phase = OnlineArenaPhase.MATCH
                } else if (ch != null && ch.status == "pending") {
                    if (ch.fromUser == myUserId) {
                        activeInviteChallenge = ch
                        statusBanner = "Waiting for ${nav.opponentName ?: "opponent"} to accept..."
                    } else {
                        val accepted = onlineRepo.acceptOrDeclineChallenge(challengeId = ch.id, action = "accept")
                        val matchedGame = accepted.getOrNull()?.second
                        if (matchedGame != null) {
                            activeGameId = matchedGame.id
                            phase = OnlineArenaPhase.MATCH
                        } else {
                            statusBanner = accepted.exceptionOrNull()?.message ?: "Challenge unavailable."
                        }
                    }
                }
            }
            !nav.challengeCode.isNullOrBlank() -> {
                joinCodeInput = nav.challengeCode
                val accepted = onlineRepo.acceptOrDeclineChallenge(code = nav.challengeCode, action = "accept")
                val matchedGame = accepted.getOrNull()?.second
                if (matchedGame != null) {
                    activeGameId = matchedGame.id
                    phase = OnlineArenaPhase.MATCH
                } else {
                    statusBanner = accepted.exceptionOrNull()?.message ?: "Could not join code ${nav.challengeCode}."
                }
            }
        }
    }

    // Observe newly matched games while queueing or waiting on an open/friend invite
    LaunchedEffect(phase, activeInviteChallenge?.id, myUserId, isOnlineAvailable) {
        val uid = myUserId ?: return@LaunchedEffect
        if (!isOnlineAvailable) return@LaunchedEffect
        if (phase == OnlineArenaPhase.QUEUEING || (phase == OnlineArenaPhase.LOBBY && activeInviteChallenge != null)) {
            onlineRepo.observeUserGamesRealtime(uid).collect { matchedGame ->
                activeInviteChallenge = null
                activeGameId = matchedGame.id
                phase = OnlineArenaPhase.MATCH
            }
        }
    }

    // Queue timer & 60s fallback prompt
    LaunchedEffect(phase) {
        if (phase != OnlineArenaPhase.QUEUEING) {
            queueElapsedSec = 0L
            queueTimeoutChoiceShown = false
            return@LaunchedEffect
        }
        val started = System.currentTimeMillis()
        while (phase == OnlineArenaPhase.QUEUEING) {
            queueElapsedSec = (System.currentTimeMillis() - started) / 1000L
            if (queueElapsedSec >= 60L) {
                queueTimeoutChoiceShown = true
            }
            delay(1000L)
        }
    }

    DisposableEffect(phase) {
        onDispose {
            if (phase == OnlineArenaPhase.QUEUEING) {
                scope.launch { onlineRepo.leaveQueue() }
            }
        }
    }

    // Observe active game + moves over Realtime
    LaunchedEffect(activeGameId, phase) {
        val gid = activeGameId ?: return@LaunchedEffect
        if (phase != OnlineArenaPhase.MATCH) return@LaunchedEffect
        accuracySummary = null
        lastEndedGameId = null
        lastNotifiedPly = -1
        optimisticFen = null
        optimisticPly = -1
        premoveFrom = null
        premoveTo = null
        selectedSquare = null
        isBoardFlippedOverride = null
        inspectedPly = null
        timeoutClaimSentForPly = -1

        launch {
            onlineRepo.observeGameRealtime(gid).collect { remoteGame ->
                if (remoteGame != null) {
                    liveGame = remoteGame
                    if (remoteGame.ply >= optimisticPly) {
                        optimisticFen = null
                        optimisticPly = -1
                    }
                    if (remoteGame.ply > lastNotifiedPly && lastNotifiedPly >= 0) {
                        val isMyTurnNow = ((remoteGame.ply % 2 == 0) && remoteGame.whiteId == myUserId) ||
                            ((remoteGame.ply % 2 == 1) && remoteGame.blackId == myUserId)
                        if (isMyTurnNow && remoteGame.status == "active") {
                            soundMgr.playEventSound(ChessSoundManager.SoundEvent.OPPONENT_MOVE)
                            chessHaptics.play(ChessHaptics.Event.OPPONENT_MOVE, liteMode = liteMode)
                        }
                    }
                    lastNotifiedPly = remoteGame.ply

                    if (remoteGame.status == "finished" && lastEndedGameId != remoteGame.id) {
                        lastEndedGameId = remoteGame.id
                        val amIWhite = remoteGame.whiteId == myUserId
                        val iWon = (remoteGame.result == "1-0" && amIWhite) || (remoteGame.result == "0-1" && !amIWhite)
                        val isDraw = remoteGame.result == "1/2-1/2"
                        when {
                            isDraw -> {
                                soundMgr.playEventSound(ChessSoundManager.SoundEvent.DRAW)
                                chessHaptics.play(ChessHaptics.Event.DRAW, liteMode = liteMode)
                            }
                            iWon -> {
                                soundMgr.playEventSound(ChessSoundManager.SoundEvent.WIN)
                                chessHaptics.play(ChessHaptics.Event.WIN, liteMode = liteMode)
                            }
                            else -> {
                                soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOSS)
                                chessHaptics.play(ChessHaptics.Event.LOSS, liteMode = liteMode)
                            }
                        }
                    }
                }
            }
        }

        launch {
            onlineRepo.observeMovesRealtime(gid).collect { list ->
                liveMoves = list
            }
        }
    }

    // Server-synced live clock countdown + automatic timeout claim
    LaunchedEffect(liveGame?.id, liveGame?.ply, liveGame?.status, liveGame?.turnStartedAt) {
        val g = liveGame ?: return@LaunchedEffect
        val pair = onlineRepo.computeLiveClockRemainingMs(g)
        whiteDisplayMs = pair.first.toLong()
        blackDisplayMs = pair.second.toLong()
        if (g.status != "active" || g.baseSeconds <= 0) return@LaunchedEffect

        while (liveGame?.id == g.id && liveGame?.status == "active" && liveGame?.ply == g.ply) {
            val currentG = liveGame ?: break
            val (wMs, bMs) = onlineRepo.computeLiveClockRemainingMs(currentG)
            whiteDisplayMs = wMs.toLong()
            blackDisplayMs = bMs.toLong()

            if (wMs in 1..29_999 && !lowTimeWarnedWhite) {
                lowTimeWarnedWhite = true
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOW_TIME)
                chessHaptics.play(ChessHaptics.Event.LOW_TIME, liteMode = liteMode)
            }
            if (bMs in 1..29_999 && !lowTimeWarnedBlack) {
                lowTimeWarnedBlack = true
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOW_TIME)
                chessHaptics.play(ChessHaptics.Event.LOW_TIME, liteMode = liteMode)
            }

            val isWhiteTurn = (currentG.ply % 2) == 0
            val activeExpired = (isWhiteTurn && wMs <= 0) || (!isWhiteTurn && bMs <= 0)
            val amIWaitingOnOpponent = (isWhiteTurn && currentG.blackId == myUserId) || (!isWhiteTurn && currentG.whiteId == myUserId)
            if (activeExpired && amIWaitingOnOpponent && timeoutClaimSentForPly != currentG.ply) {
                timeoutClaimSentForPly = currentG.ply
                onlineRepo.claimTimeout(currentG.id)
                break
            }
            delay(250L)
        }
    }

    if (!isOnlineAvailable) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("chess_online_unavailable_card"),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Online Chess Requires Sign-In",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Sign in with your EchoTalk account to play ranked matchmaking, challenge friends, and track Elo ratings. Offline AI and Daily Puzzles remain available right now.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onFallbackToAi,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Play AI", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onFallbackToPuzzle,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Daily Puzzle", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        return
    }

    when (phase) {
        OnlineArenaPhase.LOBBY -> {
            val joinCodeRequester = remember { BringIntoViewRequester() }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!statusBanner.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(statusBanner!!, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }

                // Resume active game banner
                val activeResume = resumeableGame
                if (activeResume != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0x2210B981),
                        border = BorderStroke(1.dp, Color(0xFF10B981)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Active Online Game in Progress", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF10B981))
                                Text("${activeResume.category.uppercase()} • Ply ${activeResume.ply}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Button(
                                onClick = {
                                    activeGameId = activeResume.id
                                    phase = OnlineArenaPhase.MATCH
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Resume", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Category Ratings Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Your Online Ratings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { refreshLobby() }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh ratings", modifier = Modifier.size(16.dp))
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("bullet" to "Bullet", "blitz" to "Blitz", "rapid" to "Rapid", "classical" to "Classical").forEach { (cat, label) ->
                                val dto = ratings.firstOrNull { it.category == cat }
                                val r = dto?.rating ?: 1200
                                val gCount = dto?.games ?: 0
                                val display = if (EloRating.isProvisional(gCount)) "$r?" else "$r"
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(display, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text("${gCount}g", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
                                    }
                                }
                            }
                        }
                    }
                }

                // Incoming Friend Challenges
                if (incomingChallenges.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Incoming Chess Challenges", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            incomingChallenges.forEach { ch ->
                                val senderName = allUsers.firstOrNull { it.id == ch.fromUser }?.name ?: "Player"
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(senderName, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text("${ch.baseSeconds / 60}+${ch.incSeconds} ${ch.category}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    onlineRepo.acceptOrDeclineChallenge(challengeId = ch.id, action = "decline")
                                                    refreshLobby()
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("Decline", fontSize = 11.sp)
                                        }
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val res = onlineRepo.acceptOrDeclineChallenge(challengeId = ch.id, action = "accept")
                                                    val gm = res.getOrNull()?.second
                                                    if (gm != null) {
                                                        activeGameId = gm.id
                                                        phase = OnlineArenaPhase.MATCH
                                                    } else {
                                                        statusBanner = res.exceptionOrNull()?.message ?: "Challenge expired."
                                                        refreshLobby()
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("Accept", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Ranked Matchmaking Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Ranked Matchmaking", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ChessTimeControlPreset.onlinePresets) { preset ->
                                val active = selectedPreset == preset
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { selectedPreset = preset },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(0.8.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Text(
                                        text = preset.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                        Button(
                            onClick = {
                                if (isBusy) return@Button
                                isBusy = true
                                scope.launch {
                                    val res = onlineRepo.joinQueue(selectedPreset.baseSeconds, selectedPreset.incrementSeconds)
                                    isBusy = false
                                    res.onSuccess { joined ->
                                        if (joined.matched && joined.game != null) {
                                            activeGameId = joined.game.id
                                            phase = OnlineArenaPhase.MATCH
                                        } else {
                                            phase = OnlineArenaPhase.QUEUEING
                                        }
                                    }.onFailure { err ->
                                        statusBanner = err.message ?: "Could not join matchmaking."
                                    }
                                }
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("chess_play_ranked_button")
                        ) {
                            Text("Play Ranked (${selectedPreset.label})", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Private Invite Link / Code Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Play a Friend via Code or Link", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = {
                                if (isBusy) return@Button
                                isBusy = true
                                scope.launch {
                                    val res = onlineRepo.createChallenge(
                                        kind = "code",
                                        baseSeconds = selectedPreset.baseSeconds,
                                        incSeconds = selectedPreset.incrementSeconds
                                    )
                                    isBusy = false
                                    res.onSuccess { created ->
                                        activeInviteChallenge = created
                                    }.onFailure { err ->
                                        statusBanner = err.message ?: "Failed to create invite code."
                                    }
                                }
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Create Invite Link (${selectedPreset.label})", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        val invite = activeInviteChallenge
                        if (invite != null && !invite.code.isNullOrBlank()) {
                            val shareUrl = ChessOnlineRepository.buildChallengeShareLink(invite.code)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Code: ${invite.code}", fontSize = 14.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold)
                                        Text("Waiting for friend to join...", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("Chess Invite", shareUrl))
                                            statusBanner = "Invite link copied!"
                                        }) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Link", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, "Play ${selectedPreset.label} Chess with me on EchoTalks! $shareUrl (Code: ${invite.code})")
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(sendIntent, "Share Chess Invite"))
                                            }.onFailure {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("Chess Invite", shareUrl))
                                                statusBanner = "Invite link copied!"
                                            }
                                        }) {
                                            Icon(Icons.Default.Share, contentDescription = "Share Invite", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = joinCodeInput,
                                onValueChange = { joinCodeInput = it },
                                label = { Text("Enter 6-char code or link", fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .bringIntoViewRequester(joinCodeRequester)
                                    .onFocusChanged { state ->
                                        if (state.isFocused) {
                                            scope.launch { joinCodeRequester.bringIntoView() }
                                        }
                                    }
                            )
                            Button(
                                onClick = {
                                    val parsed = ChessOnlineRepository.parseChallengeCodeFromUri(joinCodeInput)
                                    if (parsed == null) {
                                        statusBanner = "Enter a valid 6-character challenge code."
                                        return@Button
                                    }
                                    isBusy = true
                                    scope.launch {
                                        val res = onlineRepo.acceptOrDeclineChallenge(code = parsed, action = "accept")
                                        isBusy = false
                                        val gm = res.getOrNull()?.second
                                        if (gm != null) {
                                            activeGameId = gm.id
                                            phase = OnlineArenaPhase.MATCH
                                        } else {
                                            statusBanner = res.exceptionOrNull()?.message ?: "Could not join code $parsed."
                                        }
                                    }
                                },
                                enabled = joinCodeInput.isNotBlank() && !isBusy,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("Join", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        OnlineArenaPhase.QUEUEING -> {
            val window = ChessOnlineRepository.queueWindowForElapsedSeconds(queueElapsedSec)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(36.dp))
                        Text("Searching for Rated Opponent", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("${selectedPreset.label} • Window ±$window Elo • ${queueElapsedSec}s", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        if (queueTimeoutChoiceShown) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Taking a moment to find an opponent nearby in rating.", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { queueTimeoutChoiceShown = false },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Keep Waiting", fontSize = 11.sp)
                                        }
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    onlineRepo.leaveQueue()
                                                    phase = OnlineArenaPhase.LOBBY
                                                    onFallbackToAi()
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Play the AI", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    onlineRepo.leaveQueue()
                                    phase = OnlineArenaPhase.LOBBY
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cancel Queue")
                        }
                    }
                }
            }
        }

        OnlineArenaPhase.MATCH -> {
            val g = liveGame
            if (g == null) {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return
            }

            val amIWhite = g.whiteId == myUserId
            val isFlipped = isBoardFlippedOverride ?: !amIWhite
            val activeFen = optimisticFen ?: g.fen
            val parsedState = remember(activeFen, g.isChess960) {
                ChessBoardManager.parseFen(activeFen).copy(isChess960 = g.isChess960)
            }
            val inspectedFen = remember(inspectedPly, liveMoves) {
                val p = inspectedPly
                if (p == null) null else liveMoves.getOrNull(p)?.fenAfter
            }
            val displayBoardState = remember(parsedState, inspectedFen) {
                if (inspectedFen != null) ChessBoardManager.parseFen(inspectedFen) else parsedState
            }

            val isWhiteTurn = parsedState.activeColor == "w"
            val isMyTurn = g.status == "active" && (optimisticFen == null) && (amIWhite == isWhiteTurn)

            val lastMoveDto = liveMoves.lastOrNull()
            val lastFrom = remember(lastMoveDto?.uci) {
                lastMoveDto?.uci?.takeIf { it.length >= 4 }?.let {
                    ChessSquare.fromAlgebraic(it.substring(0, 2))?.let { sq -> sq.row to sq.col }
                }
            }
            val lastTo = remember(lastMoveDto?.uci) {
                lastMoveDto?.uci?.takeIf { it.length >= 4 }?.let {
                    ChessSquare.fromAlgebraic(it.substring(2, 4))?.let { sq -> sq.row to sq.col }
                }
            }

            val whiteUser = allUsers.firstOrNull { it.id == g.whiteId }
            val blackUser = allUsers.firstOrNull { it.id == g.blackId }
            val whiteName = if (amIWhite) (currentUser.name.ifBlank { "You" }) else (whiteUser?.name ?: "White")
            val blackName = if (!amIWhite) (currentUser.name.ifBlank { "You" }) else (blackUser?.name ?: "Black")
            val whiteFlag = ChessBoardManager.countryCodeToFlagEmoji(if (amIWhite) currentUser.countryCode else (whiteUser?.countryCode ?: ""))
            val blackFlag = ChessBoardManager.countryCodeToFlagEmoji(if (!amIWhite) currentUser.countryCode else (blackUser?.countryCode ?: ""))

            fun submitOnlineMove(fromR: Int, fromC: Int, toR: Int, toC: Int, promo: String = "Q") {
                val moveRes = ChessBoardManager.executeMove(parsedState, fromR, fromC, toR, toC, promo)
                if (moveRes == null) {
                    soundMgr.playEventSound(ChessSoundManager.SoundEvent.ILLEGAL)
                    chessHaptics.play(ChessHaptics.Event.ILLEGAL, liteMode = liteMode)
                    selectedSquare = null
                    return
                }
                val uci = moveRes.uci
                selectedSquare = null
                premoveFrom = null
                premoveTo = null
                optimisticFen = moveRes.newState.fen
                optimisticPly = g.ply + 1

                when {
                    moveRes.isCheckmate || moveRes.isCheck -> {
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.CHECK)
                        chessHaptics.play(ChessHaptics.Event.CHECK, liteMode = liteMode)
                    }
                    ChessRulesEngine.fromBoardArray(parsedState.board, parsedState.activeColor).let { pos ->
                        ChessRulesEngine.findLegalMove(pos, fromR, fromC, toR, toC, PieceType.fromLetter(promo))?.isCastling == true
                    } -> {
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.CASTLE)
                        chessHaptics.play(ChessHaptics.Event.CASTLE, liteMode = liteMode)
                    }
                    ChessBoardManager.needsPawnPromotion(parsedState, fromR, fromC, toR, toC) -> {
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.PROMOTE)
                        chessHaptics.play(ChessHaptics.Event.PROMOTE, liteMode = liteMode)
                    }
                    moveRes.capturedPiece != null -> {
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.CAPTURE)
                        chessHaptics.play(ChessHaptics.Event.CAPTURE, liteMode = liteMode)
                    }
                    else -> {
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.MOVE)
                        chessHaptics.play(ChessHaptics.Event.MOVE, liteMode = liteMode)
                    }
                }

                scope.launch {
                    val res = onlineRepo.submitMove(g.id, uci, UUID.randomUUID().toString())
                    res.onSuccess { okRes ->
                        okRes.game?.let { liveGame = it }
                        optimisticFen = null
                        optimisticPly = -1
                    }.onFailure { err ->
                        // Roll back optimistic preview — never queue online chess moves offline
                        optimisticFen = null
                        optimisticPly = -1
                        statusBanner = err.message ?: "Move rejected by server."
                        onlineRepo.fetchGame(g.id).getOrNull()?.let { liveGame = it }
                    }
                }
            }

            // Execute queued premove immediately when turn arrives
            LaunchedEffect(isMyTurn, premoveFrom, premoveTo, g.ply) {
                val pf = premoveFrom
                val pt = premoveTo
                if (isMyTurn && pf != null && pt != null) {
                    premoveFrom = null
                    premoveTo = null
                    if (ChessBoardManager.isValidMove(parsedState, pf.first, pf.second, pt.first, pt.second)) {
                        submitOnlineMove(pf.first, pf.second, pt.first, pt.second, "Q")
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isReconnecting) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0x33F59E0B),
                        border = BorderStroke(0.8.dp, Color(0xFFF59E0B)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Reconnecting to match...", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = {
                                scope.launch {
                                    onlineRepo.fetchGame(g.id).getOrNull()?.let { liveGame = it }
                                    onlineRepo.fetchMoves(g.id).getOrNull()?.let { liveMoves = it }
                                }
                            }) {
                                Text("Resync", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (!statusBanner.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(statusBanner!!, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(22.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }

                val (whiteMat, blackMat) = remember(activeFen) {
                    ChessBoardManager.computeMaterialScore(parsedState.board)
                }
                val whiteAdv = (whiteMat - blackMat).coerceAtLeast(0)
                val blackAdv = (blackMat - whiteMat).coerceAtLeast(0)

                val topIsWhite = isFlipped
                ChessPlayerHudBar(
                    username = if (topIsWhite) whiteName else blackName,
                    countryFlag = if (topIsWhite) whiteFlag else blackFlag,
                    isWhiteSide = topIsWhite,
                    isActiveTurn = g.status == "active" && (isWhiteTurn == topIsWhite),
                    remainingTimeMs = if (topIsWhite) whiteDisplayMs else blackDisplayMs,
                    capturedPieceCodes = emptyList(),
                    materialAdvantage = if (topIsWhite) whiteAdv else blackAdv,
                    badgeLabel = if (g.rated) "RANKED" else "FRIEND",
                    testTagPrefix = if (topIsWhite) "chess_online_white" else "chess_online_black",
                    pieceSet = pieceSet,
                    liteMode = liteMode,
                    showClock = g.baseSeconds > 0
                )

                TournamentChessBoard(
                    boardState = displayBoardState,
                    selectedSquare = if (inspectedPly != null) null else selectedSquare,
                    lastMoveFrom = if (inspectedPly != null) null else lastFrom,
                    lastMoveTo = if (inspectedPly != null) null else lastTo,
                    hintMove = null,
                    isFlipped = isFlipped,
                    material = boardMaterial,
                    pieceSet = pieceSet,
                    animationSpeed = animationSpeed,
                    liteMode = liteMode,
                    premoveFrom = premoveFrom,
                    premoveTo = premoveTo,
                    onDragMove = { fr, fc, tr, tc ->
                        if (g.status != "active") return@TournamentChessBoard
                        if (!isMyTurn) {
                            if (premovesEnabled) {
                                val p = parsedState.board[fr][fc]
                                val isMine = p.isNotEmpty() && (p.first().isUpperCase() == amIWhite)
                                if (isMine) {
                                    premoveFrom = fr to fc
                                    premoveTo = tr to tc
                                }
                            }
                            return@TournamentChessBoard
                        }
                        if (ChessBoardManager.needsPawnPromotion(parsedState, fr, fc, tr, tc)) {
                            pendingPromo = OnlinePendingPromo(fr, fc, tr, tc, amIWhite)
                        } else {
                            submitOnlineMove(fr, fc, tr, tc)
                        }
                    },
                    onSquareClick = { r, c ->
                        if (inspectedPly != null) {
                            inspectedPly = null
                            return@TournamentChessBoard
                        }
                        if (g.status != "active" || pendingPromo != null) return@TournamentChessBoard
                        val piece = parsedState.board[r][c]
                        val isMyPiece = piece.isNotEmpty() && (piece.first().isUpperCase() == amIWhite)

                        if (!isMyTurn) {
                            if (!premovesEnabled) return@TournamentChessBoard
                            if (selectedSquare == null) {
                                if (isMyPiece) {
                                    selectedSquare = r to c
                                    premoveFrom = null
                                    premoveTo = null
                                }
                            } else {
                                val sr = selectedSquare!!
                                if (sr == (r to c)) {
                                    selectedSquare = null
                                } else {
                                    premoveFrom = sr
                                    premoveTo = r to c
                                    selectedSquare = null
                                }
                            }
                            return@TournamentChessBoard
                        }

                        if (selectedSquare == null) {
                            if (isMyPiece) {
                                selectedSquare = r to c
                                soundMgr.playEventSound(ChessSoundManager.SoundEvent.SELECT)
                                chessHaptics.play(ChessHaptics.Event.SELECT, liteMode = liteMode)
                            }
                        } else {
                            val (sr, sc) = selectedSquare!!
                            if (sr == r && sc == c) {
                                selectedSquare = null
                            } else if (isMyPiece) {
                                selectedSquare = r to c
                                soundMgr.playEventSound(ChessSoundManager.SoundEvent.SELECT)
                                chessHaptics.play(ChessHaptics.Event.SELECT, liteMode = liteMode)
                            } else if (ChessBoardManager.needsPawnPromotion(parsedState, sr, sc, r, c)) {
                                pendingPromo = OnlinePendingPromo(sr, sc, r, c, amIWhite)
                            } else {
                                submitOnlineMove(sr, sc, r, c)
                            }
                        }
                    }
                )

                val bottomIsWhite = !topIsWhite
                ChessPlayerHudBar(
                    username = if (bottomIsWhite) whiteName else blackName,
                    countryFlag = if (bottomIsWhite) whiteFlag else blackFlag,
                    isWhiteSide = bottomIsWhite,
                    isActiveTurn = g.status == "active" && (isWhiteTurn == bottomIsWhite),
                    remainingTimeMs = if (bottomIsWhite) whiteDisplayMs else blackDisplayMs,
                    capturedPieceCodes = emptyList(),
                    materialAdvantage = if (bottomIsWhite) whiteAdv else blackAdv,
                    badgeLabel = "YOU",
                    testTagPrefix = if (bottomIsWhite) "chess_online_white" else "chess_online_black",
                    pieceSet = pieceSet,
                    liteMode = liteMode,
                    showClock = g.baseSeconds > 0
                )

                val sanList = remember(liveMoves) { liveMoves.map { it.san } }
                ChessMoveHistoryStrip(
                    moveHistory = sanList,
                    selectedPlyIndex = inspectedPly,
                    onSelectPly = { idx ->
                        inspectedPly = if (inspectedPly == idx) null else idx
                    },
                    onExpandLog = { showFullMoveLog = true }
                )

                // Draw offer banner from opponent
                if (g.status == "active" && g.drawOfferedBy != null && g.drawOfferedBy != myUserId) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Opponent offered a Draw", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Button(
                                onClick = { scope.launch { onlineRepo.acceptDraw(g.id) } },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Accept Draw", fontSize = 11.sp)
                            }
                        }
                    }
                }

                // Result Banner when finished
                if (g.status != "active") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Game Over • ${g.result ?: g.status} (${g.endReason ?: "finished"})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        val oppId = if (amIWhite) g.blackId else g.whiteId
                                        scope.launch {
                                            val rem = onlineRepo.createChallenge(
                                                kind = "friend",
                                                toUserId = oppId,
                                                baseSeconds = g.baseSeconds,
                                                incSeconds = g.incrementSeconds
                                            )
                                            rem.onSuccess {
                                                activeInviteChallenge = it
                                                statusBanner = "Casual rematch challenge sent!"
                                            }.onFailure { err ->
                                                statusBanner = err.message ?: "Could not send rematch."
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Rematch", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val summary = withContext(Dispatchers.Default) {
                                                val parsedMoves = liveMoves.mapNotNull { dto ->
                                                    val uci = dto.uci
                                                    if (uci.length < 4) null
                                                    else {
                                                        val f = ChessSquare.fromAlgebraic(uci.substring(0, 2))
                                                        val t = ChessSquare.fromAlgebraic(uci.substring(2, 4))
                                                        val pr = if (uci.length >= 5) PieceType.fromLetter(uci[4].toString()) else null
                                                        if (f != null && t != null) ChessMove(f.row, f.col, t.row, t.col, promotion = pr) else null
                                                    }
                                                }
                                                ChessAccuracyAnalyzer.analyze(ChessRulesEngine.STARTING_FEN, parsedMoves)
                                            }
                                            accuracySummary = summary
                                            showAnalyticsDialog = true
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Analyze", fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        activeGameId = null
                                        liveGame = null
                                        phase = OnlineArenaPhase.LOBBY
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Lobby", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                // Online Action Pill (NO Undo / NO Hint!)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { isBoardFlippedOverride = !isFlipped }) {
                            Icon(Icons.Default.SwapVert, contentDescription = "Flip", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Flip", fontSize = 11.sp)
                        }
                        if (g.status == "active") {
                            if (g.ply < 2) {
                                TextButton(onClick = { scope.launch { onlineRepo.abortGame(g.id) } }) {
                                    Text("Abort", fontSize = 11.sp)
                                }
                            } else {
                                TextButton(
                                    enabled = g.drawOfferedBy == null,
                                    onClick = { scope.launch { onlineRepo.offerDraw(g.id) } }
                                ) {
                                    Icon(Icons.Default.Handshake, contentDescription = "Offer Draw", modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (g.drawOfferedBy == myUserId) "Offered" else "Draw", fontSize = 11.sp)
                                }
                                TextButton(onClick = { showResignConfirm = true }) {
                                    Icon(Icons.Default.Flag, contentDescription = "Resign", tint = Color(0xFFEF4444), modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Resign", fontSize = 11.sp, color = Color(0xFFEF4444))
                                }
                            }
                        }
                        TextButton(onClick = { showReportDialog = true }) {
                            Icon(Icons.Default.Report, contentDescription = "Report", modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Report", fontSize = 11.sp)
                        }
                    }
                }
            }

            if (pendingPromo != null) {
                val promo = pendingPromo!!
                PawnPromotionDialog(
                    isWhite = promo.isWhite,
                    onSelectPiece = { code ->
                        pendingPromo = null
                        submitOnlineMove(promo.fromR, promo.fromC, promo.toR, promo.toC, code)
                    },
                    onDismiss = {
                        pendingPromo = null
                        selectedSquare = null
                    }
                )
            }

            if (showFullMoveLog) {
                ChessFullMoveLogDialog(
                    moveHistory = liveMoves.map { it.san },
                    winner = g.result,
                    selectedPlyIndex = inspectedPly,
                    onSelectPly = { p -> inspectedPly = p },
                    onDismiss = { showFullMoveLog = false }
                )
            }

            if (showResignConfirm) {
                AlertDialog(
                    onDismissRequest = { showResignConfirm = false },
                    title = { Text("Resign Match?") },
                    text = { Text("Resigning will award the win to your opponent.") },
                    confirmButton = {
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                            onClick = {
                                showResignConfirm = false
                                scope.launch { onlineRepo.resign(g.id) }
                            }
                        ) { Text("Resign", color = Color.White) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResignConfirm = false }) { Text("Cancel") }
                    }
                )
            }

            if (showReportDialog) {
                AlertDialog(
                    onDismissRequest = { showReportDialog = false },
                    title = { Text("Report Game / Fair Play") },
                    text = {
                        OutlinedTextField(
                            value = reportReason,
                            onValueChange = { reportReason = it },
                            label = { Text("Describe issue (e.g., stalling, engine)") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .imePadding()
                        )
                    },
                    confirmButton = {
                        Button(
                            enabled = reportReason.isNotBlank(),
                            onClick = {
                                val r = reportReason
                                reportReason = ""
                                showReportDialog = false
                                scope.launch {
                                    onlineRepo.reportGame(g.id, r)
                                    statusBanner = "Report submitted for fair-play review."
                                }
                            }
                        ) { Text("Submit") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showReportDialog = false }) { Text("Cancel") }
                    }
                )
            }

            if (showAnalyticsDialog) {
                ChessAnalyticsDialog(
                    ratingHistory = appSettings.getChessRatingHistoryList(),
                    winStreak = appSettings.chessWinStreak,
                    bestWinStreak = appSettings.chessBestWinStreak,
                    accuracySummary = accuracySummary,
                    onDismiss = { showAnalyticsDialog = false }
                )
            }
        }
    }
}
