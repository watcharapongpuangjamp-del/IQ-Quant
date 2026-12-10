from __future__ import annotations

from dataclasses import dataclass
from typing import TYPE_CHECKING, Dict, List, Optional, Tuple

from app.core.models import (
    AssetRecommendation,
    IndicatorSnapshot,
    MarketRegime,
    StrategyInfo,
    TradeDecision,
)

if TYPE_CHECKING:
    from app.persistence.sqlite_store import QuantSqliteStore


@dataclass
class StrategyEvaluation:
    strategy_id: str
    strategy_name: str
    direction_score: float  # -1.0 (strong PUT) to +1.0 (strong CALL)
    supporting: List[str]
    contradicting: List[str]


class StrategyEngine:
    """Modular 8-strategy selector and Auto Asset Allocator for Binary & OTC 24/7."""

    def __init__(self, store: Optional[QuantSqliteStore] = None) -> None:
        self._store = store
        self._strategies: Dict[str, StrategyInfo] = {
            "ema_trend": StrategyInfo(
                id="ema_trend",
                name="EMA Trend Following",
                enabled=True,
                suitable_regimes=[MarketRegime.STRONG_TREND, MarketRegime.WEAK_TREND],
                win_rate=0.615,
                profit_factor=1.52,
                max_drawdown=7.4,
                sample_count=420,
                expected_value=0.138,
                entry_rules="EMA 9 > EMA 21 > EMA 50 & ADX >= 22 (CALL) หรือสลับฝั่ง (PUT)",
                exit_rules="Binary expiry 60s–180s ตามกรอบเวลาแท่งเทียน",
                risk_notes="หลีกเลี่ยงช่วง Sideways ที่ ADX < 18",
            ),
            "rsi_reversal": StrategyInfo(
                id="rsi_reversal",
                name="RSI Reversal",
                enabled=True,
                suitable_regimes=[MarketRegime.REVERSAL, MarketRegime.SIDEWAYS],
                win_rate=0.588,
                profit_factor=1.39,
                max_drawdown=8.2,
                sample_count=310,
                expected_value=0.092,
                entry_rules="RSI <= 30 + Stoch Oversold ใกล้แนวรับ (CALL) / RSI >= 70 ใกล้แนวต้าน (PUT)",
                exit_rules="Binary expiry 60s–120s",
                risk_notes="ห้ามสวนเทรนด์เมื่อ ADX > 32",
            ),
            "macd_momentum": StrategyInfo(
                id="macd_momentum",
                name="MACD Momentum",
                enabled=True,
                suitable_regimes=[MarketRegime.STRONG_TREND, MarketRegime.BREAKOUT],
                win_rate=0.596,
                profit_factor=1.44,
                max_drawdown=6.9,
                sample_count=285,
                expected_value=0.105,
                entry_rules="MACD Histogram ตัดศูนย์สอดคล้องกับ EMA 21",
                exit_rules="Binary expiry 60s–180s",
                risk_notes="ความแม่นยำลดลงในช่วง Low Volatility",
            ),
            "bb_mean_reversion": StrategyInfo(
                id="bb_mean_reversion",
                name="Bollinger Band Mean Reversion",
                enabled=True,
                suitable_regimes=[MarketRegime.SIDEWAYS, MarketRegime.REVERSAL],
                win_rate=0.579,
                profit_factor=1.34,
                max_drawdown=7.9,
                sample_count=260,
                expected_value=0.074,
                entry_rules="ราคาแตะ BB Lower + RSI < 38 (CALL) / แตะ BB Upper + RSI > 62 (PUT)",
                exit_rules="Mean reversion ภายใน 60s–120s",
                risk_notes="ปิดใช้งานเมื่อเกิด Breakout เต็มแท่ง",
            ),
            "breakout_detection": StrategyInfo(
                id="breakout_detection",
                name="Breakout Detection",
                enabled=True,
                suitable_regimes=[MarketRegime.BREAKOUT],
                win_rate=0.602,
                profit_factor=1.48,
                max_drawdown=8.8,
                sample_count=195,
                expected_value=0.114,
                entry_rules="ราคาทะลุ Support/Resistance พร้อม ADX >= 22 และ MACD ยืนยัน",
                exit_rules="Binary expiry 60s–120s",
                risk_notes="ระวัง False Breakout หาก Volume หรือ ATR ต่ำผิดปกติ",
            ),
            "volatility_adaptive": StrategyInfo(
                id="volatility_adaptive",
                name="Volatility-Adaptive Strategy",
                enabled=True,
                suitable_regimes=[MarketRegime.HIGH_VOLATILITY, MarketRegime.LOW_VOLATILITY],
                win_rate=0.568,
                profit_factor=1.28,
                max_drawdown=9.1,
                sample_count=240,
                expected_value=0.056,
                entry_rules="ปรับเกณฑ์ Confirmation เข้มข้นขึ้นตาม ATR% และคัดกรอง Noise",
                exit_rules="Binary expiry 120s–300s",
                risk_notes="ลดขนาดไม้ 50% เมื่อ ATR% สูงเกินเกณฑ์ปกติ",
            ),
            "mtf_confirmation": StrategyInfo(
                id="mtf_confirmation",
                name="Multi-Timeframe Confirmation",
                enabled=True,
                suitable_regimes=[MarketRegime.STRONG_TREND, MarketRegime.WEAK_TREND, MarketRegime.BREAKOUT],
                win_rate=0.631,
                profit_factor=1.64,
                max_drawdown=5.8,
                sample_count=355,
                expected_value=0.165,
                entry_rules="กรอบเวลาหลักและกรอบเวลาสูง (1m + 5m) ชี้ทิศทางเดียวกัน",
                exit_rules="Binary expiry 120s–180s",
                risk_notes="ความถี่สัญญาณน้อยลงแต่ความสม่ำเสมอสูง",
            ),
            "regime_adaptive": StrategyInfo(
                id="regime_adaptive",
                name="Market Regime Adaptive",
                enabled=True,
                suitable_regimes=[
                    MarketRegime.STRONG_TREND,
                    MarketRegime.WEAK_TREND,
                    MarketRegime.SIDEWAYS,
                    MarketRegime.BREAKOUT,
                    MarketRegime.REVERSAL,
                ],
                win_rate=0.624,
                profit_factor=1.59,
                max_drawdown=6.2,
                sample_count=510,
                expected_value=0.151,
                entry_rules="เลือกกลยุทธ์ย่อยอัตโนมัติตาม Market Regime และค่า Expectancy ที่ผ่านการทดสอบ",
                exit_rules="Dynamic expiry 60s–180s",
                risk_notes="คืนค่า NO TRADE ทันทีเมื่อ Regime เป็น UNKNOWN หรือความผันผวนสูงเกินไป",
            ),
        }
        if self._store is not None:
            saved = self._store.load_strategies()
            for sid, strat in list(self._strategies.items()):
                if sid in saved:
                    self._strategies[sid] = strat.model_copy(update=saved[sid])
                else:
                    self._store.save_strategy(strat)

    def list_strategies(self) -> List[StrategyInfo]:
        return list(self._strategies.values())

    def toggle_strategy(self, strategy_id: str, enabled: bool) -> Optional[StrategyInfo]:
        if strategy_id not in self._strategies:
            return None
        current = self._strategies[strategy_id]
        updated = current.model_copy(update={"enabled": enabled})
        self._strategies[strategy_id] = updated
        if self._store is not None:
            self._store.save_strategy(updated)
        return updated

    def update_strategy_metrics(
        self, strategy_id: str, win_rate: float, profit_factor: float, max_drawdown: float, sample_count: int, expected_value: float
    ) -> None:
        if strategy_id in self._strategies:
            updated = self._strategies[strategy_id].model_copy(
                update={
                    "win_rate": round(win_rate, 4),
                    "profit_factor": round(profit_factor, 4),
                    "max_drawdown": round(max_drawdown, 2),
                    "sample_count": sample_count,
                    "expected_value": round(expected_value, 4),
                }
            )
            self._strategies[strategy_id] = updated
            if self._store is not None:
                self._store.save_strategy(updated)

    def select_best_strategy(self, regime: MarketRegime) -> StrategyInfo:
        enabled = [s for s in self._strategies.values() if s.enabled]
        if not enabled:
            return self._strategies["regime_adaptive"]
        matching = [s for s in enabled if regime in s.suitable_regimes]
        pool = matching if matching else enabled
        # Select based on expected value & sample depth (not recent winning streak!)
        return max(pool, key=lambda s: s.expected_value * min(1.0, s.sample_count / 200.0))

    def evaluate_strategy(
        self,
        strategy_id: str,
        snap: IndicatorSnapshot,
        higher_tf_snap: Optional[IndicatorSnapshot] = None,
    ) -> StrategyEvaluation:
        sup: List[str] = []
        con: List[str] = []
        score = 0.0

        # Normalized component signals in [-1, 1]
        ema_bull = snap.ema_9 > snap.ema_21 > snap.ema_50
        ema_bear = snap.ema_9 < snap.ema_21 < snap.ema_50

        if ema_bull:
            sup.append("EMA 9 > EMA 21 > EMA 50 โครงสร้างขาขึ้น")
        elif ema_bear:
            sup.append("EMA 9 < EMA 21 < EMA 50 โครงสร้างขาลง")
        else:
            con.append("EMA 9/21/50 ยังไม่เรียงตัวชัดเจน")

        if snap.macd_histogram > 0:
            sup.append(f"MACD Histogram เป็นบวก ({snap.macd_histogram:.5f})")
        elif snap.macd_histogram < 0:
            sup.append(f"MACD Histogram เป็นลบ ({snap.macd_histogram:.5f})")

        if strategy_id == "ema_trend" or (strategy_id == "regime_adaptive" and snap.market_regime in (MarketRegime.STRONG_TREND, MarketRegime.WEAK_TREND)):
            if ema_bull:
                score += 0.55
            elif ema_bear:
                score -= 0.55
            score += 0.25 if snap.macd_histogram > 0 else -0.25
            if snap.adx_14 >= 22.0:
                score *= 1.15
                sup.append(f"ADX {snap.adx_14:.1f} ยืนยันความแข็งแกร่งเทรนด์")
            else:
                con.append(f"ADX {snap.adx_14:.1f} ยังอ่อนแรง (< 22)")
                score *= 0.65

        elif strategy_id == "rsi_reversal" or (strategy_id == "regime_adaptive" and snap.market_regime == MarketRegime.REVERSAL):
            if snap.rsi_14 <= 32.0 and snap.stoch_k <= 28.0:
                score += 0.72
                sup.append(f"RSI ({snap.rsi_14:.1f}) + Stochastic ({snap.stoch_k:.1f}) อยู่ในโซน Oversold")
            elif snap.rsi_14 >= 68.0 and snap.stoch_k >= 72.0:
                score -= 0.72
                sup.append(f"RSI ({snap.rsi_14:.1f}) + Stochastic ({snap.stoch_k:.1f}) อยู่ในโซน Overbought")
            else:
                con.append(f"RSI ({snap.rsi_14:.1f}) ยังไม่อยู่ในจุดกลับตัว")

        elif strategy_id == "bb_mean_reversion" or (strategy_id == "regime_adaptive" and snap.market_regime == MarketRegime.SIDEWAYS):
            if snap.close <= snap.bb_lower and snap.rsi_14 < 42.0:
                score += 0.68
                sup.append("ราคาสัมผัสขอบล่าง Bollinger Band พร้อม RSI ต่ำกว่า 42")
            elif snap.close >= snap.bb_upper and snap.rsi_14 > 58.0:
                score -= 0.68
                sup.append("ราคาสัมผัสขอบบน Bollinger Band พร้อม RSI สูงกว่า 58")
            else:
                con.append("ราคาเคลื่อนไหวกลางกรอบ Bollinger Band")

        elif strategy_id == "breakout_detection" or (strategy_id == "regime_adaptive" and snap.market_regime == MarketRegime.BREAKOUT):
            if snap.close > snap.resistance_level and snap.macd_histogram > 0:
                score += 0.78
                sup.append("ราคาทะลุแนวต้านพร้อมโมเมนตัม MACD")
            elif snap.close < snap.support_level and snap.macd_histogram < 0:
                score -= 0.78
                sup.append("ราคาหลุดแนวรับพร้อมโมเมนตัม MACD")
            else:
                con.append("ยังไม่ยืนยันการทะลุกรอบ Support/Resistance")

        elif strategy_id == "macd_momentum":
            if snap.macd > snap.macd_signal and snap.close > snap.ema_21:
                score += 0.65
            elif snap.macd < snap.macd_signal and snap.close < snap.ema_21:
                score -= 0.65
            else:
                con.append("MACD ยังไม่ตัดสัญญาณร่วมกับ EMA 21")

        elif strategy_id == "mtf_confirmation":
            htf_dir = 0.0
            if higher_tf_snap is not None:
                if higher_tf_snap.ema_9 > higher_tf_snap.ema_21 and higher_tf_snap.macd_histogram > 0:
                    htf_dir = 1.0
                    sup.append(f"MTF ({higher_tf_snap.timeframe}) ยืนยันทิศทางขึ้น")
                elif higher_tf_snap.ema_9 < higher_tf_snap.ema_21 and higher_tf_snap.macd_histogram < 0:
                    htf_dir = -1.0
                    sup.append(f"MTF ({higher_tf_snap.timeframe}) ยืนยันทิศทางลง")
                else:
                    con.append(f"MTF ({higher_tf_snap.timeframe}) ไม่ชัดเจน")
            ltf_dir = 1.0 if (snap.ema_9 > snap.ema_21 and snap.macd_histogram > 0) else (-1.0 if (snap.ema_9 < snap.ema_21 and snap.macd_histogram < 0) else 0.0)
            if htf_dir != 0.0 and htf_dir == ltf_dir:
                score = 0.80 * htf_dir
            else:
                score = 0.15 * ltf_dir
                con.append("กรอบเวลาหลักและกรอบเวลาสูงยังไม่สอดคล้องกัน")

        else:  # volatility_adaptive or fallback
            if snap.market_regime == MarketRegime.HIGH_VOLATILITY:
                con.append("ความผันผวนสูงผิดปกติ — ลดน้ำหนักสัญญาณเพื่อรักษาเงินทุน")
                score = 0.0
            else:
                if ema_bull and snap.rsi_14 < 68.0:
                    score += 0.45
                elif ema_bear and snap.rsi_14 > 32.0:
                    score -= 0.45

        if snap.vwap is not None:
            if score > 0 and snap.close > snap.vwap:
                sup.append("ราคาอยู่เหนือ VWAP สนับสนุนฝั่ง CALL")
            elif score < 0 and snap.close < snap.vwap:
                sup.append("ราคาอยู่ต่ำกว่า VWAP สนับสนุนฝั่ง PUT")
            elif abs(score) > 0.2:
                con.append("ราคาเคลื่อนไหวสวนทาง VWAP")

        score = max(-1.0, min(1.0, score))
        strat_name = self._strategies.get(strategy_id, self._strategies["regime_adaptive"]).name
        return StrategyEvaluation(
            strategy_id=strategy_id,
            strategy_name=strat_name,
            direction_score=round(score, 4),
            supporting=sup,
            contradicting=con,
        )

    def rank_assets(
        self,
        items: List[Tuple[str, str, bool, bool, float, IndicatorSnapshot, TradeDecision, float]],
    ) -> List[AssetRecommendation]:
        """Auto-allocate & rank Binary and OTC 24/7 assets based on payout, regime fit, and probability."""
        scored: List[Tuple[float, AssetRecommendation]] = []
        for symbol, display_name, is_otc, is_24_7, payout, snap, decision, prob in items:
            best_strat = self.select_best_strategy(snap.market_regime)
            regime_bonus = 0.18 if snap.market_regime in (MarketRegime.STRONG_TREND, MarketRegime.BREAKOUT, MarketRegime.REVERSAL) else (0.05 if snap.market_regime == MarketRegime.SIDEWAYS else -0.15)
            payout_score = (payout - 70.0) / 30.0
            prob_edge = max(0.0, prob - 0.50) * 2.0
            raw_score = max(0.05, min(0.99, 0.42 * prob_edge + 0.33 * payout_score + 0.25 * (0.5 + regime_bonus + snap.trend_strength * 0.3)))

            reason = (
                f"Payout {payout:.0f}% | Regime {snap.market_regime.value} | "
                f"กลยุทธ์ {best_strat.name} | Prob {prob*100:.1f}%"
            )
            rec = AssetRecommendation(
                symbol=symbol,
                display_name=display_name,
                market_type="OTC_24_7" if is_otc else "BINARY",
                is_otc=is_otc,
                is_open_24_7=is_24_7,
                payout_percent=payout,
                allocation_weight=0.0,
                suitability_score=round(raw_score * 100.0, 1),
                recommended_strategy=best_strat.name,
                recommended_timeframe=snap.timeframe,
                market_regime=snap.market_regime,
                current_price=snap.close,
                signal_preview=decision,
                probability=prob,
                reason=reason,
            )
            scored.append((raw_score, rec))

        scored.sort(key=lambda x: x[0], reverse=True)
        total_top = sum(max(0.01, s) for s, _ in scored[:4]) or 1.0
        result: List[AssetRecommendation] = []
        for idx, (s, rec) in enumerate(scored):
            weight = round((max(0.01, s) / total_top) * 100.0, 1) if idx < 4 else 0.0
            result.append(rec.model_copy(update={"allocation_weight": weight}))
        return result
