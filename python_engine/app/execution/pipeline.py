from __future__ import annotations

import uuid
from datetime import datetime, timezone
from typing import Dict, List, Optional

from app.brokers.adapter import BrokerAdapter
from app.core.models import (
    AccountMode,
    OrderLifecycle,
    OrderRecord,
    PerformanceSummary,
    PipelineStage,
    PipelineStepStatus,
    RiskDecision,
    RiskEvaluationRequest,
    TradeAuthorizeRequest,
    TradeDecision,
)
from app.indicators.engine import TechnicalAnalysisEngine
from app.market_data.feed import ASSET_CATALOG, MarketDataFeed, validate_candles
from app.ml.pipeline import MLModelPipeline
from app.persistence.sqlite_store import QuantSqliteStore
from app.signals.engine import AISignalEngine


class ExecutionPipeline:
    """
    Implements the 11-stage execution pipeline:
    1. DATA -> 2. VALIDATE -> 3. ANALYZE -> 4. SIGNAL -> 5. STRATEGY ->
    6. RISK GATE -> 7. AUTHORIZE -> 8. SUBMIT -> 9. SETTLE -> 10. LOG -> 11. NOTIFY_SYNC
    """

    def __init__(
        self,
        feed: MarketDataFeed,
        ta_engine: TechnicalAnalysisEngine,
        signal_engine: AISignalEngine,
        risk_engine,
        broker: BrokerAdapter,
        ml_pipeline: MLModelPipeline,
        store: Optional[QuantSqliteStore] = None,
    ) -> None:
        self._feed = feed
        self._ta = ta_engine
        self._signal = signal_engine
        self._risk = risk_engine
        self._broker = broker
        self._ml = ml_pipeline
        self._store = store
        self._orders: List[OrderRecord] = []
        self._orders_by_idempotency: Dict[str, OrderRecord] = {}
        self._orders_by_id: Dict[str, OrderRecord] = {}
        if self._store is not None:
            for existing in self._store.load_orders():
                self._orders.append(existing)
                self._orders_by_idempotency[existing.idempotency_key] = existing
                self._orders_by_id[existing.order_id] = existing

    @staticmethod
    def _ts() -> str:
        return datetime.now(timezone.utc).isoformat()

    def get_orders(self, mode: AccountMode | None = None) -> List[OrderRecord]:
        if mode is None:
            return list(reversed(self._orders))
        return [o for o in reversed(self._orders) if o.account_mode == mode]

    def get_order(self, order_id: str) -> Optional[OrderRecord]:
        return self._orders_by_id.get(order_id)

    def _prepare_and_authorize(self, req: TradeAuthorizeRequest):
        trace: List[PipelineStepStatus] = []
        correlation_id = f"corr-{uuid.uuid4().hex[:10]}"
        order_id = f"ord-{uuid.uuid4().hex[:10]}"
        spec = ASSET_CATALOG.get(req.symbol)
        payout = spec.payout_percent if spec else 80.0
        is_otc = spec.is_otc if spec else False
        has_vol = spec.has_reliable_volume if spec else False

        # 1. DATA
        candles = self._feed.get_candles(req.symbol, req.timeframe, count=200)
        trace.append(PipelineStepStatus(stage=PipelineStage.DATA, status="COMPLETED", timestamp=self._ts(), detail=f"Loaded {len(candles)} candles"))

        # 2. VALIDATE
        dq = validate_candles(candles, req.timeframe)
        if not dq.is_valid:
            trace.append(PipelineStepStatus(stage=PipelineStage.VALIDATE, status="FAILED", timestamp=self._ts(), detail="; ".join(dq.issues)))
            return None, self._record_rejected(order_id, correlation_id, req, TradeDecision.NO_TRADE, "N/A", payout, 0.0, 0.5, dq.quality_score, "; ".join(dq.issues), trace)
        trace.append(PipelineStepStatus(stage=PipelineStage.VALIDATE, status="COMPLETED", timestamp=self._ts(), detail=f"Quality={dq.quality_score:.2f}"))

        # 3. ANALYZE
        snap = self._ta.analyze(req.symbol, req.timeframe, candles, use_closed_only=True, has_reliable_volume=has_vol)
        trace.append(PipelineStepStatus(stage=PipelineStage.ANALYZE, status="COMPLETED", timestamp=self._ts(), detail=f"Regime={snap.market_regime.value}, RSI={snap.rsi_14}"))

        # 4 & 5. SIGNAL + STRATEGY
        htf_candles = self._feed.get_candles(req.symbol, "5m", count=140)
        htf_snap = self._ta.analyze(req.symbol, "5m", htf_candles, use_closed_only=True, has_reliable_volume=has_vol) if len(htf_candles) >= 60 else None
        sig = self._signal.generate_signal(req.symbol, req.timeframe, snap, dq, candles, htf_snap)
        trace.append(PipelineStepStatus(stage=PipelineStage.SIGNAL, status="COMPLETED", timestamp=self._ts(), detail=f"{sig.decision.value} P={sig.probability:.2f} C={sig.confidence:.2f}"))
        trace.append(PipelineStepStatus(stage=PipelineStage.STRATEGY, status="COMPLETED", timestamp=self._ts(), detail=sig.strategy))

        # 6. RISK GATE (Non-bypassable)
        balance = self._broker.get_balance(req.account_mode)
        risk_req = RiskEvaluationRequest(
            symbol=req.symbol,
            account_mode=req.account_mode,
            stake_amount=req.stake_amount,
            account_balance=max(1.0, balance),
            signal=sig,
            data_quality=dq,
            idempotency_key=req.idempotency_key,
        )
        risk_res = self._risk.evaluate(
            risk_req,
            volatility_pct=snap.volatility_pct,
            is_otc=is_otc,
            broker_verified_for_real=self._broker.is_real_session_verified(),
            commit_idempotency=True,
        )
        if risk_res.decision != RiskDecision.APPROVED:
            reason = "; ".join(risk_res.reasons)
            trace.append(PipelineStepStatus(stage=PipelineStage.RISK_GATE, status="BLOCKED", timestamp=self._ts(), detail=reason))
            return None, self._record_rejected(order_id, correlation_id, req, sig.decision, sig.strategy, payout, snap.close, sig.probability, sig.confidence, reason, trace)
        trace.append(PipelineStepStatus(stage=PipelineStage.RISK_GATE, status="COMPLETED", timestamp=self._ts(), detail="APPROVED"))

        # 7. AUTHORIZE
        if req.account_mode == AccountMode.REAL and not req.confirm_real_mode:
            msg = "REAL mode execution requires explicit user confirmation flag"
            trace.append(PipelineStepStatus(stage=PipelineStage.AUTHORIZE, status="BLOCKED", timestamp=self._ts(), detail=msg))
            return None, self._record_rejected(order_id, correlation_id, req, sig.decision, sig.strategy, payout, snap.close, sig.probability, sig.confidence, msg, trace)
        trace.append(PipelineStepStatus(stage=PipelineStage.AUTHORIZE, status="COMPLETED", timestamp=self._ts(), detail=f"Authorized {req.account_mode.value}"))

        return (order_id, correlation_id, payout, candles, snap, sig, trace), None

    def _finalize_submission(
        self,
        order_id: str,
        correlation_id: str,
        req: TradeAuthorizeRequest,
        payout: float,
        candles,
        snap,
        sig,
        trace: List[PipelineStepStatus],
        sub,
        simulate_settlement: bool,
    ) -> OrderRecord:
        if sub.lifecycle in (OrderLifecycle.REJECTED, OrderLifecycle.FAILED, OrderLifecycle.UNKNOWN):
            # Do not release open position when UNKNOWN — require explicit broker reconciliation first
            if sub.lifecycle in (OrderLifecycle.REJECTED, OrderLifecycle.FAILED):
                self._risk.record_settlement(req.account_mode, req.stake_amount, 0.0, False)
            trace.append(
                PipelineStepStatus(
                    stage=PipelineStage.SUBMIT,
                    status="UNKNOWN" if sub.lifecycle == OrderLifecycle.UNKNOWN else "FAILED",
                    timestamp=self._ts(),
                    detail=sub.message,
                )
            )
            trace.append(PipelineStepStatus(stage=PipelineStage.LOG, status="COMPLETED", timestamp=self._ts(), detail="Persisted order outcome"))
            rec = OrderRecord(
                order_id=order_id,
                correlation_id=correlation_id,
                idempotency_key=req.idempotency_key,
                broker_order_id=sub.broker_order_id or None,
                symbol=req.symbol,
                timeframe=req.timeframe,
                account_mode=req.account_mode,
                decision=sig.decision,
                strategy=sig.strategy,
                stake_amount=req.stake_amount,
                payout_percent=payout,
                entry_price=sub.entry_price,
                expiry_seconds=req.expiry_seconds,
                probability=sig.probability,
                confidence=sig.confidence,
                lifecycle=sub.lifecycle,
                error_message=sub.message,
                pipeline_trace=trace,
                created_at=self._ts(),
            )
            self._save_order(rec)
            return rec

        trace.append(PipelineStepStatus(stage=PipelineStage.SUBMIT, status="COMPLETED", timestamp=self._ts(), detail=sub.message))

        # 9. SETTLE (Never fake-settle REAL mode orders)
        lifecycle = OrderLifecycle.PENDING if sub.lifecycle == OrderLifecycle.ACCEPTED else sub.lifecycle
        exit_price = None
        pnl = 0.0
        is_win = None
        settled_at = None

        if simulate_settlement and req.account_mode == AccountMode.PRACTICE:
            delta_unit = max(1e-5, snap.atr_14 * 0.25)
            favorable = (candles[-1].close - candles[-2].close)
            if favorable == 0:
                favorable = delta_unit if sig.decision == TradeDecision.CALL else -delta_unit
            settlement_price = round(sub.entry_price + favorable, 6)
            settle_res = self._broker.settle_binary_order(
                broker_order_id=sub.broker_order_id,
                mode=req.account_mode,
                decision=sig.decision,
                stake=req.stake_amount,
                payout_percent=payout,
                entry_price=sub.entry_price,
                settlement_price=settlement_price,
            )
            lifecycle = settle_res.lifecycle
            exit_price = settle_res.exit_price
            pnl = settle_res.pnl
            is_win = settle_res.is_win
            settled_at = self._ts()
            self._risk.record_settlement(req.account_mode, req.stake_amount, pnl, bool(is_win))
            if is_win is not None:
                self._ml.record_settled_outcome(sig.probability, bool(is_win))
            trace.append(PipelineStepStatus(stage=PipelineStage.SETTLE, status="COMPLETED", timestamp=self._ts(), detail=f"PnL={pnl:+.2f}"))
        else:
            detail_msg = "Awaiting broker settlement via reconciliation" if req.account_mode == AccountMode.REAL else "Pending expiry"
            trace.append(PipelineStepStatus(stage=PipelineStage.SETTLE, status="PENDING", timestamp=self._ts(), detail=detail_msg))

        # 10 & 11. LOG + NOTIFY_SYNC
        trace.append(PipelineStepStatus(stage=PipelineStage.LOG, status="COMPLETED", timestamp=self._ts(), detail="Persisted order ledger"))
        trace.append(PipelineStepStatus(stage=PipelineStage.NOTIFY_SYNC, status="COMPLETED", timestamp=self._ts(), detail="Dispatched WebSocket & notification payload"))

        rec = OrderRecord(
            order_id=order_id,
            correlation_id=correlation_id,
            idempotency_key=req.idempotency_key,
            broker_order_id=sub.broker_order_id or None,
            symbol=req.symbol,
            timeframe=req.timeframe,
            account_mode=req.account_mode,
            decision=sig.decision,
            strategy=sig.strategy,
            stake_amount=req.stake_amount,
            payout_percent=payout,
            entry_price=sub.entry_price,
            exit_price=exit_price,
            expiry_seconds=req.expiry_seconds,
            probability=sig.probability,
            confidence=sig.confidence,
            lifecycle=lifecycle,
            pnl=pnl,
            is_win=is_win,
            pipeline_trace=trace,
            created_at=self._ts(),
            settled_at=settled_at,
        )
        self._save_order(rec)
        return rec

    def execute_pipeline(self, req: TradeAuthorizeRequest, simulate_settlement: bool = True) -> OrderRecord:
        if req.idempotency_key in self._orders_by_idempotency:
            return self._orders_by_idempotency[req.idempotency_key]

        prepared, rejected = self._prepare_and_authorize(req)
        if rejected is not None:
            return rejected
        order_id, correlation_id, payout, candles, snap, sig, trace = prepared

        # 8. SUBMIT
        self._risk.register_open_position(req.account_mode, req.stake_amount)
        sub = self._broker.submit_binary_order(
            symbol=req.symbol,
            mode=req.account_mode,
            decision=sig.decision,
            stake=req.stake_amount,
            expiry_seconds=req.expiry_seconds,
            reference_price=candles[-1].close,
            correlation_id=correlation_id,
        )
        return self._finalize_submission(
            order_id, correlation_id, req, payout, candles, snap, sig, trace, sub, simulate_settlement
        )

    async def execute_pipeline_async(self, req: TradeAuthorizeRequest, simulate_settlement: bool = True) -> OrderRecord:
        if req.idempotency_key in self._orders_by_idempotency:
            return self._orders_by_idempotency[req.idempotency_key]

        prepared, rejected = self._prepare_and_authorize(req)
        if rejected is not None:
            return rejected
        order_id, correlation_id, payout, candles, snap, sig, trace = prepared

        # 8. SUBMIT
        self._risk.register_open_position(req.account_mode, req.stake_amount)
        if req.account_mode == AccountMode.REAL and hasattr(self._broker, "submit_live_order"):
            sub = await self._broker.submit_live_order(
                symbol=req.symbol,
                mode=req.account_mode,
                decision=sig.decision,
                stake=req.stake_amount,
                expiry_seconds=req.expiry_seconds,
                reference_price=candles[-1].close,
                correlation_id=correlation_id,
                idempotency_key=req.idempotency_key,
            )
            effective_simulate = False
        else:
            sub = self._broker.submit_binary_order(
                symbol=req.symbol,
                mode=req.account_mode,
                decision=sig.decision,
                stake=req.stake_amount,
                expiry_seconds=req.expiry_seconds,
                reference_price=candles[-1].close,
                correlation_id=correlation_id,
            )
            effective_simulate = simulate_settlement

        return self._finalize_submission(
            order_id, correlation_id, req, payout, candles, snap, sig, trace, sub, effective_simulate
        )

    async def reconcile_order(self, order_id: str) -> Optional[OrderRecord]:
        existing = self._orders_by_id.get(order_id)
        if existing is None:
            return None
        if existing.lifecycle in (OrderLifecycle.SETTLED, OrderLifecycle.REJECTED, OrderLifecycle.FAILED):
            return existing

        if existing.account_mode == AccountMode.PRACTICE:
            candles = self._feed.get_candles(existing.symbol, existing.timeframe, count=10)
            settlement_price = candles[-1].close if candles else existing.entry_price
            settle_res = self._broker.settle_binary_order(
                broker_order_id=existing.broker_order_id or f"iq-practice-{existing.order_id}",
                mode=AccountMode.PRACTICE,
                decision=existing.decision,
                stake=existing.stake_amount,
                payout_percent=existing.payout_percent,
                entry_price=existing.entry_price,
                settlement_price=settlement_price,
            )
        elif hasattr(self._broker, "reconcile_order"):
            settle_res = await self._broker.reconcile_order(
                broker_order_id=existing.broker_order_id,
                correlation_id=existing.correlation_id,
                mode=existing.account_mode,
                stake=existing.stake_amount,
            )
        else:
            return existing

        new_trace = list(existing.pipeline_trace)
        if settle_res.lifecycle == OrderLifecycle.SETTLED:
            self._risk.record_settlement(
                existing.account_mode,
                existing.stake_amount,
                settle_res.pnl,
                bool(settle_res.is_win),
            )
            if settle_res.is_win is not None:
                self._ml.record_settled_outcome(existing.probability, bool(settle_res.is_win))
            new_trace.append(
                PipelineStepStatus(
                    stage=PipelineStage.SETTLE,
                    status="COMPLETED",
                    timestamp=self._ts(),
                    detail=f"Reconciled PnL={settle_res.pnl:+.2f}",
                )
            )
            updated = existing.model_copy(
                update={
                    "lifecycle": OrderLifecycle.SETTLED,
                    "exit_price": settle_res.exit_price,
                    "pnl": settle_res.pnl,
                    "is_win": settle_res.is_win,
                    "error_message": None,
                    "settled_at": self._ts(),
                    "pipeline_trace": new_trace,
                }
            )
        elif settle_res.lifecycle in (OrderLifecycle.REJECTED, OrderLifecycle.FAILED):
            self._risk.record_settlement(existing.account_mode, existing.stake_amount, 0.0, False)
            new_trace.append(
                PipelineStepStatus(
                    stage=PipelineStage.SETTLE,
                    status="FAILED",
                    timestamp=self._ts(),
                    detail=settle_res.message,
                )
            )
            updated = existing.model_copy(
                update={
                    "lifecycle": settle_res.lifecycle,
                    "error_message": settle_res.message,
                    "pipeline_trace": new_trace,
                }
            )
        else:
            new_trace.append(
                PipelineStepStatus(
                    stage=PipelineStage.SETTLE,
                    status=settle_res.lifecycle.value,
                    timestamp=self._ts(),
                    detail=settle_res.message,
                )
            )
            updated = existing.model_copy(
                update={
                    "lifecycle": settle_res.lifecycle,
                    "error_message": settle_res.message,
                    "pipeline_trace": new_trace,
                }
            )

        self._save_order(updated)
        return updated

    def _record_rejected(
        self,
        order_id: str,
        correlation_id: str,
        req: TradeAuthorizeRequest,
        decision: TradeDecision,
        strategy: str,
        payout: float,
        entry_price: float,
        prob: float,
        conf: float,
        reason: str,
        trace: List[PipelineStepStatus],
    ) -> OrderRecord:
        trace.append(PipelineStepStatus(stage=PipelineStage.LOG, status="COMPLETED", timestamp=self._ts(), detail="Logged rejected order"))
        rec = OrderRecord(
            order_id=order_id,
            correlation_id=correlation_id,
            idempotency_key=req.idempotency_key,
            symbol=req.symbol,
            timeframe=req.timeframe,
            account_mode=req.account_mode,
            decision=decision,
            strategy=strategy,
            stake_amount=req.stake_amount,
            payout_percent=payout,
            entry_price=entry_price,
            expiry_seconds=req.expiry_seconds,
            probability=prob,
            confidence=conf,
            lifecycle=OrderLifecycle.REJECTED,
            error_message=reason,
            pipeline_trace=trace,
            created_at=self._ts(),
        )
        self._save_order(rec)
        return rec

    def _save_order(self, rec: OrderRecord) -> None:
        replaced = False
        for idx, existing in enumerate(self._orders):
            if existing.order_id == rec.order_id:
                self._orders[idx] = rec
                replaced = True
                break
        if not replaced:
            self._orders.append(rec)
        self._orders_by_idempotency[rec.idempotency_key] = rec
        self._orders_by_id[rec.order_id] = rec
        if self._store is not None:
            self._store.save_order(rec)

    def get_performance(self, mode: AccountMode) -> PerformanceSummary:
        settled = [o for o in self._orders if o.account_mode == mode and o.lifecycle == OrderLifecycle.SETTLED]
        wins = [o for o in settled if o.is_win]
        losses = [o for o in settled if o.is_win is False]
        gross_profit = round(sum(max(0.0, o.pnl) for o in settled), 2)
        gross_loss = round(sum(abs(min(0.0, o.pnl)) for o in settled), 2)
        net_pnl = round(sum(o.pnl for o in settled), 2)
        total = len(settled)
        win_rate = round(len(wins) / total, 4) if total > 0 else 0.0
        profit_factor = round(gross_profit / gross_loss, 2) if gross_loss > 0 else (gross_profit if gross_profit > 0 else 0.0)
        avg_ret = round(net_pnl / total, 2) if total > 0 else 0.0

        # Equity curve drawdown & streaks
        equity = 0.0
        peak = 0.0
        max_dd = 0.0
        cur_w = cur_l = max_w = max_l = 0
        by_strategy: Dict[str, Dict[str, float]] = {}
        by_asset: Dict[str, Dict[str, float]] = {}

        for o in settled:
            equity += o.pnl
            if equity > peak:
                peak = equity
            dd = peak - equity
            if dd > max_dd:
                max_dd = dd
            if o.is_win:
                cur_w += 1
                cur_l = 0
                max_w = max(max_w, cur_w)
            else:
                cur_l += 1
                cur_w = 0
                max_l = max(max_l, cur_l)

            for bucket, key in ((by_strategy, o.strategy), (by_asset, o.symbol)):
                entry = bucket.setdefault(key, {"trades": 0.0, "wins": 0.0, "net_pnl": 0.0})
                entry["trades"] += 1.0
                entry["wins"] += 1.0 if o.is_win else 0.0
                entry["net_pnl"] = round(entry["net_pnl"] + o.pnl, 2)

        return PerformanceSummary(
            account_mode=mode,
            total_trades=total,
            winning_trades=len(wins),
            losing_trades=len(losses),
            win_rate=win_rate,
            net_pnl=net_pnl,
            gross_profit=gross_profit,
            gross_loss=gross_loss,
            profit_factor=profit_factor,
            average_return=avg_ret,
            max_drawdown=round(max_dd, 2),
            consecutive_wins=max_w,
            consecutive_losses=max_l,
            by_strategy=by_strategy,
            by_asset=by_asset,
        )
