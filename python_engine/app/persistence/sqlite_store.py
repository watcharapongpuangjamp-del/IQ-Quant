from __future__ import annotations

import json
import os
import sqlite3
import threading
from datetime import datetime, timezone
from pathlib import Path
from typing import Dict, List, Optional, Set, Tuple

from app.core.models import AccountMode, OrderRecord, RiskConfig, StrategyInfo

_DEFAULT_DATA_DIR = Path(__file__).resolve().parents[2] / "data"


def resolve_safe_db_path(raw_path: Optional[str] = None) -> str:
    candidate = (raw_path if raw_path is not None else os.getenv("IQ_QUANT_DB_PATH", "")).strip()
    if candidate == ":memory:":
        return ":memory:"
    if not candidate:
        _DEFAULT_DATA_DIR.mkdir(parents=True, exist_ok=True)
        return str(_DEFAULT_DATA_DIR / "iq_quant.db")
    if "\x00" in candidate or ".." in Path(candidate).parts:
        raise ValueError("Unsafe SQLite database path rejected")
    resolved = Path(candidate).resolve()
    resolved.parent.mkdir(parents=True, exist_ok=True)
    return str(resolved)


class QuantSqliteStore:
    """
    Thread-safe SQLite WAL persistence store for Orders, Idempotency Keys,
    Risk Engine state, Strategy metrics, and ML Model Registry.
    All SQL operations use parameterized placeholders and never store secrets.
    """

    def __init__(self, db_path: Optional[str] = None) -> None:
        self._db_path = resolve_safe_db_path(db_path)
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(self._db_path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        with self._lock:
            if self._db_path != ":memory:":
                self._conn.execute("PRAGMA journal_mode=WAL;")
                self._conn.execute("PRAGMA synchronous=NORMAL;")
            self._init_schema()

    def _init_schema(self) -> None:
        cur = self._conn.cursor()
        cur.executescript(
            """
            CREATE TABLE IF NOT EXISTS orders (
                order_id TEXT PRIMARY KEY,
                correlation_id TEXT NOT NULL,
                idempotency_key TEXT NOT NULL UNIQUE,
                broker_order_id TEXT,
                symbol TEXT NOT NULL,
                timeframe TEXT NOT NULL,
                account_mode TEXT NOT NULL,
                decision TEXT NOT NULL,
                strategy TEXT NOT NULL,
                stake_amount REAL NOT NULL,
                payout_percent REAL NOT NULL,
                entry_price REAL NOT NULL,
                exit_price REAL,
                expiry_seconds INTEGER NOT NULL,
                probability REAL NOT NULL,
                confidence REAL NOT NULL,
                lifecycle TEXT NOT NULL,
                pnl REAL NOT NULL DEFAULT 0.0,
                is_win INTEGER,
                error_message TEXT,
                pipeline_trace_json TEXT NOT NULL,
                created_at TEXT NOT NULL,
                settled_at TEXT
            );

            CREATE TABLE IF NOT EXISTS risk_config (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                config_json TEXT NOT NULL,
                updated_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS risk_runtime_state (
                account_mode TEXT PRIMARY KEY,
                daily_pnl REAL NOT NULL,
                peak_equity REAL NOT NULL,
                current_equity REAL NOT NULL,
                consecutive_losses INTEGER NOT NULL,
                cooldown_until_ts REAL NOT NULL,
                open_positions INTEGER NOT NULL,
                open_exposure REAL NOT NULL
            );

            CREATE TABLE IF NOT EXISTS idempotency_keys (
                idempotency_key TEXT PRIMARY KEY,
                created_at TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS strategy_configs (
                id TEXT PRIMARY KEY,
                enabled INTEGER NOT NULL,
                win_rate REAL NOT NULL,
                profit_factor REAL NOT NULL,
                max_drawdown REAL NOT NULL,
                sample_count INTEGER NOT NULL,
                expected_value REAL NOT NULL
            );

            CREATE TABLE IF NOT EXISTS ml_models (
                model_id TEXT PRIMARY KEY,
                version TEXT NOT NULL,
                algorithm TEXT NOT NULL,
                dataset_version TEXT NOT NULL,
                weights_json TEXT NOT NULL,
                bias REAL NOT NULL,
                platt_a REAL NOT NULL,
                platt_b REAL NOT NULL,
                in_sample_acc REAL NOT NULL,
                oos_acc REAL NOT NULL,
                brier_score REAL NOT NULL,
                trained_at TEXT NOT NULL,
                is_active INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS ml_outcomes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                predicted_prob REAL NOT NULL,
                actual_win INTEGER NOT NULL,
                recorded_at TEXT NOT NULL
            );
            """
        )
        self._conn.commit()

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    # ---------------- Orders ----------------
    def save_order(self, order: OrderRecord) -> None:
        trace_json = json.dumps([step.model_dump(mode="json") for step in order.pipeline_trace])
        is_win_val = None if order.is_win is None else (1 if order.is_win else 0)
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO orders (
                    order_id, correlation_id, idempotency_key, broker_order_id,
                    symbol, timeframe, account_mode, decision, strategy,
                    stake_amount, payout_percent, entry_price, exit_price,
                    expiry_seconds, probability, confidence, lifecycle,
                    pnl, is_win, error_message, pipeline_trace_json,
                    created_at, settled_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(order_id) DO UPDATE SET
                    broker_order_id=excluded.broker_order_id,
                    exit_price=excluded.exit_price,
                    lifecycle=excluded.lifecycle,
                    pnl=excluded.pnl,
                    is_win=excluded.is_win,
                    error_message=excluded.error_message,
                    pipeline_trace_json=excluded.pipeline_trace_json,
                    settled_at=excluded.settled_at
                """,
                (
                    order.order_id,
                    order.correlation_id,
                    order.idempotency_key,
                    order.broker_order_id,
                    order.symbol,
                    order.timeframe,
                    order.account_mode.value,
                    order.decision.value,
                    order.strategy,
                    order.stake_amount,
                    order.payout_percent,
                    order.entry_price,
                    order.exit_price,
                    order.expiry_seconds,
                    order.probability,
                    order.confidence,
                    order.lifecycle.value,
                    order.pnl,
                    is_win_val,
                    order.error_message,
                    trace_json,
                    order.created_at,
                    order.settled_at,
                ),
            )
            self._conn.commit()

    def load_orders(self) -> List[OrderRecord]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM orders ORDER BY rowid ASC").fetchall()
        out: List[OrderRecord] = []
        for r in rows:
            out.append(
                OrderRecord(
                    order_id=r["order_id"],
                    correlation_id=r["correlation_id"],
                    idempotency_key=r["idempotency_key"],
                    broker_order_id=r["broker_order_id"],
                    symbol=r["symbol"],
                    timeframe=r["timeframe"],
                    account_mode=AccountMode(r["account_mode"]),
                    decision=r["decision"],
                    strategy=r["strategy"],
                    stake_amount=float(r["stake_amount"]),
                    payout_percent=float(r["payout_percent"]),
                    entry_price=float(r["entry_price"]),
                    exit_price=float(r["exit_price"]) if r["exit_price"] is not None else None,
                    expiry_seconds=int(r["expiry_seconds"]),
                    probability=float(r["probability"]),
                    confidence=float(r["confidence"]),
                    lifecycle=r["lifecycle"],
                    pnl=float(r["pnl"]),
                    is_win=None if r["is_win"] is None else bool(r["is_win"]),
                    error_message=r["error_message"],
                    pipeline_trace=json.loads(r["pipeline_trace_json"]),
                    created_at=r["created_at"],
                    settled_at=r["settled_at"],
                )
            )
        return out

    # ---------------- Risk ----------------
    def save_risk_config(self, config: RiskConfig) -> None:
        now_iso = datetime.now(timezone.utc).isoformat()
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO risk_config (id, config_json, updated_at)
                VALUES (1, ?, ?)
                ON CONFLICT(id) DO UPDATE SET config_json=excluded.config_json, updated_at=excluded.updated_at
                """,
                (config.model_dump_json(), now_iso),
            )
            self._conn.commit()

    def load_risk_config(self) -> Optional[RiskConfig]:
        with self._lock:
            row = self._conn.execute("SELECT config_json FROM risk_config WHERE id = 1").fetchone()
        if row is None:
            return None
        return RiskConfig.model_validate_json(row["config_json"])

    def save_risk_runtime_state(
        self,
        mode: AccountMode,
        daily_pnl: float,
        peak_equity: float,
        current_equity: float,
        consecutive_losses: int,
        cooldown_until_ts: float,
        open_positions: int,
        open_exposure: float,
    ) -> None:
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO risk_runtime_state (
                    account_mode, daily_pnl, peak_equity, current_equity,
                    consecutive_losses, cooldown_until_ts, open_positions, open_exposure
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(account_mode) DO UPDATE SET
                    daily_pnl=excluded.daily_pnl,
                    peak_equity=excluded.peak_equity,
                    current_equity=excluded.current_equity,
                    consecutive_losses=excluded.consecutive_losses,
                    cooldown_until_ts=excluded.cooldown_until_ts,
                    open_positions=excluded.open_positions,
                    open_exposure=excluded.open_exposure
                """,
                (
                    mode.value,
                    daily_pnl,
                    peak_equity,
                    current_equity,
                    consecutive_losses,
                    cooldown_until_ts,
                    open_positions,
                    open_exposure,
                ),
            )
            self._conn.commit()

    def load_risk_runtime_states(self) -> Dict[AccountMode, dict]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM risk_runtime_state").fetchall()
        result: Dict[AccountMode, dict] = {}
        for r in rows:
            result[AccountMode(r["account_mode"])] = {
                "daily_pnl": float(r["daily_pnl"]),
                "peak_equity": float(r["peak_equity"]),
                "current_equity": float(r["current_equity"]),
                "consecutive_losses": int(r["consecutive_losses"]),
                "cooldown_until_ts": float(r["cooldown_until_ts"]),
                "open_positions": int(r["open_positions"]),
                "open_exposure": float(r["open_exposure"]),
            }
        return result

    def save_idempotency_key(self, key: str) -> None:
        now_iso = datetime.now(timezone.utc).isoformat()
        with self._lock:
            self._conn.execute(
                "INSERT OR IGNORE INTO idempotency_keys (idempotency_key, created_at) VALUES (?, ?)",
                (key, now_iso),
            )
            self._conn.commit()

    def load_idempotency_keys(self) -> Set[str]:
        with self._lock:
            rows = self._conn.execute("SELECT idempotency_key FROM idempotency_keys").fetchall()
        return {str(r["idempotency_key"]) for r in rows}

    # ---------------- Strategies ----------------
    def save_strategy(self, strat: StrategyInfo) -> None:
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO strategy_configs (
                    id, enabled, win_rate, profit_factor, max_drawdown, sample_count, expected_value
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    enabled=excluded.enabled,
                    win_rate=excluded.win_rate,
                    profit_factor=excluded.profit_factor,
                    max_drawdown=excluded.max_drawdown,
                    sample_count=excluded.sample_count,
                    expected_value=excluded.expected_value
                """,
                (
                    strat.id,
                    1 if strat.enabled else 0,
                    strat.win_rate,
                    strat.profit_factor,
                    strat.max_drawdown,
                    strat.sample_count,
                    strat.expected_value,
                ),
            )
            self._conn.commit()

    def load_strategies(self) -> Dict[str, dict]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM strategy_configs").fetchall()
        return {
            str(r["id"]): {
                "enabled": bool(r["enabled"]),
                "win_rate": float(r["win_rate"]),
                "profit_factor": float(r["profit_factor"]),
                "max_drawdown": float(r["max_drawdown"]),
                "sample_count": int(r["sample_count"]),
                "expected_value": float(r["expected_value"]),
            }
            for r in rows
        }

    # ---------------- ML Registry & Outcomes ----------------
    def save_ml_model(self, model_dict: dict, is_active: bool) -> None:
        with self._lock:
            if is_active:
                self._conn.execute("UPDATE ml_models SET is_active = 0")
            self._conn.execute(
                """
                INSERT INTO ml_models (
                    model_id, version, algorithm, dataset_version,
                    weights_json, bias, platt_a, platt_b,
                    in_sample_acc, oos_acc, brier_score, trained_at, is_active
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(model_id) DO UPDATE SET
                    is_active=excluded.is_active
                """,
                (
                    model_dict["model_id"],
                    model_dict["version"],
                    model_dict["algorithm"],
                    model_dict["dataset_version"],
                    json.dumps(model_dict["weights"]),
                    float(model_dict["bias"]),
                    float(model_dict["platt_a"]),
                    float(model_dict["platt_b"]),
                    float(model_dict["in_sample_acc"]),
                    float(model_dict["oos_acc"]),
                    float(model_dict["brier_score"]),
                    model_dict["trained_at"],
                    1 if is_active else 0,
                ),
            )
            self._conn.commit()

    def set_active_ml_model(self, model_id: str) -> None:
        with self._lock:
            self._conn.execute("UPDATE ml_models SET is_active = 0")
            self._conn.execute("UPDATE ml_models SET is_active = 1 WHERE model_id = ?", (model_id,))
            self._conn.commit()

    def load_ml_models(self) -> Tuple[List[dict], int]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM ml_models ORDER BY rowid ASC").fetchall()
        models: List[dict] = []
        active_idx = -1
        for idx, r in enumerate(rows):
            if int(r["is_active"]) == 1:
                active_idx = idx
            models.append(
                {
                    "model_id": r["model_id"],
                    "version": r["version"],
                    "algorithm": r["algorithm"],
                    "dataset_version": r["dataset_version"],
                    "weights": json.loads(r["weights_json"]),
                    "bias": float(r["bias"]),
                    "platt_a": float(r["platt_a"]),
                    "platt_b": float(r["platt_b"]),
                    "in_sample_acc": float(r["in_sample_acc"]),
                    "oos_acc": float(r["oos_acc"]),
                    "brier_score": float(r["brier_score"]),
                    "trained_at": r["trained_at"],
                }
            )
        if models and active_idx < 0:
            active_idx = len(models) - 1
        return models, active_idx

    def append_ml_outcome(self, predicted_prob: float, actual_win: bool) -> None:
        now_iso = datetime.now(timezone.utc).isoformat()
        with self._lock:
            self._conn.execute(
                "INSERT INTO ml_outcomes (predicted_prob, actual_win, recorded_at) VALUES (?, ?, ?)",
                (float(predicted_prob), 1 if actual_win else 0, now_iso),
            )
            self._conn.commit()

    def load_ml_outcomes(self, limit: int = 200) -> List[Tuple[float, int]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT predicted_prob, actual_win FROM ml_outcomes ORDER BY id DESC LIMIT ?",
                (int(limit),),
            ).fetchall()
        return [(float(r["predicted_prob"]), int(r["actual_win"])) for r in reversed(rows)]
