from __future__ import annotations

import uuid
from typing import List, Optional

from app.core.models import (
    Candle,
    DataQualityReport,
    IndicatorSnapshot,
    MarketRegime,
    SignalResponse,
    TradeDecision,
)
from app.ml.pipeline import MLModelPipeline
from app.strategies.selector import StrategyEngine


class AISignalEngine:
    """
    Combines technical indicators, regime-selected strategy, and calibrated ML probability
    into explainable CALL / PUT / NO_TRADE signals.
    """

    def __init__(self, strategy_engine: StrategyEngine, ml_pipeline: MLModelPipeline) -> None:
        self._strategy_engine = strategy_engine
        self._ml_pipeline = ml_pipeline

    def generate_signal(
        self,
        symbol: str,
        timeframe: str,
        snap: IndicatorSnapshot,
        data_quality: DataQualityReport,
        candles: List[Candle],
        higher_tf_snap: Optional[IndicatorSnapshot] = None,
        forced_strategy_id: Optional[str] = None,
    ) -> SignalResponse:
        model_status = self._ml_pipeline.get_status()
        best_strategy = (
            self._strategy_engine._strategies.get(forced_strategy_id)
            if forced_strategy_id
            else self._strategy_engine.select_best_strategy(snap.market_regime)
        )
        if best_strategy is None:
            best_strategy = self._strategy_engine.select_best_strategy(snap.market_regime)

        # Insufficient or invalid data -> mandatory NO_TRADE
        if not data_quality.is_valid or snap.market_regime == MarketRegime.UNKNOWN:
            return SignalResponse(
                signal_id=f"sig-{uuid.uuid4().hex[:12]}",
                symbol=symbol,
                timeframe=timeframe,
                decision=TradeDecision.NO_TRADE,
                strategy=best_strategy.name,
                probability=0.50,
                confidence=round(data_quality.quality_score * 0.4, 4),
                market_regime=snap.market_regime,
                supporting_evidence=[],
                contradicting_evidence=data_quality.issues or ["Insufficient data or UNKNOWN market regime"],
                risk_score=1.0,
                entry_conditions={"required": "Valid closed candles >= 60 & non-stale feed"},
                invalidation_conditions={"triggered": "Data quality check failed"},
                expiry_seconds=None,
                model_version=model_status.model_version,
            )

        eval_res = self._strategy_engine.evaluate_strategy(best_strategy.id, snap, higher_tf_snap)
        ml_call_prob = self._ml_pipeline.predict_call_probability([c for c in candles if c.is_closed] or candles)

        # Blend strategy normalized edge and calibrated ML probability
        strat_prob_call = 0.5 + eval_res.direction_score * 0.22
        blended_call_prob = round(max(0.05, min(0.95, 0.58 * strat_prob_call + 0.42 * ml_call_prob)), 4)

        supporting = list(eval_res.supporting)
        contradicting = list(eval_res.contradicting) + list(snap.explanations)

        if blended_call_prob >= 0.55 and eval_res.direction_score >= 0.25:
            decision = TradeDecision.CALL
            prob = blended_call_prob
            supporting.append(f"ML Probability ({prob*100:.1f}%) สนับสนุนทิศทาง CALL")
            if ml_call_prob < 0.50:
                contradicting.append(f"โมเดล ML อิสระให้ค่า CALL ต่ำ ({ml_call_prob*100:.1f}%)")
        elif (1.0 - blended_call_prob) >= 0.55 and eval_res.direction_score <= -0.25:
            decision = TradeDecision.PUT
            prob = round(1.0 - blended_call_prob, 4)
            supporting.append(f"ML Probability ({prob*100:.1f}%) สนับสนุนทิศทาง PUT")
            if ml_call_prob > 0.50:
                contradicting.append(f"โมเดล ML อิสระเอนเอียงฝั่ง CALL ({ml_call_prob*100:.1f}%)")
        else:
            decision = TradeDecision.NO_TRADE
            prob = round(max(blended_call_prob, 1.0 - blended_call_prob), 4)
            contradicting.append("สัญญาณขัดแย้งหรือ Probability ต่ำกว่าเกณฑ์ปลอดภัย -> เลือก NO TRADE")

        # Confidence reflects evidence quality, data completeness, and agreement (distinct from probability!)
        evidence_ratio = len(supporting) / max(1, len(supporting) + len(contradicting))
        agreement = 1.0 if (
            (eval_res.direction_score > 0 and ml_call_prob > 0.52)
            or (eval_res.direction_score < 0 and ml_call_prob < 0.48)
        ) else 0.55
        confidence = round(
            max(0.05, min(0.98, data_quality.quality_score * 0.45 + evidence_ratio * 0.30 + agreement * 0.25)),
            4,
        )

        risk_score = round(
            min(1.0, max(0.05, (snap.volatility_pct / 1.5) * 0.5 + (1.0 - confidence) * 0.5)),
            4,
        )

        return SignalResponse(
            signal_id=f"sig-{uuid.uuid4().hex[:12]}",
            symbol=symbol,
            timeframe=timeframe,
            decision=decision,
            strategy=best_strategy.name,
            probability=prob,
            confidence=confidence,
            market_regime=snap.market_regime,
            supporting_evidence=supporting,
            contradicting_evidence=contradicting,
            risk_score=risk_score,
            entry_conditions={
                "strategy": best_strategy.name,
                "min_probability": 0.55,
                "confirmed_candle": snap.is_confirmed_candle,
                "regime": snap.market_regime.value,
            },
            invalidation_conditions={
                "stop_if_volatility_pct_above": 1.25,
                "stop_if_rsi_extreme_against_trend": True,
                "support_level": snap.support_level,
                "resistance_level": snap.resistance_level,
            },
            expiry_seconds=60 if timeframe == "1m" else 180,
            model_version=model_status.model_version,
        )
