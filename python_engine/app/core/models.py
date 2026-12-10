from __future__ import annotations

from datetime import datetime, timezone
from enum import Enum
from typing import Any, Dict, List, Optional
from pydantic import BaseModel, Field


class AccountMode(str, Enum):
    PRACTICE = "PRACTICE"
    REAL = "REAL"


class TradeDecision(str, Enum):
    CALL = "CALL"
    PUT = "PUT"
    NO_TRADE = "NO_TRADE"


class MarketRegime(str, Enum):
    STRONG_TREND = "STRONG_TREND"
    WEAK_TREND = "WEAK_TREND"
    SIDEWAYS = "SIDEWAYS"
    HIGH_VOLATILITY = "HIGH_VOLATILITY"
    LOW_VOLATILITY = "LOW_VOLATILITY"
    BREAKOUT = "BREAKOUT"
    REVERSAL = "REVERSAL"
    UNKNOWN = "UNKNOWN"


class RiskDecision(str, Enum):
    APPROVED = "APPROVED"
    REJECTED = "REJECTED"
    PAUSED = "PAUSED"
    EMERGENCY_STOP = "EMERGENCY_STOP"


class OrderLifecycle(str, Enum):
    CREATED = "CREATED"
    VALIDATED = "VALIDATED"
    AUTHORIZED = "AUTHORIZED"
    SUBMITTED = "SUBMITTED"
    ACCEPTED = "ACCEPTED"
    REJECTED = "REJECTED"
    PENDING = "PENDING"
    SETTLED = "SETTLED"
    FAILED = "FAILED"
    UNKNOWN = "UNKNOWN"


class PipelineStage(str, Enum):
    DATA = "DATA"
    VALIDATE = "VALIDATE"
    ANALYZE = "ANALYZE"
    SIGNAL = "SIGNAL"
    STRATEGY = "STRATEGY"
    RISK_GATE = "RISK_GATE"
    AUTHORIZE = "AUTHORIZE"
    SUBMIT = "SUBMIT"
    SETTLE = "SETTLE"
    LOG = "LOG"
    NOTIFY_SYNC = "NOTIFY_SYNC"


class Candle(BaseModel):
    timestamp: int
    open: float
    high: float
    low: float
    close: float
    volume: float = 0.0
    is_closed: bool = True


class DataQualityReport(BaseModel):
    is_valid: bool
    candle_count: int
    missing_candles: int = 0
    duplicate_timestamps: int = 0
    is_stale: bool = False
    quality_score: float = Field(ge=0.0, le=1.0)
    issues: List[str] = Field(default_factory=list)


class IndicatorSnapshot(BaseModel):
    symbol: str
    timeframe: str
    timestamp: int
    close: float
    is_confirmed_candle: bool
    rsi_14: float
    macd: float
    macd_signal: float
    macd_histogram: float
    ema_9: float
    ema_21: float
    ema_50: float
    ema_200: float
    bb_upper: float
    bb_middle: float
    bb_lower: float
    atr_14: float
    adx_14: float
    stoch_k: float
    stoch_d: float
    vwap: Optional[float] = None
    support_level: float
    resistance_level: float
    volatility_pct: float
    trend_strength: float
    market_regime: MarketRegime
    explanations: List[str] = Field(default_factory=list)


class SignalResponse(BaseModel):
    signal_id: str
    symbol: str
    timeframe: str
    decision: TradeDecision
    strategy: str
    probability: float = Field(ge=0.0, le=1.0)
    confidence: float = Field(ge=0.0, le=1.0)
    market_regime: MarketRegime
    supporting_evidence: List[str] = Field(default_factory=list)
    contradicting_evidence: List[str] = Field(default_factory=list)
    risk_score: float = Field(ge=0.0, le=1.0)
    entry_conditions: Dict[str, Any] = Field(default_factory=dict)
    invalidation_conditions: Dict[str, Any] = Field(default_factory=dict)
    expiry_seconds: Optional[int] = 60
    created_at: str = Field(default_factory=lambda: datetime.now(timezone.utc).isoformat())
    model_version: str = "quant-v1.2.0"


class VolatilityZone(str, Enum):
    OPTIMAL = "OPTIMAL"
    MODERATE = "MODERATE"
    LOW_SQUEEZE = "LOW_SQUEEZE"
    HIGH_RISK = "HIGH_RISK"


class AssetRecommendation(BaseModel):
    symbol: str
    display_name: str
    market_type: str  # "BINARY" or "OTC_24_7"
    is_otc: bool
    is_open_24_7: bool
    payout_percent: float
    allocation_weight: float
    suitability_score: float
    recommended_strategy: str
    recommended_timeframe: str
    market_regime: MarketRegime
    current_price: float
    signal_preview: TradeDecision
    probability: float
    reason: str
    atr_pct: float = 0.0
    bb_width_pct: float = 0.0
    wick_to_body_ratio: float = 1.0
    volatility_zone: VolatilityZone = VolatilityZone.MODERATE
    volatility_score: float = 50.0
    historical_win_rate: float = 0.0
    historical_profit_factor: float = 0.0
    historical_expectancy: float = 0.0
    historical_sample_count: int = 0
    session_window: str = ""
    session_win_rate: float = 0.0


class OtcScanReport(BaseModel):
    session_window: str
    scanned_timeframes: List[str]
    otc_only: bool = True
    best_overall_symbol: Optional[str] = None
    best_overall_timeframe: Optional[str] = None
    generated_at_utc: str = Field(default_factory=lambda: datetime.now(timezone.utc).isoformat())
    recommendations: List[AssetRecommendation] = Field(default_factory=list)


class StrategyInfo(BaseModel):
    id: str
    name: str
    enabled: bool = True
    suitable_regimes: List[MarketRegime]
    win_rate: float
    profit_factor: float
    max_drawdown: float
    sample_count: int
    expected_value: float
    entry_rules: str
    exit_rules: str
    risk_notes: str


class RiskConfig(BaseModel):
    max_risk_per_trade_pct: float = 2.0
    max_daily_loss_pct: float = 6.0
    max_drawdown_pct: float = 12.0
    max_consecutive_losses: int = 3
    max_open_positions: int = 3
    max_exposure_pct: float = 10.0
    min_probability_threshold: float = 0.56
    min_data_quality_threshold: float = 0.80
    max_volatility_pct: float = 2.5
    cooldown_minutes_after_losses: int = 15
    allow_otc_24_7: bool = True
    allow_real_trading: bool = False
    emergency_stop_active: bool = False


class RiskEvaluationRequest(BaseModel):
    symbol: str
    account_mode: AccountMode = AccountMode.PRACTICE
    stake_amount: float = Field(gt=0.0)
    account_balance: float = Field(gt=0.0)
    signal: SignalResponse
    data_quality: DataQualityReport
    idempotency_key: str


class RiskEvaluationResult(BaseModel):
    decision: RiskDecision
    reasons: List[str] = Field(default_factory=list)
    risk_score: float
    daily_loss_pct: float
    current_drawdown_pct: float
    consecutive_losses: int
    open_positions: int
    cooldown_remaining_seconds: int = 0
    evaluated_at: str = Field(default_factory=lambda: datetime.now(timezone.utc).isoformat())


class PipelineStepStatus(BaseModel):
    stage: PipelineStage
    status: str  # COMPLETED, FAILED, BLOCKED
    timestamp: str
    detail: str


class TradeAuthorizeRequest(BaseModel):
    symbol: str
    timeframe: str = "1m"
    account_mode: AccountMode = AccountMode.PRACTICE
    stake_amount: float = Field(gt=0.0)
    expiry_seconds: int = Field(default=60, ge=30, le=3600)
    idempotency_key: str
    confirm_real_mode: bool = False


class OrderRecord(BaseModel):
    order_id: str
    correlation_id: str
    idempotency_key: str
    broker_order_id: Optional[str] = None
    symbol: str
    timeframe: str
    account_mode: AccountMode
    decision: TradeDecision
    strategy: str
    stake_amount: float
    payout_percent: float
    entry_price: float
    exit_price: Optional[float] = None
    expiry_seconds: int
    probability: float
    confidence: float
    lifecycle: OrderLifecycle
    pnl: float = 0.0
    is_win: Optional[bool] = None
    error_message: Optional[str] = None
    pipeline_trace: List[PipelineStepStatus] = Field(default_factory=list)
    created_at: str
    settled_at: Optional[str] = None


class BacktestRequest(BaseModel):
    symbol: str
    timeframe: str = "1m"
    strategy_id: str = "regime_adaptive"
    candle_count: int = Field(default=300, ge=100, le=2000)
    stake_amount: float = Field(default=10.0, gt=0.0)
    payout_percent: float = Field(default=85.0, ge=50.0, le=98.0)
    min_probability: float = Field(default=0.55, ge=0.50, le=0.90)


class BacktestTrade(BaseModel):
    index: int
    timestamp: int
    decision: TradeDecision
    entry_price: float
    exit_price: float
    probability: float
    is_win: bool
    pnl: float
    equity_after: float


class BacktestResult(BaseModel):
    run_id: str
    symbol: str
    timeframe: str
    strategy_id: str
    total_trades: int
    winning_trades: int
    losing_trades: int
    win_rate: float
    net_pnl: float
    gross_profit: float
    gross_loss: float
    profit_factor: float
    max_drawdown: float
    expected_value: float
    walk_forward_oos_win_rate: float
    equity_curve: List[float]
    trades: List[BacktestTrade]
    created_at: str = Field(default_factory=lambda: datetime.now(timezone.utc).isoformat())


class PerformanceSummary(BaseModel):
    account_mode: AccountMode
    total_trades: int
    winning_trades: int
    losing_trades: int
    win_rate: float
    net_pnl: float
    gross_profit: float
    gross_loss: float
    profit_factor: float
    average_return: float
    max_drawdown: float
    consecutive_wins: int
    consecutive_losses: int
    by_strategy: Dict[str, Dict[str, float]] = Field(default_factory=dict)
    by_asset: Dict[str, Dict[str, float]] = Field(default_factory=dict)
    by_regime: Dict[str, Dict[str, float]] = Field(default_factory=dict)


class MLModelStatus(BaseModel):
    active_model_id: str
    model_version: str
    algorithm: str
    dataset_version: str
    calibration_method: str
    in_sample_accuracy: float
    out_of_sample_accuracy: float
    brier_score: float
    drift_score: float
    is_degraded: bool
    rollback_available_version: Optional[str] = None
    last_trained_at: str


class BrokerAuthStatus(str, Enum):
    SIGNED_OUT = "SIGNED_OUT"
    AWAITING_2FA = "AWAITING_2FA"
    VERIFIED = "VERIFIED"
    BRIDGE_UNCONFIGURED = "BRIDGE_UNCONFIGURED"
    ERROR = "ERROR"


class BrokerLoginRequest(BaseModel):
    email: str = Field(min_length=3, max_length=254)
    password: str = Field(min_length=4, max_length=256)


class Broker2FARequest(BaseModel):
    challenge_id: str = Field(min_length=2, max_length=128)
    code: str = Field(min_length=4, max_length=12)


class BrokerSessionRestoreRequest(BaseModel):
    email: str = Field(min_length=3, max_length=254)
    session_token: str = Field(min_length=6, max_length=1024)


class BrokerSessionResponse(BaseModel):
    status: BrokerAuthStatus
    email_masked: str = ""
    session_token: Optional[str] = None
    challenge_id: Optional[str] = None
    practice_balance: float = 0.0
    real_balance: float = 0.0
    real_verified: bool = False
    message: str = ""

