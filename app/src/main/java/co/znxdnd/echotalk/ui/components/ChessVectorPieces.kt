package co.znxdnd.echotalk.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ChessPieceSet(val id: String, val label: String) {
    STAUNTON("staunton", "Staunton"),
    NEO("neo", "Neo"),
    CLASSIC("classic", "Classic"),
    MINIMAL("minimal", "Minimal");

    companion object {
        fun fromId(id: String?): ChessPieceSet =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: STAUNTON
    }
}

private data class PiecePalette(
    val fillTop: Color,
    val fillMid: Color,
    val fillBottom: Color,
    val rim: Color,
    val innerShade: Color,
    val topHighlight: Color,
    val detail: Color,
    val strokeWidth: Float
)

/**
 * Custom vector-drawn Chess pieces using Compose Canvas Paths (0..100 normalized grid).
 * Uses soft-contrast tones (never pure #FFFFFF or #000000), vertical layered shading,
 * top specular highlight, inner edge shade, and a soft contact shadow beneath each piece
 * so white pieces remain clearly defined even on bright board squares.
 */
@Composable
fun ChessVectorPiece(
    pieceCode: String,
    modifier: Modifier = Modifier,
    pieceSize: Dp = 36.dp,
    pieceSet: ChessPieceSet = ChessPieceSet.STAUNTON,
    liteMode: Boolean = false
) {
    if (pieceCode.isBlank()) return
    val isWhite = pieceCode.first().isUpperCase()
    val kind = pieceCode.uppercase()

    val palette = when (pieceSet) {
        ChessPieceSet.STAUNTON -> if (isWhite) {
            PiecePalette(
                fillTop = Color(0xFFF3F1EA),
                fillMid = Color(0xFFE7E2D6),
                fillBottom = Color(0xFFCFC8B8),
                rim = Color(0xFF283244),
                innerShade = Color(0xFF9EA6B2).copy(alpha = 0.45f),
                topHighlight = Color(0xFFFAF9F5).copy(alpha = 0.85f),
                detail = Color(0xFF475569),
                strokeWidth = 3.2f
            )
        } else {
            PiecePalette(
                fillTop = Color(0xFF333D4F),
                fillMid = Color(0xFF232B3A),
                fillBottom = Color(0xFF151B26),
                rim = Color(0xFFD5DCE6),
                innerShade = Color(0xFF0E131B).copy(alpha = 0.65f),
                topHighlight = Color(0xFF64748B).copy(alpha = 0.55f),
                detail = Color(0xFF94A3B8),
                strokeWidth = 3.1f
            )
        }
        ChessPieceSet.NEO -> if (isWhite) {
            PiecePalette(
                fillTop = Color(0xFFEEF2F6),
                fillMid = Color(0xFFE0E7EE),
                fillBottom = Color(0xFFC6D0DC),
                rim = Color(0xFF223042),
                innerShade = Color(0xFF8CA0B5).copy(alpha = 0.45f),
                topHighlight = Color(0xFFF6F8FB).copy(alpha = 0.90f),
                detail = Color(0xFF3B82F6),
                strokeWidth = 3.5f
            )
        } else {
            PiecePalette(
                fillTop = Color(0xFF2D394B),
                fillMid = Color(0xFF1E2736),
                fillBottom = Color(0xFF141B27),
                rim = Color(0xFFCBD5E1),
                innerShade = Color(0xFF0D121A).copy(alpha = 0.70f),
                topHighlight = Color(0xFF60A5FA).copy(alpha = 0.35f),
                detail = Color(0xFF93C5FD),
                strokeWidth = 3.4f
            )
        }
        ChessPieceSet.CLASSIC -> if (isWhite) {
            PiecePalette(
                fillTop = Color(0xFFF5EBDC),
                fillMid = Color(0xFFE8D8BE),
                fillBottom = Color(0xFFD0B995),
                rim = Color(0xFF3F2B1D),
                innerShade = Color(0xFFA78B67).copy(alpha = 0.48f),
                topHighlight = Color(0xFFFAF4EA).copy(alpha = 0.85f),
                detail = Color(0xFF6B4C35),
                strokeWidth = 3.2f
            )
        } else {
            PiecePalette(
                fillTop = Color(0xFF473226),
                fillMid = Color(0xFF342219),
                fillBottom = Color(0xFF231610),
                rim = Color(0xFFE5D4BE),
                innerShade = Color(0xFF160D09).copy(alpha = 0.65f),
                topHighlight = Color(0xFF8B6852).copy(alpha = 0.50f),
                detail = Color(0xFFC4A88B),
                strokeWidth = 3.1f
            )
        }
        ChessPieceSet.MINIMAL -> if (isWhite) {
            PiecePalette(
                fillTop = Color(0xFFF0F2F5),
                fillMid = Color(0xFFE4E8EE),
                fillBottom = Color(0xFFD5DCE4),
                rim = Color(0xFF334155),
                innerShade = Color(0xFF94A3B8).copy(alpha = 0.30f),
                topHighlight = Color(0xFFF8FAFC).copy(alpha = 0.70f),
                detail = Color(0xFF64748B),
                strokeWidth = 3.0f
            )
        } else {
            PiecePalette(
                fillTop = Color(0xFF2B3445),
                fillMid = Color(0xFF202736),
                fillBottom = Color(0xFF171D29),
                rim = Color(0xFFCBD5E1),
                innerShade = Color(0xFF0F141C).copy(alpha = 0.55f),
                topHighlight = Color(0xFF64748B).copy(alpha = 0.40f),
                detail = Color(0xFF94A3B8),
                strokeWidth = 3.0f
            )
        }
    }

    Canvas(modifier = modifier.size(pieceSize)) {
        val s = size.minDimension / 100f
        val ox = (size.width - 100f * s) * 0.5f
        val oy = (size.height - 100f * s) * 0.5f

        withTransform({
            translate(left = ox, top = oy)
            scale(scaleX = s, scaleY = s, pivot = Offset.Zero)
        }) {
            if (!liteMode) {
                // Soft contact shadow directly under the pedestal
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x52090D16), Color(0x1E090D16), Color.Transparent),
                        center = Offset(50f, 90.5f),
                        radius = 34f
                    ),
                    topLeft = Offset(17f, 84f),
                    size = Size(66f, 12f)
                )
            }

            val fillBrush = if (liteMode) {
                Brush.verticalGradient(listOf(palette.fillMid, palette.fillMid))
            } else {
                Brush.linearGradient(
                    colors = listOf(palette.fillTop, palette.fillMid, palette.fillBottom),
                    start = Offset(30f, 15f),
                    end = Offset(72f, 88f)
                )
            }
            val stroke = Stroke(width = palette.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val fineStroke = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)

            if (pieceSet == ChessPieceSet.MINIMAL) {
                drawMinimalPiece(kind, fillBrush, palette, stroke, liteMode)
            } else {
                when (kind) {
                    "P" -> drawPawn(fillBrush, palette, stroke, fineStroke, liteMode)
                    "R" -> drawRook(fillBrush, palette, stroke, fineStroke, liteMode)
                    "N" -> drawKnight(fillBrush, palette, stroke, fineStroke, liteMode)
                    "B" -> drawBishop(fillBrush, palette, stroke, fineStroke, liteMode)
                    "Q" -> drawQueen(fillBrush, palette, stroke, fineStroke, liteMode)
                    "K" -> drawKing(fillBrush, palette, stroke, fineStroke, liteMode)
                }
            }
        }
    }
}

private fun DrawScope.drawShapeWithShading(
    path: Path,
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    liteMode: Boolean
) {
    drawPath(path, brush = fillBrush, style = Fill)
    if (!liteMode) {
        // Subtle inner edge shade
        drawPath(
            path = path,
            color = palette.innerShade,
            style = Stroke(width = stroke.width + 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    drawPath(path, color = palette.rim, style = stroke)
}

private fun DrawScope.drawPedestal(
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    fineStroke: Stroke,
    liteMode: Boolean,
    topY: Float = 74f
) {
    val base = Path().apply {
        moveTo(23f, 88f)
        lineTo(77f, 88f)
        lineTo(77f, 82f)
        lineTo(70f, topY)
        lineTo(30f, topY)
        lineTo(23f, 82f)
        close()
    }
    drawShapeWithShading(base, fillBrush, palette, stroke, liteMode)
    drawLine(palette.detail, Offset(27f, 81f), Offset(73f, 81f), strokeWidth = fineStroke.width, cap = StrokeCap.Round)
    if (!liteMode) {
        drawLine(palette.topHighlight, Offset(32f, topY + 2f), Offset(68f, topY + 2f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawPawn(
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    fineStroke: Stroke,
    liteMode: Boolean
) {
    val body = Path().apply {
        moveTo(32f, 75f)
        quadraticTo(41f, 60f, 43f, 45f)
        lineTo(57f, 45f)
        quadraticTo(59f, 60f, 68f, 75f)
        close()
    }
    drawShapeWithShading(body, fillBrush, palette, stroke, liteMode)
    drawPedestal(fillBrush, palette, stroke, fineStroke, liteMode, topY = 74f)

    val collar = Path().apply {
        moveTo(37f, 45f)
        lineTo(63f, 45f)
        lineTo(61f, 40f)
        lineTo(39f, 40f)
        close()
    }
    drawPath(collar, brush = fillBrush, style = Fill)
    drawPath(collar, color = palette.rim, style = fineStroke)

    drawCircle(brush = fillBrush, radius = 13.5f, center = Offset(50f, 28f))
    if (!liteMode) {
        drawCircle(
            color = palette.topHighlight,
            radius = 4.5f,
            center = Offset(45.5f, 23f)
        )
    }
    drawCircle(color = palette.rim, radius = 13.5f, center = Offset(50f, 28f), style = stroke)
}

private fun DrawScope.drawRook(
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    fineStroke: Stroke,
    liteMode: Boolean
) {
    val tower = Path().apply {
        moveTo(31f, 75f)
        lineTo(35f, 36f)
        lineTo(65f, 36f)
        lineTo(69f, 75f)
        close()
    }
    drawShapeWithShading(tower, fillBrush, palette, stroke, liteMode)

    val crown = Path().apply {
        moveTo(28f, 36f)
        lineTo(28f, 18f)
        lineTo(37f, 18f)
        lineTo(37f, 25f)
        lineTo(45f, 25f)
        lineTo(45f, 18f)
        lineTo(55f, 18f)
        lineTo(55f, 25f)
        lineTo(63f, 25f)
        lineTo(63f, 18f)
        lineTo(72f, 18f)
        lineTo(72f, 36f)
        close()
    }
    drawShapeWithShading(crown, fillBrush, palette, stroke, liteMode)

    if (!liteMode) {
        drawLine(palette.topHighlight, Offset(30f, 20f), Offset(35f, 20f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        drawLine(palette.topHighlight, Offset(47f, 20f), Offset(53f, 20f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        drawLine(palette.topHighlight, Offset(65f, 20f), Offset(70f, 20f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    }
    drawLine(palette.detail, Offset(34f, 42f), Offset(66f, 42f), strokeWidth = fineStroke.width, cap = StrokeCap.Round)
    drawPedestal(fillBrush, palette, stroke, fineStroke, liteMode, topY = 74f)
}

private fun DrawScope.drawKnight(
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    fineStroke: Stroke,
    liteMode: Boolean
) {
    val horse = Path().apply {
        moveTo(31f, 75f)
        cubicTo(31f, 56f, 35f, 34f, 46f, 22f)
        lineTo(49f, 14f)
        lineTo(55f, 20f)
        lineTo(61f, 14f)
        lineTo(63f, 23f)
        cubicTo(74f, 28f, 78f, 38f, 74f, 46f)
        lineTo(63f, 48f)
        cubicTo(59f, 48f, 55f, 44f, 52f, 43f)
        cubicTo(55f, 53f, 64f, 60f, 68f, 75f)
        close()
    }
    drawShapeWithShading(horse, fillBrush, palette, stroke, liteMode)

    if (!liteMode) {
        drawLine(palette.topHighlight, Offset(43f, 28f), Offset(37f, 50f), strokeWidth = 2.0f, cap = StrokeCap.Round)
    }
    drawCircle(color = palette.detail, radius = 2.3f, center = Offset(58f, 31f))
    drawLine(palette.detail, Offset(40f, 36f), Offset(37f, 62f), strokeWidth = fineStroke.width, cap = StrokeCap.Round)
    drawPedestal(fillBrush, palette, stroke, fineStroke, liteMode, topY = 74f)
}

private fun DrawScope.drawBishop(
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    fineStroke: Stroke,
    liteMode: Boolean
) {
    val stem = Path().apply {
        moveTo(32f, 75f)
        quadraticTo(40f, 61f, 41f, 50f)
        lineTo(59f, 50f)
        quadraticTo(60f, 61f, 68f, 75f)
        close()
    }
    drawShapeWithShading(stem, fillBrush, palette, stroke, liteMode)

    val mitre = Path().apply {
        moveTo(39f, 48f)
        cubicTo(34f, 35f, 42f, 21f, 50f, 19f)
        cubicTo(58f, 21f, 66f, 35f, 61f, 48f)
        close()
    }
    drawShapeWithShading(mitre, fillBrush, palette, stroke, liteMode)

    if (!liteMode) {
        drawCircle(color = palette.topHighlight, radius = 3.2f, center = Offset(45f, 28f))
    }
    drawLine(palette.detail, Offset(44f, 38f), Offset(56f, 27f), strokeWidth = 2.8f, cap = StrokeCap.Round)
    drawCircle(brush = fillBrush, radius = 4.5f, center = Offset(50f, 14f))
    drawCircle(color = palette.rim, radius = 4.5f, center = Offset(50f, 14f), style = fineStroke)
    drawLine(palette.detail, Offset(38f, 50f), Offset(62f, 50f), strokeWidth = 3f, cap = StrokeCap.Round)
    drawPedestal(fillBrush, palette, stroke, fineStroke, liteMode, topY = 74f)
}

private fun DrawScope.drawQueen(
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    fineStroke: Stroke,
    liteMode: Boolean
) {
    val crownBody = Path().apply {
        moveTo(32f, 75f)
        lineTo(25f, 29f)
        lineTo(38f, 44f)
        lineTo(43f, 22f)
        lineTo(50f, 42f)
        lineTo(57f, 22f)
        lineTo(62f, 44f)
        lineTo(75f, 29f)
        lineTo(68f, 75f)
        close()
    }
    drawShapeWithShading(crownBody, fillBrush, palette, stroke, liteMode)

    val tips = listOf(
        Offset(24f, 26f),
        Offset(43f, 19f),
        Offset(57f, 19f),
        Offset(76f, 26f)
    )
    tips.forEach { pt ->
        drawCircle(brush = fillBrush, radius = 3.6f, center = pt)
        if (!liteMode) {
            drawCircle(color = palette.topHighlight, radius = 1.4f, center = Offset(pt.x - 0.8f, pt.y - 0.8f))
        }
        drawCircle(color = palette.rim, radius = 3.6f, center = pt, style = fineStroke)
    }

    drawLine(palette.detail, Offset(34f, 66f), Offset(66f, 66f), strokeWidth = fineStroke.width, cap = StrokeCap.Round)
    drawPedestal(fillBrush, palette, stroke, fineStroke, liteMode, topY = 74f)
}

private fun DrawScope.drawKing(
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    fineStroke: Stroke,
    liteMode: Boolean
) {
    drawLine(palette.rim, Offset(50f, 8f), Offset(50f, 24f), strokeWidth = 4.2f, cap = StrokeCap.Round)
    drawLine(palette.rim, Offset(43f, 14f), Offset(57f, 14f), strokeWidth = 4.0f, cap = StrokeCap.Round)
    drawLine(palette.fillTop, Offset(50f, 9f), Offset(50f, 23f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    drawLine(palette.fillTop, Offset(44f, 14f), Offset(56f, 14f), strokeWidth = 1.8f, cap = StrokeCap.Round)

    val kingBody = Path().apply {
        moveTo(32f, 75f)
        lineTo(29f, 42f)
        cubicTo(24f, 28f, 43f, 24f, 50f, 34f)
        cubicTo(57f, 24f, 76f, 28f, 71f, 42f)
        lineTo(68f, 75f)
        close()
    }
    drawShapeWithShading(kingBody, fillBrush, palette, stroke, liteMode)

    if (!liteMode) {
        drawCircle(color = palette.topHighlight, radius = 3.2f, center = Offset(38f, 33f))
    }
    drawLine(palette.detail, Offset(50f, 34f), Offset(50f, 66f), strokeWidth = fineStroke.width, cap = StrokeCap.Round)
    drawLine(palette.detail, Offset(34f, 66f), Offset(66f, 66f), strokeWidth = fineStroke.width, cap = StrokeCap.Round)
    drawPedestal(fillBrush, palette, stroke, fineStroke, liteMode, topY = 74f)
}

private fun DrawScope.drawMinimalPiece(
    kind: String,
    fillBrush: Brush,
    palette: PiecePalette,
    stroke: Stroke,
    liteMode: Boolean
) {
    // Geometric minimalist chess emblems
    val body = Path().apply {
        when (kind) {
            "P" -> {
                moveTo(35f, 82f); lineTo(65f, 82f); lineTo(55f, 46f); lineTo(45f, 46f); close()
            }
            "R" -> {
                moveTo(30f, 82f); lineTo(70f, 82f); lineTo(66f, 24f); lineTo(34f, 24f); close()
            }
            "N" -> {
                moveTo(32f, 82f); lineTo(68f, 82f); lineTo(58f, 44f); lineTo(72f, 38f); lineTo(52f, 18f); lineTo(36f, 42f); close()
            }
            "B" -> {
                moveTo(32f, 82f); lineTo(68f, 82f); lineTo(50f, 18f); close()
            }
            "Q" -> {
                moveTo(30f, 82f); lineTo(70f, 82f); lineTo(76f, 26f); lineTo(50f, 42f); lineTo(24f, 26f); close()
            }
            else -> {
                moveTo(30f, 82f); lineTo(70f, 82f); lineTo(72f, 32f); lineTo(28f, 32f); close()
            }
        }
    }
    drawShapeWithShading(body, fillBrush, palette, stroke, liteMode)
    if (kind == "P") {
        drawCircle(brush = fillBrush, radius = 12f, center = Offset(50f, 32f))
        drawCircle(color = palette.rim, radius = 12f, center = Offset(50f, 32f), style = stroke)
    } else if (kind == "K") {
        drawLine(palette.rim, Offset(50f, 12f), Offset(50f, 28f), strokeWidth = 3.5f, cap = StrokeCap.Round)
        drawLine(palette.rim, Offset(42f, 19f), Offset(58f, 19f), strokeWidth = 3.5f, cap = StrokeCap.Round)
    } else if (kind == "R") {
        drawRoundRect(
            brush = fillBrush,
            topLeft = Offset(28f, 16f),
            size = Size(44f, 12f),
            cornerRadius = CornerRadius(3f, 3f)
        )
        drawRoundRect(
            color = palette.rim,
            topLeft = Offset(28f, 16f),
            size = Size(44f, 12f),
            cornerRadius = CornerRadius(3f, 3f),
            style = stroke
        )
    }
}
