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
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.AuditEventEntity
import com.example.data.local.OrderEntity
import com.example.domain.AccountMode
import com.example.domain.VaultSnapshot
import com.example.ui.components.DecisionBadge
import com.example.ui.components.MetricPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AiCyan
import com.example.ui.theme.AmberPractice
import com.example.ui.theme.CallEmerald
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PutCrimson
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingUiState

@Composable
fun JournalGithubScreen(
    state: TradingUiState,
    vault: VaultSnapshot,
    localOrders: List<OrderEntity>,
    auditEvents: List<AuditEventEntity>,
    onSaveServer: (url: String, token: String, brokerLabel: String) -> Unit,
    onSaveTelegram: (token: String, chatId: String, enabled: Boolean, sendTest: Boolean) -> Unit,
    onExportGithub: (pat: String, owner: String, repo: String, branch: String, target: String) -> Unit,
) {
    var perfTab by remember { mutableStateOf(AccountMode.PRACTICE) }

    var serverUrl by remember(vault.serverUrl) { mutableStateOf(vault.serverUrl.ifBlank { "http://10.0.2.2:8000" }) }
    var serverToken by remember { mutableStateOf("") }
    var brokerLabel by remember(vault.brokerAccountLabel) { mutableStateOf(vault.brokerAccountLabel) }

    var tgToken by remember { mutableStateOf("") }
    var tgChatId by remember(vault.telegramChatId) { mutableStateOf(vault.telegramChatId) }
    var tgEnabled by remember(vault.telegramAlertsEnabled) { mutableStateOf(vault.telegramAlertsEnabled) }

    var ghPat by remember { mutableStateOf("") }
    var ghOwner by remember(vault.githubOwner) { mutableStateOf(vault.githubOwner) }
    var ghRepo by remember(vault.githubRepo) { mutableStateOf(vault.githubRepo) }
    var ghBranch by remember(vault.githubBranch) { mutableStateOf(vault.githubBranch.ifBlank { "main" }) }

    val filteredOrders = localOrders.filter { it.accountMode == perfTab.name }
    val activePerf = if (perfTab == AccountMode.PRACTICE) state.practicePerformance else state.realPerformance

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Daily P&L & Performance Analytics (PRACTICE vs REAL separated)
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Daily P&L & Performance Analytics", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = perfTab == AccountMode.PRACTICE,
                            onClick = { perfTab = AccountMode.PRACTICE },
                            label = { Text("PRACTICE Mode") },
                            modifier = Modifier.testTag("perf_tab_practice"),
                        )
                        FilterChip(
                            selected = perfTab == AccountMode.REAL,
                            onClick = { perfTab = AccountMode.REAL },
                            label = { Text("REAL Mode") },
                            modifier = Modifier.testTag("perf_tab_real"),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val net = activePerf?.netPnl ?: 0.0
                        MetricPill(
                            "Net P&L (${perfTab.name})",
                            "${"%+.2f".format(net)}$",
                            if (net >= 0) CallEmerald else PutCrimson,
                            Modifier.weight(1f),
                        )
                        MetricPill("Win Rate", "${"%.1f".format((activePerf?.winRate ?: 0.0) * 100)}%", AiCyan, Modifier.weight(1f))
                        MetricPill("Profit Factor", "${"%.2f".format(activePerf?.profitFactor ?: 0.0)}", modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill("Total", "${activePerf?.totalTrades ?: 0}", modifier = Modifier.weight(1f))
                        MetricPill("Max DD", "${"%.2f".format(activePerf?.maxDrawdown ?: 0.0)}$", AmberPractice, Modifier.weight(1f))
                        MetricPill("Win Streak", "${activePerf?.consecutiveWins ?: 0}", CallEmerald, Modifier.weight(1f))
                    }
                }
            }
        }

        // FastAPI Server Connection & Keystore Vault
        item {
            TerminalCard(borderColor = AiCyan.copy(alpha = 0.45f)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Wifi, contentDescription = null, tint = AiCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Custom Python FastAPI Server & Vault", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("FastAPI Server URL (HTTPS หรือ 10.0.2.2)") },
                        modifier = Modifier.fillMaxWidth().testTag("server_url_input"),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = serverToken,
                        onValueChange = { serverToken = it },
                        label = { Text("API Bearer Token (${vault.maskedServerToken.ifBlank { "ยังไม่ตั้งค่า" }})") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("server_token_input"),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = brokerLabel,
                        onValueChange = { brokerLabel = it },
                        label = { Text("IQ Option Bridge Account Label (Optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Button(
                        onClick = { onSaveServer(serverUrl, serverToken, brokerLabel) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("connect_server_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = AiCyan, contentColor = ObsidianCanvas),
                    ) {
                        Text("บันทึก Keystore AES และเชื่อมต่อเซิร์ฟเวอร์", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // GitHub Storage & Actions Workflows
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = CallEmerald)
                        Spacer(Modifier.width(8.dp))
                        Text("GitHub Storage & Actions Workflows", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "อัปโหลดไฟล์กลยุทธ์, Trade Journal, ผล Backtest และ .github/workflows/*.yml ขึ้น Repository ของคุณโดยตรง",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ghOwner,
                            onValueChange = { ghOwner = it },
                            label = { Text("GitHub Owner") },
                            modifier = Modifier.weight(1f).testTag("github_owner_input"),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = ghRepo,
                            onValueChange = { ghRepo = it },
                            label = { Text("Repo Name") },
                            modifier = Modifier.weight(1f).testTag("github_repo_input"),
                            singleLine = true,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ghBranch,
                            onValueChange = { ghBranch = it },
                            label = { Text("Branch") },
                            modifier = Modifier.weight(0.4f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = ghPat,
                            onValueChange = { ghPat = it },
                            label = { Text("PAT (${vault.maskedGithubPat.ifBlank { "ยังไม่ตั้งค่า" }})") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(0.6f).testTag("github_pat_input"),
                            singleLine = true,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onExportGithub(ghPat, ghOwner, ghRepo, ghBranch, "JOURNAL") },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("export_github_journal_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = CallEmerald, contentColor = ObsidianCanvas),
                        ) {
                            Text("Export Journal", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onExportGithub(ghPat, ghOwner, ghRepo, ghBranch, "BACKTEST") },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("export_github_backtest_button"),
                        ) {
                            Text("Export Backtest")
                        }
                    }
                    OutlinedButton(
                        onClick = { onExportGithub(ghPat, ghOwner, ghRepo, ghBranch, "WORKFLOW") },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("export_github_workflow_button"),
                    ) {
                        Text("Push .github/workflows/iq_quant_backtest.yml")
                    }
                }
            }
        }

        // Telegram Notifications
        item {
            TerminalCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = AmberPractice)
                            Spacer(Modifier.width(8.dp))
                            Text("Telegram Trade & Risk Alerts", style = MaterialTheme.typography.titleMedium)
                        }
                        Switch(checked = tgEnabled, onCheckedChange = { tgEnabled = it })
                    }
                    OutlinedTextField(
                        value = tgToken,
                        onValueChange = { tgToken = it },
                        label = { Text("Bot Token (${vault.maskedTelegramToken.ifBlank { "ยังไม่ตั้งค่า" }})") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("telegram_token_input"),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = tgChatId,
                        onValueChange = { tgChatId = it },
                        label = { Text("Chat ID") },
                        modifier = Modifier.fillMaxWidth().testTag("telegram_chat_input"),
                        singleLine = true,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onSaveTelegram(tgToken, tgChatId, tgEnabled, false) },
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("บันทึก Vault")
                        }
                        Button(
                            onClick = { onSaveTelegram(tgToken, tgChatId, tgEnabled, true) },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("test_telegram_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = AmberPractice, contentColor = ObsidianCanvas),
                        ) {
                            Text("ทดสอบส่ง Alert", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Trade Journal List (Room)
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Storage, contentDescription = null, tint = AiCyan)
                Spacer(Modifier.width(8.dp))
                Text("Trade Journal (${perfTab.name} • Room Local)", style = MaterialTheme.typography.titleMedium)
            }
        }

        if (filteredOrders.isEmpty()) {
            item {
                TerminalCard {
                    Text("ยังไม่มีประวัติออเดอร์ในโหมด ${perfTab.name}", color = TextMuted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            items(filteredOrders.take(20), key = { it.orderId }) { ord ->
                TerminalCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${ord.symbol} (${ord.timeframe})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                                DecisionBadge(ord.decision)
                            }
                            Text(
                                "${ord.strategy} • ${ord.lifecycle} • Stake $${"%.2f".format(ord.stakeAmount)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            ord.errorMessage?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = AmberPractice)
                            }
                        }
                        Text(
                            text = "${"%+.2f".format(ord.pnl)}$",
                            color = if (ord.pnl > 0) CallEmerald else if (ord.pnl < 0) PutCrimson else TextMuted,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // System Diagnostics / Audit Events
        if (auditEvents.isNotEmpty()) {
            item {
                Text("System Diagnostics & Audit Trail", style = MaterialTheme.typography.titleMedium)
            }
            items(auditEvents.take(10), key = { it.id }) { ev ->
                TerminalCard {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "[${ev.category}/${ev.stage}] ${ev.severity}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ev.severity == "ERROR") PutCrimson else AiCyan,
                        )
                        Text(ev.message, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
