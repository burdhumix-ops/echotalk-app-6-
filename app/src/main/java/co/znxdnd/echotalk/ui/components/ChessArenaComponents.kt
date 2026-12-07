package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import co.znxdnd.echotalk.audio.ChessHaptics
import co.znxdnd.echotalk.chess.engine.ChessGameAccuracySummary
import co.znxdnd.echotalk.chess.engine.ChessPuzzle
import co.znxdnd.echotalk.ui.components.EchoAnimations
import co.znxdnd.echotalk.ui.screens.ChessBoardManager
import co.znxdnd.echotalk.ui.screens.ChessBoardState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

enum class ChessAiDifficulty(val label: String, val depth: Int) {
    CASUAL("Casual", 2),
    TACTICAL("Tactical", 3),
    MASTER("Master", 4)
}

enum class ChessBoardMaterial(
    val id: String,
    val label: String,
    val lightSquare: Color,
    val darkSquare: Color,
    val frameFill: Color,
    val lightSquareLabel: Color,
    val darkSquareLabel: Color
) {
    SLATE(
        id = "slate",
        label = "Slate",
        lightSquare = Color(0xFFD8E0EA),
        darkSquare = Color(0xFF4B5C72),
        frameFill = Color(0xFF202B3D),
        lightSquareLabel = Color(0xFF334155),
        darkSquareLabel = Color(0xFFD5DFEC)
    ),
    WOOD(
        id = "wood",
        label = "Wood",
        lightSquare = Color(0xFFE5CFAF),
        darkSquare = Color(0xFF8B5E3C),
        frameFill = Color(0xFF4A2E1B),
        lightSquareLabel = Color(0xFF4E331F),
        darkSquareLabel = Color(0xFFF2E5D3)
    ),
    MARBLE(
        id = "marble",
        label = "Marble",
        lightSquare = Color(0xFFE7E9EC),
        darkSquare = Color(0xFF5D6E6B),
        frameFill = Color(0xFF2B3534),
        lightSquareLabel = Color(0xFF394442),
        darkSquareLabel = Color(0xFFE2E8E7)
    ),
    GLASS(
        id = "glass",
        label = "Glass",
        lightSquare = Color(0xFFD6E5F3),
        darkSquare = Color(0xFF406183),
        frameFill = Color(0xFF1D3148),
        lightSquareLabel = Color(0xFF274059),
        darkSquareLabel = Color(0xFFDCE9F5)
    );

    companion object {
        fun fromId(id: String?): ChessBoardMaterial =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SLATE
    }
}

enum class ChessAnimationSpeed(val id: String, val label: String, val durationMs: Int) {
    INSTANT("instant", "Instant", 0),
    FAST("fast", "Fast", 110),
    NORMAL("normal", "Normal", 210);

    companion object {
        fun fromId(id: String?): ChessAnimationSpeed =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: NORMAL
    }
}

/**
 * Top / Bottom player HUD bar showing username, country flag, captured pieces,
 * net material advantage (+N), and live tabular chess clock.
 */
@Composable
fun ChessPlayerHudBar(
    username: String,
    countryFlag: String,
    isWhiteSide: Boolean,
    isActiveTurn: Boolean,
    remainingTimeMs: Long,
    capturedPieceCodes: List<String>,
    materialAdvantage: Int,
    badgeLabel: String? = null,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    rating: Int? = null,
    isProvisional: Boolean = false,
    ratingDelta: Int? = null,
    pieceSet: ChessPieceSet = ChessPieceSet.STAUNTON,
    liteMode: Boolean = false,
    showClock: Boolean = true
) {
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val isLowTime = showClock && remainingTimeMs in 1..29_999L
    val totalSeconds = (remainingTimeMs / 1000L).coerceAtLeast(0L)
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    val clockText = "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"

    val clockBg by animateColorAsState(
        targetValue = when {
            isLowTime && isActiveTurn -> Color(0x33EF4444)
            isActiveTurn -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        label = "clockBg_$testTagPrefix"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_hud"),
        shape = RoundedCornerShape(14.dp),
        color = if (isActiveTurn) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDarkTheme) 0.58f else 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
        },
        border = BorderStroke(
            width = if (isActiveTurn) 1.dp else 0.5.dp,
            color = if (isActiveTurn) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (isWhiteSide) Color(0xFFEDEBE4) else Color(0xFF232B3A))
                        .border(
                            1.dp,
                            if (isActiveTurn) MaterialTheme.colorScheme.primary else Color(0xFF64748B),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    ChessVectorPiece(
                        pieceCode = if (isWhiteSide) "K" else "k",
                        pieceSize = 20.dp,
                        pieceSet = pieceSet,
                        liteMode = liteMode
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = countryFlag,
                            fontSize = 13.sp,
                            modifier = Modifier.testTag("${testTagPrefix}_flag")
                        )
                        Text(
                            text = username,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (rating != null) {
                            Text(
                                text = if (isProvisional) "$rating?" else "$rating",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (ratingDelta != null && ratingDelta != 0) {
                            Text(
                                text = if (ratingDelta > 0) "+$ratingDelta" else "$ratingDelta",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (ratingDelta > 0) Color(0xFF10B981) else Color(0xFFEF4444)
                            )
                        }
                        if (!badgeLabel.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = badgeLabel,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (capturedPieceCodes.isEmpty() && materialAdvantage <= 0) {
                            Text(
                                text = if (isActiveTurn) "To move" else "Waiting",
                                fontSize = 10.sp,
                                color = if (isActiveTurn) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        } else {
                            capturedPieceCodes.take(7).forEach { code ->
                                ChessVectorPiece(pieceCode = code, pieceSize = 13.dp, pieceSet = pieceSet, liteMode = true)
                            }
                            if (capturedPieceCodes.size > 7) {
                                Text(
                                    text = "+${capturedPieceCodes.size - 7}",
                                    fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (materialAdvantage > 0) {
                                Spacer(modifier = Modifier.width(3.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0x2210B981)
                                ) {
                                    Text(
                                        text = "+$materialAdvantage",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF10B981),
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showClock) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = clockBg,
                    border = if (isActiveTurn) {
                        BorderStroke(
                            1.dp,
                            if (isLowTime) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )
                    } else null,
                    modifier = Modifier.testTag("${testTagPrefix}_clock")
                ) {
                    Text(
                        text = clockText,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = when {
                            isLowTime && isActiveTurn -> Color(0xFFEF4444)
                            isActiveTurn -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

/**
 * Full-width responsive 8x8 chess board supporting Board Materials (Slate, Wood, Marble, Glass),
 * Piece Sets, Tap-Tap & Drag-and-Drop movement, Premoves, glide-and-squash motion,
 * dual-piece castling slide, check king pulse, and checkmate finale.
 */
@Composable
fun TournamentChessBoard(
    boardState: ChessBoardState,
    selectedSquare: Pair<Int, Int>?,
    lastMoveFrom: Pair<Int, Int>?,
    lastMoveTo: Pair<Int, Int>?,
    hintMove: Pair<Pair<Int, Int>, Pair<Int, Int>>?,
    isFlipped: Boolean,
    onSquareClick: (row: Int, col: Int) -> Unit,
    modifier: Modifier = Modifier,
    material: ChessBoardMaterial = ChessBoardMaterial.SLATE,
    pieceSet: ChessPieceSet = ChessPieceSet.STAUNTON,
    animationSpeed: ChessAnimationSpeed = ChessAnimationSpeed.NORMAL,
    liteMode: Boolean = false,
    premoveFrom: Pair<Int, Int>? = null,
    premoveTo: Pair<Int, Int>? = null,
    onDragMove: ((fromRow: Int, fromCol: Int, toRow: Int, toCol: Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val motionReduced = liteMode || animationSpeed == ChessAnimationSpeed.INSTANT ||
        ChessHaptics.isSystemMotionReduced(context) || EchoAnimations.isMotionReduced()
    val files = listOf("a", "b", "c", "d", "e", "f", "g", "h")

    val legalTargets = remember(boardState.fen, selectedSquare) {
        if (selectedSquare == null) emptySet()
        else ChessBoardManager.getAllLegalMoves(boardState)
            .asSequence()
            .filter { it.first == selectedSquare }
            .map { it.second }
            .toSet()
    }

    // Track last moved piece glide + settle squash
    val moveProgress = remember { Animatable(1f) }
    LaunchedEffect(boardState.fen, lastMoveFrom, lastMoveTo, motionReduced) {
        if (lastMoveFrom != null && lastMoveTo != null && !motionReduced) {
            moveProgress.snapTo(0f)
            moveProgress.animateTo(
                1f,
                animationSpec = tween(durationMillis = animationSpeed.durationMs, easing = FastOutSlowInEasing)
            )
        } else {
            moveProgress.snapTo(1f)
        }
    }

    // Gentle check pulse (only active when king is in check and motion is allowed)
    val checkPulse = if (boardState.isCheck && !boardState.isCheckmate && !motionReduced) {
        val transition = rememberInfiniteTransition(label = "checkKingPulse")
        val p by transition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "checkAlpha"
        )
        p
    } else 1f

    // Drag-and-drop state
    var draggedFrom by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var dragFingerOffset by remember { mutableStateOf(Offset.Zero) }
    var dragHoverSquare by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val boardSide = minOf(maxWidth, 460.dp)
        val density = LocalDensity.current
        val boardPx = with(density) { boardSide.toPx() }
        val sqPx = boardPx / 8f
        val pieceSize = (boardSide / 8f) * 0.78f

        val isCastleMove = remember(lastMoveFrom, lastMoveTo, boardState.board) {
            if (lastMoveFrom == null || lastMoveTo == null) false
            else {
                val p = boardState.board[lastMoveTo.first][lastMoveTo.second]
                p.equals("K", ignoreCase = true) && abs(lastMoveTo.second - lastMoveFrom.second) == 2
            }
        }
        val castleRookFromTo = remember(isCastleMove, lastMoveTo) {
            if (!isCastleMove || lastMoveTo == null) null
            else {
                val r = lastMoveTo.first
                if (lastMoveTo.second == 6) (r to 7) to (r to 5) else (r to 0) to (r to 3)
            }
        }

        Surface(
            modifier = Modifier
                .size(boardSide)
                .testTag("tournament_chess_board")
                .pointerInput(boardState.fen, isFlipped, onDragMove, boardPx) {
                    if (onDragMove == null) return@pointerInput
                    detectDragGestures(
                        onDragStart = { startOffset ->
                            val dispCol = (startOffset.x / sqPx).toInt().coerceIn(0, 7)
                            val dispRow = (startOffset.y / sqPx).toInt().coerceIn(0, 7)
                            val r = if (isFlipped) 7 - dispRow else dispRow
                            val c = if (isFlipped) 7 - dispCol else dispCol
                            if (boardState.board[r][c].isNotEmpty()) {
                                draggedFrom = r to c
                                dragFingerOffset = startOffset
                                dragHoverSquare = r to c
                            }
                        },
                        onDrag = { change, _ ->
                            if (draggedFrom != null) {
                                change.consume()
                                val pos = change.position
                                dragFingerOffset = pos
                                val dispCol = (pos.x / sqPx).toInt().coerceIn(0, 7)
                                val dispRow = (pos.y / sqPx).toInt().coerceIn(0, 7)
                                val r = if (isFlipped) 7 - dispRow else dispRow
                                val c = if (isFlipped) 7 - dispCol else dispCol
                                dragHoverSquare = r to c
                            }
                        },
                        onDragEnd = {
                            val from = draggedFrom
                            val to = dragHoverSquare
                            draggedFrom = null
                            dragHoverSquare = null
                            if (from != null && to != null && from != to) {
                                onDragMove(from.first, from.second, to.first, to.second)
                            }
                        },
                        onDragCancel = {
                            draggedFrom = null
                            dragHoverSquare = null
                        }
                    )
                },
            shape = RoundedCornerShape(14.dp),
            color = material.frameFill,
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            shadowElevation = if (liteMode) 2.dp else 6.dp
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    for (displayRow in 0..7) {
                        val r = if (isFlipped) 7 - displayRow else displayRow
                        Row(modifier = Modifier.weight(1f)) {
                            for (displayCol in 0..7) {
                                val c = if (isFlipped) 7 - displayCol else displayCol
                                val isDark = (r + c) % 2 == 1
                                val piece = boardState.board[r][c]
                                val isSelected = selectedSquare?.first == r && selectedSquare?.second == c
                                val isDragSource = draggedFrom?.first == r && draggedFrom?.second == c
                                val isDragHover = dragHoverSquare?.first == r && dragHoverSquare?.second == c
                                val isPremove = (premoveFrom?.first == r && premoveFrom?.second == c) ||
                                    (premoveTo?.first == r && premoveTo?.second == c)
                                val isLastMove = (lastMoveFrom?.first == r && lastMoveFrom?.second == c) ||
                                    (lastMoveTo?.first == r && lastMoveTo?.second == c)
                                val isHintSquare = hintMove != null &&
                                    ((hintMove.first.first == r && hintMove.first.second == c) ||
                                        (hintMove.second.first == r && hintMove.second.second == c))
                                val activeSource = draggedFrom ?: selectedSquare
                                val isLegalTarget = if (activeSource != null && activeSource == selectedSquare) {
                                    (r to c) in legalTargets
                                } else if (activeSource != null) {
                                    ChessBoardManager.isValidMove(boardState, activeSource.first, activeSource.second, r, c)
                                } else false

                                val isCheckedKing = boardState.isCheck &&
                                    ((boardState.activeColor == "w" && piece == "K") ||
                                        (boardState.activeColor == "b" && piece == "k"))

                                val baseSquareColor = if (isDark) material.darkSquare else material.lightSquare
                                val overlayColor = when {
                                    isSelected -> Color(0x88F59E0B)
                                    isDragHover && draggedFrom != null -> Color(0x6638BDF8)
                                    isPremove -> Color(0x77EC4899)
                                    isHintSquare -> Color(0x7738BDF8)
                                    isLastMove -> Color(0x4DFBBF24)
                                    else -> Color.Transparent
                                }
                                val coordColor = if (isDark) material.darkSquareLabel else material.lightSquareLabel

                                val pieceScale by animateFloatAsState(
                                    targetValue = if (isSelected && !motionReduced) 1.12f else 1.0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "pieceScale_${r}_$c"
                                )
                                val liftOffset by animateDpAsState(
                                    targetValue = if (isSelected && !motionReduced) (-4).dp else 0.dp,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "pieceLift_${r}_$c"
                                )

                                // Glide + arc + subtle landing squash when this square received the last move
                                val p = moveProgress.value
                                val isLandingSquare = lastMoveTo?.first == r && lastMoveTo?.second == c && lastMoveFrom != null
                                val isRookCastleDest = castleRookFromTo != null && castleRookFromTo.second == (r to c)
                                var animTransX = 0f
                                var animTransY = 0f
                                var squashX = 1f
                                var squashY = 1f

                                if (isLandingSquare && p < 1f && lastMoveFrom != null) {
                                    val fromDispRow = if (isFlipped) 7 - lastMoveFrom.first else lastMoveFrom.first
                                    val fromDispCol = if (isFlipped) 7 - lastMoveFrom.second else lastMoveFrom.second
                                    val dx = (fromDispCol - displayCol) * sqPx
                                    val dy = (fromDispRow - displayRow) * sqPx
                                    val arcLift = sin(p * Math.PI).toFloat() * (sqPx * 0.24f)
                                    animTransX = dx * (1f - p)
                                    animTransY = dy * (1f - p) - arcLift
                                    if (p > 0.82f) {
                                        val settleT = (p - 0.82f) / 0.18f
                                        val bounce = sin(settleT * Math.PI).toFloat() * 0.08f
                                        squashX = 1f + bounce
                                        squashY = 1f - bounce * 0.7f
                                    }
                                } else if (isRookCastleDest && p < 1f && castleRookFromTo != null) {
                                    val rookFrom = castleRookFromTo.first
                                    val fromDispRow = if (isFlipped) 7 - rookFrom.first else rookFrom.first
                                    val fromDispCol = if (isFlipped) 7 - rookFrom.second else rookFrom.second
                                    animTransX = (fromDispCol - displayCol) * sqPx * (1f - p)
                                    animTransY = (fromDispRow - displayRow) * sqPx * (1f - p)
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(baseSquareColor)
                                        .background(overlayColor)
                                        .then(
                                            when {
                                                isSelected -> Modifier.border(1.8.dp, Color(0xFFF59E0B))
                                                isPremove -> Modifier.border(1.5.dp, Color(0xFFEC4899))
                                                isHintSquare -> Modifier.border(1.8.dp, Color(0xFF38BDF8))
                                                else -> Modifier
                                            }
                                        )
                                        .testTag(if (isLastMove) "last_move_square_${r}_${c}" else "chess_square_${r}_${c}")
                                        .clickable { onSquareClick(r, c) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isCheckedKing) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            drawCircle(
                                                brush = Brush.radialGradient(
                                                    listOf(
                                                        Color(0xD8EF4444).copy(alpha = checkPulse),
                                                        Color(0x44EF4444).copy(alpha = checkPulse * 0.7f),
                                                        Color.Transparent
                                                    )
                                                ),
                                                radius = size.minDimension * 0.54f
                                            )
                                        }
                                    }

                                    if (displayCol == 0) {
                                        Text(
                                            text = (8 - r).toString(),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = coordColor.copy(alpha = 0.88f),
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(start = 3.dp, top = 1.dp)
                                        )
                                    }

                                    if (displayRow == 7) {
                                        Text(
                                            text = files[c],
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = coordColor.copy(alpha = 0.88f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(end = 3.dp, bottom = 1.dp)
                                        )
                                    }

                                    if (piece.isNotEmpty() && !isDragSource) {
                                        ChessVectorPiece(
                                            pieceCode = piece,
                                            pieceSize = pieceSize,
                                            pieceSet = pieceSet,
                                            liteMode = liteMode,
                                            modifier = Modifier
                                                .offset {
                                                    IntOffset(
                                                        x = animTransX.roundToInt(),
                                                        y = animTransY.roundToInt() + liftOffset.roundToPx()
                                                    )
                                                }
                                                .scale(scaleX = pieceScale * squashX, scaleY = pieceScale * squashY)
                                        )
                                    }

                                    if (piece.isNotEmpty() && isLegalTarget) {
                                        Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
                                            drawCircle(
                                                color = Color(0xCC10B981),
                                                radius = size.minDimension * 0.44f,
                                                style = Stroke(width = 3.dp.toPx())
                                            )
                                        }
                                    } else if (piece.isEmpty() && isLegalTarget) {
                                        Box(
                                            modifier = Modifier
                                                .size((boardSide / 8f) * 0.28f)
                                                .clip(CircleShape)
                                                .background(Color(0xA610B981))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Floating Drag-and-Drop Ghost Piece under user's finger
                val activeDrag = draggedFrom
                if (activeDrag != null) {
                    val dragPiece = boardState.board[activeDrag.first][activeDrag.second]
                    if (dragPiece.isNotEmpty()) {
                        ChessVectorPiece(
                            pieceCode = dragPiece,
                            pieceSize = pieceSize * 1.25f,
                            pieceSet = pieceSet,
                            liteMode = liteMode,
                            modifier = Modifier
                                .offset {
                                    val halfPx = ((pieceSize * 1.25f).toPx() * 0.5f).roundToInt()
                                    IntOffset(
                                        x = dragFingerOffset.x.roundToInt() - halfPx,
                                        y = dragFingerOffset.y.roundToInt() - halfPx - (sqPx * 0.25f).roundToInt()
                                    )
                                }
                                .alpha(0.92f)
                        )
                    }
                }

                // Subtle Checkmate Finale Crest overlay inside board border
                if (boardState.isCheckmate && !motionReduced) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xE61E293B),
                        border = BorderStroke(1.dp, Color(0xFFFBBF24))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Default.EmojiEvents,
                                contentDescription = "Checkmate",
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Checkmate!",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF1F5F9)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Formats a sequence of Standard Algebraic Notation (SAN) plies into numbered PGN move text
 * (e.g., "1. e4 e5 2. Nf3 Nc6").
 */
fun formatSanMoveLog(moveHistory: List<String>, winner: String? = null): String {
    if (moveHistory.isEmpty()) return ""
    val pairs = moveHistory.chunked(2)
    val body = pairs.mapIndexed { idx, pair ->
        val moveNum = idx + 1
        val white = pair.getOrNull(0).orEmpty()
        val black = pair.getOrNull(1)
        if (!black.isNullOrBlank()) "$moveNum. $white $black" else "$moveNum. $white"
    }.joinToString(" ")
    val resultSuffix = when {
        winner == null -> ""
        winner.startsWith("White", ignoreCase = true) -> " 1-0"
        winner.startsWith("Black", ignoreCase = true) -> " 0-1"
        winner.equals("Draw", ignoreCase = true) -> " 1/2-1/2"
        else -> ""
    }
    return body + resultSuffix
}

/**
 * Scrollable horizontal algebraic move log strip (1. e4 e5  2. Nf3 ...) with live auto-scroll,
 * individual ply selection for historical board inspection, and an expand button for the full vertical log.
 */
@Composable
fun ChessMoveHistoryStrip(
    moveHistory: List<String>,
    modifier: Modifier = Modifier,
    selectedPlyIndex: Int? = null,
    onSelectPly: ((Int) -> Unit)? = null,
    onExpandLog: (() -> Unit)? = null
) {
    val listState = rememberLazyListState()
    val highlightedPly = selectedPlyIndex ?: moveHistory.lastIndex
    LaunchedEffect(moveHistory.size, selectedPlyIndex) {
        if (moveHistory.isNotEmpty()) {
            val targetPairIdx = (highlightedPly.coerceIn(0, moveHistory.lastIndex)) / 2
            if (EchoAnimations.isMotionReduced()) {
                listState.scrollToItem(targetPairIdx)
            } else {
                listState.animateScrollToItem(targetPairIdx)
            }
        }
    }

    val pairedMoves = moveHistory.chunked(2)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("chess_move_history_strip"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
    ) {
        if (pairedMoves.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Move log (SAN) • Make the opening move on the board",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onExpandLog != null) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onExpandLog)
                            .testTag("chess_expand_move_log_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = "Open Move Log",
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Log",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 8.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(pairedMoves) { idx, pair ->
                        val whitePlyIndex = idx * 2
                        val blackPlyIndex = idx * 2 + 1
                        val isPairHighlighted = highlightedPly == whitePlyIndex || highlightedPly == blackPlyIndex

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isPairHighlighted) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                            },
                            border = if (isPairHighlighted) {
                                BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                            } else null
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}.",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val whiteMove = pair.getOrNull(0).orEmpty()
                                val isWhiteSelected = highlightedPly == whitePlyIndex
                                Text(
                                    text = whiteMove,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isWhiteSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (isWhiteSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .then(
                                            if (onSelectPly != null) Modifier.clickable { onSelectPly(whitePlyIndex) }
                                            else Modifier
                                        )
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                        .testTag("chess_move_ply_$whitePlyIndex")
                                )
                                val blackMove = pair.getOrNull(1)
                                if (!blackMove.isNullOrBlank()) {
                                    val isBlackSelected = highlightedPly == blackPlyIndex
                                    Text(
                                        text = blackMove,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isBlackSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        color = if (isBlackSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .then(
                                                if (onSelectPly != null) Modifier.clickable { onSelectPly(blackPlyIndex) }
                                                else Modifier
                                            )
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                            .testTag("chess_move_ply_$blackPlyIndex")
                                    )
                                }
                            }
                        }
                    }
                }

                if (onExpandLog != null) {
                    Surface(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onExpandLog)
                            .testTag("chess_expand_move_log_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                contentDescription = "Open Full Move Log",
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${moveHistory.size}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full vertically scrollable two-column SAN Move Log modal with real-time updates,
 * move-by-move board inspection, and one-tap SAN clipboard export.
 */
@Composable
fun ChessFullMoveLogDialog(
    moveHistory: List<String>,
    winner: String?,
    selectedPlyIndex: Int?,
    onSelectPly: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val pairedMoves = moveHistory.chunked(2)
    val highlightedPly = selectedPlyIndex ?: moveHistory.lastIndex
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(moveHistory.size) {
        if (pairedMoves.isNotEmpty() && selectedPlyIndex == null) {
            if (EchoAnimations.isMotionReduced()) {
                listState.scrollToItem(pairedMoves.lastIndex)
            } else {
                listState.animateScrollToItem(pairedMoves.lastIndex)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .height(420.dp)
                .testTag("chess_full_move_log_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Move Log (SAN)",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (moveHistory.isEmpty()) {
                                "No moves played yet"
                            } else {
                                "${moveHistory.size} plies • ${(moveHistory.size + 1) / 2} moves"
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (moveHistory.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    val formatted = formatSanMoveLog(moveHistory, winner)
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Chess Moves SAN", formatted))
                                    copiedFeedback = true
                                },
                                modifier = Modifier.testTag("chess_copy_san_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy SAN",
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (copiedFeedback) "Copied" else "Copy SAN",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close Move Log")
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // Table Column Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "#",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(36.dp)
                    )
                    Text(
                        text = "White",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Black",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Scrollable Two-Column Move Log
                if (pairedMoves.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "Moves in Standard Algebraic Notation will appear here.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("chess_full_move_log_list"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(pairedMoves) { idx, pair ->
                            val whitePlyIdx = idx * 2
                            val blackPlyIdx = idx * 2 + 1
                            val whiteMove = pair.getOrNull(0).orEmpty()
                            val blackMove = pair.getOrNull(1)
                            val rowBg = if (idx % 2 == 0) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                            } else {
                                Color.Transparent
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(rowBg)
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}.",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(32.dp)
                                )

                                // White Ply Cell
                                val isWhiteHighlighted = highlightedPly == whitePlyIdx
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 4.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            onSelectPly(whitePlyIdx)
                                            onDismiss()
                                        }
                                        .testTag("chess_log_row_ply_$whitePlyIdx"),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isWhiteHighlighted) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                    } else Color.Transparent,
                                    border = if (isWhiteHighlighted) {
                                        BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                    } else null
                                ) {
                                    Text(
                                        text = whiteMove,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isWhiteHighlighted) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isWhiteHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }

                                // Black Ply Cell
                                if (!blackMove.isNullOrBlank()) {
                                    val isBlackHighlighted = highlightedPly == blackPlyIdx
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = 4.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                onSelectPly(blackPlyIdx)
                                                onDismiss()
                                            }
                                            .testTag("chess_log_row_ply_$blackPlyIdx"),
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isBlackHighlighted) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                        } else Color.Transparent,
                                        border = if (isBlackHighlighted) {
                                            BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                        } else null
                                    ) {
                                        Text(
                                            text = blackMove,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = if (isBlackHighlighted) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isBlackHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }

                        if (winner != null) {
                            item {
                                val resultCode = when {
                                    winner.startsWith("White", ignoreCase = true) -> "1-0 • $winner Wins"
                                    winner.startsWith("Black", ignoreCase = true) -> "0-1 • $winner Wins"
                                    else -> "1/2-1/2 • Draw"
                                }
                                Text(
                                    text = resultCode,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF10B981),
                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp)
                                )
                            }
                        }
                    }
                }

                if (selectedPlyIndex != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Inspecting ply #${selectedPlyIndex + 1}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = {
                                onSelectPly(null)
                                onDismiss()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Text("Jump to Live", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Minimalist frosted floating bottom control pill combining turn status, check/mate banner,
 * AI difficulty selector, Undo, Flip Board, Tactical Hint, and Reset controls cleanly.
 */
@Composable
fun ChessBottomControlPill(
    turn: String,
    isCheck: Boolean,
    winner: String?,
    isAiMode: Boolean,
    isAiThinking: Boolean,
    aiDifficulty: ChessAiDifficulty,
    canUndo: Boolean,
    statusSummary: String,
    onUndo: () -> Unit,
    onFlipBoard: () -> Unit,
    onHint: () -> Unit,
    onCycleDifficulty: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    difficultyOverrideLabel: String? = null,
    canHint: Boolean = true,
    canRematch: Boolean = false,
    onRematch: (() -> Unit)? = null
) {
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val frostBrush = Brush.verticalGradient(
        listOf(
            MaterialTheme.colorScheme.surface.copy(alpha = if (isDarkTheme) 0.88f else 0.94f),
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDarkTheme) 0.72f else 0.82f)
        )
    )

    val borderStroke = BorderStroke(
        width = 0.9.dp,
        brush = Brush.verticalGradient(
            listOf(
                if (isDarkTheme) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.9f),
                MaterialTheme.colorScheme.primary.copy(alpha = 0.26f),
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
        )
    )

    val dotColor = when {
        winner != null -> Color(0xFF10B981)
        isCheck -> Color(0xFFEF4444)
        turn == "White" -> Color(0xFFEDEBE4)
        else -> Color(0xFF232B3A)
    }

    val headlineText = when {
        winner != null -> if (winner == "Draw") "Draw" else "$winner Wins"
        isAiThinking -> "EchoBot thinking..."
        isCheck -> "$turn in Check"
        else -> statusSummary
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(frostBrush)
            .testTag("chess_bottom_control_pill"),
        shape = RoundedCornerShape(26.dp),
        color = Color.Transparent,
        border = borderStroke,
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isAiThinking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        )
                    }
                    Text(
                        text = headlineText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            winner != null -> Color(0xFF10B981)
                            isCheck -> Color(0xFFEF4444)
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (canRematch && onRematch != null) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onRematch)
                            .testTag("chess_rematch_inline_button"),
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF10B981).copy(alpha = 0.2f),
                        border = BorderStroke(0.8.dp, Color(0xFF10B981))
                    ) {
                        Text(
                            text = "Rematch",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF10B981),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else if (isAiMode) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onCycleDifficulty)
                            .testTag("chess_difficulty_button"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "AI: ${difficultyOverrideLabel ?: aiDifficulty.label}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillActionChip(
                    icon = Icons.AutoMirrored.Filled.Undo,
                    label = "Undo",
                    enabled = canUndo && !isAiThinking,
                    testTag = "chess_undo_button",
                    onClick = onUndo
                )
                PillActionChip(
                    icon = Icons.Default.SwapVert,
                    label = "Flip",
                    enabled = true,
                    testTag = "chess_flip_button",
                    onClick = onFlipBoard
                )
                PillActionChip(
                    icon = Icons.Default.Lightbulb,
                    label = "Hint",
                    enabled = canHint && winner == null && !isAiThinking,
                    testTag = "chess_hint_button",
                    onClick = onHint
                )
                PillActionChip(
                    icon = Icons.Default.Refresh,
                    label = if (winner != null && onRematch != null) "New" else "Reset",
                    enabled = true,
                    isAccent = true,
                    testTag = "chess_reset_button",
                    onClick = if (winner != null && onRematch != null) onRematch else onReset
                )
            }
        }
    }
}

@Composable
private fun PillActionChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    isAccent: Boolean = false,
    testTag: String,
    onClick: () -> Unit
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        isAccent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val containerColor = when {
        !enabled -> Color.Transparent
        isAccent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
    }

    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }
    }
}

/**
 * Interactive Pawn Promotion Chooser modal displaying Queen, Rook, Bishop, and Knight.
 */
@Composable
fun PawnPromotionDialog(
    isWhite: Boolean,
    onSelectPiece: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        "Q" to "Queen",
        "R" to "Rook",
        "B" to "Bishop",
        "N" to "Knight"
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.testTag("pawn_promotion_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Promote Pawn",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Choose a piece to promote your pawn",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    options.forEach { (code, name) ->
                        val renderedCode = if (isWhite) code else code.lowercase()
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelectPiece(code) }
                                .testTag("chess_promote_$code"),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ChessVectorPiece(pieceCode = renderedCode, pieceSize = 40.dp)
                                Text(
                                    text = name,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Progress, Elo rating history graph, win streaks & post-game accuracy modal (Prompt 5).
 */
@Composable
fun ChessAnalyticsDialog(
    ratingHistory: List<Int>,
    winStreak: Int,
    bestWinStreak: Int,
    accuracySummary: ChessGameAccuracySummary?,
    onDismiss: () -> Unit
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val safeHistory = ratingHistory.ifEmpty { listOf(1200) }
    val latest = safeHistory.last()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chess_analytics_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Chess Progress & Accuracy", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Elo trend, win streak & tactical summary", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close Progress")
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("Rating", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("$latest", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = lineColor)
                        }
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("Win Streak", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("$winStreak (Best $bestWinStreak)", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Rating Graph
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        val minR = (safeHistory.minOrNull() ?: 1200) - 25
                        val maxR = (safeHistory.maxOrNull() ?: 1200) + 25
                        val span = (maxR - minR).coerceAtLeast(50).toFloat()

                        if (safeHistory.size == 1) {
                            val y = size.height * 0.5f
                            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(lineColor, radius = 5.dp.toPx(), center = Offset(size.width * 0.5f, y))
                        } else {
                            val path = Path()
                            val pts = safeHistory.mapIndexed { idx, value ->
                                val x = (idx.toFloat() / (safeHistory.size - 1)) * size.width
                                val y = size.height - ((value - minR) / span) * size.height
                                Offset(x, y)
                            }
                            pts.forEachIndexed { idx, pt ->
                                if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                            }
                            drawPath(path, color = lineColor, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
                            pts.forEach { pt ->
                                drawCircle(lineColor, radius = 3.5.dp.toPx(), center = pt)
                            }
                        }
                    }
                }

                if (accuracySummary != null && accuracySummary.analyzedPlies > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Text("Last Game Accuracy Summary", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("White ${accuracySummary.whiteAccuracyPct}%", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "B:${accuracySummary.whiteBlunders}  M:${accuracySummary.whiteMistakes}  I:${accuracySummary.whiteInaccuracies}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Black ${accuracySummary.blackAccuracyPct}%", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "B:${accuracySummary.blackBlunders}  M:${accuracySummary.blackMistakes}  I:${accuracySummary.blackInaccuracies}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Offline Daily Tactical Chess Puzzle card dialog (Prompt 5).
 */
@Composable
fun ChessDailyPuzzleBannerCard(
    puzzle: ChessPuzzle,
    solved: Boolean,
    statusMessage: String?,
    onStartPuzzle: () -> Unit,
    onNextPuzzle: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Daily Puzzle • ${puzzle.title} (${puzzle.rating})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = statusMessage ?: "${puzzle.theme} • ${if (puzzle.sideToMoveWhite) "White" else "Black"} to play",
                    fontSize = 10.sp,
                    color = if (solved) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onNextPuzzle,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("Next", fontSize = 10.sp)
                }
                Button(
                    onClick = onStartPuzzle,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(if (solved) "Replay" else "Play", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Compact shared Chess Challenge composer dialog used by DMs, Discover, Profile, and Open Room challenges (Prompt 8).
 */
@Composable
fun ChessChallengeComposerDialog(
    targetTitle: String,
    subtitle: String,
    isSubmitting: Boolean = false,
    errorText: String? = null,
    confirmLabel: String = "Send Challenge",
    onDismiss: () -> Unit,
    onConfirm: (preset: co.znxdnd.echotalk.data.remote.ChessTimeControlPreset, colorPref: String) -> Unit
) {
    var selectedPreset by remember { mutableStateOf(co.znxdnd.echotalk.data.remote.ChessTimeControlPreset.BLITZ_5_0) }
    var colorPref by remember { mutableStateOf("random") }
    val presets = co.znxdnd.echotalk.data.remote.ChessTimeControlPreset.onlinePresets

    Dialog(onDismissRequest = { if (!isSubmitting) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chess_challenge_composer_dialog")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(targetTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss, enabled = !isSubmitting) {
                        Icon(Icons.Default.Close, contentDescription = "Close challenge dialog")
                    }
                }

                Text("Time Control", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(presets) { _, preset ->
                        val active = selectedPreset == preset
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedPreset = preset },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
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

                Text("Your Side", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("random" to "Random", "white" to "White", "black" to "Black").forEach { (id, label) ->
                        val active = colorPref == id
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { colorPref = id },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText,
                        fontSize = 11.sp,
                        color = Color(0xFFEF4444)
                    )
                }

                Button(
                    onClick = { onConfirm(selectedPreset, colorPref) },
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(confirmLabel, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}


