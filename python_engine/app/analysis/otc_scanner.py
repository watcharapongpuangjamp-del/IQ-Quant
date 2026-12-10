from __future__ import annotations

import time
from typing import Dict, List, Optional, Tuple

from app.core.models import (
    AssetRecommendation,
    Candle,
    IndicatorSnapshot,
    MarketRegime,
    OtcScanReport,
    VolatilityZone,
)
from app.indicators.engine import TechnicalAnalysisEngine
from app.market_data.feed import ASSET_CATALOG, MarketDataFeed, validate_candles
from app.signals.engine import AISignalEngine
from app.strategies.selector import StrategyEngine

SCAN_TIMEFRAMES: List[str] = ["1m", "2m", "5m", "15m"]


def get_ict_session_window(utc_ts: Optional[int] = None) -> Tuple[int, str]:
    """Map UTC timestamp to UTC+7 (ICT) OTC trading session window."""
    ts = int(utc_ts if utc_ts is not None else time.time())
    ict_hour = ((ts // 3600) + 7) % 24
    if 6 <= ict_hour < 12:
        return 0, "06:00-12:00 ICT (Asia OTC)"
    if 12 <= ict_hour < 18:
        return 1, "12:00-18:00 ICT (London Overlap OTC)"
    if 18 <= ict_hour < 24:
        return 2, "18:00-00:00 ICT (NY Overlap OTC)"
    return 3, "00:00-06:00 ICT (Late-Night OTC)"


class OtcVolatilityScanner:
    """
    Balanced OTC 24/7 scanner combining:
    1) Volatility & wick-noise stability (ATR%, BB Width %, Wick-to-Body Ratio)
    2) Non-lookahead chronological walk-forward historical & ICT session performance
    3) Broker payout & live AI signal alignment
    """

    def __init__(
        self,
        feed: MarketDataFeed,
        ta_engine: TechnicalAnalysisEngine,
        strategy_engine: StrategyEngine,
        signal_engine: AISignalEngine,
    ) -> None:
        self._feed = feed
        self._ta = ta_engine
        self._strategy = strategy_engine
        self._signal = signal_engine

    @staticmethod
    def analyze_volatility(candles: List[Candle], snap: IndicatorSnapshot) -> Dict[str, object]:
        closed = [c for c in candles if c.is_closed]
        sample = closed[-30:] if len(closed) >= 10 else candles[-30:]

        ratios: List[float] = []
        eps = max(snap.close * 1e-6, 1e-7)
        for c in sample:
            body = max(abs(c.close - c.open), eps)
            wick = max(0.0, (c.high - c.low) - abs(c.close - c.open))
            ratios.append(min(8.0, wick / body))

        wick_ratio = round(sum(ratios) / len(ratios), 2) if ratios else 1.0
        bb_width_pct = (
            round(((snap.bb_upper - snap.bb_lower) / snap.bb_middle) * 100.0, 4)
            if snap.bb_middle > 0
            else 0.0
        )
        atr_pct = round(snap.volatility_pct, 4)

        if atr_pct < 0.012 or bb_width_pct < 0.06:
            zone = VolatilityZone.LOW_SQUEEZE
            vol_score = 38.0
        elif atr_pct > 0.75 or wick_ratio > 3.2 or snap.market_regime == MarketRegime.HIGH_VOLATILITY:
            zone = VolatilityZone.HIGH_RISK
            vol_score = max(12.0, 40.0 - max(0.0, wick_ratio - 2.5) * 10.0)
        elif 0.020 <= atr_pct <= 0.45 and wick_ratio <= 2.3:
            zone = VolatilityZone.OPTIMAL
            vol_score = 92.0 - abs(atr_pct - 0.10) * 45.0 - max(0.0, wick_ratio - 1.0) * 7.5
        else:
            zone = VolatilityZone.MODERATE
            vol_score = 68.0 - max(0.0, wick_ratio - 1.4) * 8.0

        vol_score = round(max(10.0, min(99.0, vol_score)), 1)
        return {
            "atr_pct": atr_pct,
            "bb_width_pct": bb_width_pct,
            "wick_to_body_ratio": wick_ratio,
            "volatility_zone": zone,
            "volatility_score": vol_score,
        }

    def compute_walk_forward_history(
        self,
        symbol: str,
        timeframe: str,
        payout_percent: float,
        has_reliable_volume: bool,
        target_bucket: int,
    ) -> Dict[str, object]:
        candles = self._feed.get_candles(symbol, timeframe, count=200, include_live_bar=False)
        if len(candles) < 90:
            return {
                "win_rate": 0.0,
                "profit_factor": 0.0,
                "expectancy": 0.0,
                "sample_count": 0,
                "session_win_rate": 0.0,
            }

        wins = 0
        total = 0
        gross_win = 0.0
        gross_loss = 0.0
        sess_wins = 0
        sess_total = 0

        # Strictly chronological non-lookahead evaluation on closed bars
        for i in range(60, len(candles) - 1, 4):
            history_slice = candles[: i + 1]
            snap = self._ta.analyze(
                symbol,
                timeframe,
                history_slice,
                use_closed_only=True,
                has_reliable_volume=has_reliable_volume,
            )
            best_strat = self._strategy.select_best_strategy(snap.market_regime)
            eval_res = self._strategy.evaluate_strategy(best_strat.id, snap)
            if abs(eval_res.direction_score) < 0.25:
                continue

            entry_p = history_slice[-1].close
            exit_p = candles[i + 1].close
            is_win = (exit_p > entry_p) if eval_res.direction_score > 0 else (exit_p < entry_p)
            total += 1
            if is_win:
                wins += 1
                gross_win += payout_percent / 100.0
            else:
                gross_loss += 1.0

            bar_bucket, _ = get_ict_session_window(history_slice[-1].timestamp)
            if bar_bucket == target_bucket:
                sess_total += 1
                if is_win:
                    sess_wins += 1

        if total == 0:
            return {
                "win_rate": 0.0,
                "profit_factor": 0.0,
                "expectancy": 0.0,
                "sample_count": 0,
                "session_win_rate": 0.0,
            }

        win_rate = round(wins / total, 4)
        pf = round(gross_win / gross_loss, 2) if gross_loss > 0 else round(gross_win, 2)
        expectancy = round((gross_win - gross_loss) / total, 4)
        session_wr = round(sess_wins / sess_total, 4) if sess_total >= 4 else win_rate

        return {
            "win_rate": win_rate,
            "profit_factor": pf,
            "expectancy": expectancy,
            "sample_count": total,
            "session_win_rate": session_wr,
        }

    def scan(
        self,
        timeframe: str = "1m",
        scan_all_tf: bool = False,
        otc_only: bool = True,
        now_ts: Optional[int] = None,
    ) -> OtcScanReport:
        bucket_id, session_label = get_ict_session_window(now_ts)
        tf_list = list(SCAN_TIMEFRAMES) if scan_all_tf else [timeframe]

        best_per_symbol: Dict[str, Tuple[float, AssetRecommendation]] = {}

        for sym, spec in ASSET_CATALOG.items():
            if otc_only and not spec.is_otc:
                continue

            for tf in tf_list:
                candles = self._feed.get_candles(sym, tf, count=160)
                dq = validate_candles(candles, tf)
                snap = self._ta.analyze(
                    sym,
                    tf,
                    candles,
                    use_closed_only=True,
                    has_reliable_volume=spec.has_reliable_volume,
                )
                sig = self._signal.generate_signal(sym, tf, snap, dq, candles)
                vol = self.analyze_volatility(candles, snap)
                hist = self.compute_walk_forward_history(
                    symbol=sym,
                    timeframe=tf,
                    payout_percent=spec.payout_percent,
                    has_reliable_volume=spec.has_reliable_volume,
                    target_bucket=bucket_id,
                )

                sample_count = int(hist["sample_count"])
                hist_wr = float(hist["win_rate"])
                hist_pf = float(hist["profit_factor"])
                hist_ev = float(hist["expectancy"])
                sess_wr = float(hist["session_win_rate"])
                vol_score = float(vol["volatility_score"])
                vol_zone = vol["volatility_zone"]

                sample_conf = min(1.0, sample_count / 12.0) if sample_count > 0 else 0.0
                hist_edge = 0.5 + (hist_wr - 0.50) * 1.8 + max(-0.25, min(0.35, hist_ev)) * 0.6
                hist_component = max(0.05, min(1.0, hist_edge)) * (0.45 + 0.55 * sample_conf)
                vol_component = vol_score / 100.0
                payout_component = max(0.0, min(1.0, (spec.payout_percent - 70.0) / 25.0))
                session_edge = max(
                    0.05,
                    min(1.0, 0.5 + (sess_wr - 0.50) * 1.5 + max(0.0, sig.probability - 0.50) * 0.9),
                )

                composite = (
                    0.35 * hist_component
                    + 0.25 * vol_component
                    + 0.20 * payout_component
                    + 0.20 * session_edge
                )
                if not dq.is_valid or vol_zone == VolatilityZone.HIGH_RISK:
                    composite *= 0.72

                composite = max(0.05, min(0.99, composite))
                suitability = round(composite * 100.0, 1)

                best_strat = self._strategy.select_best_strategy(snap.market_regime)
                reason = (
                    f"Vol {vol_zone.value} (ATR {vol['atr_pct']:.3f}%) | "
                    f"Hist WR {hist_wr * 100:.1f}% (PF {hist_pf:.2f}, n={sample_count}) | "
                    f"Session WR {sess_wr * 100:.1f}% | Payout {spec.payout_percent:.0f}%"
                )

                rec = AssetRecommendation(
                    symbol=sym,
                    display_name=spec.display_name,
                    market_type="OTC_24_7" if spec.is_otc else "BINARY",
                    is_otc=spec.is_otc,
                    is_open_24_7=spec.is_open_24_7,
                    payout_percent=spec.payout_percent,
                    allocation_weight=0.0,
                    suitability_score=suitability,
                    recommended_strategy=best_strat.name,
                    recommended_timeframe=tf,
                    market_regime=snap.market_regime,
                    current_price=snap.close,
                    signal_preview=sig.decision,
                    probability=sig.probability,
                    reason=reason,
                    atr_pct=float(vol["atr_pct"]),
                    bb_width_pct=float(vol["bb_width_pct"]),
                    wick_to_body_ratio=float(vol["wick_to_body_ratio"]),
                    volatility_zone=vol_zone,
                    volatility_score=vol_score,
                    historical_win_rate=hist_wr,
                    historical_profit_factor=hist_pf,
                    historical_expectancy=hist_ev,
                    historical_sample_count=sample_count,
                    session_window=session_label,
                    session_win_rate=sess_wr,
                )

                existing = best_per_symbol.get(sym)
                if existing is None or composite > existing[0]:
                    best_per_symbol[sym] = (composite, rec)

        ranked = sorted(best_per_symbol.values(), key=lambda x: x[0], reverse=True)
        total_top = sum(max(0.01, s) for s, _ in ranked[:4]) or 1.0
        final_recs: List[AssetRecommendation] = []
        for idx, (s, rec) in enumerate(ranked):
            weight = round((max(0.01, s) / total_top) * 100.0, 1) if idx < 4 else 0.0
            final_recs.append(rec.model_copy(update={"allocation_weight": weight}))

        top = final_recs[0] if final_recs else None
        return OtcScanReport(
            session_window=session_label,
            scanned_timeframes=tf_list,
            otc_only=otc_only,
            best_overall_symbol=top.symbol if top else None,
            best_overall_timeframe=top.recommended_timeframe if top else None,
            recommendations=final_recs,
        )
