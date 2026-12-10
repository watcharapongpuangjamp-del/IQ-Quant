package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.BacktestRunEntity
import com.example.domain.ConnectionState
import com.example.ui.components.DecisionBadge
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.MetricPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AiCyan
import com.example.ui.theme.AiCyanDim
import com.example.ui.theme.AmberPractice
import com.example.ui.theme.AmberPracticeDim
import com.example.ui.theme.CallEmerald
import com.example.ui.theme.CallEmeraldDim
import com.example.ui.theme.ElevatedCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PutCrimson
import com.example.ui.theme.PutCrimsonDim
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingUiState
import com.example.ui.viewmodel.TradingViewModel

@Composable
fun AssetsBacktestScreen(
    state: TradingUiState,
    savedBacktests: List<BacktestRunEntity>,
    onRefreshAllocations: (scanAllTf: Boolean) -> Unit,
    onToggleOtcFilter: (otcOnly: Boolean) -> Unit,
    onSelectAssetForTerminal: (symbol: String, timeframe: String) -> Unit,
    onRunBacktest: (symbol: String, timeframe: String, strategyId: String, candleCount: Int, stake: Double, payout: Double) -> Unit,
) {
    var btSymbol by remember(state.selectedSymbol) { mutableStateOf(state.selectedSymbol) }
    var btTimeframe by remember(state.selectedTimeframe) { mutableStateOf(state.selectedTimeframe) }
    var btStrategy by remember { mutableStateOf("regime_adaptive") }
    var btCandles by remember { mutableStateOf(240) }
    var btPayout by remember { mutableStateOf(88.0) }

    var expandedSymbol by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // OTC Volatility & Session Scanner Header + Ranked List
        item {
            val report = state.otcScanReport
            val sessionTitle = report?.sessionWindow?.takeIf { it.isNotBlank() } ?: "สแกนตามช่วงเวลา ICT (UTC+7)"
            val scannedTfs = report?.scannedTimeframes?.joinToString("/")?.ifBlank { state.selectedTimeframe } ?: state.selectedTimeframe

            TerminalCard(borderColor = AiCyan.copy(alpha = 0.45f)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = AiCyan)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("สแกนและแนะนำสินทรัพย์ OTC 24/7", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "$sessionTitle • TF: $scannedTfs",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AiCyan,
                                    fontFamily = JetBrainsMonoFamily,
                                )
                            }
                        }
                        IconButton(
                            onClick = { onRefreshAllocations(false) },
                            enabled = !state.isScanningOtc,
                            modifier = Modifier.size(48.dp).testTag("refresh_allocations_button"),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "รีเฟรชผลสแกน OTC", tint = AiCyan)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = state.otcOnlyFilter,
                            onClick = { onToggleOtcFilter(true) },
                            label = { Text("OTC 24/7 เท่านั้น", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("filter_otc_only"),
                        )
                        FilterChip(
                            selected = !state.otcOnlyFilter,
                            onClick = { onToggleOtcFilter(false) },
                            label = { Text("รวม Binary", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("filter_all_assets"),
                        )
                    }

                    Button(
                        onClick = { onRefreshAllocations(true) },
                        enabled = !state.isScanningOtc && state.connectionState == ConnectionState.CONNECTED,
                        colors = ButtonDefaults.buttonColors(containerColor = AiCyan, contentColor = ObsidianCanvas),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("scan_all_tf_button"),
                    ) {
                        Icon(Icons.Filled.Timeline, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.isScanningOtc) "กำลังสแกนความผันผวน & สถิติทุก TF..." else "สแกนทุก TF (1m–15m) เพื่อหาคู่เงินที่ดีที่สุด",
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    AnimatedVisibility(visible = state.isScanningOtc) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = AiCyan,
                            trackColor = ElevatedCard,
                        )
                    }

                    if (state.recommendedAssets.isEmpty()) {
                        Text(
                            text = "เชื่อมต่อ Custom Python FastAPI Server เพื่อสแกนความผันผวน (ATR%, Wick Noise) และสถิติย้อนหลังตามช่วงเวลาจริง (Fail-Closed)",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        state.recommendedAssets.take(7).forEachIndexed { idx, asset ->
                            val isExpanded = expandedSymbol == asset.symbol || idx == 0
                            val (volColor, volBg) = when (asset.volatilityZone) {
                                "OPTIMAL" -> CallEmerald to CallEmeraldDim
                                "HIGH_RISK" -> PutCrimson to PutCrimsonDim
                                "LOW_SQUEEZE" -> AmberPractice to AmberPracticeDim
                                else -> AiCyan to AiCyanDim
                            }
                            Surface(
                                onClick = {
                                    expandedSymbol = if (expandedSymbol == asset.symbol) null else asset.symbol
                                },
                                color = if (idx == 0) AiCyanDim.copy(alpha = 0.40f) else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (idx == 0) AiCyan else SubtleBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("recommended_asset_${asset.symbol}"),
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "#${idx + 1} ${asset.symbol}",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Surface(
                                                color = ElevatedCard,
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(1.dp, SubtleBorder),
                                            ) {
                                                Text(
                                                    text = asset.recommendedTimeframe,
                                                    color = AiCyan,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFamily,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Surface(color = volBg, shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = asset.volatilityZone,
                                                    color = volColor,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        DecisionBadge(asset.signalPreview)
                                    }

                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            text = "Score: ${asset.suitabilityScore}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = AiCyan,
                                        )
                                        Text(
                                            text = "Hist WR: ${"%.1f".format(asset.historicalWinRate * 100)}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (asset.historicalWinRate >= 0.55) CallEmerald else AmberPractice,
                                        )
                                        Text(
                                            text = "Payout: ${asset.payoutPercent.toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = CallEmerald,
                                        )
                                    }

                                    AnimatedVisibility(visible = isExpanded) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                MetricPill(
                                                    "ATR%",
                                                    "${"%.3f".format(asset.atrPct)}%",
                                                    volColor,
                                                    Modifier.weight(1f),
                                                )
                                                MetricPill(
                                                    "Session WR",
                                                    "${"%.1f".format(asset.sessionWinRate * 100)}%",
                                                    AiCyan,
                                                    Modifier.weight(1f),
                                                )
                                                MetricPill(
                                                    "PF (n=${asset.historicalSampleCount})",
                                                    "${"%.2f".format(asset.historicalProfitFactor)}",
                                                    if (asset.historicalProfitFactor >= 1.2) CallEmerald else TextSecondary,
                                                    Modifier.weight(1f),
                                                )
                                            }
                                            Text(
                                                text = "Noise Wick/Body: ${"%.2f".format(asset.wickToBodyRatio)} | จัดสรรพอร์ต: ${asset.allocationWeight}% | กลยุทธ์: ${asset.recommendedStrategy} (${asset.marketRegime})",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                            )
                                        }
                                    }

                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                btSymbol = asset.symbol
                                                btTimeframe = asset.recommendedTimeframe
                                                btPayout = asset.payoutPercent
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("load_backtest_${asset.symbol}"),
                                        ) {
                                            Text("ส่งเข้า Backtest")
                                        }
                                        Button(
                                            onClick = {
                                                btSymbol = asset.symbol
                                                btTimeframe = asset.recommendedTimeframe
                                                onSelectAssetForTerminal(asset.symbol, asset.recommendedTimeframe)
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = CallEmerald, contentColor = ObsidianCanvas),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("open_terminal_${asset.symbol}"),
                                        ) {
                                            Text("เปิดใน Terminal", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Backtest Runner
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("เลือกสินทรัพย์เพื่อทดสอบย้อนหลัง (Walk-Forward Backtest)", style = MaterialTheme.typography.titleMedium)

                    Text("1) สินทรัพย์ (Asset)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TradingViewModel.SUPPORTED_ASSETS.forEach { sym ->
                            FilterChip(
                                selected = btSymbol == sym,
                                onClick = { btSymbol = sym },
                                label = { Text(sym, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("bt_asset_$sym"),
                            )
                        }
                    }

                    Text("2) กลยุทธ์และกรอบเวลา (Strategy & Timeframe)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val strats = state.strategies.ifEmpty { emptyList() }
                        val strategyIds = if (strats.isNotEmpty()) strats.map { it.id to it.name } else listOf(
                            "regime_adaptive" to "Regime Adaptive",
                            "ema_trend" to "EMA Trend",
                            "rsi_reversal" to "RSI Reversal",
                            "macd_momentum" to "MACD Momentum",
                            "bb_mean_reversion" to "BB Mean Rev",
                            "breakout_detection" to "Breakout",
                        )
                        strategyIds.forEach { (id, label) ->
                            FilterChip(
                                selected = btStrategy == id,
                                onClick = { btStrategy = id },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("1m", "2m", "5m", "15m").forEach { tf ->
                            FilterChip(
                                selected = btTimeframe == tf,
                                onClick = { btTimeframe = tf },
                                label = { Text(tf, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                        listOf(180, 300, 500).forEach { bars ->
                            FilterChip(
                                selected = btCandles == bars,
                                onClick = { btCandles = bars },
                                label = { Text("$bars Bars", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    Button(
                        onClick = { onRunBacktest(btSymbol, btTimeframe, btStrategy, btCandles, state.stakeAmount, btPayout) },
                        enabled = !state.isBusy && state.connectionState == ConnectionState.CONNECTED,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("run_backtest_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = AiCyan, contentColor = ObsidianCanvas),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("รัน Backtest ($btSymbol • $btTimeframe)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Current Backtest Result
        state.backtestResult?.let { bt ->
            item {
                TerminalCard(borderColor = if (bt.netPnl >= 0) CallEmerald.copy(alpha = 0.55f) else PutCrimson.copy(alpha = 0.55f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("ผลทดสอบย้อนหลัง: ${bt.symbol} (${bt.strategyId})", style = MaterialTheme.typography.titleMedium)
                        EquityCurveChart(points = bt.equityCurve)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("Win Rate", "${"%.1f".format(bt.winRate * 100)}%", CallEmerald, Modifier.weight(1f))
                            MetricPill("OOS Win Rate", "${"%.1f".format(bt.walkForwardOosWinRate * 100)}%", AiCyan, Modifier.weight(1f))
                            MetricPill(
                                "Net P&L",
                                "${"%+.2f".format(bt.netPnl)}$",
                                if (bt.netPnl >= 0) CallEmerald else PutCrimson,
                                Modifier.weight(1f),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("Profit Factor", "${"%.2f".format(bt.profitFactor)}", modifier = Modifier.weight(1f))
                            MetricPill("Max Drawdown", "${"%.2f".format(bt.maxDrawdown)}$", AmberPractice, Modifier.weight(1f))
                            MetricPill("Trades", "${bt.totalTrades}", modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Saved Local Room Backtest History
        if (savedBacktests.isNotEmpty()) {
            item {
                Text("ประวัติ Backtest ที่บันทึกใน Room", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            }
            items(savedBacktests.take(8)) { run ->
                TerminalCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("${run.symbol} • ${run.strategyId} (${run.timeframe})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                            Text(
                                "Trades: ${run.totalTrades} | WR: ${"%.1f".format(run.winRate * 100)}% | OOS: ${"%.1f".format(run.walkForwardOosWinRate * 100)}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                        Text(
                            text = "${"%+.2f".format(run.netPnl)}$",
                            color = if (run.netPnl >= 0) CallEmerald else PutCrimson,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun TextPrimaryColorFallback() = MaterialTheme.colorScheme.onSurface
