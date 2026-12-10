from __future__ import annotations

from typing import List, Optional, Tuple
import numpy as np

from app.core.models import Candle, IndicatorSnapshot, MarketRegime


def _ema_series(values: np.ndarray, period: int) -> np.ndarray:
    alpha = 2.0 / (period + 1.0)
    out = np.empty_like(values, dtype=float)
    out[0] = values[0]
    for i in range(1, len(values)):
        out[i] = alpha * values[i] + (1.0 - alpha) * out[i - 1]
    return out


def _rsi(closes: np.ndarray, period: int = 14) -> float:
    if len(closes) < period + 1:
        return 50.0
    deltas = np.diff(closes)
    gains = np.where(deltas > 0, deltas, 0.0)
    losses = np.where(deltas < 0, -deltas, 0.0)
    avg_gain = np.mean(gains[:period])
    avg_loss = np.mean(losses[:period])
    for i in range(period, len(gains)):
        avg_gain = (avg_gain * (period - 1) + gains[i]) / period
        avg_loss = (avg_loss * (period - 1) + losses[i]) / period
    if avg_loss == 0:
        return 100.0 if avg_gain > 0 else 50.0
    rs = avg_gain / avg_loss
    return float(100.0 - (100.0 / (1.0 + rs)))


def _stochastic(highs: np.ndarray, lows: np.ndarray, closes: np.ndarray, k_period: int = 14, d_period: int = 3) -> Tuple[float, float]:
    if len(closes) < k_period + d_period:
        return 50.0, 50.0
    k_vals = []
    for i in range(k_period - 1, len(closes)):
        hh = np.max(highs[i - k_period + 1 : i + 1])
        ll = np.min(lows[i - k_period + 1 : i + 1])
        if hh == ll:
            k_vals.append(50.0)
        else:
            k_vals.append(100.0 * (closes[i] - ll) / (hh - ll))
    k_arr = np.array(k_vals)
    return float(k_arr[-1]), float(np.mean(k_arr[-d_period:]))


def _atr(highs: np.ndarray, lows: np.ndarray, closes: np.ndarray, period: int = 14) -> float:
    if len(closes) < 2:
        return 0.0
    trs = []
    for i in range(1, len(closes)):
        tr = max(
            highs[i] - lows[i],
            abs(highs[i] - closes[i - 1]),
            abs(lows[i] - closes[i - 1]),
        )
        trs.append(tr)
    tr_arr = np.array(trs)
    if len(tr_arr) < period:
        return float(np.mean(tr_arr))
    atr_val = float(np.mean(tr_arr[:period]))
    for i in range(period, len(tr_arr)):
        atr_val = (atr_val * (period - 1) + tr_arr[i]) / period
    return float(atr_val)


def _adx(highs: np.ndarray, lows: np.ndarray, closes: np.ndarray, period: int = 14) -> float:
    if len(closes) < period * 2:
        return 20.0
    plus_dm = []
    minus_dm = []
    trs = []
    for i in range(1, len(closes)):
        up_move = highs[i] - highs[i - 1]
        down_move = lows[i - 1] - lows[i]
        plus_dm.append(up_move if (up_move > down_move and up_move > 0) else 0.0)
        minus_dm.append(down_move if (down_move > up_move and down_move > 0) else 0.0)
        trs.append(
            max(
                highs[i] - lows[i],
                abs(highs[i] - closes[i - 1]),
                abs(lows[i] - closes[i - 1]),
            )
        )
    tr_arr = np.array(trs)
    p_arr = np.array(plus_dm)
    m_arr = np.array(minus_dm)
    dx_list = []
    for i in range(period, len(tr_arr)):
        tr_sum = np.sum(tr_arr[i - period : i])
        if tr_sum <= 0:
            continue
        di_plus = 100.0 * np.sum(p_arr[i - period : i]) / tr_sum
        di_minus = 100.0 * np.sum(m_arr[i - period : i]) / tr_sum
        denom = di_plus + di_minus
        if denom > 0:
            dx_list.append(100.0 * abs(di_plus - di_minus) / denom)
    if not dx_list:
        return 20.0
    return float(np.mean(dx_list[-period:]))


class TechnicalAnalysisEngine:
    """Computes technical indicators and market regime using closed candles only by default."""

    def analyze(
        self,
        symbol: str,
        timeframe: str,
        candles: List[Candle],
        use_closed_only: bool = True,
        has_reliable_volume: bool = True,
    ) -> IndicatorSnapshot:
        filtered = [c for c in candles if c.is_closed] if use_closed_only else list(candles)
        if len(filtered) < 30:
            # Fallback to all provided candles only if closed filtering left too few
            filtered = list(candles)

        is_confirmed = bool(filtered and filtered[-1].is_closed)
        closes = np.array([c.close for c in filtered], dtype=float)
        highs = np.array([c.high for c in filtered], dtype=float)
        lows = np.array([c.low for c in filtered], dtype=float)
        vols = np.array([c.volume for c in filtered], dtype=float)

        ema9 = float(_ema_series(closes, 9)[-1])
        ema21 = float(_ema_series(closes, 21)[-1])
        ema50 = float(_ema_series(closes, 50)[-1])
        ema200 = float(_ema_series(closes, min(200, len(closes)))[-1])

        ema12_arr = _ema_series(closes, 12)
        ema26_arr = _ema_series(closes, 26)
        macd_line_arr = ema12_arr - ema26_arr
        macd_sig_arr = _ema_series(macd_line_arr, 9)
        macd = float(macd_line_arr[-1])
        macd_sig = float(macd_sig_arr[-1])
        macd_hist = macd - macd_sig

        rsi = _rsi(closes, 14)
        bb_window = closes[-20:] if len(closes) >= 20 else closes
        bb_mid = float(np.mean(bb_window))
        bb_std = float(np.std(bb_window))
        bb_upper = bb_mid + 2.0 * bb_std
        bb_lower = bb_mid - 2.0 * bb_std

        atr = _atr(highs, lows, closes, 14)
        adx = _adx(highs, lows, closes, 14)
        stoch_k, stoch_d = _stochastic(highs, lows, closes, 14, 3)

        vwap: Optional[float] = None
        if has_reliable_volume and np.sum(vols[-30:]) > 0:
            tp = (highs[-30:] + lows[-30:] + closes[-30:]) / 3.0
            vwap = float(np.sum(tp * vols[-30:]) / np.sum(vols[-30:]))

        sr_window_high = highs[-40:] if len(highs) >= 40 else highs
        sr_window_low = lows[-40:] if len(lows) >= 40 else lows
        resistance = float(np.percentile(sr_window_high, 92))
        support = float(np.percentile(sr_window_low, 8))

        last_close = float(closes[-1])
        volatility_pct = (atr / last_close * 100.0) if last_close > 0 else 0.0
        ema_spread_pct = abs(ema9 - ema50) / last_close * 100.0 if last_close > 0 else 0.0
        trend_strength = min(1.0, (adx / 45.0) * 0.65 + min(1.0, ema_spread_pct / 0.35) * 0.35)

        regime, explanations = self._detect_regime(
            close=last_close,
            ema9=ema9,
            ema21=ema21,
            ema50=ema50,
            rsi=rsi,
            macd_hist=macd_hist,
            adx=adx,
            bb_upper=bb_upper,
            bb_lower=bb_lower,
            bb_mid=bb_mid,
            volatility_pct=volatility_pct,
            support=support,
            resistance=resistance,
        )

        return IndicatorSnapshot(
            symbol=symbol,
            timeframe=timeframe,
            timestamp=filtered[-1].timestamp,
            close=round(last_close, 6),
            is_confirmed_candle=is_confirmed,
            rsi_14=round(rsi, 2),
            macd=round(macd, 6),
            macd_signal=round(macd_sig, 6),
            macd_histogram=round(macd_hist, 6),
            ema_9=round(ema9, 6),
            ema_21=round(ema21, 6),
            ema_50=round(ema50, 6),
            ema_200=round(ema200, 6),
            bb_upper=round(bb_upper, 6),
            bb_middle=round(bb_mid, 6),
            bb_lower=round(bb_lower, 6),
            atr_14=round(atr, 6),
            adx_14=round(adx, 2),
            stoch_k=round(stoch_k, 2),
            stoch_d=round(stoch_d, 2),
            vwap=round(vwap, 6) if vwap is not None else None,
            support_level=round(support, 6),
            resistance_level=round(resistance, 6),
            volatility_pct=round(volatility_pct, 4),
            trend_strength=round(trend_strength, 4),
            market_regime=regime,
            explanations=explanations,
        )

    @staticmethod
    def _detect_regime(
        close: float,
        ema9: float,
        ema21: float,
        ema50: float,
        rsi: float,
        macd_hist: float,
        adx: float,
        bb_upper: float,
        bb_lower: float,
        bb_mid: float,
        volatility_pct: float,
        support: float,
        resistance: float,
    ) -> Tuple[MarketRegime, List[str]]:
        notes: List[str] = []
        bb_width_pct = ((bb_upper - bb_lower) / bb_mid * 100.0) if bb_mid > 0 else 0.0

        if volatility_pct > 1.25:
            notes.append(f"High ATR volatility ({volatility_pct:.3f}%) exceeds normal threshold")
            return MarketRegime.HIGH_VOLATILITY, notes

        if close > resistance * 0.9998 or close < support * 1.0002:
            if adx >= 22.0 and abs(macd_hist) > 0:
                notes.append("Price pressing S/R boundary with ADX expansion -> Breakout regime")
                return MarketRegime.BREAKOUT, notes

        if (rsi >= 72.0 and close >= bb_upper * 0.999) or (rsi <= 28.0 and close <= bb_lower * 1.001):
            notes.append(f"RSI ({rsi:.1f}) & Bollinger Band extreme signal potential reversal")
            return MarketRegime.REVERSAL, notes

        aligned_bull = ema9 > ema21 > ema50
        aligned_bear = ema9 < ema21 < ema50
        if adx >= 26.0 and (aligned_bull or aligned_bear):
            direction = "Bullish" if aligned_bull else "Bearish"
            notes.append(f"ADX {adx:.1f} with aligned EMA 9/21/50 ({direction}) -> Strong Trend")
            return MarketRegime.STRONG_TREND, notes

        if adx >= 18.0 and (ema9 > ema21 or ema9 < ema21):
            notes.append(f"Moderate ADX ({adx:.1f}) -> Weak Trend")
            return MarketRegime.WEAK_TREND, notes

        if bb_width_pct < 0.12 and volatility_pct < 0.04:
            notes.append(f"Tight Bollinger squeeze ({bb_width_pct:.3f}%) -> Low Volatility")
            return MarketRegime.LOW_VOLATILITY, notes

        notes.append(f"ADX {adx:.1f} without EMA alignment -> Sideways / Range-bound")
        return MarketRegime.SIDEWAYS, notes
