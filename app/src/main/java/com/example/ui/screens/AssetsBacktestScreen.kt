package com.example.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.example.ui.theme.CallEmerald
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PutCrimson
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingUiState
import com.example.ui.viewmodel.TradingViewModel

@Composable
fun AssetsBacktestScreen(
    state: TradingUiState,
    savedBacktests: List<BacktestRunEntity>,
    onRefreshAllocations: () -> Unit,
    onSelectAssetForTerminal: (String) -> Unit,
    onRunBacktest: (symbol: String, timeframe: String, strategyId: String, candleCount: Int, stake: Double, payout: Double) -> Unit,
) {
    var btSymbol by remember(state.selectedSymbol) { mutableStateOf(state.selectedSymbol) }
    var btTimeframe by remember(state.selectedTimeframe) { mutableStateOf(state.selectedTimeframe) }
    var btStrategy by remember { mutableStateOf("regime_adaptive") }
    var btCandles by remember { mutableStateOf(240) }
    var btPayout by remember { mutableStateOf(88.0) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Auto Asset Allocation Header
        item {
            TerminalCard(borderColor = AiCyan.copy(alpha = 0.45f)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = AiCyan)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("จัดสรรและแนะนำสินทรัพย์อัตโนมัติ", style = MaterialTheme.typography.titleMedium)
                                Text("สแกน Binary & OTC 24/7 ตาม Payout, Regime และ Expectancy", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            }
                        }
                        IconButton(
                            onClick = onRefreshAllocations,
                            modifier = Modifier.testTag("refresh_allocations_button"),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "รีเฟรชอันดับสินทรัพย์", tint = AiCyan)
                        }
                    }

                    if (state.recommendedAssets.isEmpty()) {
                        Text(
                            text = "เชื่อมต่อ FastAPI Server เพื่อดูการจัดอันดับสินทรัพย์ Binary และ OTC 24/7 แบบเรียลไทม์",
                            color = TextMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        state.recommendedAssets.take(6).forEachIndexed { idx, asset ->
                            Surface(
                                onClick = {
                                    btSymbol = asset.symbol
                                    onSelectAssetForTerminal(asset.symbol)
                                },
                                color = if (idx == 0) AiCyanDim.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (idx == 0) AiCyan else SubtleBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("recommended_asset_${asset.symbol}"),
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                            Spacer(Modifier.width(8.dp))
                                            Surface(
                                                color = if (asset.isOtc) AiCyanDim else MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(6.dp),
                                            ) {
                                                Text(
                                                    text = if (asset.isOpen247) "OTC 24/7" else "BINARY",
                                                    color = if (asset.isOtc) AiCyan else TextSecondary,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        DecisionBadge(asset.signalPreview)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Payout: ${asset.payoutPercent.toInt()}%", style = MaterialTheme.typography.labelMedium, color = CallEmerald)
                                        Text("จัดสรรพอร์ต: ${asset.allocationWeight}%", style = MaterialTheme.typography.labelMedium, color = AiCyan)
                                        Text("Score: ${asset.suitabilityScore}", style = MaterialTheme.typography.labelMedium, color = TextPrimaryColorFallback())
                                    }
                                    Text(asset.reason, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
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

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("1m", "5m", "15m").forEach { tf ->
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
