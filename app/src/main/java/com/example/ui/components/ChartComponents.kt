package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.remote.CandleDto
import com.example.data.remote.IndicatorSnapshotDto
import com.example.ui.theme.AiCyan
import com.example.ui.theme.AmberPractice
import com.example.ui.theme.AmberPracticeDim
import com.example.ui.theme.CallEmerald
import com.example.ui.theme.CallEmeraldDim
import com.example.ui.theme.ElevatedCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PutCrimson
import com.example.ui.theme.PutCrimsonDim
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun DecisionBadge(decision: String, modifier: Modifier = Modifier) {
    val (bg, fg, label) = when (decision.uppercase()) {
        "CALL" -> Triple(CallEmeraldDim, CallEmerald, "CALL ▲")
        "PUT" -> Triple(PutCrimsonDim, PutCrimson, "PUT ▼")
        else -> Triple(AmberPracticeDim, AmberPractice, "NO TRADE ⏸")
    }
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.55f)),
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
fun TerminalCard(
    modifier: Modifier = Modifier,
    borderColor: Color = SubtleBorder,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ElevatedCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(modifier = Modifier.padding(14.dp)) {
            content()
        }
    }
}

@Composable
fun CandlestickTerminalChart(
    candles: List<CandleDto>,
    indicators: IndicatorSnapshotDto?,
    modifier: Modifier = Modifier,
) {
    val visible = candles.takeLast(48)
    if (visible.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(210.dp)
                .background(ElevatedCard, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "ยังไม่มีข้อมูลแท่งเทียน — กรุณาเชื่อมต่อ FastAPI Server แล้วกดรีเฟรช",
                color = TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .background(Color(0xFF0C1118), RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp, vertical = 12.dp),
        ) {
            val minLow = visible.minOf { it.low }.let { low ->
                if (indicators != null) minOf(low, indicators.supportLevel, indicators.bbLower) else low
            }
            val maxHigh = visible.maxOf { it.high }.let { high ->
                if (indicators != null) maxOf(high, indicators.resistanceLevel, indicators.bbUpper) else high
            }
            val range = (maxHigh - minLow).coerceAtLeast(1e-6)

            fun yFor(price: Double): Float {
                val ratio = ((price - minLow) / range).toFloat()
                return size.height - (ratio * size.height)
            }

            // Subtle horizontal grid
            for (g in 1..3) {
                val gy = size.height * (g / 4f)
                drawLine(
                    color = SubtleBorder.copy(alpha = 0.45f),
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1f,
                )
            }

            // Support & Resistance + BB Bands
            if (indicators != null) {
                val supY = yFor(indicators.supportLevel)
                val resY = yFor(indicators.resistanceLevel)
                drawLine(CallEmerald.copy(alpha = 0.35f), Offset(0f, supY), Offset(size.width, supY), strokeWidth = 1.5f)
                drawLine(PutCrimson.copy(alpha = 0.35f), Offset(0f, resY), Offset(size.width, resY), strokeWidth = 1.5f)
            }

            val slotWidth = size.width / visible.size
            val bodyWidth = (slotWidth * 0.62f).coerceAtLeast(3f)

            // Draw EMA-like moving path across closes
            val emaPath = Path()
            var emaVal = visible.first().close
            val alpha = 2.0 / 10.0
            visible.forEachIndexed { idx, c ->
                emaVal = alpha * c.close + (1.0 - alpha) * emaVal
                val cx = idx * slotWidth + slotWidth / 2f
                val cy = yFor(emaVal)
                if (idx == 0) emaPath.moveTo(cx, cy) else emaPath.lineTo(cx, cy)
            }
            drawPath(emaPath, color = AiCyan.copy(alpha = 0.85f), style = Stroke(width = 2.5f, cap = StrokeCap.Round))

            // Draw candles
            visible.forEachIndexed { idx, c ->
                val cx = idx * slotWidth + slotWidth / 2f
                val isBull = c.close >= c.open
                val color = if (!c.isClosed) AmberPractice else if (isBull) CallEmerald else PutCrimson
                val highY = yFor(c.high)
                val lowY = yFor(c.low)
                val openY = yFor(c.open)
                val closeY = yFor(c.close)

                // Wick
                drawLine(color = color, start = Offset(cx, highY), end = Offset(cx, lowY), strokeWidth = 1.8f)

                // Body
                val topY = minOf(openY, closeY)
                val heightPx = kotlin.math.abs(closeY - openY).coerceAtLeast(2.5f)
                drawRect(
                    color = color,
                    topLeft = Offset(cx - bodyWidth / 2f, topY),
                    size = Size(bodyWidth, heightPx),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LegendDot(color = CallEmerald, text = "Bull / Support")
            LegendDot(color = PutCrimson, text = "Bear / Resistance")
            LegendDot(color = AiCyan, text = "EMA 9")
            LegendDot(color = AmberPractice, text = "Live Bar")
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(8.dp)
                .background(color, RoundedCornerShape(4.dp)),
        )
        Spacer(Modifier.width(5.dp))
        Text(text = text, color = TextMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun EquityCurveChart(points: List<Double>, modifier: Modifier = Modifier) {
    if (points.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(Color(0xFF0C1118), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("รัน Backtest เพื่อสร้าง Equity Curve", color = TextMuted, style = MaterialTheme.typography.labelMedium)
        }
        return
    }
    val positive = points.last() >= 0.0
    val lineColor = if (positive) CallEmerald else PutCrimson

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(130.dp)
            .background(Color(0xFF0C1118), RoundedCornerShape(10.dp))
            .padding(10.dp),
    ) {
        val minV = points.minOrNull() ?: 0.0
        val maxV = points.maxOrNull() ?: 1.0
        val range = (maxV - minV).coerceAtLeast(1e-6)
        val path = Path()
        val fillPath = Path()

        points.forEachIndexed { idx, value ->
            val x = (idx.toFloat() / (points.size - 1)) * size.width
            val y = size.height - (((value - minV) / range).toFloat() * size.height)
            if (idx == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == points.lastIndex) {
                fillPath.lineTo(x, size.height)
                fillPath.close()
            }
        }
        drawPath(
            fillPath,
            brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.25f), Color.Transparent)),
        )
        drawPath(path, color = lineColor, style = Stroke(width = 3f, cap = StrokeCap.Round))
    }
}

@Composable
fun MetricPill(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = Color(0xFF0E141D),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(text = label, color = TextMuted, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                color = valueColor,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}
