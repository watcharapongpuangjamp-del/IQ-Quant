# IQ Quant — Python FastAPI Hybrid Quantitative Engine

Custom FastAPI quantitative trading server powering the **IQ Quant** Android Terminal for IQ Option Binary & OTC 24/7 assets.

## Features
- **11-Stage Execution Pipeline**: `DATA → VALIDATE → ANALYZE → SIGNAL → STRATEGY → RISK GATE → AUTHORIZE → SUBMIT → SETTLE → LOG → NOTIFY`
- **Market Data & Integrity Validator**: Detects missing candles, duplicate timestamps, stale feeds, and separates closed confirmed candles from live forming candles.
- **Technical Indicators & Regime Detection**: RSI, MACD, EMA (9/21/50/200), Bollinger Bands, ATR, ADX, Stochastic, VWAP, Support & Resistance, Volatility, Trend Strength, and Market Regime classification (`STRONG_TREND`, `WEAK_TREND`, `SIDEWAYS`, `HIGH_VOLATILITY`, `LOW_VOLATILITY`, `BREAKOUT`, `REVERSAL`).
- **Auto OTC 24/7 Volatility & ICT Session Scanner**: Ranks IQ Option OTC & Binary pairs across timeframes (`1m–15m`) using ATR%, Wick Noise, Bollinger Width, Walk-Forward historical win rate, ICT session win rate, and payout % (`/api/v1/assets/otc-scanner`).
- **Independent Fail-Closed Risk Engine**: Enforces max risk/trade, max daily loss, max drawdown, consecutive loss cooldown, volatility filter, duplicate order prevention, and emergency stop.
- **Broker Adapter Interface (`PRACTICE` / `REAL`) & Order Reconciliation**: Default `PRACTICE` account mode; `REAL` mode requires explicit bridge verification (`IQ_OPTION_BRIDGE_URL`), valid risk parameters, and user authorization, with read-only order reconciliation (`/api/v1/trading/orders/{order_id}/reconcile`) for `PENDING` / `UNKNOWN` orders.
- **SQLite WAL Persistence**: Persists orders, idempotency keys, risk configuration & runtime equity state, strategy toggles/metrics, and ML model registry across server restarts (`IQ_QUANT_DB_PATH`).
- **Authenticated 4-Channel WebSockets**: Bearer token verification (WebSocket close `1008` on invalid auth) on `/ws/market`, `/ws/signals`, `/ws/trading`, and `/ws/system`.
- **Walk-Forward Backtesting & ML Calibration**: Zero-leakage chronological splits, Platt probability calibration, model version registry, and drift monitoring.

> For a full end-to-end operator guide (Android app + Python backend), see [`../USER_MANUAL.md`](../USER_MANUAL.md).

## Run Locally
```bash
cd python_engine
pip install -r requirements.txt
export IQ_QUANT_API_TOKEN="your-secure-bearer-token"
export IQ_QUANT_DB_PATH="./data/iq_quant.db"
# Optional: required only for IQ Option login + non-simulated REAL execution
# export IQ_OPTION_BRIDGE_URL="https://your-iq-bridge.example.com"
uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

## Run Tests
```bash
cd python_engine
pytest -v
```
