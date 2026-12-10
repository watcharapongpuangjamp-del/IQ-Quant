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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.AccountMode
import com.example.domain.ConnectionState
import com.example.ui.components.CandlestickTerminalChart
import com.example.ui.components.DecisionBadge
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
fun TerminalScreen(
    state: TradingUiState,
    onSelectAsset: (String) -> Unit,
    onSelectTimeframe: (String) -> Unit,
    onSelectAssetAndTimeframe: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onUpdateStake: (Double, Int) -> Unit,
    onExecuteOrder: () -> Unit,
    onOpenConnectionSetup: () -> Unit,
    onOpenOtcScanner: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        if (state.connectionState != ConnectionState.CONNECTED) {
            item {
                TerminalCard(borderColor = AmberPractice.copy(alpha = 0.65f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = "Server disconnected warning",
                                tint = AmberPractice,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Custom FastAPI Server ยังไม่เชื่อมต่อ (Fail-Closed)",
                                style = MaterialTheme.typography.titleMedium,
                                color = AmberPractice,
                            )
                        }
                        Text(
                            text = state.statusBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Button(
                            onClick = onOpenConnectionSetup,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_connection_setup_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = AiCyan, contentColor = ObsidianCanvas),
                        ) {
                            Text("ตั้งค่า & เชื่อมต่อ Python FastAPI Server", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        val topOtc = state.otcScanReport?.recommendations?.firstOrNull()
        if (topOtc != null && state.connectionState == ConnectionState.CONNECTED) {
            item {
                AnimatedVisibility(visible = true) {
                    TerminalCard(borderColor = AiCyan.copy(alpha = 0.55f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = AiCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Best OTC Pick • ${state.otcScanReport.sessionWindow}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AiCyan,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = "Score ${topOtc.suitabilityScore}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = CallEmerald,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                text = "#1 ${topOtc.symbol} (${topOtc.recommendedTimeframe}) • Vol ${topOtc.volatilityZone} • Hist WR ${"%.1f".format(topOtc.historicalWinRate * 100)}% • Payout ${topOtc.payoutPercent.toInt()}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onOpenOtcScanner,
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("terminal_open_scanner_button"),
                                ) {
                                    Text("ดูอันดับ OTC")
                                }
                                Button(
                                    onClick = { onSelectAssetAndTimeframe(topOtc.symbol, topOtc.recommendedTimeframe) },
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("terminal_apply_top_otc_button"),
                                    colors = ButtonDefaults.buttonColors(containerColor = AiCyan, contentColor = ObsidianCanvas),
                                ) {
                                    Text("สลับไปคู่เงินนี้", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Asset & Timeframe Selector Bar
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = state.selectedSymbol,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontFamily = JetBrainsMonoFamily,
                                )
                                if (state.selectedSymbol.endsWith("-OTC")) {
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        color = AiCyanDim,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, AiCyan.copy(alpha = 0.5f)),
                                    ) {
                                        Text(
                                            text = "OTC 24/7",
                                            color = AiCyan,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = state.indicators?.let {
                                    "Price: ${"%.5f".format(it.close)} • Regime: ${it.marketRegime}"
                                } ?: "รอข้อมูลแท่งเทียนจากเซิร์ฟเวอร์",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                        }
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(48.dp).testTag("refresh_terminal_button"),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "รีเฟรชข้อมูลกราฟและสัญญาณ", tint = AiCyan)
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TradingViewModel.SUPPORTED_ASSETS.forEach { sym ->
                            FilterChip(
                                selected = state.selectedSymbol == sym,
                                onClick = { onSelectAsset(sym) },
                                label = { Text(sym, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("asset_chip_$sym"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AiCyanDim,
                                    selectedLabelColor = AiCyan,
                                ),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TradingViewModel.TIMEFRAMES.forEach { tf ->
                            FilterChip(
                                selected = state.selectedTimeframe == tf,
                                onClick = { onSelectTimeframe(tf) },
                                label = { Text(tf, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("tf_chip_$tf"),
                            )
                        }
                    }
                }
            }
        }

        // Candlestick Chart & Live WebSocket Channels
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("กราฟแท่งเทียน & แนวรับ/ต้าน", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (state.wsMarketConnected || state.wsSignalsConnected) "WS LIVE" else "REST SYNC",
                            color = if (state.wsMarketConnected || state.wsSignalsConnected) CallEmerald else TextMuted,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ws_status_strip"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            "MKT" to state.wsMarketConnected,
                            "SIG" to state.wsSignalsConnected,
                            "TRD" to state.wsTradingConnected,
                            "SYS" to state.wsSystemConnected,
                        ).forEach { (label, active) ->
                            Surface(
                                color = if (active) CallEmerald.copy(alpha = 0.16f) else ObsidianCanvas,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, if (active) CallEmerald else SubtleBorder),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = if (active) "$label • ON" else "$label • OFF",
                                    color = if (active) CallEmerald else TextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    CandlestickTerminalChart(candles = state.candles, indicators = state.indicators)
                }
            }
        }

        // AI Signal Intelligence Card
        item {
            val sig = state.currentSignal
            TerminalCard(
                borderColor = when (sig?.decision) {
                    "CALL" -> CallEmerald.copy(alpha = 0.55f)
                    "PUT" -> PutCrimson.copy(alpha = 0.55f)
                    else -> SubtleBorder
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("AI Signal Intelligence", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = sig?.let { "Strategy: ${it.strategy} • ${it.modelVersion}" } ?: "ยังไม่มีสัญญาณล่าสุด",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                        DecisionBadge(decision = sig?.decision ?: "NO_TRADE")
                    }

                    if (sig != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricPill(
                                label = "Probability (Calibrated)",
                                value = "${"%.1f".format(sig.probability * 100)}%",
                                valueColor = if (sig.probability >= 0.56) CallEmerald else AmberPractice,
                                modifier = Modifier.weight(1f),
                            )
                            MetricPill(
                                label = "Evidence Confidence",
                                value = "${"%.1f".format(sig.confidence * 100)}%",
                                valueColor = AiCyan,
                                modifier = Modifier.weight(1f),
                            )
                            MetricPill(
                                label = "Risk Score",
                                value = "${"%.2f".format(sig.riskScore)}",
                                valueColor = if (sig.riskScore <= 0.45) CallEmerald else PutCrimson,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        LinearProgressIndicator(
                            progress = { sig.probability.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = when (sig.decision) {
                                "CALL" -> CallEmerald
                                "PUT" -> PutCrimson
                                else -> AmberPractice
                            },
                        )

                        if (sig.supportingEvidence.isNotEmpty()) {
                            Text("เหตุผลสนับสนุน (Supporting Evidence):", style = MaterialTheme.typography.labelMedium, color = CallEmerald)
                            sig.supportingEvidence.take(4).forEach { ev ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = CallEmerald, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(ev, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                }
                            }
                        }

                        if (sig.contradictingEvidence.isNotEmpty()) {
                            Text("ปัจจัยคัดค้าน / เงื่อนไขเตือน:", style = MaterialTheme.typography.labelMedium, color = AmberPractice)
                            sig.contradictingEvidence.take(4).forEach { ev ->
                                Text("• $ev", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                            }
                        }
                    }
                }
            }
        }

        // Technical Indicators Matrix
        item {
            val ind = state.indicators
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("อินดิเคเตอร์เชิงปริมาณ (Closed Candle Confirmed)", style = MaterialTheme.typography.titleMedium)
                    if (ind == null) {
                        Text("ยังไม่มีข้อมูลอินดิเคเตอร์", color = TextMuted, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("RSI (14)", "%.1f".format(ind.rsi14), modifier = Modifier.weight(1f))
                            MetricPill("ADX (14)", "%.1f".format(ind.adx14), modifier = Modifier.weight(1f))
                            MetricPill("Stoch %K", "%.1f".format(ind.stochK), modifier = Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("EMA 9", "%.5f".format(ind.ema9), modifier = Modifier.weight(1f))
                            MetricPill("EMA 21", "%.5f".format(ind.ema21), modifier = Modifier.weight(1f))
                            MetricPill("EMA 50", "%.5f".format(ind.ema50), modifier = Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("MACD Hist", "%.5f".format(ind.macdHistogram), modifier = Modifier.weight(1f))
                            MetricPill("ATR Vol %", "%.3f%%".format(ind.volatilityPct), modifier = Modifier.weight(1f))
                            MetricPill("VWAP", ind.vwap?.let { "%.4f".format(it) } ?: "N/A (OTC)", modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Quick Execution Bar (Gated by Risk Engine)
        item {
            TerminalCard(
                borderColor = if (state.accountMode == AccountMode.REAL) PutCrimson.copy(alpha = 0.7f) else AiCyan.copy(alpha = 0.45f),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "ส่งคำสั่งผ่าน Risk Gate (${state.accountMode.name})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Shield, contentDescription = "Risk Gate active", tint = CallEmerald, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("11-Stage", style = MaterialTheme.typography.labelSmall, color = CallEmerald)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5.0, 10.0, 25.0, 50.0).forEach { stake ->
                            OutlinedButton(
                                onClick = { onUpdateStake(stake, state.expirySeconds) },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("stake_btn_${stake.toInt()}"),
                                border = BorderStroke(
                                    1.dp,
                                    if (state.stakeAmount == stake) AiCyan else SubtleBorder,
                                ),
                            ) {
                                Text("$${stake.toInt()}", fontFamily = JetBrainsMonoFamily)
                            }
                        }
                    }

                    Button(
                        onClick = onExecuteOrder,
                        enabled = !state.isBusy && state.connectionState == ConnectionState.CONNECTED && !state.riskConfig.emergencyStopActive,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("execute_trade_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.accountMode == AccountMode.REAL) PutCrimson else CallEmerald,
                            contentColor = ObsidianCanvas,
                        ),
                    ) {
                        Icon(Icons.Filled.Bolt, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "รัน 11-Stage Order (${state.accountMode.name} • $${"%.0f".format(state.stakeAmount)})",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
