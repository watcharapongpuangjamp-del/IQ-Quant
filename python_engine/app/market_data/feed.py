from __future__ import annotations

import math
import time
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

from app.core.models import Candle, DataQualityReport


TIMEFRAME_SECONDS: Dict[str, int] = {
    "1m": 60,
    "2m": 120,
    "5m": 300,
    "15m": 900,
    "1h": 3600,
}


@dataclass(frozen=True)
class AssetCatalogItem:
    symbol: str
    display_name: str
    is_otc: bool
    is_open_24_7: bool
    base_price: float
    volatility_scale: float
    payout_percent: float
    has_reliable_volume: bool


ASSET_CATALOG: Dict[str, AssetCatalogItem] = {
    "EURUSD-OTC": AssetCatalogItem("EURUSD-OTC", "EUR/USD (OTC)", True, True, 1.0845, 0.00055, 89.0, False),
    "GBPUSD-OTC": AssetCatalogItem("GBPUSD-OTC", "GBP/USD (OTC)", True, True, 1.2670, 0.00068, 88.0, False),
    "USDJPY-OTC": AssetCatalogItem("USDJPY-OTC", "USD/JPY (OTC)", True, True, 151.40, 0.075, 87.0, False),
    "AUDUSD-OTC": AssetCatalogItem("AUDUSD-OTC", "AUD/USD (OTC)", True, True, 0.6540, 0.00045, 86.0, False),
    "EURJPY-OTC": AssetCatalogItem("EURJPY-OTC", "EUR/JPY (OTC)", True, True, 164.20, 0.088, 88.0, False),
    "BTCUSD-OTC": AssetCatalogItem("BTCUSD-OTC", "BTC/USD (OTC)", True, True, 94250.0, 145.0, 85.0, True),
    "ETHUSD-OTC": AssetCatalogItem("ETHUSD-OTC", "ETH/USD (OTC)", True, True, 3420.0, 7.2, 84.0, True),
    "EURUSD": AssetCatalogItem("EURUSD", "EUR/USD (Binary)", False, False, 1.0852, 0.00048, 84.0, True),
    "GBPUSD": AssetCatalogItem("GBPUSD", "GBP/USD (Binary)", False, False, 1.2682, 0.00059, 83.0, True),
    "XAUUSD": AssetCatalogItem("XAUUSD", "XAU/USD Gold", False, False, 2655.0, 2.8, 82.0, True),
}


def validate_candles(
    candles: List[Candle],
    timeframe: str = "1m",
    now_ts: Optional[int] = None,
    max_staleness_multiplier: int = 4,
) -> DataQualityReport:
    """Validate OHLCV candle series for gaps, duplicate timestamps, OHLC consistency, and staleness."""
    if not candles:
        return DataQualityReport(
            is_valid=False,
            candle_count=0,
            is_stale=True,
            quality_score=0.0,
            issues=["No candle data available"],
        )

    step = TIMEFRAME_SECONDS.get(timeframe, 60)
    now_val = int(now_ts if now_ts is not None else time.time())
    issues: List[str] = []
    seen_ts = set()
    duplicates = 0
    missing = 0
    invalid_ohlc = 0

    prev_ts: Optional[int] = None
    for c in candles:
        if c.timestamp in seen_ts:
            duplicates += 1
        seen_ts.add(c.timestamp)

        if c.high < max(c.open, c.close) or c.low > min(c.open, c.close) or c.low <= 0:
            invalid_ohlc += 1

        if prev_ts is not None:
            diff = c.timestamp - prev_ts
            if diff <= 0:
                issues.append(f"Non-monotonic timestamp at {c.timestamp}")
            elif diff > step:
                gap_bars = int(round(diff / step)) - 1
                if gap_bars > 0:
                    missing += gap_bars
        prev_ts = c.timestamp

    latest_ts = candles[-1].timestamp
    is_stale = (now_val - latest_ts) > (step * max_staleness_multiplier)

    if duplicates > 0:
        issues.append(f"Detected {duplicates} duplicate candle timestamp(s)")
    if missing > 0:
        issues.append(f"Detected {missing} missing candle bar(s)")
    if invalid_ohlc > 0:
        issues.append(f"Detected {invalid_ohlc} malformed OHLC candle(s)")
    if is_stale:
        issues.append(f"Market feed is stale (latest bar {now_val - latest_ts}s old)")
    if len(candles) < 60:
        issues.append(f"Insufficient history ({len(candles)} bars; need >= 60)")

    penalty = (
        duplicates * 0.15
        + min(missing, 5) * 0.08
        + invalid_ohlc * 0.25
        + (0.35 if is_stale else 0.0)
        + (0.30 if len(candles) < 60 else 0.0)
    )
    quality_score = max(0.0, min(1.0, round(1.0 - penalty, 4)))
    is_valid = (
        len(candles) >= 60
        and duplicates == 0
        and invalid_ohlc == 0
        and not is_stale
        and quality_score >= 0.70
    )

    return DataQualityReport(
        is_valid=is_valid,
        candle_count=len(candles),
        missing_candles=missing,
        duplicate_timestamps=duplicates,
        is_stale=is_stale,
        quality_score=quality_score,
        issues=issues,
    )


class MarketDataFeed:
    """Provides market candles either from connected broker stream or deterministic historical baseline."""

    def __init__(self) -> None:
        self._injected_candles: Dict[Tuple[str, str], List[Candle]] = {}

    def set_candles(self, symbol: str, timeframe: str, candles: List[Candle]) -> None:
        self._injected_candles[(symbol, timeframe)] = candles

    def get_candles(self, symbol: str, timeframe: str = "1m", count: int = 240, include_live_bar: bool = True) -> List[Candle]:
        key = (symbol, timeframe)
        if key in self._injected_candles:
            return self._injected_candles[key][-count:]

        spec = ASSET_CATALOG.get(symbol)
        if spec is None:
            return []

        step = TIMEFRAME_SECONDS.get(timeframe, 60)
        now = int(time.time())
        aligned_now = now - (now % step)
        start_ts = aligned_now - (count - 1) * step

        # Deterministic regime-rich synthetic series seeded by symbol & aligned timestamp
        seed_offset = sum(ord(ch) for ch in symbol) % 17
        price = spec.base_price
        candles: List[Candle] = []

        for i in range(count):
            ts = start_ts + i * step
            bar_idx = ts // step
            regime_wave = math.sin((bar_idx + seed_offset) / 28.0) * 0.65
            micro_cycle = math.cos((bar_idx * 1.7 + seed_offset) / 5.0) * 0.45
            breakout_impulse = 0.0
            if (bar_idx + seed_offset) % 75 in (0, 1, 2):
                breakout_impulse = 1.25 if math.sin(bar_idx / 19.0) >= 0 else -1.25

            delta = (regime_wave + micro_cycle + breakout_impulse) * spec.volatility_scale
            open_p = price
            close_p = max(spec.base_price * 0.5, open_p + delta)
            wick_up = abs(math.sin(bar_idx * 0.91 + seed_offset)) * spec.volatility_scale * 0.85
            wick_dn = abs(math.cos(bar_idx * 0.77 + seed_offset)) * spec.volatility_scale * 0.85
            high_p = max(open_p, close_p) + wick_up
            low_p = max(spec.base_price * 0.4, min(open_p, close_p) - wick_dn)

            vol = (
                (120.0 + abs(delta / spec.volatility_scale) * 90.0)
                if spec.has_reliable_volume
                else 0.0
            )
            is_closed = not (include_live_bar and i == count - 1)
            candles.append(
                Candle(
                    timestamp=ts,
                    open=round(open_p, 6),
                    high=round(high_p, 6),
                    low=round(low_p, 6),
                    close=round(close_p, 6),
                    volume=round(vol, 2),
                    is_closed=is_closed,
                )
            )
            price = close_p

        return candles
