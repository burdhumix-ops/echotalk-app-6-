package co.znxdnd.echotalk.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import co.znxdnd.echotalk.audio.ChessHaptics
import co.znxdnd.echotalk.audio.ChessSoundManager
import co.znxdnd.echotalk.chess.engine.ChessAccuracyAnalyzer
import co.znxdnd.echotalk.chess.engine.ChessAiLevel
import co.znxdnd.echotalk.chess.engine.ChessAiPersonality
import co.znxdnd.echotalk.chess.engine.ChessGameAccuracySummary
import co.znxdnd.echotalk.chess.engine.ChessMove
import co.znxdnd.echotalk.chess.engine.ChessPuzzles
import co.znxdnd.echotalk.chess.engine.ChessRulesEngine
import co.znxdnd.echotalk.chess.engine.ChessSquare
import co.znxdnd.echotalk.chess.engine.EloRating
import co.znxdnd.echotalk.chess.engine.PieceType
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.data.model.ArcadeGameState
import co.znxdnd.echotalk.data.remote.ChessOnlineRepository
import co.znxdnd.echotalk.data.remote.ChessTimeControlPreset
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.ChessAiDifficulty
import co.znxdnd.echotalk.ui.components.ChessAnalyticsDialog
import co.znxdnd.echotalk.ui.components.ChessAnimationSpeed
import co.znxdnd.echotalk.ui.components.ChessBoardMaterial
import co.znxdnd.echotalk.ui.components.ChessBottomControlPill
import co.znxdnd.echotalk.ui.components.ChessDailyPuzzleBannerCard
import co.znxdnd.echotalk.ui.components.ChessFullMoveLogDialog
import co.znxdnd.echotalk.ui.components.ChessMoveHistoryStrip
import co.znxdnd.echotalk.ui.components.ChessOnlineArenaView
import co.znxdnd.echotalk.ui.components.ChessPieceSet
import co.znxdnd.echotalk.ui.components.ChessPlayerHudBar
import co.znxdnd.echotalk.ui.components.ChessVectorPiece
import co.znxdnd.echotalk.ui.components.LocalFloatingBottomBarClearance
import co.znxdnd.echotalk.ui.components.PawnPromotionDialog
import co.znxdnd.echotalk.ui.components.TournamentChessBoard
import co.znxdnd.echotalk.ui.components.viewportFadeIn
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseElectricBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulsePurple
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.ui.theme.echoScreenBackground
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.PerformanceManager
import co.znxdnd.echotalk.utils.PerformanceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

data class GamePeekInfo(
    val id: String,
    val title: String,
    val icon: String,
    val badge: String,
    val playerCount: String,
    val rules: String,
    val accentColor: Color
)

data class FloatingTaunt(
    val id: Long = System.currentTimeMillis() + Random.nextLong(1000),
    val emoji: String,
    val offsetX: Float = Random.nextFloat() * 160f - 80f
)

@Composable
fun GamesScreen(
    repository: EchoTalkRepository,
    initialGameId: String? = null,
    opponentName: String? = null
) {
    var activeGame by remember { mutableStateOf<String?>(initialGameId) }
    var gameMode by remember { mutableStateOf("ai") } // "ai" or "pass_and_play"
    var peekingGame by remember { mutableStateOf<GamePeekInfo?>(null) }
    val floatingTaunts = remember { mutableStateListOf<FloatingTaunt>() }
    val coroutineScope = rememberCoroutineScope()

    val gameCatalog = remember {
        listOf(
            GamePeekInfo(
                id = "chess",
                title = "Grandmaster Chess",
                icon = "♟️",
                badge = "Strategy 8x8",
                playerCount = "1v1 vs AI or Crew DM",
                rules = "Full legal move generator, piece captures, check/checkmate detection, and EchoBot AI.",
                accentColor = Color(0xFFFBBF24)
            ),
            GamePeekInfo(
                id = "mafia",
                title = "Mafia Roundtable",
                icon = "🎭",
                badge = "Party Game Host",
                playerCount = "5-10 Players",
                rules = "Interactive role manager for room drop-ins: secret role peeker, night elimination, doctor shield, detective check, and dawn trial voting.",
                accentColor = Color(0xFFC084FC)
            )
        )
    }

    LaunchedEffect(initialGameId) {
        if (initialGameId != null) activeGame = initialGameId
    }

    val onlineNav by ChessOnlineRepository.getInstance().pendingNavigation.collectAsState()
    LaunchedEffect(onlineNav) {
        if (onlineNav != null) {
            gameMode = "online"
            activeGame = "chess"
        }
    }

    fun fireTaunt(emoji: String) {
        val taunt = FloatingTaunt(emoji = emoji)
        floatingTaunts.add(taunt)
        coroutineScope.launch {
            delay(2200)
            floatingTaunts.remove(taunt)
        }
    }

    val floatingBottomClearance = LocalFloatingBottomBarClearance.current
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse

    if (activeGame != null) {
        BackHandler(enabled = true) {
            activeGame = null
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .echoScreenBackground()
                .padding(bottom = floatingBottomClearance)
        ) {
            // Slim borderless top bar
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { activeGame = null }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Hub", tint = MaterialTheme.colorScheme.onSurface)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = when (activeGame) {
                                "chess" -> "Grandmaster Chess"
                                "mafia" -> "Mafia Roundtable"
                                else -> "Arcade Match"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (opponentName != null) "• vs $opponentName"
                            else when (gameMode) {
                                "online" -> "• Online"
                                "ai" -> "• AI"
                                else -> "• Local"
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.size(38.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), thickness = 0.5.dp)
            }

            // In-Game Voice & Spectator Taunts Bar
            InGameVoiceAndTauntBar(
                onFireTaunt = { emoji -> fireTaunt(emoji) }
            )

            // Game Engine Viewport with Floating Taunts Overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(
                        horizontal = if (activeGame == "chess") 8.dp else 12.dp,
                        vertical = if (activeGame == "chess") 4.dp else 12.dp
                    ),
                contentAlignment = Alignment.TopCenter
            ) {
                when (activeGame) {
                    "chess" -> ChessGameView(
                        mode = gameMode,
                        opponent = opponentName,
                        repository = repository
                    )
                    "mafia" -> MafiaGameView()
                }

                // Floating Animated Taunts Overlay across the game board
                floatingTaunts.forEach { taunt ->
                    AnimatedTauntEmoji(taunt = taunt)
                }
            }
        }
    } else {
        // Arcade Hub Overview
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = floatingBottomClearance + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Arcade Hub",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Hold logo to peek",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // CLEAN LOGO GRID (Section 6: Minimalist icon-only logos with zero-delay touch-and-hold peek engine)
                Text(
                    text = "QUICK PEEK & PLAY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .registerPhysicsSurface(
                            surfaceId = "arcade_quick_play_bar",
                            material = SurfaceMaterial.WALKABLE_BAR,
                            shape = SurfaceShape.RECTANGLE
                        )
                        .registerInteractiveElement(
                            elementId = "arcade_quick_play_bar",
                            isInteractive = true,
                            isGrabbable = true,
                            isSittable = true,
                            anchors = listOf(
                                InteractionAnchor("arcade_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                                InteractionAnchor("arcade_peek", AnchorRole.PEEK_CORNER, 0.92f, 0f)
                            ),
                            responseType = InteractiveResponseType.ELASTIC_NUDGE,
                            isSafeForAutonomousPlay = true
                        )
                        .clip(RoundedCornerShape(20.dp))
                        .background(echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)))
                        .padding(vertical = 14.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    gameCatalog.forEach { gameInfo ->
                        MinimalistGameLogo(
                            info = gameInfo,
                            onQuickTap = { activeGame = gameInfo.id },
                            onPeekStart = { peekingGame = gameInfo },
                            onPeekEnd = { peekingGame = null }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Mode Selector: vs AI Bot vs Pass & Play vs Online Arena
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { gameMode = "ai" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (gameMode == "ai") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (gameMode == "ai") Color.White else MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.SmartToy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("vs EchoBot AI", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    Button(
                        onClick = { gameMode = "pass_and_play" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (gameMode == "pass_and_play") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (gameMode == "pass_and_play") Color.White else MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.People, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pass & Play", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    Button(
                        onClick = {
                            gameMode = "online"
                            activeGame = "chess"
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (gameMode == "online") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (gameMode == "online") Color.White else MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(0.9f).testTag("arcade_online_chess_button")
                    ) {
                        Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Online", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                // Optional low-pressure activity suggestions
                val arcadeContext = androidx.compose.ui.platform.LocalContext.current
                val expCoordinator = remember(arcadeContext) {
                    co.znxdnd.echotalk.data.experience.ExperienceCoordinator.getInstance(arcadeContext)
                }
                val rooms by repository.rooms.collectAsState()
                val pConfig by expCoordinator.personalizationManager.config.collectAsState()
                val cooldowns by expCoordinator.personalizationRepository.cooldowns.collectAsState()
                val optionalActivities = remember(rooms, pConfig, cooldowns) {
                    expCoordinator.activityDiscoveryManager.getOptionalActivities(
                        rooms = rooms,
                        config = pConfig,
                        cooldownUntilMap = cooldowns
                    ).filter { it.actionType == co.znxdnd.echotalk.data.experience.SocialActivityAction.OPEN_GAME }
                }
                if (optionalActivities.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(optionalActivities.size) { idx ->
                            val prompt = optionalActivities[idx]
                            AssistChip(
                                onClick = { activeGame = prompt.targetId },
                                label = { Text(prompt.title, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }

            // Detailed Catalog Cards
            item(key = "arcade_catalog_header") {
                Text(
                    text = "FEATURED BOARD GAMES",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp,
                    modifier = Modifier.viewportFadeIn(staggerIndex = 0, key = "arcade_catalog_header")
                )
            }

            items(gameCatalog.size, key = { gameCatalog[it].id }) { index ->
                val game = gameCatalog[index]
                Box(modifier = Modifier.viewportFadeIn(staggerIndex = index + 1, key = game.id)) {
                    GameCatalogCard(
                        title = game.title,
                        badge = game.badge,
                        description = game.rules,
                        icon = game.icon,
                        gradientColor = game.accentColor,
                        onPlay = { activeGame = game.id }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // Frosted Glass Peek Info Modal (Opens on onTouchStart, snaps closed on release)
        if (peekingGame != null) {
            Dialog(
                onDismissRequest = { peekingGame = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isAuroraPulse) AuroraPulseInkPrimary.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.65f))
                        .clickable { peekingGame = null },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .clip(RoundedCornerShape(24.dp))
                            .border(1.dp, peekingGame!!.accentColor.copy(alpha = 0.5f), RoundedCornerShape(24.dp)),
                        color = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG, MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)),
                        tonalElevation = if (isAuroraPulse) 0.dp else 8.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(peekingGame!!.accentColor.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = peekingGame!!.icon, fontSize = 36.sp)
                            }
                            Text(
                                text = peekingGame!!.title,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = peekingGame!!.badge,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = peekingGame!!.accentColor,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(peekingGame!!.accentColor.copy(alpha = 0.15f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                            Text(
                                text = "👥 Players: ${peekingGame!!.playerCount}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = peekingGame!!.rules,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Button(
                                onClick = {
                                    val targetId = peekingGame!!.id
                                    peekingGame = null
                                    activeGame = targetId
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = peekingGame!!.accentColor),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "Play Now",
                                    fontWeight = FontWeight.Bold,
                                    color = if (isAuroraPulse) AuroraPulseInkPrimary else Color.Black
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MinimalistGameLogo(
    info: GamePeekInfo,
    onQuickTap: () -> Unit,
    onPeekStart: () -> Unit,
    onPeekEnd: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }

    val scale = remember { Animatable(1.0f) }
    val coroutineScope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .size(76.dp)
            .scale(scale.value)
            .clip(CircleShape)
            .background(info.accentColor.copy(alpha = 0.15f))
            .border(2.dp, info.accentColor.copy(alpha = 0.4f), CircleShape)
            .pointerInput(info.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startTime = System.currentTimeMillis()
                    // Immediate onTouchStart: scale(1.05) with spring physics and open frosted glass info modal
                    coroutineScope.launch {
                        scale.animateTo(
                            1.05f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    }
                    haptic.performArcadePeek(view)
                    onPeekStart()

                    val up = waitForUpOrCancellation()
                    val duration = System.currentTimeMillis() - startTime
                    if (up != null && duration < 200) {
                        // Single quick tap under 200ms opens the full-screen game directly
                        coroutineScope.launch {
                            scale.snapTo(1.0f)
                        }
                        onPeekEnd()
                        haptic.performArcadeSelect(view)
                        onQuickTap()
                    } else {
                        // Instant Release Snap-Back: snaps preview closed with zero delay
                        coroutineScope.launch {
                            scale.snapTo(1.0f)
                        }
                        onPeekEnd()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (info.id == "chess") {
            ChessVectorPiece(pieceCode = "N", pieceSize = 38.dp)
        } else {
            Text(text = info.icon, fontSize = 36.sp)
        }
    }
}

@Composable
fun InGameVoiceAndTauntBar(
    onFireTaunt: (String) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }

    var isMuted by remember { mutableStateOf(false) }
    var showTaunts by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp)),
        color = echoAdaptiveSurfaceColor(AuroraGlassTint.BLUE, MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)),
        tonalElevation = if (ThemeManager.colors.isAuroraPulse) 0.dp else 4.dp,
        border = if (ThemeManager.colors.isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.BLUE) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isMuted) Color.Red else Color(0xFF10B981))
                    )
                    Text(
                        text = if (isMuted) "Match Audio: Muted" else "Live Match Voice Active",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            haptic.performPixelClick(view)
                            isMuted = !isMuted
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Mute",
                            modifier = Modifier.size(18.dp),
                            tint = if (isMuted) Color.Red else Color(0xFF10B981)
                        )
                    }

                    IconButton(
                        onClick = {
                            haptic.performPixelClick(view)
                            showTaunts = !showTaunts
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Celebration,
                            contentDescription = "Taunts",
                            modifier = Modifier.size(18.dp),
                            tint = Color(0xFFFBBF24)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showTaunts) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    val taunts = listOf("🔥", "👑", "😂", "♟️", "💀", "💥", "👏", "⚡")
                    taunts.forEach { emoji ->
                        Text(
                            text = emoji,
                            fontSize = 20.sp,
                            modifier = Modifier
                                .clickable {
                                    haptic.performMessengerEmojiSelect(view, emoji)
                                    onFireTaunt(emoji)
                                }
                                .padding(4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AnimatedTauntEmoji(taunt: FloatingTaunt) {
    val offsetY = remember { Animatable(0f) }
    val alpha = remember { Animatable(1.0f) }

    LaunchedEffect(taunt.id) {
        launch {
            offsetY.animateTo(-160f, animationSpec = tween(durationMillis = 2000, easing = FastOutSlowInEasing))
        }
        launch {
            delay(1200)
            alpha.animateTo(0f, animationSpec = tween(durationMillis = 800))
        }
    }

    Box(
        modifier = Modifier
            .offset { IntOffset(taunt.offsetX.dp.roundToPx(), offsetY.value.dp.roundToPx()) }
            .scale(1.2f)
    ) {
        Text(
            text = taunt.emoji,
            fontSize = 32.sp,
            color = Color.White.copy(alpha = alpha.value)
        )
    }
}

@Composable
fun GameCatalogCard(
    title: String,
    badge: String,
    description: String,
    icon: String,
    gradientColor: Color,
    onPlay: () -> Unit
) {
    val isAuroraCard = ThemeManager.colors.isAuroraPulse
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable { onPlay() },
        shape = RoundedCornerShape(24.dp),
        color = echoAdaptiveSurfaceColor(AuroraGlassTint.VIOLET),
        border = if (isAuroraCard) auroraGlassBorder(1f, AuroraGlassTint.VIOLET) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = if (isAuroraCard) 0.dp else 3.dp
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(gradientColor.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (icon == "♟️") {
                        ChessVectorPiece(pieceCode = "K", pieceSize = 28.dp)
                    } else {
                        Text(text = icon, fontSize = 24.sp)
                    }
                }

                Text(
                    text = badge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = gradientColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(gradientColor.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(text = description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp)

            Button(
                onClick = onPlay,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Play Now", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private data class ChessMatchSnapshot(
    val fen: String,
    val lastMoveFrom: Pair<Int, Int>?,
    val lastMoveTo: Pair<Int, Int>?,
    val capturedWhiteCodes: List<String>,
    val capturedBlackCodes: List<String>,
    val moveHistory: List<String>,
    val whiteTimeMs: Long,
    val blackTimeMs: Long,
    val lastMoveText: String
)

private data class PendingPromotion(
    val fromR: Int,
    val fromC: Int,
    val toR: Int,
    val toC: Int,
    val isWhite: Boolean
)

// -------------------------------------------------------------
// CHESS ENGINE COMPONENT (TOURNAMENT SLATE FULL-GAME ARENA)
// -------------------------------------------------------------
@Composable
fun ChessGameView(
    mode: String,
    opponent: String?,
    repository: EchoTalkRepository = EchoTalkRepository.getInstance()
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }
    val chessHaptics = remember(context) { ChessHaptics.getInstance(context) }
    val soundMgr = remember(context) { ChessSoundManager.getInstance(context) }
    val perfMetrics by remember(context) { PerformanceManager.getInstance(context) }.metrics.collectAsState()
    val isLiteMode = perfMetrics.profile == PerformanceProfile.LITE
    val coroutineScope = rememberCoroutineScope()

    val currentUser by repository.currentUser.collectAsState()
    val allUsers by repository.users.collectAsState()
    val appSettings by repository.settings.collectAsState()
    val pendingOnlineNav by ChessOnlineRepository.getInstance().pendingNavigation.collectAsState()

    var currentMode by remember(mode) { mutableStateOf(mode) }
    LaunchedEffect(pendingOnlineNav) {
        if (pendingOnlineNav != null) {
            currentMode = "online"
        }
    }

    val boardMaterial = ChessBoardMaterial.fromId(appSettings.chessBoardMaterial)
    val pieceSet = ChessPieceSet.fromId(appSettings.chessPieceSet)
    val animSpeed = ChessAnimationSpeed.fromId(appSettings.chessAnimationSpeed)
    val premovesEnabled = appSettings.chessPremoveEnabled
    val breakRemindersEnabled = appSettings.chessBreakRemindersEnabled

    var selectedAiLevel by remember(appSettings.chessAiLevel) {
        mutableStateOf(ChessAiLevel.fromNameOrDepth(appSettings.chessAiLevel, 3))
    }
    var selectedPersonality by remember(appSettings.chessAiPersonality) {
        mutableStateOf(ChessAiPersonality.fromName(appSettings.chessAiPersonality))
    }
    var selectedClockPreset by remember(appSettings.chessClockPresetId) {
        mutableStateOf(ChessTimeControlPreset.fromId(appSettings.chessClockPresetId))
    }
    var useChess960 by remember(appSettings.chess960Enabled) {
        mutableStateOf(appSettings.chess960Enabled)
    }

    // Sync haptics & audio preferences cleanly while keeping sound muted by default
    LaunchedEffect(appSettings.chessHapticsEnabled, appSettings.chessHapticsIntensity) {
        chessHaptics.enabled = appSettings.chessHapticsEnabled
        chessHaptics.intensity = appSettings.chessHapticsIntensity
    }
    var isSoundMuted by remember { mutableStateOf(soundMgr.isMuted()) }
    LaunchedEffect(appSettings.chessSoundsEnabled) {
        soundMgr.setMuted(!appSettings.chessSoundsEnabled)
        isSoundMuted = soundMgr.isMuted()
    }

    val matchId = remember(opponent, currentMode) {
        val cleanOpp = (opponent ?: "ai").lowercase().replace(" ", "_").replace("@", "")
        "chess_match_$cleanOpp"
    }

    val matchedOpponentUser = remember(opponent, allUsers) {
        if (opponent.isNullOrBlank()) null
        else allUsers.find {
            it.name.equals(opponent, ignoreCase = true) ||
                it.handle.equals(opponent, ignoreCase = true) ||
                it.id.equals(opponent, ignoreCase = true)
        }
    }

    val whiteUsername = currentUser.name.ifBlank { "You" }
    val whiteFlag = ChessBoardManager.countryCodeToFlagEmoji(currentUser.countryCode)
    val blackUsername = when {
        currentMode == "puzzle" -> "Daily Tactic"
        currentMode == "ai" && opponent.isNullOrBlank() -> "EchoBot (${selectedAiLevel.label})"
        else -> matchedOpponentUser?.name ?: opponent ?: "Player 2"
    }
    val blackFlag = when {
        currentMode == "puzzle" -> "🧩"
        matchedOpponentUser != null -> ChessBoardManager.countryCodeToFlagEmoji(matchedOpponentUser.countryCode)
        currentMode == "ai" && opponent.isNullOrBlank() -> "🤖"
        else -> "🌐"
    }

    val initialClockMs = if (selectedClockPreset == ChessTimeControlPreset.NO_CLOCK) 0L else selectedClockPreset.baseSeconds * 1000L

    var initialMatchFen by remember { mutableStateOf(ChessBoardManager.STARTING_FEN) }
    var currentFen by remember { mutableStateOf(ChessBoardManager.STARTING_FEN) }
    var boardState by remember { mutableStateOf(ChessBoardManager.parseFen(ChessBoardManager.STARTING_FEN)) }
    var board by remember { mutableStateOf(boardState.board) }
    var selectedSquare by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var lastMoveFrom by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var lastMoveTo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var turn by remember { mutableStateOf("White") }
    var capturedWhiteCodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var capturedBlackCodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var moveHistory by remember { mutableStateOf<List<String>>(emptyList()) }
    var playedMoves by remember { mutableStateOf<List<ChessMove>>(emptyList()) }
    var fenHistory by remember { mutableStateOf(listOf(ChessBoardManager.STARTING_FEN)) }
    var inspectedPlyIndex by remember { mutableStateOf<Int?>(null) }
    var showFullMoveLog by remember { mutableStateOf(false) }
    var showMatchOptionsDialog by remember { mutableStateOf(false) }
    var showAnalyticsDialog by remember { mutableStateOf(false) }
    var lastAccuracySummary by remember { mutableStateOf<ChessGameAccuracySummary?>(null) }
    var undoStack by remember { mutableStateOf<List<ChessMatchSnapshot>>(emptyList()) }
    var winner by remember { mutableStateOf<String?>(null) }
    var lastMoveText by remember { mutableStateOf("White to move") }
    var lastSyncedTimestamp by remember { mutableLongStateOf(0L) }
    var aiDifficulty by remember { mutableStateOf(ChessAiDifficulty.TACTICAL) }
    var isAiCalculating by remember { mutableStateOf(false) }
    var isBoardFlipped by remember { mutableStateOf(false) }
    var pendingPromotion by remember { mutableStateOf<PendingPromotion?>(null) }
    var hintMove by remember { mutableStateOf<Pair<Pair<Int, Int>, Pair<Int, Int>>?>(null) }
    var premoveFrom by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var premoveTo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var whiteTimeMs by remember { mutableLongStateOf(initialClockMs) }
    var blackTimeMs by remember { mutableLongStateOf(initialClockMs) }
    var whiteLowTimeWarned by remember { mutableStateOf(false) }
    var blackLowTimeWarned by remember { mutableStateOf(false) }
    var matchGeneration by remember { mutableIntStateOf(0) }
    var completedResultRecordedForGen by remember { mutableIntStateOf(-1) }

    // Daily Puzzle state
    val puzzleList = ChessPuzzles.all
    var puzzleIndex by remember {
        val dailyId = ChessPuzzles.dailyPuzzle().id
        mutableIntStateOf(puzzleList.indexOfFirst { it.id == dailyId }.coerceAtLeast(0))
    }
    var puzzleStepIndex by remember { mutableIntStateOf(0) }
    var puzzleSolved by remember { mutableStateOf(false) }
    var puzzleStatusMsg by remember { mutableStateOf<String?>(null) }

    // Gentle 45-minute break reminder (only shown when explicitly enabled in Chess Settings)
    val sessionStartMs = remember { System.currentTimeMillis() }
    var showBreakReminder by remember { mutableStateOf(false) }
    LaunchedEffect(breakRemindersEnabled) {
        if (!breakRemindersEnabled) {
            showBreakReminder = false
            return@LaunchedEffect
        }
        val elapsed = System.currentTimeMillis() - sessionStartMs
        val remaining = (45 * 60_000L - elapsed).coerceAtLeast(0L)
        if (remaining > 0L) delay(remaining)
        if (breakRemindersEnabled) showBreakReminder = true
    }

    fun loadPuzzle(index: Int) {
        val p = puzzleList[index.coerceIn(0, puzzleList.lastIndex)]
        val parsed = ChessBoardManager.parseFen(p.fen)
        matchGeneration += 1
        initialMatchFen = p.fen
        currentFen = parsed.fen
        boardState = parsed
        board = parsed.board
        selectedSquare = null
        lastMoveFrom = null
        lastMoveTo = null
        premoveFrom = null
        premoveTo = null
        hintMove = null
        pendingPromotion = null
        capturedWhiteCodes = emptyList()
        capturedBlackCodes = emptyList()
        moveHistory = emptyList()
        playedMoves = emptyList()
        fenHistory = listOf(parsed.fen)
        inspectedPlyIndex = null
        undoStack = emptyList()
        winner = null
        puzzleStepIndex = 0
        puzzleSolved = false
        puzzleStatusMsg = "${p.theme} • ${if (p.sideToMoveWhite) "White" else "Black"} to play"
        turn = if (p.sideToMoveWhite) "White" else "Black"
        isBoardFlipped = !p.sideToMoveWhite
        lastMoveText = puzzleStatusMsg!!
    }

    // Live Match Clock Tick (starts once opening move is played; skipped in puzzle/no_clock mode)
    LaunchedEffect(currentMode, turn, winner, pendingPromotion, moveHistory.size, selectedClockPreset) {
        if (currentMode != "puzzle" &&
            selectedClockPreset != ChessTimeControlPreset.NO_CLOCK &&
            winner == null &&
            pendingPromotion == null &&
            moveHistory.isNotEmpty()
        ) {
            while (winner == null && pendingPromotion == null) {
                delay(1000L)
                if (turn == "White") {
                    whiteTimeMs = (whiteTimeMs - 1000L).coerceAtLeast(0L)
                    if (whiteTimeMs in 1L..29_999L && !whiteLowTimeWarned) {
                        whiteLowTimeWarned = true
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOW_TIME)
                        chessHaptics.play(ChessHaptics.Event.LOW_TIME, liteMode = isLiteMode)
                    }
                    if (whiteTimeMs == 0L) {
                        winner = "Black (Time)"
                        lastMoveText = "Time expired • Black wins"
                        haptic.performArcadeLoss(view)
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOSS)
                        chessHaptics.play(ChessHaptics.Event.LOSS, liteMode = isLiteMode)
                    }
                } else {
                    blackTimeMs = (blackTimeMs - 1000L).coerceAtLeast(0L)
                    if (blackTimeMs in 1L..29_999L && !blackLowTimeWarned) {
                        blackLowTimeWarned = true
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOW_TIME)
                        chessHaptics.play(ChessHaptics.Event.LOW_TIME, liteMode = isLiteMode)
                    }
                    if (blackTimeMs == 0L) {
                        winner = "White (Time)"
                        lastMoveText = "Time expired • White wins"
                        haptic.performArcadeWin(view)
                        soundMgr.playEventSound(ChessSoundManager.SoundEvent.WIN)
                        chessHaptics.play(ChessHaptics.Event.WIN, liteMode = isLiteMode)
                    }
                }
            }
        }
    }

    // Compute post-game accuracy & local AI Elo progression once per finished match
    LaunchedEffect(winner, matchGeneration) {
        val matchWinner = winner ?: return@LaunchedEffect
        if (currentMode == "puzzle" || currentMode == "online") return@LaunchedEffect
        if (completedResultRecordedForGen == matchGeneration) return@LaunchedEffect
        completedResultRecordedForGen = matchGeneration

        val movesSnapshot = playedMoves.toList()
        val initFen = initialMatchFen
        if (movesSnapshot.isNotEmpty()) {
            val summary = withContext(Dispatchers.Default) {
                ChessAccuracyAnalyzer.analyze(initFen, movesSnapshot)
            }
            lastAccuracySummary = summary
        }
        if (currentMode == "ai") {
            val won: Boolean? = when {
                matchWinner.startsWith("White", ignoreCase = true) -> true
                matchWinner.startsWith("Black", ignoreCase = true) -> false
                else -> null
            }
            val score = when (won) {
                true -> 1.0
                false -> 0.0
                null -> 0.5
            }
            val history = appSettings.getChessRatingHistoryList()
            val curRating = history.lastOrNull() ?: EloRating.START
            val nextRating = EloRating.newRating(
                current = curRating,
                opponent = selectedAiLevel.ratingEstimate,
                score = score,
                games = (history.size - 1).coerceAtLeast(0)
            )
            repository.recordLocalChessResult(nextRating, won)
        }
    }

    // Observe real-time multiplayer moves via Supabase arcade_sessions for non-online DM quick games
    LaunchedEffect(matchId, currentMode) {
        if (currentMode == "online" || currentMode == "puzzle") return@LaunchedEffect
        if (!SupabaseConfig.isNetworkEnabled || repository.isPreSignInPreviewSession.value) return@LaunchedEffect
        try {
            SupabaseSocialRepository.getInstance().observeArcadeSessionRealtime(matchId).collect { remoteState ->
                if (remoteState != null && remoteState.updatedAt > lastSyncedTimestamp &&
                    (remoteState.chessBoard.size == 64 || remoteState.currentFen.isNotBlank())
                ) {
                    val resolvedFen = remoteState.currentFen.takeIf { it.isNotBlank() }
                        ?: ChessBoardManager.toFen(
                            ChessEngine.listToBoard(remoteState.chessBoard),
                            if (remoteState.currentTurn == "White") "w" else "b"
                        )
                    val parsed = ChessBoardManager.parseFen(resolvedFen)
                    currentFen = resolvedFen
                    boardState = parsed
                    board = parsed.board
                    turn = remoteState.currentTurn
                    capturedWhiteCodes = remoteState.capturedWhite
                    capturedBlackCodes = remoteState.capturedBlack
                    if (remoteState.moveHistory.isNotEmpty() || remoteState.lastMoveDescription == "Match reset") {
                        moveHistory = remoteState.moveHistory
                        if (remoteState.moveHistory.isEmpty()) {
                            fenHistory = listOf(ChessBoardManager.STARTING_FEN)
                        } else if (fenHistory.size <= remoteState.moveHistory.size) {
                            fenHistory = fenHistory + resolvedFen
                        }
                        inspectedPlyIndex = null
                    }
                    whiteTimeMs = remoteState.whiteTimeMs.coerceAtLeast(0L)
                    blackTimeMs = remoteState.blackTimeMs.coerceAtLeast(0L)
                    winner = remoteState.winner
                    lastMoveText = remoteState.lastMoveDescription.ifBlank { "Move synced" }
                    lastMoveFrom = if (remoteState.lastMoveFromRow != null && remoteState.lastMoveFromCol != null) {
                        Pair(remoteState.lastMoveFromRow, remoteState.lastMoveFromCol)
                    } else null
                    lastMoveTo = if (remoteState.lastMoveToRow != null && remoteState.lastMoveToCol != null) {
                        Pair(remoteState.lastMoveToRow, remoteState.lastMoveToCol)
                    } else null
                    lastSyncedTimestamp = remoteState.updatedAt
                }
            }
        } catch (_: Exception) {
            // Local match mode continues gracefully
        }
    }

    fun syncStateToSupabase(
        updatedBoard: Array<Array<String>>,
        nextTurn: String,
        moveDesc: String,
        matchWinner: String?,
        capW: List<String>,
        capB: List<String>,
        fromRow: Int? = null,
        fromCol: Int? = null,
        toRow: Int? = null,
        toCol: Int? = null
    ) {
        if (currentMode == "puzzle") return
        val now = System.currentTimeMillis()
        lastSyncedTimestamp = now
        if (!SupabaseConfig.isNetworkEnabled || repository.isPreSignInPreviewSession.value) return
        val state = ArcadeGameState(
            gameId = matchId,
            gameType = "chess",
            challenger = whiteUsername,
            opponent = blackUsername,
            currentTurn = nextTurn,
            chessBoard = ChessEngine.boardToList(updatedBoard),
            capturedWhite = capW,
            capturedBlack = capB,
            lastMoveDescription = moveDesc,
            winner = matchWinner,
            updatedAt = now,
            lastMoveFromRow = fromRow,
            lastMoveFromCol = fromCol,
            lastMoveToRow = toRow,
            lastMoveToCol = toCol,
            currentFen = currentFen,
            moveHistory = moveHistory,
            whiteTimeMs = whiteTimeMs,
            blackTimeMs = blackTimeMs
        )
        coroutineScope.launch {
            runCatching {
                SupabaseSocialRepository.getInstance().upsertArcadeSession(
                    gameState = state,
                    challengerId = currentUser.id,
                    opponentId = matchedOpponentUser?.id
                )
            }
        }
    }

    fun reset(presetOverride: ChessTimeControlPreset = selectedClockPreset, chess960Override: Boolean = useChess960) {
        if (currentMode == "puzzle") {
            loadPuzzle(puzzleIndex)
            return
        }
        val startFen = if (chess960Override) ChessBoardManager.generateChess960Fen() else ChessBoardManager.STARTING_FEN
        val clockMs = if (presetOverride == ChessTimeControlPreset.NO_CLOCK) 0L else presetOverride.baseSeconds * 1000L
        matchGeneration += 1
        initialMatchFen = startFen
        currentFen = startFen
        boardState = ChessBoardManager.parseFen(startFen)
        board = boardState.board
        selectedSquare = null
        lastMoveFrom = null
        lastMoveTo = null
        premoveFrom = null
        premoveTo = null
        turn = "White"
        capturedWhiteCodes = emptyList()
        capturedBlackCodes = emptyList()
        moveHistory = emptyList()
        playedMoves = emptyList()
        fenHistory = listOf(startFen)
        inspectedPlyIndex = null
        undoStack = emptyList()
        winner = null
        pendingPromotion = null
        hintMove = null
        whiteTimeMs = clockMs
        blackTimeMs = clockMs
        whiteLowTimeWarned = false
        blackLowTimeWarned = false
        isAiCalculating = false
        lastMoveText = "White to move"
        haptic.performPixelClick(view)
        syncStateToSupabase(board, "White", "Match reset", null, emptyList(), emptyList())
    }

    fun undoLastTurn() {
        if (undoStack.isEmpty() || isAiCalculating) return
        val stepsToPop = if (currentMode == "ai" && turn == "White" && undoStack.size >= 2) 2 else 1
        val targetIndex = (undoStack.size - stepsToPop).coerceAtLeast(0)
        val snap = undoStack[targetIndex]
        matchGeneration += 1
        undoStack = undoStack.take(targetIndex)
        currentFen = snap.fen
        boardState = ChessBoardManager.parseFen(snap.fen)
        board = boardState.board
        lastMoveFrom = snap.lastMoveFrom
        lastMoveTo = snap.lastMoveTo
        capturedWhiteCodes = snap.capturedWhiteCodes
        capturedBlackCodes = snap.capturedBlackCodes
        moveHistory = snap.moveHistory
        playedMoves = playedMoves.take(snap.moveHistory.size)
        fenHistory = fenHistory.take((snap.moveHistory.size + 1).coerceAtLeast(1))
        inspectedPlyIndex = null
        premoveFrom = null
        premoveTo = null
        whiteTimeMs = snap.whiteTimeMs
        blackTimeMs = snap.blackTimeMs
        lastMoveText = snap.lastMoveText
        turn = if (boardState.activeColor == "w") "White" else "Black"
        winner = null
        selectedSquare = null
        hintMove = null
        pendingPromotion = null
        haptic.performPixelClick(view)
    }

    fun playFeedbackForMove(
        preState: ChessBoardState,
        fromR: Int,
        fromC: Int,
        toR: Int,
        toC: Int,
        promoPiece: String,
        moveResult: ChessMoveResult,
        isOpponent: Boolean
    ) {
        val isCastle = ChessRulesEngine.fromBoardArray(preState.board, preState.activeColor).let { pos ->
            ChessRulesEngine.findLegalMove(pos, fromR, fromC, toR, toC, PieceType.fromLetter(promoPiece))?.isCastling == true
        }
        val isPromo = ChessBoardManager.needsPawnPromotion(preState, fromR, fromC, toR, toC)
        when {
            moveResult.isCheckmate || moveResult.isCheck -> {
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.CHECK)
                chessHaptics.play(ChessHaptics.Event.CHECK, liteMode = isLiteMode)
            }
            isCastle -> {
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.CASTLE)
                chessHaptics.play(ChessHaptics.Event.CASTLE, liteMode = isLiteMode)
            }
            isPromo -> {
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.PROMOTE)
                chessHaptics.play(ChessHaptics.Event.PROMOTE, liteMode = isLiteMode)
            }
            moveResult.capturedPiece != null -> {
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.CAPTURE)
                chessHaptics.play(ChessHaptics.Event.CAPTURE, liteMode = isLiteMode)
            }
            isOpponent -> {
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.OPPONENT_MOVE)
                chessHaptics.play(ChessHaptics.Event.OPPONENT_MOVE, liteMode = isLiteMode)
            }
            else -> {
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.MOVE)
                chessHaptics.play(ChessHaptics.Event.MOVE, liteMode = isLiteMode)
            }
        }
    }

    fun executeMoveWithPromotion(fromR: Int, fromC: Int, toR: Int, toC: Int, promoPiece: String = "Q") {
        val preState = boardState
        val moveResult = ChessBoardManager.executeMove(preState, fromR, fromC, toR, toC, promoPiece)
        if (moveResult == null) {
            selectedSquare = null
            haptic.performArcadeInvalid(view)
            soundMgr.playEventSound(ChessSoundManager.SoundEvent.ILLEGAL)
            chessHaptics.play(ChessHaptics.Event.ILLEGAL, liteMode = isLiteMode)
            return
        }

        // Daily Puzzle validation
        if (currentMode == "puzzle") {
            val puzzle = puzzleList[puzzleIndex]
            val expectedUci = puzzle.solutionUci.getOrNull(puzzleStepIndex)
            val playedUci = moveResult.uci.lowercase()
            val matches = expectedUci != null && (playedUci == expectedUci.lowercase() || playedUci.take(4) == expectedUci.lowercase().take(4) && expectedUci.length == 4)
            if (!matches) {
                selectedSquare = null
                hintMove = null
                puzzleStatusMsg = "Not quite — try another move!"
                lastMoveText = puzzleStatusMsg!!
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.ILLEGAL)
                chessHaptics.play(ChessHaptics.Event.ILLEGAL, liteMode = isLiteMode)
                return
            }

            playFeedbackForMove(preState, fromR, fromC, toR, toC, promoPiece, moveResult, isOpponent = false)
            selectedSquare = null
            hintMove = null
            lastMoveFrom = Pair(fromR, fromC)
            lastMoveTo = Pair(toR, toC)
            boardState = moveResult.newState
            currentFen = moveResult.newState.fen
            board = moveResult.newState.board
            moveHistory = moveHistory + moveResult.moveNotation
            fenHistory = fenHistory + moveResult.newState.fen
            turn = if (moveResult.newState.activeColor == "w") "White" else "Black"
            val nextIdx = puzzleStepIndex + 1
            puzzleStepIndex = nextIdx

            if (nextIdx >= puzzle.solutionUci.size) {
                puzzleSolved = true
                winner = if (puzzle.sideToMoveWhite) "White" else "Black"
                puzzleStatusMsg = "Puzzle Solved!"
                lastMoveText = "Puzzle Solved!"
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.WIN)
                chessHaptics.play(ChessHaptics.Event.WIN, liteMode = isLiteMode)
            } else {
                puzzleStatusMsg = "Good move! Find the follow-up."
                lastMoveText = puzzleStatusMsg!!
                val replyUci = puzzle.solutionUci[nextIdx]
                coroutineScope.launch {
                    delay(280L)
                    if (currentMode != "puzzle" || puzzleStepIndex != nextIdx) return@launch
                    val rf = ChessSquare.fromAlgebraic(replyUci.substring(0, 2))
                    val rt = ChessSquare.fromAlgebraic(replyUci.substring(2, 4))
                    val rp = if (replyUci.length >= 5) replyUci[4].uppercase() else "Q"
                    if (rf != null && rt != null) {
                        val replyRes = ChessBoardManager.executeMove(boardState, rf.row, rf.col, rt.row, rt.col, rp)
                        if (replyRes != null) {
                            playFeedbackForMove(boardState, rf.row, rf.col, rt.row, rt.col, rp, replyRes, isOpponent = true)
                            lastMoveFrom = Pair(rf.row, rf.col)
                            lastMoveTo = Pair(rt.row, rt.col)
                            boardState = replyRes.newState
                            currentFen = replyRes.newState.fen
                            board = replyRes.newState.board
                            moveHistory = moveHistory + replyRes.moveNotation
                            fenHistory = fenHistory + replyRes.newState.fen
                            turn = if (replyRes.newState.activeColor == "w") "White" else "Black"
                            puzzleStepIndex = nextIdx + 1
                            puzzleStatusMsg = "Your turn — complete the tactic!"
                            lastMoveText = puzzleStatusMsg!!
                        }
                    }
                }
            }
            return
        }

        val snapshotBefore = ChessMatchSnapshot(
            fen = currentFen,
            lastMoveFrom = lastMoveFrom,
            lastMoveTo = lastMoveTo,
            capturedWhiteCodes = capturedWhiteCodes,
            capturedBlackCodes = capturedBlackCodes,
            moveHistory = moveHistory,
            whiteTimeMs = whiteTimeMs,
            blackTimeMs = blackTimeMs,
            lastMoveText = lastMoveText
        )

        undoStack = undoStack + snapshotBefore
        hintMove = null
        lastMoveFrom = Pair(fromR, fromC)
        lastMoveTo = Pair(toR, toC)
        boardState = moveResult.newState
        currentFen = moveResult.newState.fen
        board = moveResult.newState.board
        moveHistory = moveHistory + moveResult.moveNotation
        playedMoves = playedMoves + ChessMove(
            fromR, fromC, toR, toC,
            promotion = PieceType.fromLetter(promoPiece).takeIf { ChessBoardManager.needsPawnPromotion(preState, fromR, fromC, toR, toC) }
        )
        fenHistory = (fenHistory.take(moveHistory.size) + moveResult.newState.fen)
        inspectedPlyIndex = null

        // Apply Fisher/Fischer increment to the player who just completed the move
        if (selectedClockPreset != ChessTimeControlPreset.NO_CLOCK && selectedClockPreset.incrementSeconds > 0 && winner == null) {
            val incMs = selectedClockPreset.incrementSeconds * 1000L
            if (preState.activeColor == "w") {
                whiteTimeMs += incMs
            } else {
                blackTimeMs += incMs
            }
        }

        val capturedPiece = moveResult.capturedPiece
        var newCapWhite = capturedWhiteCodes
        var newCapBlack = capturedBlackCodes

        if (capturedPiece != null) {
            if (capturedPiece.first().isUpperCase()) {
                newCapWhite = newCapWhite + capturedPiece
            } else {
                newCapBlack = newCapBlack + capturedPiece
            }
        }

        if (moveResult.isCheckmate) {
            winner = if (moveResult.newState.activeColor == "w") "Black" else "White"
        } else if (moveResult.isDraw) {
            winner = "Draw"
        }

        capturedWhiteCodes = newCapWhite
        capturedBlackCodes = newCapBlack
        selectedSquare = null
        val nextTurn = if (moveResult.newState.activeColor == "w") "White" else "Black"
        turn = nextTurn
        lastMoveText = "${moveResult.moveNotation} • $nextTurn to move"

        haptic.performArcadeMove(view, isCapture = (capturedPiece != null))
        playFeedbackForMove(preState, fromR, fromC, toR, toC, promoPiece, moveResult, isOpponent = false)

        if (winner == "White") {
            haptic.performArcadeWin(view)
            soundMgr.playEventSound(ChessSoundManager.SoundEvent.WIN)
            chessHaptics.play(ChessHaptics.Event.WIN, liteMode = isLiteMode)
            co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance(context)
                .onAppEvent(co.znxdnd.echotalk.companion.model.CompanionAppEvent.GameWon)
        } else if (winner == "Black") {
            haptic.performArcadeLoss(view)
            soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOSS)
            chessHaptics.play(ChessHaptics.Event.LOSS, liteMode = isLiteMode)
        } else if (winner == "Draw") {
            haptic.performArcadeLoss(view)
            soundMgr.playEventSound(ChessSoundManager.SoundEvent.DRAW)
            chessHaptics.play(ChessHaptics.Event.DRAW, liteMode = isLiteMode)
        }

        syncStateToSupabase(board, nextTurn, moveResult.moveNotation, winner, newCapWhite, newCapBlack, fromR, fromC, toR, toC)
    }

    // Lifecycle-aware EchoBot AI search: automatically cancels on reset / undo / switch / dispose
    LaunchedEffect(currentMode, turn, winner, currentFen, matchGeneration, selectedAiLevel, selectedPersonality) {
        if (currentMode != "ai" || turn != "Black" || winner != null) {
            isAiCalculating = false
            return@LaunchedEffect
        }
        isAiCalculating = true
        try {
            delay(140L)
            val preState = boardState
            val searchResult = ChessBoardManager.findBestMoveAsync(
                state = preState,
                depth = selectedAiLevel.maxDepth,
                timeBudgetMs = selectedAiLevel.defaultTimeBudgetMs,
                level = selectedAiLevel,
                personality = selectedPersonality
            )
            val chosen = searchResult.bestMove ?: return@LaunchedEffect
            val aiSnap = ChessMatchSnapshot(
                fen = currentFen,
                lastMoveFrom = lastMoveFrom,
                lastMoveTo = lastMoveTo,
                capturedWhiteCodes = capturedWhiteCodes,
                capturedBlackCodes = capturedBlackCodes,
                moveHistory = moveHistory,
                whiteTimeMs = whiteTimeMs,
                blackTimeMs = blackTimeMs,
                lastMoveText = lastMoveText
            )
            val promoCode = if (ChessBoardManager.needsPawnPromotion(preState, chosen.first.first, chosen.first.second, chosen.second.first, chosen.second.second)) "Q" else "Q"
            val aiResult = ChessBoardManager.executeMove(
                preState,
                chosen.first.first,
                chosen.first.second,
                chosen.second.first,
                chosen.second.second,
                promoCode
            ) ?: return@LaunchedEffect

            undoStack = undoStack + aiSnap
            lastMoveFrom = Pair(chosen.first.first, chosen.first.second)
            lastMoveTo = Pair(chosen.second.first, chosen.second.second)
            boardState = aiResult.newState
            currentFen = aiResult.newState.fen
            board = aiResult.newState.board
            moveHistory = moveHistory + aiResult.moveNotation
            playedMoves = playedMoves + ChessMove(chosen.first.first, chosen.first.second, chosen.second.first, chosen.second.second)
            fenHistory = (fenHistory.take(moveHistory.size) + aiResult.newState.fen)
            inspectedPlyIndex = null

            if (selectedClockPreset != ChessTimeControlPreset.NO_CLOCK && selectedClockPreset.incrementSeconds > 0) {
                blackTimeMs += selectedClockPreset.incrementSeconds * 1000L
            }
            if (aiResult.capturedPiece != null) {
                capturedWhiteCodes = capturedWhiteCodes + aiResult.capturedPiece
            }
            if (aiResult.isCheckmate) {
                winner = "Black"
                haptic.performArcadeLoss(view)
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.LOSS)
                chessHaptics.play(ChessHaptics.Event.LOSS, liteMode = isLiteMode)
            } else if (aiResult.isDraw) {
                winner = "Draw"
                haptic.performArcadeLoss(view)
                soundMgr.playEventSound(ChessSoundManager.SoundEvent.DRAW)
                chessHaptics.play(ChessHaptics.Event.DRAW, liteMode = isLiteMode)
            } else {
                haptic.performArcadeMove(view, isCapture = (aiResult.capturedPiece != null))
                playFeedbackForMove(preState, chosen.first.first, chosen.first.second, chosen.second.first, chosen.second.second, promoCode, aiResult, isOpponent = true)
            }
            turn = "White"
            lastMoveText = "${aiResult.moveNotation} • White to move"
            syncStateToSupabase(
                board, "White", aiResult.moveNotation, winner,
                capturedWhiteCodes, capturedBlackCodes,
                chosen.first.first, chosen.first.second, chosen.second.first, chosen.second.second
            )
        } finally {
            isAiCalculating = false
        }
    }

    // Execute queued White premove automatically when AI finishes
    LaunchedEffect(currentMode, turn, winner, premoveFrom, premoveTo, currentFen) {
        val pf = premoveFrom
        val pt = premoveTo
        if (currentMode == "ai" && turn == "White" && winner == null && pf != null && pt != null) {
            premoveFrom = null
            premoveTo = null
            if (ChessBoardManager.isValidMove(boardState, pf.first, pf.second, pt.first, pt.second)) {
                if (ChessBoardManager.needsPawnPromotion(boardState, pf.first, pf.second, pt.first, pt.second)) {
                    pendingPromotion = PendingPromotion(pf.first, pf.second, pt.first, pt.second, true)
                } else {
                    executeMoveWithPromotion(pf.first, pf.second, pt.first, pt.second)
                }
            }
        }
    }

    val (whiteMat, blackMat) = remember(currentFen) {
        ChessBoardManager.computeMaterialScore(board)
    }
    val whiteAdv = (whiteMat - blackMat).coerceAtLeast(0)
    val blackAdv = (blackMat - whiteMat).coerceAtLeast(0)

    Column(modifier = Modifier.fillMaxSize()) {
        // Slim 24dp Mode Switcher Strip (keeps 8x8 board + both HUD clocks visible above fold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                "ai" to "Play AI",
                "pass_and_play" to "Pass & Play",
                "puzzle" to "Puzzle",
                "online" to "Online"
            ).forEach { (mKey, label) ->
                val active = currentMode == mKey || (mKey == "pass_and_play" && currentMode == "local")
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (currentMode != mKey) {
                                currentMode = mKey
                                if (mKey == "puzzle") loadPuzzle(puzzleIndex)
                                else if (mKey == "ai" || mKey == "pass_and_play") {
                                    isBoardFlipped = false
                                    reset()
                                }
                            }
                        }
                        .testTag("chess_mode_tab_$mKey"),
                    shape = RoundedCornerShape(8.dp),
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (currentMode == "online") {
            ChessOnlineArenaView(
                repository = repository,
                boardMaterial = boardMaterial,
                pieceSet = pieceSet,
                animationSpeed = animSpeed,
                premovesEnabled = premovesEnabled,
                liteMode = isLiteMode,
                onFallbackToAi = {
                    currentMode = "ai"
                    reset()
                },
                onFallbackToPuzzle = {
                    currentMode = "puzzle"
                    loadPuzzle(puzzleIndex)
                }
            )
            return
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val showTimingClock = currentMode != "puzzle" && selectedClockPreset != ChessTimeControlPreset.NO_CLOCK

            // Top Player HUD (Opponent by default, swaps when board is flipped)
            if (!isBoardFlipped) {
                ChessPlayerHudBar(
                    username = blackUsername,
                    countryFlag = blackFlag,
                    isWhiteSide = false,
                    isActiveTurn = turn == "Black" && winner == null,
                    remainingTimeMs = blackTimeMs,
                    capturedPieceCodes = capturedWhiteCodes,
                    materialAdvantage = blackAdv,
                    badgeLabel = if (currentMode == "ai") "AI" else null,
                    testTagPrefix = "chess_black_player",
                    rating = if (currentMode == "ai") selectedAiLevel.ratingEstimate else null,
                    pieceSet = pieceSet,
                    liteMode = isLiteMode,
                    showClock = showTimingClock
                )
            } else {
                ChessPlayerHudBar(
                    username = whiteUsername,
                    countryFlag = whiteFlag,
                    isWhiteSide = true,
                    isActiveTurn = turn == "White" && winner == null,
                    remainingTimeMs = whiteTimeMs,
                    capturedPieceCodes = capturedBlackCodes,
                    materialAdvantage = whiteAdv,
                    testTagPrefix = "chess_white_player",
                    rating = if (currentMode == "ai") (appSettings.getChessRatingHistoryList().lastOrNull() ?: 1200) else null,
                    pieceSet = pieceSet,
                    liteMode = isLiteMode,
                    showClock = showTimingClock
                )
            }

            val displayedBoardState = remember(boardState, fenHistory, inspectedPlyIndex) {
                val ply = inspectedPlyIndex
                val historicFen = if (ply != null) fenHistory.getOrNull(ply + 1) else null
                if (historicFen != null) ChessBoardManager.parseFen(historicFen) else boardState
            }

            // Full-Width Responsive Tournament Slate 8x8 Board
            TournamentChessBoard(
                boardState = displayedBoardState,
                selectedSquare = if (inspectedPlyIndex != null) null else selectedSquare,
                lastMoveFrom = if (inspectedPlyIndex != null) null else lastMoveFrom,
                lastMoveTo = if (inspectedPlyIndex != null) null else lastMoveTo,
                hintMove = if (inspectedPlyIndex != null) null else hintMove,
                isFlipped = isBoardFlipped,
                material = boardMaterial,
                pieceSet = pieceSet,
                animationSpeed = animSpeed,
                liteMode = isLiteMode,
                premoveFrom = premoveFrom,
                premoveTo = premoveTo,
                onDragMove = { fr, fc, tr, tc ->
                    if (inspectedPlyIndex != null || winner != null || pendingPromotion != null) return@TournamentChessBoard
                    if (isAiCalculating) {
                        if (premovesEnabled && currentMode == "ai") {
                            val p = board[fr][fc]
                            if (p.isNotEmpty() && p.first().isUpperCase()) {
                                premoveFrom = fr to fc
                                premoveTo = tr to tc
                            }
                        }
                        return@TournamentChessBoard
                    }
                    if (ChessBoardManager.needsPawnPromotion(boardState, fr, fc, tr, tc)) {
                        pendingPromotion = PendingPromotion(fr, fc, tr, tc, boardState.activeColor == "w")
                    } else {
                        executeMoveWithPromotion(fr, fc, tr, tc)
                    }
                },
                onSquareClick = { r, c ->
                    if (inspectedPlyIndex != null) {
                        inspectedPlyIndex = null
                        return@TournamentChessBoard
                    }
                    if (winner != null || pendingPromotion != null) return@TournamentChessBoard
                    val piece = board[r][c]

                    if (isAiCalculating) {
                        if (!premovesEnabled || currentMode != "ai") return@TournamentChessBoard
                        if (selectedSquare == null) {
                            if (piece.isNotEmpty() && piece.first().isUpperCase()) {
                                selectedSquare = r to c
                                premoveFrom = null
                                premoveTo = null
                            }
                        } else {
                            val sr = selectedSquare!!
                            if (sr == (r to c)) selectedSquare = null
                            else {
                                premoveFrom = sr
                                premoveTo = r to c
                                selectedSquare = null
                            }
                        }
                        return@TournamentChessBoard
                    }

                    if (selectedSquare == null) {
                        if (piece.isNotEmpty()) {
                            val isWhitePiece = piece.first().isUpperCase()
                            if ((turn == "White" && isWhitePiece) || (turn == "Black" && !isWhitePiece)) {
                                selectedSquare = Pair(r, c)
                                haptic.performArcadeSelect(view)
                                soundMgr.playEventSound(ChessSoundManager.SoundEvent.SELECT)
                                chessHaptics.play(ChessHaptics.Event.SELECT, liteMode = isLiteMode)
                            }
                        }
                    } else {
                        val (sr, sc) = selectedSquare!!
                        if (sr == r && sc == c) {
                            selectedSquare = null
                        } else if (piece.isNotEmpty() &&
                            ((turn == "White" && piece.first().isUpperCase()) ||
                                (turn == "Black" && !piece.first().isUpperCase()))
                        ) {
                            selectedSquare = Pair(r, c)
                            haptic.performArcadeSelect(view)
                            soundMgr.playEventSound(ChessSoundManager.SoundEvent.SELECT)
                            chessHaptics.play(ChessHaptics.Event.SELECT, liteMode = isLiteMode)
                        } else if (ChessBoardManager.needsPawnPromotion(boardState, sr, sc, r, c)) {
                            pendingPromotion = PendingPromotion(
                                fromR = sr,
                                fromC = sc,
                                toR = r,
                                toC = c,
                                isWhite = boardState.activeColor == "w"
                            )
                        } else {
                            executeMoveWithPromotion(sr, sc, r, c)
                        }
                    }
                }
            )

            // Bottom Player HUD (You by default, swaps when board is flipped)
            if (!isBoardFlipped) {
                ChessPlayerHudBar(
                    username = whiteUsername,
                    countryFlag = whiteFlag,
                    isWhiteSide = true,
                    isActiveTurn = turn == "White" && winner == null,
                    remainingTimeMs = whiteTimeMs,
                    capturedPieceCodes = capturedBlackCodes,
                    materialAdvantage = whiteAdv,
                    testTagPrefix = "chess_white_player",
                    rating = if (currentMode == "ai") (appSettings.getChessRatingHistoryList().lastOrNull() ?: 1200) else null,
                    pieceSet = pieceSet,
                    liteMode = isLiteMode,
                    showClock = showTimingClock
                )
            } else {
                ChessPlayerHudBar(
                    username = blackUsername,
                    countryFlag = blackFlag,
                    isWhiteSide = false,
                    isActiveTurn = turn == "Black" && winner == null,
                    remainingTimeMs = blackTimeMs,
                    capturedPieceCodes = capturedWhiteCodes,
                    materialAdvantage = blackAdv,
                    badgeLabel = if (currentMode == "ai") "AI" else null,
                    testTagPrefix = "chess_black_player",
                    rating = if (currentMode == "ai") selectedAiLevel.ratingEstimate else null,
                    pieceSet = pieceSet,
                    liteMode = isLiteMode,
                    showClock = showTimingClock
                )
            }

            if (currentMode == "puzzle") {
                ChessDailyPuzzleBannerCard(
                    puzzle = puzzleList[puzzleIndex],
                    solved = puzzleSolved,
                    statusMessage = puzzleStatusMsg,
                    onStartPuzzle = { loadPuzzle(puzzleIndex) },
                    onNextPuzzle = {
                        puzzleIndex = (puzzleIndex + 1) % puzzleList.size
                        loadPuzzle(puzzleIndex)
                    }
                )
            }

            if (inspectedPlyIndex != null && moveHistory.isNotEmpty()) {
                val activePly = inspectedPlyIndex!!.coerceIn(0, moveHistory.lastIndex)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { inspectedPlyIndex = null }
                        .testTag("chess_history_review_banner"),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reviewing move ${(activePly / 2) + 1}${if (activePly % 2 == 0) "." else "..."} ${moveHistory[activePly]}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Back to Live",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Scrollable Algebraic Move History Strip
            ChessMoveHistoryStrip(
                moveHistory = moveHistory,
                selectedPlyIndex = inspectedPlyIndex,
                onSelectPly = { plyIdx ->
                    inspectedPlyIndex = if (plyIdx == moveHistory.lastIndex && inspectedPlyIndex == null) {
                        null
                    } else if (inspectedPlyIndex == plyIdx) {
                        null
                    } else {
                        plyIdx
                    }
                    haptic.performPixelClick(view)
                },
                onExpandLog = {
                    haptic.performPixelClick(view)
                    showFullMoveLog = true
                }
            )

            // Minimalist Floating Bottom Control Pill
            ChessBottomControlPill(
                turn = turn,
                isCheck = boardState.isCheck,
                winner = winner,
                isAiMode = currentMode == "ai",
                isAiThinking = isAiCalculating,
                aiDifficulty = aiDifficulty,
                difficultyOverrideLabel = selectedAiLevel.label,
                canUndo = undoStack.isNotEmpty() && currentMode != "puzzle",
                canRematch = winner != null && currentMode != "puzzle",
                onRematch = { reset() },
                statusSummary = lastMoveText,
                onUndo = { undoLastTurn() },
                onFlipBoard = {
                    isBoardFlipped = !isBoardFlipped
                    haptic.performPixelClick(view)
                },
                onHint = {
                    if (winner == null && !isAiCalculating) {
                        haptic.performPixelClick(view)
                        if (currentMode == "puzzle") {
                            val expectedUci = puzzleList[puzzleIndex].solutionUci.getOrNull(puzzleStepIndex)
                            if (expectedUci != null && expectedUci.length >= 4) {
                                val hf = ChessSquare.fromAlgebraic(expectedUci.substring(0, 2))
                                val ht = ChessSquare.fromAlgebraic(expectedUci.substring(2, 4))
                                if (hf != null && ht != null) {
                                    hintMove = (hf.row to hf.col) to (ht.row to ht.col)
                                }
                            }
                        } else {
                            coroutineScope.launch {
                                val hintResult = ChessBoardManager.findBestMoveAsync(boardState, depth = 2)
                                hintMove = hintResult.bestMove
                            }
                        }
                    }
                },
                onCycleDifficulty = {
                    val levels = ChessAiLevel.entries
                    val next = levels[(levels.indexOf(selectedAiLevel) + 1) % levels.size]
                    selectedAiLevel = next
                    repository.updateChessAiLevel(next.name)
                    val legacy = ChessAiDifficulty.entries
                    aiDifficulty = legacy[(aiDifficulty.ordinal + 1) % legacy.size]
                    haptic.performPixelClick(view)
                },
                onReset = { reset() }
            )

            // Compact Utility Row below control pill: Match Options, Sound Toggle, Analytics, PGN Copy
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = { showMatchOptionsDialog = true },
                    label = {
                        val extra = if (useChess960) " • 960" else ""
                        Text("${selectedClockPreset.label}$extra", fontSize = 10.sp)
                    },
                    leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp)) }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val nextEnabled = isSoundMuted
                            soundMgr.setMuted(!nextEnabled)
                            isSoundMuted = soundMgr.isMuted()
                            repository.updateChessSoundsEnabled(nextEnabled)
                        },
                        modifier = Modifier.size(34.dp).testTag("chess_sound_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (isSoundMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isSoundMuted) "Unmute Chess Sounds" else "Mute Chess Sounds",
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = { showAnalyticsDialog = true },
                        modifier = Modifier.size(34.dp).testTag("chess_analytics_button")
                    ) {
                        Icon(Icons.Default.Analytics, contentDescription = "Chess Progress & Accuracy", modifier = Modifier.size(17.dp))
                    }
                    IconButton(
                        onClick = {
                            val pgn = ChessBoardManager.exportPgn(
                                movesSan = moveHistory,
                                winner = winner,
                                initialFen = initialMatchFen,
                                whiteName = whiteUsername,
                                blackName = blackUsername,
                                isChess960 = useChess960
                            )
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Chess PGN", pgn.ifBlank { currentFen }))
                            Toast.makeText(context, "PGN / FEN copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(34.dp).testTag("chess_export_pgn_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy PGN", modifier = Modifier.size(17.dp))
                    }
                }
            }

            if (showBreakReminder) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Take a quick breather — you've been playing for 45 minutes.", fontSize = 11.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showBreakReminder = false }) {
                            Text("Dismiss", fontSize = 10.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }

    if (showFullMoveLog) {
        ChessFullMoveLogDialog(
            moveHistory = moveHistory,
            winner = winner,
            selectedPlyIndex = inspectedPlyIndex,
            onSelectPly = { plyIdx ->
                inspectedPlyIndex = if (plyIdx == null || plyIdx >= moveHistory.lastIndex) null else plyIdx
                haptic.performPixelClick(view)
            },
            onDismiss = { showFullMoveLog = false }
        )
    }

    if (pendingPromotion != null) {
        val promo = pendingPromotion!!
        PawnPromotionDialog(
            isWhite = promo.isWhite,
            onSelectPiece = { chosenCode ->
                pendingPromotion = null
                executeMoveWithPromotion(promo.fromR, promo.fromC, promo.toR, promo.toC, chosenCode)
            },
            onDismiss = {
                pendingPromotion = null
                selectedSquare = null
            }
        )
    }

    if (showAnalyticsDialog) {
        ChessAnalyticsDialog(
            ratingHistory = appSettings.getChessRatingHistoryList(),
            winStreak = appSettings.chessWinStreak,
            bestWinStreak = appSettings.chessBestWinStreak,
            accuracySummary = lastAccuracySummary,
            onDismiss = { showAnalyticsDialog = false }
        )
    }

    if (showMatchOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showMatchOptionsDialog = false },
            title = { Text("Match Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Time Control", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ChessTimeControlPreset.entries) { preset ->
                            val active = selectedClockPreset == preset
                            FilterChip(
                                selected = active,
                                onClick = {
                                    selectedClockPreset = preset
                                    repository.updateChessClockPreset(preset.id)
                                    reset(presetOverride = preset)
                                },
                                label = { Text(preset.label, fontSize = 11.sp) }
                            )
                        }
                    }

                    Text("EchoBot Personality", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ChessAiPersonality.entries) { p ->
                            FilterChip(
                                selected = selectedPersonality == p,
                                onClick = {
                                    selectedPersonality = p
                                    repository.updateChessAiPersonality(p.name)
                                },
                                label = { Text(p.label, fontSize = 11.sp) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Chess960 (Fischer Random)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Shuffle back rank for new casual games", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = useChess960,
                            onCheckedChange = { enabled ->
                                useChess960 = enabled
                                repository.updateChess960Enabled(enabled)
                                reset(chess960Override = enabled)
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMatchOptionsDialog = false }) { Text("Done") }
            }
        )
    }
}

// -------------------------------------------------------------
// MAFIA ROUNDTABLE COMPONENT
// -------------------------------------------------------------
@Composable
fun MafiaGameView() {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }

    var phase by remember { mutableStateOf("setup") } // setup, reveal, night, day
    var peekIndex by remember { mutableIntStateOf(0) }
    var isPeeking by remember { mutableStateOf(false) }

    val roles = listOf("Mafia", "Detective", "Doctor", "Citizen", "Citizen", "Citizen")
    val players = listOf("Zavier", "Chloe", "Lucas", "Kenji", "Amara", "Matteo")

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (phase) {
            "setup" -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(text = "🎭 Mafia Party Game Host", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Secret role assignments: 1 Mafia, 1 Detective, 1 Doctor, 3 Citizens. Tap begin to pass device.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Button(
                            onClick = {
                                haptic.performPixelClick(view)
                                phase = "reveal"
                                peekIndex = 0
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Begin Secret Role Reveal")
                        }
                    }
                }
            }

            "reveal" -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Pass device to: ${players[peekIndex]}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        val isAuroraMafia = ThemeManager.colors.isAuroraPulse
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .then(
                                    if (isAuroraMafia) {
                                        Modifier.background(
                                            Brush.linearGradient(
                                                if (isPeeking) listOf(AuroraPulseRoyalBlue, AuroraPulsePurple)
                                                else listOf(AuroraPulseElectricBlue, AuroraPulseViolet)
                                            )
                                        )
                                    } else {
                                        Modifier.background(if (isPeeking) Color(0xFF312E81) else Color(0xFF0F172A))
                                    }
                                )
                                .clickable {
                                    haptic.performArcadePeek(view)
                                    isPeeking = !isPeeking
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isPeeking) "YOUR ROLE:\n${roles[peekIndex]}" else "Tap to Peek Secret Identity",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }

                        Button(
                            onClick = {
                                haptic.performPixelClick(view)
                                if (peekIndex < players.size - 1) {
                                    peekIndex += 1
                                    isPeeking = false
                                } else {
                                    phase = "night"
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (peekIndex < players.size - 1) "Next Player" else "All Roles Confirmed • Night Phase")
                        }
                    }
                }
            }

            "night" -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(text = "🌙 Night Phase: City is Asleep", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(text = "Moderator Actions:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = "1. Mafia secretly selected target.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(text = "2. Doctor protected innocent citizen.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(text = "3. Detective investigated suspect.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Button(
                            onClick = { phase = "setup" },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Dawn Breaks • New Game")
                        }
                    }
                }
            }
        }
    }
}
