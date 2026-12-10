from __future__ import annotations

import uuid
from typing import List

from app.core.models import BacktestRequest, BacktestResult, BacktestTrade, TradeDecision
from app.indicators.engine import TechnicalAnalysisEngine
from app.market_data.feed import ASSET_CATALOG, MarketDataFeed, validate_candles
from app.signals.engine import AISignalEngine


class BacktestEngine:
    """Walk-forward historical backtester with strict no-lookahead slicing."""

    def __init__(
        self,
        feed: MarketDataFeed,
        ta_engine: TechnicalAnalysisEngine,
        signal_engine: AISignalEngine,
    ) -> None:
        self._feed = feed
        self._ta = ta_engine
        self._signal = signal_engine

    def run_backtest(self, req: BacktestRequest) -> BacktestResult:
        spec = ASSET_CATALOG.get(req.symbol)
        has_vol = spec.has_reliable_volume if spec else False
        candles = self._feed.get_candles(req.symbol, req.timeframe, count=req.candle_count, include_live_bar=False)
        if len(candles) < 80:
            raise ValueError("Insufficient historical candles for backtest (need >= 80)")

        trades: List[BacktestTrade] = []
        equity = 0.0
        peak_equity = 0.0
        max_dd = 0.0
        equity_curve: List[float] = [0.0]
        gross_profit = 0.0
        gross_loss = 0.0
        wins = 0
        oos_wins = 0
        oos_total = 0

        split_idx = int(len(candles) * 0.65)

        # Step bar-by-bar using ONLY candles[0..i] to prevent look-ahead bias
        for i in range(60, len(candles) - 1, 2):
            history_slice = candles[: i + 1]
            dq = validate_candles(history_slice, req.timeframe, now_ts=history_slice[-1].timestamp + 5)
            snap = self._ta.analyze(req.symbol, req.timeframe, history_slice, use_closed_only=True, has_reliable_volume=has_vol)
            sig = self._signal.generate_signal(
                symbol=req.symbol,
                timeframe=req.timeframe,
                snap=snap,
                data_quality=dq,
                candles=history_slice,
                forced_strategy_id=req.strategy_id,
            )
            if sig.decision == TradeDecision.NO_TRADE or sig.probability < req.min_probability:
                continue

            entry_price = history_slice[-1].close
            exit_price = candles[i + 1].close
            if sig.decision == TradeDecision.CALL:
                is_win = exit_price > entry_price
            else:
                is_win = exit_price < entry_price

            pnl = round(req.stake_amount * (req.payout_percent / 100.0), 2) if is_win else round(-req.stake_amount, 2)
            equity = round(equity + pnl, 2)
            if equity > peak_equity:
                peak_equity = equity
            max_dd = max(max_dd, round(peak_equity - equity, 2))
            equity_curve.append(equity)

            if is_win:
                wins += 1
                gross_profit += pnl
            else:
                gross_loss += abs(pnl)

            if i >= split_idx:
                oos_total += 1
                if is_win:
                    oos_wins += 1

            trades.append(
                BacktestTrade(
                    index=i,
                    timestamp=history_slice[-1].timestamp,
                    decision=sig.decision,
                    entry_price=entry_price,
                    exit_price=exit_price,
                    probability=sig.probability,
                    is_win=is_win,
                    pnl=pnl,
                    equity_after=equity,
                )
            )

        total = len(trades)
        losses = total - wins
        win_rate = round(wins / total, 4) if total > 0 else 0.0
        pf = round(gross_profit / gross_loss, 2) if gross_loss > 0 else (round(gross_profit, 2) if gross_profit > 0 else 0.0)
        ev = round(equity / (total * req.stake_amount), 4) if total > 0 else 0.0
        oos_wr = round(oos_wins / oos_total, 4) if oos_total > 0 else win_rate

        return BacktestResult(
            run_id=f"bt-{uuid.uuid4().hex[:10]}",
            symbol=req.symbol,
            timeframe=req.timeframe,
            strategy_id=req.strategy_id,
            total_trades=total,
            winning_trades=wins,
            losing_trades=losses,
            win_rate=win_rate,
            net_pnl=round(equity, 2),
            gross_profit=round(gross_profit, 2),
            gross_loss=round(gross_loss, 2),
            profit_factor=pf,
            max_drawdown=round(max_dd, 2),
            expected_value=ev,
            walk_forward_oos_win_rate=oos_wr,
            equity_curve=equity_curve,
            trades=trades,
        )
