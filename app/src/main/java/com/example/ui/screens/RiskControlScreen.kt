package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dangerous
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.data.remote.RiskConfigDto
import com.example.domain.AccountMode
import com.example.ui.components.MetricPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AiCyan
import com.example.ui.theme.AmberPractice
import com.example.ui.theme.CallEmerald
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PutCrimson
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingUiState

@Composable
fun RiskControlScreen(
    state: TradingUiState,
    onSwitchAccountMode: (AccountMode, Boolean) -> Unit,
    onToggleEmergencyStop: (Boolean) -> Unit,
    onSaveRiskConfig: (RiskConfigDto) -> Unit,
) {
    var showRealConfirmDialog by remember { mutableStateOf(false) }

    var maxRiskText by remember(state.riskConfig.maxRiskPerTradePct) { mutableStateOf(state.riskConfig.maxRiskPerTradePct.toString()) }
    var maxDailyLossText by remember(state.riskConfig.maxDailyLossPct) { mutableStateOf(state.riskConfig.maxDailyLossPct.toString()) }
    var maxDrawdownText by remember(state.riskConfig.maxDrawdownPct) { mutableStateOf(state.riskConfig.maxDrawdownPct.toString()) }
    var minProbText by remember(state.riskConfig.minProbabilityThreshold) { mutableStateOf((state.riskConfig.minProbabilityThreshold * 100).toString()) }
    var allowOtc by remember(state.riskConfig.allowOtc247) { mutableStateOf(state.riskConfig.allowOtc247) }
    var allowReal by remember(state.riskConfig.allowRealTrading) { mutableStateOf(state.riskConfig.allowRealTrading) }

    if (showRealConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRealConfirmDialog = false },
            title = { Text("ยืนยันการเปิดโหมด REAL Account") },
            text = {
                Text(
                    "คำเตือน: โหมด REAL ใช้เงินจริงในการส่งคำสั่งเทรด\n" +
                        "ระบบจะอนุญาตต่อเมื่อ Server เชื่อมต่อ, Broker Session ยืนยันแล้ว, Risk Config ถูกต้อง และ Emergency Stop ปิดอยู่",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRealConfirmDialog = false
                        onSwitchAccountMode(AccountMode.REAL, true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PutCrimson),
                    modifier = Modifier.testTag("confirm_real_mode_dialog_button"),
                ) {
                    Text("ยืนยันเปิด REAL")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRealConfirmDialog = false }) { Text("ยกเลิก") }
            },
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Emergency Stop Banner
        item {
            val stopped = state.riskConfig.emergencyStopActive
            TerminalCard(borderColor = PutCrimson) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Dangerous, contentDescription = null, tint = PutCrimson)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (stopped) "EMERGENCY STOP กำลังทำงาน" else "ระบบป้องกันความเสี่ยงอิสระ (Fail-Closed)",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (stopped) PutCrimson else CallEmerald,
                        )
                    }
                    Button(
                        onClick = { onToggleEmergencyStop(!stopped) },
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("emergency_stop_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (stopped) CallEmerald else PutCrimson,
                            contentColor = ObsidianCanvas,
                        ),
                    ) {
                        Text(
                            text = if (stopped) "ปลดล็อก Emergency Stop" else "EMERGENCY STOP — หยุดเทรดฉุกเฉินทันที",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // Account Mode Switcher (PRACTICE / REAL)
        item {
            TerminalCard(
                borderColor = if (state.accountMode == AccountMode.REAL) PutCrimson else AmberPractice.copy(alpha = 0.6f),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("การสลับบัญชี (PRACTICE / REAL Account)", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { onSwitchAccountMode(AccountMode.PRACTICE, false) },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("mode_practice_button"),
                            border = BorderStroke(1.5.dp, if (state.accountMode == AccountMode.PRACTICE) AmberPractice else SubtleBorder),
                        ) {
                            Text("PRACTICE", color = AmberPractice, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { showRealConfirmDialog = true },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("mode_real_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.accountMode == AccountMode.REAL) PutCrimson else SubtleBorder,
                            ),
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("REAL", fontWeight = FontWeight.Bold)
                        }
                    }

                    val ck = state.realModeChecklist
                    GateCheckRow("1. FastAPI Server เชื่อมต่อแล้ว", ck.serverConnected)
                    GateCheckRow("2. Broker Session สำหรับ REAL ยืนยันแล้ว", ck.brokerSessionVerified)
                    GateCheckRow("3. เปิดสิทธิ์ allow_real_trading ใน Risk Config", state.riskConfig.allowRealTrading)
                    GateCheckRow("4. Emergency Stop ปิดอยู่", ck.emergencyStopClear)
                }
            }
        }

        // Live Risk Telemetry
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, contentDescription = null, tint = AiCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("สถานะ Risk Metrics ปัจจุบัน", style = MaterialTheme.typography.titleMedium)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill("Daily Loss", "${"%.2f".format(state.riskMetrics.dailyLossPct)}%", AmberPractice, Modifier.weight(1f))
                        MetricPill("Drawdown", "${"%.2f".format(state.riskMetrics.currentDrawdownPct)}%", PutCrimson, Modifier.weight(1f))
                        MetricPill("Loss Streak", "${state.riskMetrics.consecutiveLosses.toInt()}", modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Risk Limits Configuration
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ตั้งค่า Risk Limits (AI ไม่สามารถฝ่าฝืนได้)", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = maxRiskText,
                            onValueChange = { maxRiskText = it },
                            label = { Text("Max Risk/Trade %") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = maxDailyLossText,
                            onValueChange = { maxDailyLossText = it },
                            label = { Text("Max Daily Loss %") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = maxDrawdownText,
                            onValueChange = { maxDrawdownText = it },
                            label = { Text("Max Drawdown %") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = minProbText,
                            onValueChange = { minProbText = it },
                            label = { Text("Min Prob %") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("อนุญาตสินทรัพย์ OTC 24/7", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = allowOtc, onCheckedChange = { allowOtc = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("ปลดล็อกสิทธิ์เทรด REAL (ต้องยืนยัน Broker ก่อน)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = allowReal, onCheckedChange = { allowReal = it })
                    }

                    Button(
                        onClick = {
                            onSaveRiskConfig(
                                state.riskConfig.copy(
                                    maxRiskPerTradePct = maxRiskText.toDoubleOrNull() ?: state.riskConfig.maxRiskPerTradePct,
                                    maxDailyLossPct = maxDailyLossText.toDoubleOrNull() ?: state.riskConfig.maxDailyLossPct,
                                    maxDrawdownPct = maxDrawdownText.toDoubleOrNull() ?: state.riskConfig.maxDrawdownPct,
                                    minProbabilityThreshold = ((minProbText.toDoubleOrNull() ?: 56.0) / 100.0).coerceIn(0.5, 0.9),
                                    allowOtc247 = allowOtc,
                                    allowRealTrading = allowReal,
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_risk_config_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = AiCyan, contentColor = ObsidianCanvas),
                    ) {
                        Text("บันทึกค่า Risk Guard", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 11-Stage Execution Pipeline Trace
        state.lastOrder?.let { ord ->
            item {
                TerminalCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("11-Stage Execution Trace (${ord.orderId})", style = MaterialTheme.typography.titleMedium)
                        Text("Lifecycle: ${ord.lifecycle} • Correlation: ${ord.correlationId}", style = MaterialTheme.typography.labelSmall, color = AiCyan)
                        ord.pipelineTrace.forEach { step ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(step.stage, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall)
                                Text(
                                    "${step.status} • ${step.detail}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (step.status == "COMPLETED") CallEmerald else PutCrimson,
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun GateCheckRow(label: String, passed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (passed) Icons.Filled.CheckCircle else Icons.Filled.Lock,
            contentDescription = null,
            tint = if (passed) CallEmerald else TextMuted,
        )
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = if (passed) CallEmerald else TextSecondary)
    }
}
