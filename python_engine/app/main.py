from __future__ import annotations

import asyncio
import logging
import uuid
from datetime import datetime, timezone
from typing import Dict, List, Optional

from fastapi import Depends, FastAPI, HTTPException, Query, Request, WebSocket, WebSocketDisconnect
from pydantic import BaseModel

from app.analysis.otc_scanner import OtcVolatilityScanner
from app.brokers.adapter import IQOptionBridgeAdapter
from app.core.models import (
    AccountMode,
    AssetRecommendation,
    BacktestRequest,
    BacktestResult,
    Broker2FARequest,
    BrokerLoginRequest,
    BrokerSessionResponse,
    BrokerSessionRestoreRequest,
    Candle,
    IndicatorSnapshot,
    MLModelStatus,
    OrderRecord,
    OtcScanReport,
    PerformanceSummary,
    RiskConfig,
    RiskEvaluationRequest,
    RiskEvaluationResult,
    SignalResponse,
    StrategyInfo,
    TradeAuthorizeRequest,
)
from app.core.security import require_api_auth, security_manager
from app.execution.pipeline import ExecutionPipeline
from app.indicators.engine import TechnicalAnalysisEngine
from app.market_data.feed import ASSET_CATALOG, MarketDataFeed, validate_candles
from app.ml.pipeline import MLModelPipeline
from app.persistence.sqlite_store import QuantSqliteStore
from app.risk.engine import RiskEngine
from app.signals.engine import AISignalEngine
from app.simulation.backtester import BacktestEngine
from app.strategies.selector import StrategyEngine

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
logger = logging.getLogger("iq_quant")

app = FastAPI(
    title="IQ Quant Hybrid Intelligence Engine",
    version="1.2.0",
    description="Quantitative analysis, AI signal generation, independent risk gate, backtesting, and IQ Option execution bridge.",
)

# Shared engine singletons (backed by persistent SQLite WAL storage)
sqlite_store = QuantSqliteStore()
market_feed = MarketDataFeed()
ta_engine = TechnicalAnalysisEngine()
strategy_engine = StrategyEngine(store=sqlite_store)
ml_pipeline = MLModelPipeline(store=sqlite_store)
signal_engine = AISignalEngine(strategy_engine, ml_pipeline)
risk_engine = RiskEngine(store=sqlite_store)
broker_adapter = IQOptionBridgeAdapter()
execution_pipeline = ExecutionPipeline(
    market_feed, ta_engine, signal_engine, risk_engine, broker_adapter, ml_pipeline, store=sqlite_store
)
backtest_engine = BacktestEngine(market_feed, ta_engine, signal_engine)
otc_scanner = OtcVolatilityScanner(market_feed, ta_engine, strategy_engine, signal_engine)

_latest_signals: Dict[str, SignalResponse] = {}


@app.middleware("http")
async def add_request_id_header(request: Request, call_next):
    req_id = request.headers.get("X-Request-ID") or f"req-{uuid.uuid4().hex[:10]}"
    response = await call_next(request)
    response.headers["X-Request-ID"] = req_id
    return response


class AnalysisRequest(BaseModel):
    symbol: str = "EURUSD-OTC"
    timeframe: str = "1m"


class StrategyToggleRequest(BaseModel):
    enabled: bool


class EmergencyStopRequest(BaseModel):
    active: bool


@app.get("/health")
async def health() -> Dict[str, object]:
    return {
        "status": "ok",
        "service": "iq-quant-fastapi",
        "version": "1.2.0",
        "auth_enabled": security_manager.auth_required,
        "risk_emergency_stop": risk_engine.get_config().emergency_stop_active,
        "real_mode_verified": broker_adapter.is_real_session_verified(),
        "timestamp": datetime.now(timezone.utc).isoformat(),
    }


@app.get("/api/v1/market/status", dependencies=[Depends(require_api_auth)])
async def market_status() -> Dict[str, object]:
    return {
        "status": "ONLINE",
        "otc_24_7_available": True,
        "supported_assets": len(ASSET_CATALOG),
        "practice_balance": broker_adapter.get_balance(AccountMode.PRACTICE),
        "real_balance": broker_adapter.get_balance(AccountMode.REAL),
        "real_verified": broker_adapter.is_real_session_verified(),
        "server_utc": datetime.now(timezone.utc).isoformat(),
    }


@app.get("/api/v1/market/candles", response_model=List[Candle], dependencies=[Depends(require_api_auth)])
async def get_candles(
    symbol: str = Query(default="EURUSD-OTC"),
    timeframe: str = Query(default="1m"),
    count: int = Query(default=120, ge=20, le=1000),
) -> List[Candle]:
    if symbol not in ASSET_CATALOG:
        raise HTTPException(status_code=404, detail=f"Unknown asset symbol: {symbol}")
    return market_feed.get_candles(symbol, timeframe, count=count)


@app.get("/api/v1/assets/otc-scanner", response_model=OtcScanReport, dependencies=[Depends(require_api_auth)])
async def otc_asset_scanner(
    timeframe: str = Query(default="1m"),
    scan_all_tf: bool = Query(default=False),
    otc_only: bool = Query(default=True),
) -> OtcScanReport:
    return otc_scanner.scan(timeframe=timeframe, scan_all_tf=scan_all_tf, otc_only=otc_only)


@app.get("/api/v1/assets/recommended", response_model=List[AssetRecommendation], dependencies=[Depends(require_api_auth)])
async def recommended_assets(
    timeframe: str = Query(default="1m"),
    otc_only: bool = Query(default=False),
) -> List[AssetRecommendation]:
    report = otc_scanner.scan(timeframe=timeframe, scan_all_tf=False, otc_only=otc_only)
    return report.recommendations


@app.post("/api/v1/analysis/run", response_model=IndicatorSnapshot, dependencies=[Depends(require_api_auth)])
async def run_analysis(req: AnalysisRequest) -> IndicatorSnapshot:
    if req.symbol not in ASSET_CATALOG:
        raise HTTPException(status_code=404, detail=f"Unknown asset symbol: {req.symbol}")
    spec = ASSET_CATALOG[req.symbol]
    candles = market_feed.get_candles(req.symbol, req.timeframe, count=220)
    return ta_engine.analyze(req.symbol, req.timeframe, candles, use_closed_only=True, has_reliable_volume=spec.has_reliable_volume)


@app.post("/api/v1/signals/generate", response_model=SignalResponse, dependencies=[Depends(require_api_auth)])
async def generate_signal(req: AnalysisRequest) -> SignalResponse:
    if req.symbol not in ASSET_CATALOG:
        raise HTTPException(status_code=404, detail=f"Unknown asset symbol: {req.symbol}")
    spec = ASSET_CATALOG[req.symbol]
    candles = market_feed.get_candles(req.symbol, req.timeframe, count=220)
    dq = validate_candles(candles, req.timeframe)
    snap = ta_engine.analyze(req.symbol, req.timeframe, candles, use_closed_only=True, has_reliable_volume=spec.has_reliable_volume)
    htf_candles = market_feed.get_candles(req.symbol, "5m", count=140)
    htf_snap = ta_engine.analyze(req.symbol, "5m", htf_candles, use_closed_only=True, has_reliable_volume=spec.has_reliable_volume)
    sig = signal_engine.generate_signal(req.symbol, req.timeframe, snap, dq, candles, htf_snap)
    _latest_signals[f"{req.symbol}:{req.timeframe}"] = sig
    return sig


@app.get("/api/v1/signals/latest", response_model=List[SignalResponse], dependencies=[Depends(require_api_auth)])
async def latest_signals() -> List[SignalResponse]:
    if not _latest_signals:
        await recommended_assets("1m")
    return list(_latest_signals.values())


@app.get("/api/v1/strategies", response_model=List[StrategyInfo], dependencies=[Depends(require_api_auth)])
async def list_strategies() -> List[StrategyInfo]:
    return strategy_engine.list_strategies()


@app.post("/api/v1/strategies/{strategy_id}/toggle", response_model=StrategyInfo, dependencies=[Depends(require_api_auth)])
async def toggle_strategy(strategy_id: str, req: StrategyToggleRequest) -> StrategyInfo:
    res = strategy_engine.toggle_strategy(strategy_id, req.enabled)
    if res is None:
        raise HTTPException(status_code=404, detail="Strategy not found")
    return res


@app.get("/api/v1/risk/status", dependencies=[Depends(require_api_auth)])
async def risk_status(account_mode: AccountMode = Query(default=AccountMode.PRACTICE)) -> Dict[str, object]:
    return {
        "config": risk_engine.get_config().model_dump(),
        "metrics": risk_engine.current_metrics(account_mode),
        "fail_closed_ready": True,
    }


@app.put("/api/v1/risk/config", response_model=RiskConfig, dependencies=[Depends(require_api_auth)])
async def update_risk_config(config: RiskConfig) -> RiskConfig:
    return risk_engine.update_config(config)


@app.post("/api/v1/risk/emergency-stop", response_model=RiskConfig, dependencies=[Depends(require_api_auth)])
async def emergency_stop(req: EmergencyStopRequest) -> RiskConfig:
    return risk_engine.trigger_emergency_stop(req.active)


@app.post("/api/v1/risk/evaluate", response_model=RiskEvaluationResult, dependencies=[Depends(require_api_auth)])
async def evaluate_risk(req: RiskEvaluationRequest) -> RiskEvaluationResult:
    spec = ASSET_CATALOG.get(req.symbol)
    candles = market_feed.get_candles(req.symbol, req.signal.timeframe, count=120)
    snap = ta_engine.analyze(req.symbol, req.signal.timeframe, candles, use_closed_only=True, has_reliable_volume=spec.has_reliable_volume if spec else False)
    return risk_engine.evaluate(
        req=req,
        volatility_pct=snap.volatility_pct,
        is_otc=spec.is_otc if spec else False,
        broker_verified_for_real=broker_adapter.is_real_session_verified(),
        commit_idempotency=False,
    )


@app.post("/api/v1/backtest/run", response_model=BacktestResult, dependencies=[Depends(require_api_auth)])
async def run_backtest(req: BacktestRequest) -> BacktestResult:
    if req.symbol not in ASSET_CATALOG:
        raise HTTPException(status_code=404, detail=f"Unknown asset symbol: {req.symbol}")
    result = backtest_engine.run_backtest(req)
    strategy_engine.update_strategy_metrics(
        strategy_id=req.strategy_id,
        win_rate=result.win_rate,
        profit_factor=result.profit_factor,
        max_drawdown=result.max_drawdown,
        sample_count=max(1, result.total_trades),
        expected_value=result.expected_value,
    )
    return result


@app.post("/api/v1/trading/simulation", response_model=OrderRecord, dependencies=[Depends(require_api_auth)])
async def trade_simulation(req: TradeAuthorizeRequest) -> OrderRecord:
    forced_practice = req.model_copy(update={"account_mode": AccountMode.PRACTICE, "confirm_real_mode": False})
    return await execution_pipeline.execute_pipeline_async(forced_practice, simulate_settlement=True)


@app.post("/api/v1/trading/authorize", response_model=OrderRecord, dependencies=[Depends(require_api_auth)])
async def trade_authorize(req: TradeAuthorizeRequest) -> OrderRecord:
    should_simulate = req.account_mode == AccountMode.PRACTICE
    return await execution_pipeline.execute_pipeline_async(req, simulate_settlement=should_simulate)


@app.post("/api/v1/trading/orders/{order_id}/reconcile", response_model=OrderRecord, dependencies=[Depends(require_api_auth)])
async def reconcile_order(order_id: str) -> OrderRecord:
    updated = await execution_pipeline.reconcile_order(order_id)
    if updated is None:
        raise HTTPException(status_code=404, detail=f"Order not found: {order_id}")
    return updated


@app.get("/api/v1/trading/orders", response_model=List[OrderRecord], dependencies=[Depends(require_api_auth)])
async def list_orders(account_mode: Optional[AccountMode] = Query(default=None)) -> List[OrderRecord]:
    return execution_pipeline.get_orders(account_mode)


@app.get("/api/v1/trading/performance", response_model=PerformanceSummary, dependencies=[Depends(require_api_auth)])
async def trading_performance(account_mode: AccountMode = Query(default=AccountMode.PRACTICE)) -> PerformanceSummary:
    return execution_pipeline.get_performance(account_mode)


@app.get("/api/v1/ml/status", response_model=MLModelStatus, dependencies=[Depends(require_api_auth)])
async def ml_status() -> MLModelStatus:
    return ml_pipeline.get_status()


@app.post("/api/v1/ml/train", response_model=MLModelStatus, dependencies=[Depends(require_api_auth)])
async def ml_train(symbol: str = Query(default="EURUSD-OTC"), timeframe: str = Query(default="1m")) -> MLModelStatus:
    candles = market_feed.get_candles(symbol, timeframe, count=300, include_live_bar=False)
    ml_pipeline.train_chronological(candles, dataset_version=f"ds-{symbol}-{timeframe}")
    return ml_pipeline.get_status()


@app.post("/api/v1/ml/rollback", response_model=MLModelStatus, dependencies=[Depends(require_api_auth)])
async def ml_rollback() -> MLModelStatus:
    ml_pipeline.rollback()
    return ml_pipeline.get_status()


@app.get("/api/v1/broker/session", response_model=BrokerSessionResponse, dependencies=[Depends(require_api_auth)])
async def broker_session_status() -> BrokerSessionResponse:
    return broker_adapter.get_session_status()


@app.post("/api/v1/broker/login", response_model=BrokerSessionResponse, dependencies=[Depends(require_api_auth)])
async def broker_login(req: BrokerLoginRequest) -> BrokerSessionResponse:
    return await broker_adapter.login(req.email, req.password)


@app.post("/api/v1/broker/2fa", response_model=BrokerSessionResponse, dependencies=[Depends(require_api_auth)])
async def broker_verify_2fa(req: Broker2FARequest) -> BrokerSessionResponse:
    return await broker_adapter.verify_2fa(req.challenge_id, req.code)


@app.post("/api/v1/broker/restore", response_model=BrokerSessionResponse, dependencies=[Depends(require_api_auth)])
async def broker_restore_session(req: BrokerSessionRestoreRequest) -> BrokerSessionResponse:
    return await broker_adapter.restore_session(req.email, req.session_token)


@app.post("/api/v1/broker/logout", response_model=BrokerSessionResponse, dependencies=[Depends(require_api_auth)])
async def broker_logout() -> BrokerSessionResponse:
    return await broker_adapter.logout()


@app.websocket("/ws/market")
async def ws_market(websocket: WebSocket, symbol: str = "EURUSD-OTC", timeframe: str = "1m"):
    try:
        await security_manager.verify_websocket(websocket)
        await websocket.accept()
        while True:
            candles = market_feed.get_candles(symbol, timeframe, count=5)
            if candles:
                await websocket.send_json({"symbol": symbol, "timeframe": timeframe, "candle": candles[-1].model_dump()})
            await asyncio.sleep(2.0)
    except WebSocketDisconnect:
        return


@app.websocket("/ws/signals")
async def ws_signals(websocket: WebSocket, symbol: str = "EURUSD-OTC", timeframe: str = "1m"):
    try:
        await security_manager.verify_websocket(websocket)
        await websocket.accept()
        while True:
            spec = ASSET_CATALOG.get(symbol)
            candles = market_feed.get_candles(symbol, timeframe, count=180)
            dq = validate_candles(candles, timeframe)
            snap = ta_engine.analyze(symbol, timeframe, candles, use_closed_only=True, has_reliable_volume=spec.has_reliable_volume if spec else False)
            sig = signal_engine.generate_signal(symbol, timeframe, snap, dq, candles)
            await websocket.send_json(sig.model_dump())
            await asyncio.sleep(5.0)
    except WebSocketDisconnect:
        return


@app.websocket("/ws/trading")
async def ws_trading(websocket: WebSocket):
    try:
        await security_manager.verify_websocket(websocket)
        await websocket.accept()
        while True:
            orders = execution_pipeline.get_orders()[:25]
            await websocket.send_json({"orders": [o.model_dump() for o in orders]})
            await asyncio.sleep(3.0)
    except WebSocketDisconnect:
        return


@app.websocket("/ws/system")
async def ws_system(websocket: WebSocket):
    try:
        await security_manager.verify_websocket(websocket)
        await websocket.accept()
        while True:
            await websocket.send_json({
                "status": "ok",
                "emergency_stop": risk_engine.get_config().emergency_stop_active,
                "practice_balance": broker_adapter.get_balance(AccountMode.PRACTICE),
                "real_balance": broker_adapter.get_balance(AccountMode.REAL),
                "real_verified": broker_adapter.is_real_session_verified(),
                "broker_status": broker_adapter.get_session_status().status.value,
                "utc": datetime.now(timezone.utc).isoformat(),
            })
            await asyncio.sleep(4.0)
    except WebSocketDisconnect:
        return
