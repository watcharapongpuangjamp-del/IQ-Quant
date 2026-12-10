# IQ Quant — Python FastAPI Hybrid Quantitative Engine

Custom FastAPI quantitative trading server powering the **IQ Quant** Android Terminal for IQ Option Binary & OTC 24/7 assets.

## Features
- **11-Stage Execution Pipeline**: `DATA → VALIDATE → ANALYZE → SIGNAL → STRATEGY → RISK GATE → AUTHORIZE → SUBMIT → SETTLE → LOG → NOTIFY`
- **Market Data & Integrity Validator**: Detects missing candles, duplicate timestamps, stale feeds, and separates closed confirmed candles from live forming candles.
- **Technical Indicators & Regime Detection**: RSI, MACD, EMA (9/21/50/200), Bollinger Bands, ATR, ADX, Stochastic, VWAP, Support & Resistance, Volatility, Trend Strength, and Market Regime classification (`STRONG_TREND`, `WEAK_TREND`, `SIDEWAYS`, `HIGH_VOLATILITY`, `LOW_VOLATILITY`, `BREAKOUT`, `REVERSAL`).
- **Auto Asset Allocator (Binary + OTC 24/7)**: Ranks live & OTC 24/7 assets by payout %, regime suitability, trend strength, and calibrated expectancy.
- **Independent Fail-Closed Risk Engine**: Enforces max risk/trade, max daily loss, max drawdown, consecutive loss cooldown, volatility filter, duplicate order prevention, and emergency stop.
- **Broker Adapter Interface (`PRACTICE` / `REAL`)**: Default `PRACTICE` account mode; `REAL` mode requires explicit server verification, valid risk parameters, and user authorization.
- **Walk-Forward Backtesting & ML Calibration**: Zero-leakage chronological splits, Platt probability calibration, model version registry, and drift monitoring.

## Run Locally
```bash
cd python_engine
pip install -r requirements.txt
export IQ_QUANT_API_TOKEN="your-secure-bearer-token"
uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

## Run Tests
```bash
cd python_engine
pytest -v
```
