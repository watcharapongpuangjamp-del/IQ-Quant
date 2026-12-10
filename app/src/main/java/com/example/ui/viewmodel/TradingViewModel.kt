package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AuditEventEntity
import com.example.data.local.BacktestRunEntity
import com.example.data.local.OrderEntity
import com.example.data.local.TradingDatabase
import com.example.data.remote.AssetRecommendationDto
import com.example.data.remote.BacktestRequestDto
import com.example.data.remote.BacktestResultDto
import com.example.data.remote.CandleDto
import com.example.data.remote.HealthDto
import com.example.data.remote.IndicatorSnapshotDto
import com.example.data.remote.MLModelStatusDto
import com.example.data.remote.MarketStatusDto
import com.example.data.remote.OrderRecordDto
import com.example.data.remote.PerformanceSummaryDto
import com.example.data.remote.RiskConfigDto
import com.example.data.remote.RiskMetricsDto
import com.example.data.remote.SignalDto
import com.example.data.remote.StrategyInfoDto
import com.example.data.repository.TradingRepository
import com.example.domain.AccountMode
import com.example.domain.ConnectionState
import com.example.domain.RealModeChecklist
import com.example.domain.VaultSnapshot
import com.example.security.KeystoreVault
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.WebSocket

data class TradingUiState(
    val selectedSymbol: String = "EURUSD-OTC",
    val selectedTimeframe: String = "1m",
    val accountMode: AccountMode = AccountMode.PRACTICE,
    val stakeAmount: Double = 10.0,
    val expirySeconds: Int = 60,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val wsSignalsConnected: Boolean = false,
    val statusBanner: String = "กรุณาเชื่อมต่อ Custom Python FastAPI Server ในแท็บ P&L & GitHub -> Connection",
    val health: HealthDto? = null,
    val marketStatus: MarketStatusDto? = null,
    val candles: List<CandleDto> = emptyList(),
    val indicators: IndicatorSnapshotDto? = null,
    val currentSignal: SignalDto? = null,
    val recommendedAssets: List<AssetRecommendationDto> = emptyList(),
    val strategies: List<StrategyInfoDto> = emptyList(),
    val riskConfig: RiskConfigDto = RiskConfigDto(),
    val riskMetrics: RiskMetricsDto = RiskMetricsDto(),
    val lastOrder: OrderRecordDto? = null,
    val backtestResult: BacktestResultDto? = null,
    val mlStatus: MLModelStatusDto? = null,
    val practicePerformance: PerformanceSummaryDto? = null,
    val realPerformance: PerformanceSummaryDto? = null,
    val realModeChecklist: RealModeChecklist = RealModeChecklist(),
    val isBusy: Boolean = false,
    val actionMessage: String? = null,
)

class TradingViewModel(application: Application) : AndroidViewModel(application) {

    private val db = TradingDatabase.getInstance(application)
    private val vault = KeystoreVault(application)
    private val repository = TradingRepository(db, vault)

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val signalAdapter = moshi.adapter(SignalDto::class.java)

    private val _uiState = MutableStateFlow(TradingUiState())
    val uiState: StateFlow<TradingUiState> = _uiState.asStateFlow()

    val vaultSnapshot: StateFlow<VaultSnapshot> = repository.vaultFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        VaultSnapshot(),
    )
    val localOrders: StateFlow<List<OrderEntity>> = repository.ordersFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList(),
    )
    val localBacktests: StateFlow<List<BacktestRunEntity>> = repository.backtestsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList(),
    )
    val auditEvents: StateFlow<List<AuditEventEntity>> = repository.auditEventsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList(),
    )

    private var activeSignalWs: WebSocket? = null

    init {
        viewModelScope.launch {
            val url = vault.getServerUrl()
            if (url.isNotBlank()) {
                connectAndRefreshAll()
            }
        }
    }

    fun selectAsset(symbol: String) {
        _uiState.update { it.copy(selectedSymbol = symbol) }
        refreshTerminal()
        reconnectSignalStream()
    }

    fun selectTimeframe(timeframe: String) {
        _uiState.update { it.copy(selectedTimeframe = timeframe) }
        refreshTerminal()
        reconnectSignalStream()
    }

    fun updateOrderParams(stake: Double, expirySeconds: Int) {
        _uiState.update {
            it.copy(
                stakeAmount = stake.coerceIn(1.0, 5000.0),
                expirySeconds = expirySeconds.coerceIn(30, 3600),
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(actionMessage = null) }
    }

    fun saveServerAndConnect(serverUrl: String, bearerToken: String, brokerLabel: String) {
        viewModelScope.launch {
            repository.saveServerVault(serverUrl, bearerToken, brokerLabel)
            connectAndRefreshAll()
        }
    }

    fun connectAndRefreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(connectionState = ConnectionState.CONNECTING, isBusy = true) }
            val healthRes = repository.checkHealthAndMarket()
            healthRes.onSuccess { (health, market) ->
                _uiState.update { state ->
                    val checklist = state.realModeChecklist.copy(
                        serverConnected = true,
                        brokerSessionVerified = market.realVerified,
                        emergencyStopClear = !health.riskEmergencyStop,
                        riskConfigValid = true,
                    )
                    state.copy(
                        connectionState = ConnectionState.CONNECTED,
                        health = health,
                        marketStatus = market,
                        statusBanner = "เชื่อมต่อ FastAPI v${health.version} สำเร็จ",
                        realModeChecklist = checklist,
                    )
                }
                refreshTerminal()
                refreshRecommendedAssets()
                refreshStrategiesAndMl()
                refreshRiskAndPerformance()
                reconnectSignalStream()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.ERROR,
                        wsSignalsConnected = false,
                        statusBanner = "เชื่อมต่อ FastAPI ไม่สำเร็จ: ${err.message}",
                        actionMessage = "ไม่สามารถเชื่อมต่อเซิร์ฟเวอร์ — Risk Gate อยู่ในโหมด Fail-Closed",
                        realModeChecklist = it.realModeChecklist.copy(serverConnected = false),
                    )
                }
            }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun refreshTerminal() {
        val state = _uiState.value
        if (state.connectionState != ConnectionState.CONNECTED) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            repository.refreshTerminalData(state.selectedSymbol, state.selectedTimeframe)
                .onSuccess { bundle ->
                    _uiState.update {
                        it.copy(
                            candles = bundle.candles,
                            indicators = bundle.indicators,
                            currentSignal = bundle.signal,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(actionMessage = "ดึงข้อมูลกราฟ/สัญญาณล้มเหลว: ${err.message}") }
                }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun refreshRecommendedAssets() {
        viewModelScope.launch {
            repository.fetchRecommendedAssets(_uiState.value.selectedTimeframe)
                .onSuccess { list -> _uiState.update { it.copy(recommendedAssets = list) } }
                .onFailure { err -> _uiState.update { it.copy(actionMessage = err.message) } }
        }
    }

    fun refreshStrategiesAndMl() {
        viewModelScope.launch {
            repository.fetchStrategies().onSuccess { list -> _uiState.update { it.copy(strategies = list) } }
            repository.fetchMlStatus().onSuccess { ml -> _uiState.update { it.copy(mlStatus = ml) } }
        }
    }

    fun toggleStrategy(strategyId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.toggleStrategy(strategyId, enabled)
                .onSuccess { refreshStrategiesAndMl() }
                .onFailure { err -> _uiState.update { it.copy(actionMessage = err.message) } }
        }
    }

    fun refreshRiskAndPerformance() {
        viewModelScope.launch {
            repository.fetchRiskStatus(_uiState.value.accountMode).onSuccess { risk ->
                _uiState.update { state ->
                    state.copy(
                        riskConfig = risk.config,
                        riskMetrics = risk.metrics,
                        realModeChecklist = state.realModeChecklist.copy(
                            emergencyStopClear = !risk.config.emergencyStopActive,
                            riskConfigValid = risk.failClosedReady,
                        ),
                    )
                }
            }
            repository.syncOrdersAndPerformance(AccountMode.PRACTICE).onSuccess { (_, perf) ->
                _uiState.update { it.copy(practicePerformance = perf) }
            }
            repository.syncOrdersAndPerformance(AccountMode.REAL).onSuccess { (_, perf) ->
                _uiState.update { it.copy(realPerformance = perf) }
            }
        }
    }

    fun updateRiskConfig(config: RiskConfigDto) {
        viewModelScope.launch {
            repository.updateRiskConfig(config)
                .onSuccess { updated ->
                    _uiState.update {
                        it.copy(
                            riskConfig = updated,
                            actionMessage = "บันทึก Risk Parameters สำเร็จ",
                        )
                    }
                    refreshRiskAndPerformance()
                }
                .onFailure { err -> _uiState.update { it.copy(actionMessage = err.message) } }
        }
    }

    fun toggleEmergencyStop(active: Boolean) {
        viewModelScope.launch {
            repository.setEmergencyStop(active)
                .onSuccess { updated ->
                    _uiState.update {
                        it.copy(
                            riskConfig = updated,
                            accountMode = if (active) AccountMode.PRACTICE else it.accountMode,
                            realModeChecklist = it.realModeChecklist.copy(emergencyStopClear = !active),
                            actionMessage = if (active) "เปิด Emergency Stop แล้ว — หยุดเทรดทั้งหมด" else "ปลดล็อก Emergency Stop แล้ว",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(actionMessage = err.message) } }
        }
    }

    fun setAccountMode(targetMode: AccountMode, userConfirmedReal: Boolean = false) {
        if (targetMode == AccountMode.PRACTICE) {
            _uiState.update {
                it.copy(
                    accountMode = AccountMode.PRACTICE,
                    realModeChecklist = it.realModeChecklist.copy(userExplicitlyConfirmed = false),
                    actionMessage = "สลับเป็นบัญชี PRACTICE แล้ว",
                )
            }
            refreshRiskAndPerformance()
            return
        }
        val current = _uiState.value
        val updatedChecklist = current.realModeChecklist.copy(
            serverConnected = current.connectionState == ConnectionState.CONNECTED,
            brokerSessionVerified = current.marketStatus?.realVerified == true,
            riskConfigValid = current.riskConfig.allowRealTrading,
            emergencyStopClear = !current.riskConfig.emergencyStopActive,
            userExplicitlyConfirmed = userConfirmedReal,
        )
        if (!updatedChecklist.canActivateRealMode) {
            _uiState.update {
                it.copy(
                    realModeChecklist = updatedChecklist,
                    actionMessage = "ไม่สามารถเปิดโหมด REAL: ต้องผ่านเกณฑ์ความปลอดภัยครบทั้ง 5 ข้อ",
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                accountMode = AccountMode.REAL,
                realModeChecklist = updatedChecklist,
                actionMessage = "เปิดใช้งานบัญชี REAL แล้ว — โปรดติดตามความเสี่ยงใกล้ชิด",
            )
        }
        refreshRiskAndPerformance()
    }

    fun executeTrade() {
        val s = _uiState.value
        if (s.connectionState != ConnectionState.CONNECTED) {
            _uiState.update { it.copy(actionMessage = "Fail-Closed: ยังไม่ได้เชื่อมต่อ FastAPI Server") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            repository.executeOrder(
                symbol = s.selectedSymbol,
                timeframe = s.selectedTimeframe,
                mode = s.accountMode,
                stakeAmount = s.stakeAmount,
                expirySeconds = s.expirySeconds,
                confirmRealMode = s.accountMode == AccountMode.REAL && s.realModeChecklist.canActivateRealMode,
            ).onSuccess { order ->
                _uiState.update {
                    it.copy(
                        lastOrder = order,
                        actionMessage = "ออเดอร์ ${order.symbol} (${order.decision}): ${order.lifecycle}" +
                            (order.errorMessage?.let { msg -> " — $msg" } ?: ""),
                    )
                }
                refreshRiskAndPerformance()
            }.onFailure { err ->
                _uiState.update { it.copy(actionMessage = "ส่งคำสั่งไม่สำเร็จ: ${err.message}") }
            }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun runBacktest(symbol: String, timeframe: String, strategyId: String, candleCount: Int, stake: Double, payout: Double) {
        if (_uiState.value.connectionState != ConnectionState.CONNECTED) {
            _uiState.update { it.copy(actionMessage = "กรุณาเชื่อมต่อ FastAPI Server ก่อนรัน Backtest") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            repository.runBacktest(
                BacktestRequestDto(
                    symbol = symbol,
                    timeframe = timeframe,
                    strategyId = strategyId,
                    candleCount = candleCount,
                    stakeAmount = stake,
                    payoutPercent = payout,
                )
            ).onSuccess { res ->
                _uiState.update {
                    it.copy(
                        backtestResult = res,
                        actionMessage = "Backtest ${res.symbol} เสร็จสิ้น: Win Rate ${"%.1f".format(res.winRate * 100)}%",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(actionMessage = "Backtest ผิดพลาด: ${err.message}") }
            }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun trainMlModel() {
        val s = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            repository.trainMlModel(s.selectedSymbol, s.selectedTimeframe)
                .onSuccess { ml ->
                    _uiState.update {
                        it.copy(
                            mlStatus = ml,
                            actionMessage = "เทรนโมเดล ${ml.modelVersion} สำเร็จ (OOS=${"%.1f".format(ml.outOfSampleAccuracy * 100)}%)",
                        )
                    }
                }
                .onFailure { err -> _uiState.update { it.copy(actionMessage = err.message) } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun rollbackMlModel() {
        viewModelScope.launch {
            repository.rollbackMlModel()
                .onSuccess { ml ->
                    _uiState.update { it.copy(mlStatus = ml, actionMessage = "Rollback โมเดลกลับเป็น ${ml.modelVersion}") }
                }
                .onFailure { err -> _uiState.update { it.copy(actionMessage = err.message) } }
        }
    }

    fun saveTelegramAndTest(botToken: String, chatId: String, enabled: Boolean, sendTest: Boolean) {
        viewModelScope.launch {
            repository.saveTelegramVault(botToken, chatId, enabled)
            if (sendTest) {
                repository.sendTestTelegramAlert()
                    .onSuccess { msg -> _uiState.update { it.copy(actionMessage = msg) } }
                    .onFailure { err -> _uiState.update { it.copy(actionMessage = "Telegram ผิดพลาด: ${err.message}") } }
            } else {
                _uiState.update { it.copy(actionMessage = "บันทึกการตั้งค่า Telegram เข้ารหัส Keystore แล้ว") }
            }
        }
    }

    fun saveGithubAndExport(
        pat: String,
        owner: String,
        repo: String,
        branch: String,
        exportTarget: String,
    ) {
        viewModelScope.launch {
            repository.saveGithubVault(pat, owner, repo, branch)
            val s = _uiState.value
            val (path, commitMsg, body) = when (exportTarget) {
                "WORKFLOW" -> Triple(
                    ".github/workflows/iq_quant_backtest.yml",
                    "chore: add IQ Quant automated OTC backtest workflow",
                    DEFAULT_GITHUB_WORKFLOW_YAML,
                )
                "BACKTEST" -> {
                    val bt = s.backtestResult
                    val json = if (bt != null) {
                        moshi.adapter(BacktestResultDto::class.java).indent("  ").toJson(bt)
                    } else {
                        "{\"note\": \"No backtest run yet\"}"
                    }
                    Triple("reports/backtests/${s.selectedSymbol}_${s.selectedTimeframe}.json", "docs: export backtest report for ${s.selectedSymbol}", json)
                }
                else -> {
                    val exportPayload = mapOf(
                        "exported_at" to java.time.Instant.now().toString(),
                        "account_mode" to s.accountMode.name,
                        "risk_config" to s.riskConfig,
                        "strategies" to s.strategies,
                        "orders" to localOrders.value.take(50),
                    )
                    val content = moshi.adapter(Map::class.java).indent("  ").toJson(exportPayload)
                    Triple("exports/iq_quant_snapshot_${s.accountMode.name.lowercase()}.json", "chore: export IQ Quant strategies and trade journal", content)
                }
            }
            _uiState.update { it.copy(isBusy = true) }
            repository.exportToGithub(path, commitMsg, body)
                .onSuccess { url -> _uiState.update { it.copy(actionMessage = "อัปโหลดขึ้น GitHub สำเร็จ: $url") } }
                .onFailure { err -> _uiState.update { it.copy(actionMessage = "GitHub Export ล้มเหลว: ${err.message}") } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    private fun reconnectSignalStream() {
        activeSignalWs?.close(1000, "Switching stream")
        val s = _uiState.value
        viewModelScope.launch {
            activeSignalWs = repository.openSignalWebSocket(
                symbol = s.selectedSymbol,
                timeframe = s.selectedTimeframe,
                onMessage = { rawJson ->
                    runCatching { signalAdapter.fromJson(rawJson) }.getOrNull()?.let { sig ->
                        _uiState.update { it.copy(currentSignal = sig) }
                    }
                },
                onStatusChanged = { connected, _ ->
                    _uiState.update { it.copy(wsSignalsConnected = connected) }
                },
            )
        }
    }

    override fun onCleared() {
        activeSignalWs?.close(1000, "ViewModel cleared")
        super.onCleared()
    }

    companion object {
        val SUPPORTED_ASSETS = listOf(
            "EURUSD-OTC", "GBPUSD-OTC", "USDJPY-OTC", "AUDUSD-OTC", "EURJPY-OTC",
            "BTCUSD-OTC", "ETHUSD-OTC", "EURUSD", "GBPUSD", "XAUUSD",
        )
        val TIMEFRAMES = listOf("1m", "2m", "5m", "15m", "1h")

        private val DEFAULT_GITHUB_WORKFLOW_YAML = """
            name: IQ Quant Automated OTC Backtest
            on:
              schedule:
                - cron: "0 2 * * *"
              workflow_dispatch:
            jobs:
              backtest:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
                  - uses: actions/setup-python@v5
                    with:
                      python-version: "3.11"
                  - run: pip install -r python_engine/requirements.txt
                  - run: pytest python_engine/tests -v
        """.trimIndent()
    }
}
