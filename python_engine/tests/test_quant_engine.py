from __future__ import annotations

import os
import sys
import time

import pytest
from fastapi.testclient import TestClient

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app.analysis.otc_scanner import OtcVolatilityScanner, get_ict_session_window
from app.core.models import (
    AccountMode,
    BacktestRequest,
    Candle,
    DataQualityReport,
    MarketRegime,
    RiskDecision,
    RiskEvaluationRequest,
    SignalResponse,
    TradeAuthorizeRequest,
    TradeDecision,
    VolatilityZone,
)
from app.indicators.engine import TechnicalAnalysisEngine
from app.main import app
from app.market_data.feed import MarketDataFeed, validate_candles
from app.ml.pipeline import MLModelPipeline
from app.risk.engine import RiskEngine
from app.signals.engine import AISignalEngine
from app.simulation.backtester import BacktestEngine
from app.strategies.selector import StrategyEngine


def test_validate_candles_detects_duplicates_missing_and_stale():
    now = int(time.time())
    candles = [
        Candle(timestamp=now - 600, open=1.1, high=1.12, low=1.09, close=1.11, is_closed=True),
        Candle(timestamp=now - 600, open=1.1, high=1.12, low=1.09, close=1.11, is_closed=True),  # duplicate
        Candle(timestamp=now - 420, open=1.11, high=1.13, low=1.10, close=1.12, is_closed=True),  # missing 2 bars
    ]
    report = validate_candles(candles, timeframe="1m", now_ts=now)
    assert not report.is_valid
    assert report.duplicate_timestamps == 1
    assert report.missing_candles >= 1
    assert report.is_stale is True


def test_technical_analysis_excludes_live_bar_and_computes_indicators():
    feed = MarketDataFeed()
    candles = feed.get_candles("EURUSD-OTC", "1m", count=180, include_live_bar=True)
    assert candles[-1].is_closed is False
    ta = TechnicalAnalysisEngine()
    snap = ta.analyze("EURUSD-OTC", "1m", candles, use_closed_only=True, has_reliable_volume=False)
    assert snap.is_confirmed_candle is True
    assert snap.timestamp == candles[-2].timestamp
    assert 0.0 <= snap.rsi_14 <= 100.0
    assert snap.bb_upper >= snap.bb_middle >= snap.bb_lower
    assert snap.vwap is None  # OTC FX has no reliable volume


def test_signal_engine_returns_no_trade_on_insufficient_data():
    strat = StrategyEngine()
    ml = MLModelPipeline()
    sig_engine = AISignalEngine(strat, ml)
    feed = MarketDataFeed()
    candles = feed.get_candles("EURUSD-OTC", "1m", count=30)
    dq = validate_candles(candles, "1m")
    ta = TechnicalAnalysisEngine()
    snap = ta.analyze("EURUSD-OTC", "1m", candles)
    sig = sig_engine.generate_signal("EURUSD-OTC", "1m", snap, dq, candles)
    assert sig.decision == TradeDecision.NO_TRADE
    assert sig.risk_score == 1.0


def test_risk_engine_enforces_real_gate_duplicate_and_emergency_stop():
    risk = RiskEngine()
    valid_sig = SignalResponse(
        signal_id="sig-1",
        symbol="EURUSD-OTC",
        timeframe="1m",
        decision=TradeDecision.CALL,
        strategy="EMA Trend Following",
        probability=0.64,
        confidence=0.80,
        market_regime=MarketRegime.STRONG_TREND,
        risk_score=0.25,
    )
    valid_dq = DataQualityReport(is_valid=True, candle_count=180, quality_score=0.98)

    # REAL mode blocked if unverified
    real_req = RiskEvaluationRequest(
        symbol="EURUSD-OTC",
        account_mode=AccountMode.REAL,
        stake_amount=10.0,
        account_balance=1000.0,
        signal=valid_sig,
        data_quality=valid_dq,
        idempotency_key="idem-real-1",
    )
    res_real = risk.evaluate(real_req, volatility_pct=0.2, is_otc=True, broker_verified_for_real=False)
    assert res_real.decision == RiskDecision.REJECTED

    # PRACTICE mode approved, then duplicate rejected
    prac_req = real_req.model_copy(update={"account_mode": AccountMode.PRACTICE, "idempotency_key": "idem-prac-1"})
    res_ok = risk.evaluate(prac_req, volatility_pct=0.2, is_otc=True, broker_verified_for_real=False)
    assert res_ok.decision == RiskDecision.APPROVED

    res_dup = risk.evaluate(prac_req, volatility_pct=0.2, is_otc=True, broker_verified_for_real=False)
    assert res_dup.decision == RiskDecision.REJECTED

    # Emergency stop blocks everything
    risk.trigger_emergency_stop(True)
    prac_req2 = prac_req.model_copy(update={"idempotency_key": "idem-prac-2"})
    res_stop = risk.evaluate(prac_req2, volatility_pct=0.2, is_otc=True, broker_verified_for_real=False)
    assert res_stop.decision == RiskDecision.EMERGENCY_STOP


def test_ml_pipeline_no_leakage_and_training():
    feed = MarketDataFeed()
    candles = feed.get_candles("BTCUSD-OTC", "1m", count=180, include_live_bar=False)
    ml = MLModelPipeline()
    f_before = ml.extract_features_no_leakage(candles, 100)
    # Mutate future candles strictly after index 100
    mutated = list(candles)
    mutated[101] = mutated[101].model_copy(update={"close": mutated[101].close * 3.0})
    f_after = ml.extract_features_no_leakage(mutated, 100)
    assert (f_before == f_after).all()

    rec = ml.train_chronological(candles)
    assert 0.0 <= rec.oos_acc <= 1.0
    assert 0.0 <= rec.brier_score <= 1.0


def test_backtester_and_fastapi_endpoints():
    feed = MarketDataFeed()
    ta = TechnicalAnalysisEngine()
    strat = StrategyEngine()
    ml = MLModelPipeline()
    sig = AISignalEngine(strat, ml)
    bt = BacktestEngine(feed, ta, sig)
    bt_res = bt.run_backtest(BacktestRequest(symbol="EURUSD-OTC", timeframe="1m", strategy_id="regime_adaptive", candle_count=180))
    assert bt_res.symbol == "EURUSD-OTC"
    assert len(bt_res.equity_curve) >= 1

    client = TestClient(app)
    assert client.get("/health").status_code == 200
    rec_res = client.get("/api/v1/assets/recommended?timeframe=1m")
    assert rec_res.status_code == 200
    assert len(rec_res.json()) >= 5
    # Verify OTC 24/7 assets present
    assert any(item["is_otc"] and item["is_open_24_7"] for item in rec_res.json())

    # Execute simulation order with idempotency
    order_payload = TradeAuthorizeRequest(
        symbol="EURUSD-OTC",
        timeframe="1m",
        account_mode=AccountMode.PRACTICE,
        stake_amount=10.0,
        expiry_seconds=60,
        idempotency_key="test-order-001",
    ).model_dump()
    ord_res = client.post("/api/v1/trading/simulation", json=order_payload)
    assert ord_res.status_code == 200
    body = ord_res.json()
    assert len(body["pipeline_trace"]) >= 6
    # Resending same idempotency_key returns exact same order_id without duplicate execution
    ord_res2 = client.post("/api/v1/trading/simulation", json=order_payload)
    assert ord_res2.json()["order_id"] == body["order_id"]


def test_broker_auth_endpoints_do_not_fake_login(monkeypatch):
    monkeypatch.delenv("IQ_OPTION_BRIDGE_URL", raising=False)
    client = TestClient(app)

    sess = client.get("/api/v1/broker/session")
    assert sess.status_code == 200
    assert sess.json()["real_verified"] is False

    login_res = client.post(
        "/api/v1/broker/login",
        json={"email": "trader@example.com", "password": "secret-password"},
    )
    assert login_res.status_code == 200
    assert login_res.json()["status"] == "BRIDGE_UNCONFIGURED"
    assert login_res.json()["real_verified"] is False
    # Password must never appear in response body
    assert "secret-password" not in login_res.text

    logout_res = client.post("/api/v1/broker/logout")
    assert logout_res.status_code == 200
    assert logout_res.json()["status"] == "SIGNED_OUT"


def test_otc_volatility_and_session_scanner():
    feed = MarketDataFeed()
    ta = TechnicalAnalysisEngine()
    strat = StrategyEngine()
    ml = MLModelPipeline()
    sig = AISignalEngine(strat, ml)
    scanner = OtcVolatilityScanner(feed, ta, strat, sig)

    bucket_id, label = get_ict_session_window(1733800000)
    assert bucket_id in (0, 1, 2, 3)
    assert "ICT" in label

    report = scanner.scan(timeframe="1m", scan_all_tf=True, otc_only=True)
    assert report.otc_only is True
    assert report.scanned_timeframes == ["1m", "2m", "5m", "15m"]
    assert len(report.recommendations) >= 5
    assert all(rec.is_otc for rec in report.recommendations)
    assert all(rec.volatility_zone in tuple(VolatilityZone) for rec in report.recommendations)
    assert all(rec.historical_sample_count >= 0 for rec in report.recommendations)

    # Top recommendations should be sorted descending by suitability_score
    scores = [rec.suitability_score for rec in report.recommendations]
    assert scores == sorted(scores, reverse=True)

    client = TestClient(app)
    res = client.get("/api/v1/assets/otc-scanner?timeframe=1m&scan_all_tf=true&otc_only=true")
    assert res.status_code == 200
    body = res.json()
    assert body["best_overall_symbol"] == body["recommendations"][0]["symbol"]
    assert body["otc_only"] is True


def test_sqlite_persistence_survives_engine_reinstantiation(tmp_path):
    from starlette.websockets import WebSocketDisconnect
    from app.brokers.adapter import IQOptionBridgeAdapter
    from app.core.models import OrderLifecycle, RiskConfig
    from app.execution.pipeline import ExecutionPipeline
    from app.persistence.sqlite_store import QuantSqliteStore

    db_file = str(tmp_path / "quant_restart.db")
    store1 = QuantSqliteStore(db_file)
    feed = MarketDataFeed()
    ta = TechnicalAnalysisEngine()
    strat1 = StrategyEngine(store=store1)
    ml1 = MLModelPipeline(store=store1)
    candles = feed.get_candles("EURUSD-OTC", "1m", count=180, include_live_bar=False)
    trained = ml1.train_chronological(candles, dataset_version="ds-sqlite-test")
    strat1.toggle_strategy("rsi_reversal", False)

    risk1 = RiskEngine(store=store1)
    risk1.update_config(RiskConfig(max_risk_per_trade_pct=1.5, allow_real_trading=False))
    broker1 = IQOptionBridgeAdapter()
    sig1 = AISignalEngine(strat1, ml1)
    pipe1 = ExecutionPipeline(feed, ta, sig1, risk1, broker1, ml1, store=store1)

    req = TradeAuthorizeRequest(
        symbol="EURUSD-OTC",
        timeframe="1m",
        account_mode=AccountMode.PRACTICE,
        stake_amount=10.0,
        expiry_seconds=60,
        idempotency_key="sqlite-persist-001",
    )
    order1 = pipe1.execute_pipeline(req, simulate_settlement=False)
    assert order1.lifecycle == OrderLifecycle.PENDING
    store1.close()

    # Re-instantiate all engines from the same SQLite database (simulating server restart)
    store2 = QuantSqliteStore(db_file)
    strat2 = StrategyEngine(store=store2)
    ml2 = MLModelPipeline(store=store2)
    risk2 = RiskEngine(store=store2)
    broker2 = IQOptionBridgeAdapter()
    sig2 = AISignalEngine(strat2, ml2)
    pipe2 = ExecutionPipeline(feed, ta, sig2, risk2, broker2, ml2, store=store2)

    assert risk2.get_config().max_risk_per_trade_pct == 1.5
    assert "sqlite-persist-001" in risk2._seen_idempotency_keys
    assert ml2.get_status().model_version == trained.version
    assert any(s.id == "rsi_reversal" and not s.enabled for s in strat2.list_strategies())

    reloaded = pipe2.get_orders()
    assert len(reloaded) == 1
    assert reloaded[0].order_id == order1.order_id
    assert reloaded[0].lifecycle == OrderLifecycle.PENDING
    # Re-sending same idempotency key after restart never duplicates
    dup = pipe2.execute_pipeline(req, simulate_settlement=True)
    assert dup.order_id == order1.order_id
    store2.close()


def test_order_reconcile_endpoint_and_websocket_bearer_auth(monkeypatch):
    from starlette.websockets import WebSocketDisconnect
    from app.core.security import security_manager
    from app.main import execution_pipeline

    client = TestClient(app)
    pending_order = execution_pipeline.execute_pipeline(
        TradeAuthorizeRequest(
            symbol="EURUSD-OTC",
            timeframe="1m",
            account_mode=AccountMode.PRACTICE,
            stake_amount=10.0,
            expiry_seconds=60,
            idempotency_key="reconcile-test-001",
        ),
        simulate_settlement=False,
    )
    assert pending_order.lifecycle.value == "PENDING"

    rec_res = client.post(f"/api/v1/trading/orders/{pending_order.order_id}/reconcile")
    assert rec_res.status_code == 200
    assert rec_res.json()["lifecycle"] == "SETTLED"

    missing_res = client.post("/api/v1/trading/orders/non-existent-id/reconcile")
    assert missing_res.status_code == 404

    monkeypatch.setattr(security_manager, "_configured_token", "test-ws-secret-token")
    with pytest.raises(WebSocketDisconnect):
        with client.websocket_connect("/ws/system", headers={"Authorization": "Bearer wrong-token"}):
            pass

    with client.websocket_connect("/ws/system", headers={"Authorization": "Bearer test-ws-secret-token"}) as ws:
        payload = ws.receive_json()
        assert payload["status"] == "ok"
        assert "real_verified" in payload



