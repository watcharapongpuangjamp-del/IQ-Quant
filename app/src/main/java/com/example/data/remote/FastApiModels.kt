package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class HealthDto(
    val status: String = "unknown",
    val service: String = "",
    val version: String = "",
    @Json(name = "auth_enabled") val authEnabled: Boolean = false,
    @Json(name = "risk_emergency_stop") val riskEmergencyStop: Boolean = false,
    @Json(name = "real_mode_verified") val realModeVerified: Boolean = false,
    val timestamp: String = "",
)

@JsonClass(generateAdapter = true)
data class MarketStatusDto(
    val status: String = "OFFLINE",
    @Json(name = "otc_24_7_available") val otc247Available: Boolean = false,
    @Json(name = "supported_assets") val supportedAssets: Int = 0,
    @Json(name = "practice_balance") val practiceBalance: Double = 0.0,
    @Json(name = "real_balance") val realBalance: Double = 0.0,
    @Json(name = "real_verified") val realVerified: Boolean = false,
    @Json(name = "server_utc") val serverUtc: String = "",
)

@JsonClass(generateAdapter = true)
data class CandleDto(
    val timestamp: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0,
    @Json(name = "is_closed") val isClosed: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class AnalysisRequestDto(
    val symbol: String,
    val timeframe: String,
)

@JsonClass(generateAdapter = true)
data class IndicatorSnapshotDto(
    val symbol: String,
    val timeframe: String,
    val timestamp: Long,
    val close: Double,
    @Json(name = "is_confirmed_candle") val isConfirmedCandle: Boolean,
    @Json(name = "rsi_14") val rsi14: Double,
    val macd: Double,
    @Json(name = "macd_signal") val macdSignal: Double,
    @Json(name = "macd_histogram") val macdHistogram: Double,
    @Json(name = "ema_9") val ema9: Double,
    @Json(name = "ema_21") val ema21: Double,
    @Json(name = "ema_50") val ema50: Double,
    @Json(name = "ema_200") val ema200: Double,
    @Json(name = "bb_upper") val bbUpper: Double,
    @Json(name = "bb_middle") val bbMiddle: Double,
    @Json(name = "bb_lower") val bbLower: Double,
    @Json(name = "atr_14") val atr14: Double,
    @Json(name = "adx_14") val adx14: Double,
    @Json(name = "stoch_k") val stochK: Double,
    @Json(name = "stoch_d") val stochD: Double,
    val vwap: Double? = null,
    @Json(name = "support_level") val supportLevel: Double,
    @Json(name = "resistance_level") val resistanceLevel: Double,
    @Json(name = "volatility_pct") val volatilityPct: Double,
    @Json(name = "trend_strength") val trendStrength: Double,
    @Json(name = "market_regime") val marketRegime: String,
    val explanations: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class SignalDto(
    @Json(name = "signal_id") val signalId: String,
    val symbol: String,
    val timeframe: String,
    val decision: String,
    val strategy: String,
    val probability: Double,
    val confidence: Double,
    @Json(name = "market_regime") val marketRegime: String,
    @Json(name = "supporting_evidence") val supportingEvidence: List<String> = emptyList(),
    @Json(name = "contradicting_evidence") val contradictingEvidence: List<String> = emptyList(),
    @Json(name = "risk_score") val riskScore: Double,
    @Json(name = "expiry_seconds") val expirySeconds: Int? = 60,
    @Json(name = "created_at") val createdAt: String = "",
    @Json(name = "model_version") val modelVersion: String = "",
)

@JsonClass(generateAdapter = true)
data class AssetRecommendationDto(
    val symbol: String,
    @Json(name = "display_name") val displayName: String,
    @Json(name = "market_type") val marketType: String,
    @Json(name = "is_otc") val isOtc: Boolean,
    @Json(name = "is_open_24_7") val isOpen247: Boolean,
    @Json(name = "payout_percent") val payoutPercent: Double,
    @Json(name = "allocation_weight") val allocationWeight: Double,
    @Json(name = "suitability_score") val suitabilityScore: Double,
    @Json(name = "recommended_strategy") val recommendedStrategy: String,
    @Json(name = "recommended_timeframe") val recommendedTimeframe: String,
    @Json(name = "market_regime") val marketRegime: String,
    @Json(name = "current_price") val currentPrice: Double,
    @Json(name = "signal_preview") val signalPreview: String,
    val probability: Double,
    val reason: String,
    @Json(name = "atr_pct") val atrPct: Double = 0.0,
    @Json(name = "bb_width_pct") val bbWidthPct: Double = 0.0,
    @Json(name = "wick_to_body_ratio") val wickToBodyRatio: Double = 1.0,
    @Json(name = "volatility_zone") val volatilityZone: String = "MODERATE",
    @Json(name = "volatility_score") val volatilityScore: Double = 50.0,
    @Json(name = "historical_win_rate") val historicalWinRate: Double = 0.0,
    @Json(name = "historical_profit_factor") val historicalProfitFactor: Double = 0.0,
    @Json(name = "historical_expectancy") val historicalExpectancy: Double = 0.0,
    @Json(name = "historical_sample_count") val historicalSampleCount: Int = 0,
    @Json(name = "session_window") val sessionWindow: String = "",
    @Json(name = "session_win_rate") val sessionWinRate: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class OtcScanReportDto(
    @Json(name = "session_window") val sessionWindow: String = "",
    @Json(name = "scanned_timeframes") val scannedTimeframes: List<String> = emptyList(),
    @Json(name = "otc_only") val otcOnly: Boolean = true,
    @Json(name = "best_overall_symbol") val bestOverallSymbol: String? = null,
    @Json(name = "best_overall_timeframe") val bestOverallTimeframe: String? = null,
    @Json(name = "generated_at_utc") val generatedAtUtc: String = "",
    val recommendations: List<AssetRecommendationDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class StrategyInfoDto(
    val id: String,
    val name: String,
    val enabled: Boolean,
    @Json(name = "suitable_regimes") val suitableRegimes: List<String> = emptyList(),
    @Json(name = "win_rate") val winRate: Double,
    @Json(name = "profit_factor") val profitFactor: Double,
    @Json(name = "max_drawdown") val maxDrawdown: Double,
    @Json(name = "sample_count") val sampleCount: Int,
    @Json(name = "expected_value") val expectedValue: Double,
    @Json(name = "entry_rules") val entryRules: String,
    @Json(name = "exit_rules") val exitRules: String,
    @Json(name = "risk_notes") val riskNotes: String,
)

@JsonClass(generateAdapter = true)
data class StrategyToggleRequestDto(val enabled: Boolean)

@JsonClass(generateAdapter = true)
data class RiskConfigDto(
    @Json(name = "max_risk_per_trade_pct") val maxRiskPerTradePct: Double = 2.0,
    @Json(name = "max_daily_loss_pct") val maxDailyLossPct: Double = 6.0,
    @Json(name = "max_drawdown_pct") val maxDrawdownPct: Double = 12.0,
    @Json(name = "max_consecutive_losses") val maxConsecutiveLosses: Int = 3,
    @Json(name = "max_open_positions") val maxOpenPositions: Int = 3,
    @Json(name = "max_exposure_pct") val maxExposurePct: Double = 10.0,
    @Json(name = "min_probability_threshold") val minProbabilityThreshold: Double = 0.56,
    @Json(name = "min_data_quality_threshold") val minDataQualityThreshold: Double = 0.80,
    @Json(name = "max_volatility_pct") val maxVolatilityPct: Double = 2.5,
    @Json(name = "cooldown_minutes_after_losses") val cooldownMinutesAfterLosses: Int = 15,
    @Json(name = "allow_otc_24_7") val allowOtc247: Boolean = true,
    @Json(name = "allow_real_trading") val allowRealTrading: Boolean = false,
    @Json(name = "emergency_stop_active") val emergencyStopActive: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class RiskMetricsDto(
    @Json(name = "daily_loss_pct") val dailyLossPct: Double = 0.0,
    @Json(name = "current_drawdown_pct") val currentDrawdownPct: Double = 0.0,
    @Json(name = "consecutive_losses") val consecutiveLosses: Double = 0.0,
    @Json(name = "open_positions") val openPositions: Double = 0.0,
    @Json(name = "cooldown_remaining_seconds") val cooldownRemainingSeconds: Double = 0.0,
)

@JsonClass(generateAdapter = true)
data class RiskStatusDto(
    val config: RiskConfigDto,
    val metrics: RiskMetricsDto,
    @Json(name = "fail_closed_ready") val failClosedReady: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class EmergencyStopRequestDto(val active: Boolean)

@JsonClass(generateAdapter = true)
data class PipelineStepDto(
    val stage: String,
    val status: String,
    val timestamp: String,
    val detail: String,
)

@JsonClass(generateAdapter = true)
data class TradeAuthorizeRequestDto(
    val symbol: String,
    val timeframe: String = "1m",
    @Json(name = "account_mode") val accountMode: String = "PRACTICE",
    @Json(name = "stake_amount") val stakeAmount: Double,
    @Json(name = "expiry_seconds") val expirySeconds: Int = 60,
    @Json(name = "idempotency_key") val idempotencyKey: String,
    @Json(name = "confirm_real_mode") val confirmRealMode: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class OrderRecordDto(
    @Json(name = "order_id") val orderId: String,
    @Json(name = "correlation_id") val correlationId: String,
    @Json(name = "idempotency_key") val idempotencyKey: String,
    @Json(name = "broker_order_id") val brokerOrderId: String? = null,
    val symbol: String,
    val timeframe: String,
    @Json(name = "account_mode") val accountMode: String,
    val decision: String,
    val strategy: String,
    @Json(name = "stake_amount") val stakeAmount: Double,
    @Json(name = "payout_percent") val payoutPercent: Double,
    @Json(name = "entry_price") val entryPrice: Double,
    @Json(name = "exit_price") val exitPrice: Double? = null,
    @Json(name = "expiry_seconds") val expirySeconds: Int,
    val probability: Double,
    val confidence: Double,
    val lifecycle: String,
    val pnl: Double = 0.0,
    @Json(name = "is_win") val isWin: Boolean? = null,
    @Json(name = "error_message") val errorMessage: String? = null,
    @Json(name = "pipeline_trace") val pipelineTrace: List<PipelineStepDto> = emptyList(),
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "settled_at") val settledAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class BacktestRequestDto(
    val symbol: String,
    val timeframe: String = "1m",
    @Json(name = "strategy_id") val strategyId: String = "regime_adaptive",
    @Json(name = "candle_count") val candleCount: Int = 240,
    @Json(name = "stake_amount") val stakeAmount: Double = 10.0,
    @Json(name = "payout_percent") val payoutPercent: Double = 85.0,
    @Json(name = "min_probability") val minProbability: Double = 0.55,
)

@JsonClass(generateAdapter = true)
data class BacktestTradeDto(
    val index: Int,
    val timestamp: Long,
    val decision: String,
    @Json(name = "entry_price") val entryPrice: Double,
    @Json(name = "exit_price") val exitPrice: Double,
    val probability: Double,
    @Json(name = "is_win") val isWin: Boolean,
    val pnl: Double,
    @Json(name = "equity_after") val equityAfter: Double,
)

@JsonClass(generateAdapter = true)
data class BacktestResultDto(
    @Json(name = "run_id") val runId: String,
    val symbol: String,
    val timeframe: String,
    @Json(name = "strategy_id") val strategyId: String,
    @Json(name = "total_trades") val totalTrades: Int,
    @Json(name = "winning_trades") val winningTrades: Int,
    @Json(name = "losing_trades") val losingTrades: Int,
    @Json(name = "win_rate") val winRate: Double,
    @Json(name = "net_pnl") val netPnl: Double,
    @Json(name = "gross_profit") val grossProfit: Double,
    @Json(name = "gross_loss") val grossLoss: Double,
    @Json(name = "profit_factor") val profitFactor: Double,
    @Json(name = "max_drawdown") val maxDrawdown: Double,
    @Json(name = "expected_value") val expectedValue: Double,
    @Json(name = "walk_forward_oos_win_rate") val walkForwardOosWinRate: Double,
    @Json(name = "equity_curve") val equityCurve: List<Double> = emptyList(),
    val trades: List<BacktestTradeDto> = emptyList(),
    @Json(name = "created_at") val createdAt: String = "",
)

@JsonClass(generateAdapter = true)
data class PerformanceSummaryDto(
    @Json(name = "account_mode") val accountMode: String,
    @Json(name = "total_trades") val totalTrades: Int,
    @Json(name = "winning_trades") val winningTrades: Int,
    @Json(name = "losing_trades") val losingTrades: Int,
    @Json(name = "win_rate") val winRate: Double,
    @Json(name = "net_pnl") val netPnl: Double,
    @Json(name = "gross_profit") val grossProfit: Double,
    @Json(name = "gross_loss") val grossLoss: Double,
    @Json(name = "profit_factor") val profitFactor: Double,
    @Json(name = "average_return") val averageReturn: Double,
    @Json(name = "max_drawdown") val maxDrawdown: Double,
    @Json(name = "consecutive_wins") val consecutiveWins: Int,
    @Json(name = "consecutive_losses") val consecutiveLosses: Int,
)

@JsonClass(generateAdapter = true)
data class MLModelStatusDto(
    @Json(name = "active_model_id") val activeModelId: String,
    @Json(name = "model_version") val modelVersion: String,
    val algorithm: String,
    @Json(name = "dataset_version") val datasetVersion: String,
    @Json(name = "calibration_method") val calibrationMethod: String,
    @Json(name = "in_sample_accuracy") val inSampleAccuracy: Double,
    @Json(name = "out_of_sample_accuracy") val outOfSampleAccuracy: Double,
    @Json(name = "brier_score") val brierScore: Double,
    @Json(name = "drift_score") val driftScore: Double,
    @Json(name = "is_degraded") val isDegraded: Boolean,
    @Json(name = "rollback_available_version") val rollbackAvailableVersion: String? = null,
    @Json(name = "last_trained_at") val lastTrainedAt: String,
)

@JsonClass(generateAdapter = true)
data class BrokerLoginRequestDto(
    val email: String,
    val password: String,
)

@JsonClass(generateAdapter = true)
data class Broker2FARequestDto(
    @Json(name = "challenge_id") val challengeId: String,
    val code: String,
)

@JsonClass(generateAdapter = true)
data class BrokerSessionRestoreRequestDto(
    val email: String,
    @Json(name = "session_token") val sessionToken: String,
)

@JsonClass(generateAdapter = true)
data class BrokerSessionResponseDto(
    val status: String = "SIGNED_OUT",
    @Json(name = "email_masked") val emailMasked: String = "",
    @Json(name = "session_token") val sessionToken: String? = null,
    @Json(name = "challenge_id") val challengeId: String? = null,
    @Json(name = "practice_balance") val practiceBalance: Double = 0.0,
    @Json(name = "real_balance") val realBalance: Double = 0.0,
    @Json(name = "real_verified") val realVerified: Boolean = false,
    val message: String = "",
)

@JsonClass(generateAdapter = true)
data class WsMarketPayloadDto(
    val symbol: String,
    val timeframe: String,
    val candle: CandleDto? = null,
)

@JsonClass(generateAdapter = true)
data class WsTradingPayloadDto(
    val orders: List<OrderRecordDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class WsSystemPayloadDto(
    val status: String = "ok",
    @Json(name = "emergency_stop") val emergencyStop: Boolean = false,
    @Json(name = "practice_balance") val practiceBalance: Double = 0.0,
    @Json(name = "real_balance") val realBalance: Double = 0.0,
    @Json(name = "real_verified") val realVerified: Boolean = false,
    @Json(name = "broker_status") val brokerStatus: String = "SIGNED_OUT",
    val utc: String = "",
)

