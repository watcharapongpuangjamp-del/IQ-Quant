package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "candles", primaryKeys = ["symbol", "timeframe", "timestamp"])
data class CandleEntity(
    val symbol: String,
    val timeframe: String,
    val timestamp: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val isClosed: Boolean,
)

@Entity(tableName = "signals")
data class SignalEntity(
    @PrimaryKey val signalId: String,
    val symbol: String,
    val timeframe: String,
    val decision: String,
    val strategy: String,
    val probability: Double,
    val confidence: Double,
    val marketRegime: String,
    val supportingSummary: String,
    val contradictingSummary: String,
    val riskScore: Double,
    val expirySeconds: Int?,
    val modelVersion: String,
    val createdAt: String,
)

@Entity(tableName = "orders")
data class OrderEntity(
    @PrimaryKey val orderId: String,
    val correlationId: String,
    val idempotencyKey: String,
    val symbol: String,
    val timeframe: String,
    val accountMode: String,
    val decision: String,
    val strategy: String,
    val stakeAmount: Double,
    val payoutPercent: Double,
    val entryPrice: Double,
    val exitPrice: Double?,
    val expirySeconds: Int,
    val probability: Double,
    val confidence: Double,
    val lifecycle: String,
    val pnl: Double,
    val isWin: Boolean?,
    val errorMessage: String?,
    val pipelineTraceSummary: String,
    val createdAt: String,
    val settledAt: String?,
)

@Entity(tableName = "backtest_runs")
data class BacktestRunEntity(
    @PrimaryKey val runId: String,
    val symbol: String,
    val timeframe: String,
    val strategyId: String,
    val totalTrades: Int,
    val winningTrades: Int,
    val winRate: Double,
    val netPnl: Double,
    val profitFactor: Double,
    val maxDrawdown: Double,
    val expectedValue: Double,
    val walkForwardOosWinRate: Double,
    val equityCurveCsv: String,
    val createdAt: String,
)

@Entity(tableName = "risk_config")
data class RiskConfigEntity(
    @PrimaryKey val id: Int = 1,
    val maxRiskPerTradePct: Double = 2.0,
    val maxDailyLossPct: Double = 6.0,
    val maxDrawdownPct: Double = 12.0,
    val maxConsecutiveLosses: Int = 3,
    val maxOpenPositions: Int = 3,
    val maxExposurePct: Double = 10.0,
    val minProbabilityThreshold: Double = 0.56,
    val minDataQualityThreshold: Double = 0.80,
    val maxVolatilityPct: Double = 2.5,
    val cooldownMinutesAfterLosses: Int = 15,
    val allowOtc247: Boolean = true,
    val allowRealTrading: Boolean = false,
    val emergencyStopActive: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "strategy_configs")
data class StrategyConfigEntity(
    @PrimaryKey val id: String,
    val name: String,
    val enabled: Boolean,
    val winRate: Double,
    val profitFactor: Double,
    val maxDrawdown: Double,
    val sampleCount: Int,
    val expectedValue: Double,
    val entryRules: String,
    val exitRules: String,
    val riskNotes: String,
)

@Entity(tableName = "audit_events")
data class AuditEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val stage: String,
    val severity: String,
    val message: String,
    val accountMode: String,
    val timestamp: Long = System.currentTimeMillis(),
)
