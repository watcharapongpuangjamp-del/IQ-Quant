package com.example.data.repository

import com.example.data.local.AuditEventEntity
import com.example.data.local.BacktestRunEntity
import com.example.data.local.CandleEntity
import com.example.data.local.OrderEntity
import com.example.data.local.RiskConfigEntity
import com.example.data.local.SignalEntity
import com.example.data.local.StrategyConfigEntity
import com.example.data.local.TradingDatabase
import com.example.data.remote.AnalysisRequestDto
import com.example.data.remote.AssetRecommendationDto
import com.example.data.remote.BacktestRequestDto
import com.example.data.remote.BacktestResultDto
import com.example.data.remote.Broker2FARequestDto
import com.example.data.remote.BrokerLoginRequestDto
import com.example.data.remote.BrokerSessionResponseDto
import com.example.data.remote.BrokerSessionRestoreRequestDto
import com.example.data.remote.CandleDto
import com.example.data.remote.EmergencyStopRequestDto
import com.example.data.remote.FastApiClientFactory
import com.example.data.remote.FastApiService
import com.example.data.remote.GitHubClient
import com.example.data.remote.HealthDto
import com.example.data.remote.IndicatorSnapshotDto
import com.example.data.remote.MLModelStatusDto
import com.example.data.remote.MarketStatusDto
import com.example.data.remote.OrderRecordDto
import com.example.data.remote.OtcScanReportDto
import com.example.data.remote.PerformanceSummaryDto
import com.example.data.remote.RiskConfigDto
import com.example.data.remote.RiskStatusDto
import com.example.data.remote.SignalDto
import com.example.data.remote.StrategyInfoDto
import com.example.data.remote.StrategyToggleRequestDto
import com.example.data.remote.TelegramClient
import com.example.data.remote.TradeAuthorizeRequestDto
import com.example.domain.AccountMode
import com.example.domain.VaultSnapshot
import com.example.security.IqSessionEncryptedStore
import com.example.security.KeystoreVault
import com.example.security.SavedIqSession
import kotlinx.coroutines.flow.Flow
import okhttp3.WebSocket
import java.util.UUID

class TradingRepository(
    private val db: TradingDatabase,
    private val vault: KeystoreVault,
    private val iqSessionStore: IqSessionEncryptedStore,
    private val apiFactory: FastApiClientFactory = FastApiClientFactory(),
    private val telegramClient: TelegramClient = TelegramClient(),
    private val gitHubClient: GitHubClient = GitHubClient(),
) {
    val vaultFlow: Flow<VaultSnapshot> = vault.vaultSnapshotFlow
    val ordersFlow: Flow<List<OrderEntity>> = db.orderDao().observeAllOrders()
    val signalsFlow: Flow<List<SignalEntity>> = db.signalDao().observeSignals()
    val backtestsFlow: Flow<List<BacktestRunEntity>> = db.backtestDao().observeBacktests()
    val riskConfigFlow: Flow<RiskConfigEntity?> = db.riskConfigDao().observeRiskConfig()
    val strategiesFlow: Flow<List<StrategyConfigEntity>> = db.strategyConfigDao().observeStrategies()
    val auditEventsFlow: Flow<List<AuditEventEntity>> = db.auditEventDao().observeAuditEvents()

    fun observeCandles(symbol: String, timeframe: String): Flow<List<CandleEntity>> =
        db.candleDao().observeCandles(symbol, timeframe)

    private suspend fun buildApi(): FastApiService {
        val url = vault.getServerUrl()
        if (url.isBlank()) {
            throw IllegalStateException("ยังไม่ได้ตั้งค่า Python FastAPI Server URL")
        }
        val token = vault.getServerToken()
        return apiFactory.buildService(url, token)
    }

    suspend fun saveServerVault(serverUrl: String, bearerToken: String, brokerLabel: String) {
        vault.saveServerConfig(serverUrl, bearerToken, brokerLabel)
        logAudit("CONFIG", "CONNECTION", "INFO", "Updated FastAPI server endpoint configuration", "SYSTEM")
    }

    suspend fun saveTelegramVault(botToken: String, chatId: String, enabled: Boolean) {
        vault.saveTelegramConfig(botToken, chatId, enabled)
        logAudit("CONFIG", "TELEGRAM", "INFO", "Updated Telegram bot notification configuration", "SYSTEM")
    }

    suspend fun saveGithubVault(pat: String, owner: String, repo: String, branch: String) {
        vault.saveGithubConfig(pat, owner, repo, branch)
        logAudit("CONFIG", "GITHUB", "INFO", "Updated GitHub workflow export target ($owner/$repo)", "SYSTEM")
    }

    suspend fun checkHealthAndMarket(): Result<Pair<HealthDto, MarketStatusDto>> = runCatching {
        val api = buildApi()
        val health = api.health()
        val market = api.marketStatus()
        logAudit("SYSTEM", "HEALTH", "INFO", "Connected to FastAPI ${health.version} (REAL verified=${health.realModeVerified})", "SYSTEM")
        health to market
    }

    suspend fun refreshTerminalData(symbol: String, timeframe: String): Result<TerminalBundle> = runCatching {
        val api = buildApi()
        val candles = api.getCandles(symbol, timeframe, 120)
        db.candleDao().insertCandles(
            candles.map {
                CandleEntity(symbol, timeframe, it.timestamp, it.open, it.high, it.low, it.close, it.volume, it.isClosed)
            }
        )
        val snapshot = api.runAnalysis(AnalysisRequestDto(symbol, timeframe))
        val signal = api.generateSignal(AnalysisRequestDto(symbol, timeframe))
        db.signalDao().insertSignal(
            SignalEntity(
                signalId = signal.signalId,
                symbol = signal.symbol,
                timeframe = signal.timeframe,
                decision = signal.decision,
                strategy = signal.strategy,
                probability = signal.probability,
                confidence = signal.confidence,
                marketRegime = signal.marketRegime,
                supportingSummary = signal.supportingEvidence.joinToString(" • "),
                contradictingSummary = signal.contradictingEvidence.joinToString(" • "),
                riskScore = signal.riskScore,
                expirySeconds = signal.expirySeconds,
                modelVersion = signal.modelVersion,
                createdAt = signal.createdAt,
            )
        )
        TerminalBundle(candles = candles, indicators = snapshot, signal = signal)
    }

    suspend fun scanOtcAssets(
        timeframe: String,
        scanAllTf: Boolean,
        otcOnly: Boolean,
    ): Result<OtcScanReportDto> = runCatching {
        val report = buildApi().scanOtcAssets(
            timeframe = timeframe,
            scanAllTf = scanAllTf,
            otcOnly = otcOnly,
        )
        logAudit(
            "SCANNER",
            if (scanAllTf) "MULTI_TF" else "AUTO",
            "INFO",
            "OTC Scan (${report.sessionWindow}): best=${report.bestOverallSymbol ?: "-"} (${report.bestOverallTimeframe ?: timeframe})",
            "SYSTEM",
        )
        report
    }

    suspend fun fetchRecommendedAssets(timeframe: String): Result<List<AssetRecommendationDto>> = runCatching {
        buildApi().getRecommendedAssets(timeframe)
    }

    suspend fun fetchStrategies(): Result<List<StrategyInfoDto>> = runCatching {
        val list = buildApi().listStrategies()
        db.strategyConfigDao().upsertStrategies(
            list.map {
                StrategyConfigEntity(
                    id = it.id,
                    name = it.name,
                    enabled = it.enabled,
                    winRate = it.winRate,
                    profitFactor = it.profitFactor,
                    maxDrawdown = it.maxDrawdown,
                    sampleCount = it.sampleCount,
                    expectedValue = it.expectedValue,
                    entryRules = it.entryRules,
                    exitRules = it.exitRules,
                    riskNotes = it.riskNotes,
                )
            }
        )
        list
    }

    suspend fun toggleStrategy(strategyId: String, enabled: Boolean): Result<StrategyInfoDto> = runCatching {
        val updated = buildApi().toggleStrategy(strategyId, StrategyToggleRequestDto(enabled))
        logAudit("STRATEGY", "TOGGLE", "INFO", "Strategy ${updated.name} -> enabled=$enabled", "SYSTEM")
        updated
    }

    suspend fun fetchRiskStatus(mode: AccountMode): Result<RiskStatusDto> = runCatching {
        val res = buildApi().riskStatus(mode.name)
        db.riskConfigDao().upsertRiskConfig(
            RiskConfigEntity(
                id = 1,
                maxRiskPerTradePct = res.config.maxRiskPerTradePct,
                maxDailyLossPct = res.config.maxDailyLossPct,
                maxDrawdownPct = res.config.maxDrawdownPct,
                maxConsecutiveLosses = res.config.maxConsecutiveLosses,
                maxOpenPositions = res.config.maxOpenPositions,
                maxExposurePct = res.config.maxExposurePct,
                minProbabilityThreshold = res.config.minProbabilityThreshold,
                minDataQualityThreshold = res.config.minDataQualityThreshold,
                maxVolatilityPct = res.config.maxVolatilityPct,
                cooldownMinutesAfterLosses = res.config.cooldownMinutesAfterLosses,
                allowOtc247 = res.config.allowOtc247,
                allowRealTrading = res.config.allowRealTrading,
                emergencyStopActive = res.config.emergencyStopActive,
            )
        )
        res
    }

    suspend fun updateRiskConfig(config: RiskConfigDto): Result<RiskConfigDto> = runCatching {
        val updated = buildApi().updateRiskConfig(config)
        logAudit("RISK", "CONFIG", "WARN", "Risk parameters updated (maxRisk=${updated.maxRiskPerTradePct}%, allowReal=${updated.allowRealTrading})", "SYSTEM")
        updated
    }

    suspend fun setEmergencyStop(active: Boolean): Result<RiskConfigDto> = runCatching {
        val updated = buildApi().emergencyStop(EmergencyStopRequestDto(active))
        logAudit("RISK", "EMERGENCY_STOP", if (active) "ERROR" else "INFO", "Emergency Stop set to $active", "SYSTEM")
        if (active) {
            sendTelegramIfEnabled("🚨 <b>IQ QUANT EMERGENCY STOP</b>\nหยุดคำสั่งเทรดอัตโนมัติทั้งหมดทันที")
        }
        updated
    }

    suspend fun executeOrder(
        symbol: String,
        timeframe: String,
        mode: AccountMode,
        stakeAmount: Double,
        expirySeconds: Int,
        confirmRealMode: Boolean,
    ): Result<OrderRecordDto> = runCatching {
        val api = buildApi()
        val req = TradeAuthorizeRequestDto(
            symbol = symbol,
            timeframe = timeframe,
            accountMode = mode.name,
            stakeAmount = stakeAmount,
            expirySeconds = expirySeconds,
            idempotencyKey = "iq-${UUID.randomUUID().toString().take(12)}",
            confirmRealMode = confirmRealMode,
        )
        val order = if (mode == AccountMode.PRACTICE) api.executeSimulation(req) else api.authorizeTrade(req)
        db.orderDao().insertOrder(order.toEntity())
        logAudit(
            "EXECUTION",
            order.lifecycle,
            if (order.lifecycle == "REJECTED" || order.lifecycle == "FAILED") "WARN" else "INFO",
            "${order.symbol} ${order.decision} (${order.accountMode}) -> ${order.lifecycle} PnL=${order.pnl}",
            mode.name,
        )
        val emoji = if (order.isWin == true) "✅" else if (order.lifecycle == "REJECTED") "🛡️" else "📉"
        sendTelegramIfEnabled(
            "$emoji <b>IQ QUANT [${order.accountMode}]</b>\n" +
                "Asset: <code>${order.symbol}</code> (${order.timeframe})\n" +
                "Decision: <b>${order.decision}</b> | Strategy: ${order.strategy}\n" +
                "Stake: $${"%.2f".format(order.stakeAmount)} | Prob: ${"%.1f".format(order.probability * 100)}%\n" +
                "Status: <b>${order.lifecycle}</b> | PnL: <b>${"%+.2f".format(order.pnl)}</b>" +
                (order.errorMessage?.let { "\nNote: $it" } ?: "")
        )
        order
    }

    suspend fun syncOrdersAndPerformance(mode: AccountMode): Result<Pair<List<OrderRecordDto>, PerformanceSummaryDto>> = runCatching {
        val api = buildApi()
        val orders = api.listOrders(mode.name)
        db.orderDao().insertOrders(orders.map { it.toEntity() })
        val perf = api.getPerformance(mode.name)
        orders to perf
    }

    suspend fun reconcileOrder(orderId: String): Result<OrderRecordDto> = runCatching {
        val updated = buildApi().reconcileOrder(orderId)
        db.orderDao().insertOrder(updated.toEntity())
        logAudit(
            "EXECUTION",
            "RECONCILE",
            if (updated.lifecycle == "REJECTED" || updated.lifecycle == "UNKNOWN") "WARN" else "INFO",
            "Reconciled order ${updated.orderId} (${updated.symbol}) -> ${updated.lifecycle} PnL=${"%+.2f".format(updated.pnl)}",
            updated.accountMode,
        )
        updated
    }

    suspend fun upsertOrdersFromStream(orders: List<OrderRecordDto>) {
        if (orders.isEmpty()) return
        db.orderDao().insertOrders(orders.map { it.toEntity() })
    }

    suspend fun upsertCandleFromStream(symbol: String, timeframe: String, candle: CandleDto) {
        db.candleDao().insertCandles(
            listOf(
                CandleEntity(
                    symbol = symbol,
                    timeframe = timeframe,
                    timestamp = candle.timestamp,
                    open = candle.open,
                    high = candle.high,
                    low = candle.low,
                    close = candle.close,
                    volume = candle.volume,
                    isClosed = candle.isClosed,
                )
            )
        )
    }

    suspend fun runBacktest(request: BacktestRequestDto): Result<BacktestResultDto> = runCatching {
        val res = buildApi().runBacktest(request)
        db.backtestDao().insertBacktest(
            BacktestRunEntity(
                runId = res.runId,
                symbol = res.symbol,
                timeframe = res.timeframe,
                strategyId = res.strategyId,
                totalTrades = res.totalTrades,
                winningTrades = res.winningTrades,
                winRate = res.winRate,
                netPnl = res.netPnl,
                profitFactor = res.profitFactor,
                maxDrawdown = res.maxDrawdown,
                expectedValue = res.expectedValue,
                walkForwardOosWinRate = res.walkForwardOosWinRate,
                equityCurveCsv = res.equityCurve.joinToString(","),
                createdAt = res.createdAt,
            )
        )
        logAudit("BACKTEST", "COMPLETE", "INFO", "Backtest ${res.symbol} (${res.strategyId}): WR=${"%.1f".format(res.winRate * 100)}%, Net=${res.netPnl}", "BACKTEST")
        res
    }

    suspend fun fetchMlStatus(): Result<MLModelStatusDto> = runCatching { buildApi().getMlStatus() }
    suspend fun trainMlModel(symbol: String, timeframe: String): Result<MLModelStatusDto> = runCatching {
        val res = buildApi().trainMlModel(symbol, timeframe)
        logAudit("ML", "TRAIN", "INFO", "Trained model ${res.modelVersion} OOS=${"%.1f".format(res.outOfSampleAccuracy * 100)}%", "SYSTEM")
        res
    }

    suspend fun rollbackMlModel(): Result<MLModelStatusDto> = runCatching {
        val res = buildApi().rollbackMlModel()
        logAudit("ML", "ROLLBACK", "WARN", "Rolled back active model to ${res.modelVersion}", "SYSTEM")
        res
    }

    fun getSavedIqSession(): SavedIqSession? = iqSessionStore.getSavedSession()

    fun isBiometricUnlockEnabled(): Boolean = iqSessionStore.isBiometricUnlockEnabled()

    fun setBiometricUnlockEnabled(enabled: Boolean) {
        iqSessionStore.setBiometricUnlockEnabled(enabled)
    }

    suspend fun fetchBrokerSession(): Result<BrokerSessionResponseDto> = runCatching {
        buildApi().getBrokerSession()
    }

    suspend fun signInBroker(email: String, password: String): Result<BrokerSessionResponseDto> = runCatching {
        val cleanEmail = email.trim()
        val res = buildApi().loginBroker(BrokerLoginRequestDto(email = cleanEmail, password = password))
        if (res.status == "VERIFIED" && !res.sessionToken.isNullOrBlank()) {
            iqSessionStore.saveSession(cleanEmail, res.sessionToken)
            logAudit("BROKER", "LOGIN", "INFO", "IQ Option session verified for ${res.emailMasked}", "SYSTEM")
            sendTelegramIfEnabled("🔐 <b>IQ Option Connected</b>\nAccount: ${res.emailMasked}\nPRACTICE: $${"%.2f".format(res.practiceBalance)} | REAL: $${"%.2f".format(res.realBalance)}")
        } else {
            logAudit("BROKER", "LOGIN", "INFO", "IQ Option login status: ${res.status}", "SYSTEM")
        }
        res
    }

    suspend fun verifyBroker2Fa(email: String, challengeId: String, code: String): Result<BrokerSessionResponseDto> = runCatching {
        val res = buildApi().verifyBroker2Fa(Broker2FARequestDto(challengeId = challengeId.trim(), code = code.trim()))
        if (res.status == "VERIFIED" && !res.sessionToken.isNullOrBlank()) {
            iqSessionStore.saveSession(email.trim(), res.sessionToken)
            logAudit("BROKER", "2FA", "INFO", "IQ Option 2FA verified for ${res.emailMasked}", "SYSTEM")
            sendTelegramIfEnabled("🔐 <b>IQ Option 2FA Verified</b>\nAccount: ${res.emailMasked}")
        }
        res
    }

    suspend fun restoreBrokerSessionFromStore(): Result<BrokerSessionResponseDto> = runCatching {
        val saved = iqSessionStore.getSavedSession()
            ?: throw IllegalStateException("ไม่พบ Session ที่บันทึกไว้ใน EncryptedSharedPreferences")
        val res = buildApi().restoreBrokerSession(
            BrokerSessionRestoreRequestDto(email = saved.email, sessionToken = saved.sessionToken)
        )
        if (res.status == "VERIFIED" && !res.sessionToken.isNullOrBlank()) {
            iqSessionStore.saveSession(saved.email, res.sessionToken)
            logAudit("BROKER", "BIOMETRIC_RESTORE", "INFO", "Restored IQ Option session for ${saved.maskedEmail}", "SYSTEM")
        } else if (res.status == "SIGNED_OUT") {
            iqSessionStore.clearSession()
        }
        res
    }

    suspend fun signOutBroker(): Result<BrokerSessionResponseDto> = runCatching {
        iqSessionStore.clearSession()
        val res = runCatching { buildApi().logoutBroker() }.getOrElse {
            BrokerSessionResponseDto(status = "SIGNED_OUT", message = "ล้าง Session บนเครื่องแล้ว")
        }
        logAudit("BROKER", "LOGOUT", "INFO", "Signed out from IQ Option session", "SYSTEM")
        res
    }

    suspend fun sendTestTelegramAlert(): Result<String> {
        val (token, chatId) = vault.getTelegramCredentials()
        return telegramClient.sendAlert(
            token,
            chatId,
            "🤖 <b>IQ Quant Terminal</b>\nเชื่อมต่อการแจ้งเตือน Telegram สำเร็จ พร้อมส่งสัญญาณ CALL/PUT และ Risk Alerts",
        )
    }

    suspend fun sendTelegramIfEnabled(message: String) {
        if (!vault.isTelegramEnabled()) return
        val (token, chatId) = vault.getTelegramCredentials()
        if (token.isNotBlank() && chatId.isNotBlank()) {
            telegramClient.sendAlert(token, chatId, message)
        }
    }

    suspend fun exportToGithub(repoPath: String, commitMessage: String, content: String): Result<String> {
        val creds = vault.getGithubCredentials()
        val res = gitHubClient.upsertFile(
            pat = creds.pat,
            owner = creds.owner,
            repo = creds.repo,
            branch = creds.branch,
            repoPath = repoPath,
            commitMessage = commitMessage,
            rawContent = content,
        )
        res.onSuccess {
            logAudit("GITHUB", "EXPORT", "INFO", "Exported $repoPath to GitHub", "SYSTEM")
        }.onFailure {
            logAudit("GITHUB", "EXPORT", "ERROR", "GitHub export failed: ${it.message}", "SYSTEM")
        }
        return res
    }

    suspend fun openSignalWebSocket(
        symbol: String,
        timeframe: String,
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ): WebSocket? = openWebSocketPath(
        path = "/ws/signals?symbol=$symbol&timeframe=$timeframe",
        onMessage = onMessage,
        onStatusChanged = onStatusChanged,
    )

    suspend fun openMarketWebSocket(
        symbol: String,
        timeframe: String,
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ): WebSocket? = openWebSocketPath(
        path = "/ws/market?symbol=$symbol&timeframe=$timeframe",
        onMessage = onMessage,
        onStatusChanged = onStatusChanged,
    )

    suspend fun openTradingWebSocket(
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ): WebSocket? = openWebSocketPath(
        path = "/ws/trading",
        onMessage = onMessage,
        onStatusChanged = onStatusChanged,
    )

    suspend fun openSystemWebSocket(
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ): WebSocket? = openWebSocketPath(
        path = "/ws/system",
        onMessage = onMessage,
        onStatusChanged = onStatusChanged,
    )

    private suspend fun openWebSocketPath(
        path: String,
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ): WebSocket? {
        val url = vault.getServerUrl()
        if (url.isBlank()) return null
        val token = vault.getServerToken()
        return apiFactory.openWebSocket(
            baseUrl = url,
            path = path,
            bearerToken = token,
            onMessage = onMessage,
            onStatusChanged = onStatusChanged,
        )
    }

    suspend fun logAudit(category: String, stage: String, severity: String, message: String, mode: String) {
        db.auditEventDao().insertEvent(
            AuditEventEntity(
                category = category,
                stage = stage,
                severity = severity,
                message = message,
                accountMode = mode,
            )
        )
    }

    private fun OrderRecordDto.toEntity() = OrderEntity(
        orderId = orderId,
        correlationId = correlationId,
        idempotencyKey = idempotencyKey,
        symbol = symbol,
        timeframe = timeframe,
        accountMode = accountMode,
        decision = decision,
        strategy = strategy,
        stakeAmount = stakeAmount,
        payoutPercent = payoutPercent,
        entryPrice = entryPrice,
        exitPrice = exitPrice,
        expirySeconds = expirySeconds,
        probability = probability,
        confidence = confidence,
        lifecycle = lifecycle,
        pnl = pnl,
        isWin = isWin,
        errorMessage = errorMessage,
        pipelineTraceSummary = pipelineTrace.joinToString(" -> ") { "${it.stage}:${it.status}" },
        createdAt = createdAt,
        settledAt = settledAt,
    )
}

data class TerminalBundle(
    val candles: List<CandleDto>,
    val indicators: IndicatorSnapshotDto,
    val signal: SignalDto,
)
