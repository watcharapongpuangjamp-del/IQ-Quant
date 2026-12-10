package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ModelTraining
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.ConnectionState
import com.example.ui.components.MetricPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AiCyan
import com.example.ui.theme.AmberPractice
import com.example.ui.theme.CallEmerald
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PutCrimson
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingUiState

@Composable
fun StrategyAiScreen(
    state: TradingUiState,
    onToggleStrategy: (String, Boolean) -> Unit,
    onTrainMl: () -> Unit,
    onRollbackMl: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // ML Model Lifecycle & Calibration Card
        item {
            val ml = state.mlStatus
            TerminalCard(borderColor = AiCyan.copy(alpha = 0.5f)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ML Adaptive Learning & Calibration", style = MaterialTheme.typography.titleMedium)
                    if (ml == null) {
                        Text("เชื่อมต่อ FastAPI Server เพื่อดูสถานะโมเดล ML และ Calibration", color = TextMuted)
                    } else {
                        Text(
                            text = "${ml.algorithm} • ${ml.modelVersion} (${ml.calibrationMethod})",
                            style = MaterialTheme.typography.labelMedium,
                            color = AiCyan,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("OOS Accuracy", "${"%.1f".format(ml.outOfSampleAccuracy * 100)}%", CallEmerald, Modifier.weight(1f))
                            MetricPill("Brier Score", "${"%.3f".format(ml.brierScore)}", modifier = Modifier.weight(1f))
                            MetricPill(
                                "Model Drift",
                                "${"%.3f".format(ml.driftScore)}",
                                if (ml.isDegraded) PutCrimson else CallEmerald,
                                Modifier.weight(1f),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onTrainMl,
                                enabled = !state.isBusy && state.connectionState == ConnectionState.CONNECTED,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("train_ml_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = AiCyan, contentColor = ObsidianCanvas),
                            ) {
                                androidx.compose.material3.Icon(Icons.Filled.ModelTraining, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Train Walk-Forward", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = onRollbackMl,
                                enabled = ml.rollbackAvailableVersion != null && state.connectionState == ConnectionState.CONNECTED,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("rollback_ml_button"),
                            ) {
                                androidx.compose.material3.Icon(Icons.Filled.Restore, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Rollback")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("โมดูลกลยุทธ์อัจฉริยะ (8 Modular Strategies)", style = MaterialTheme.typography.titleMedium)
        }

        if (state.strategies.isEmpty()) {
            item {
                TerminalCard {
                    Text(
                        "ยังไม่มีข้อมูลกลยุทธ์ — เชื่อมต่อเซิร์ฟเวอร์เพื่อโหลดค่าประสิทธิภาพล่าสุด",
                        color = TextMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else {
            items(state.strategies, key = { it.id }) { strat ->
                TerminalCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(strat.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Regimes: ${strat.suitableRegimes.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AiCyan,
                                )
                            }
                            Switch(
                                checked = strat.enabled,
                                onCheckedChange = { onToggleStrategy(strat.id, it) },
                                modifier = Modifier.testTag("strategy_switch_${strat.id}"),
                            )
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricPill("Win Rate", "${"%.1f".format(strat.winRate * 100)}%", CallEmerald, Modifier.weight(1f))
                            MetricPill("PF", "${"%.2f".format(strat.profitFactor)}", modifier = Modifier.weight(1f))
                            MetricPill("EV", "${"%+.3f".format(strat.expectedValue)}", AiCyan, Modifier.weight(1f))
                            MetricPill("DD", "${"%.1f".format(strat.maxDrawdown)}%", AmberPractice, Modifier.weight(1f))
                        }

                        Text("เงื่อนไขเข้าเทรด: ${strat.entryRules}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        Text("คำเตือนความเสี่ยง: ${strat.riskNotes}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
