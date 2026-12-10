from __future__ import annotations

import time
from typing import TYPE_CHECKING, Dict, Optional, Set

from app.core.models import (
    AccountMode,
    RiskConfig,
    RiskDecision,
    RiskEvaluationRequest,
    RiskEvaluationResult,
    TradeDecision,
)

if TYPE_CHECKING:
    from app.persistence.sqlite_store import QuantSqliteStore


class RiskEngine:
    """
    Independent Fail-Closed Risk Management Engine.
    AI Signal Engine cannot override or bypass this module.
    """

    def __init__(self, initial_config: RiskConfig | None = None, store: Optional[QuantSqliteStore] = None) -> None:
        self._store = store
        self._config = initial_config or RiskConfig()
        self._seen_idempotency_keys: Set[str] = set()
        self._daily_pnl_by_mode: Dict[AccountMode, float] = {
            AccountMode.PRACTICE: 0.0,
            AccountMode.REAL: 0.0,
        }
        self._peak_equity_by_mode: Dict[AccountMode, float] = {
            AccountMode.PRACTICE: 10000.0,
            AccountMode.REAL: 1000.0,
        }
        self._current_equity_by_mode: Dict[AccountMode, float] = {
            AccountMode.PRACTICE: 10000.0,
            AccountMode.REAL: 1000.0,
        }
        self._consecutive_losses_by_mode: Dict[AccountMode, int] = {
            AccountMode.PRACTICE: 0,
            AccountMode.REAL: 0,
        }
        self._cooldown_until_ts: float = 0.0
        self._open_positions_by_mode: Dict[AccountMode, int] = {
            AccountMode.PRACTICE: 0,
            AccountMode.REAL: 0,
        }
        self._open_exposure_by_mode: Dict[AccountMode, float] = {
            AccountMode.PRACTICE: 0.0,
            AccountMode.REAL: 0.0,
        }
        if self._store is not None:
            saved_cfg = self._store.load_risk_config()
            if saved_cfg is not None:
                self._config = saved_cfg
            else:
                self._store.save_risk_config(self._config)
            self._seen_idempotency_keys = self._store.load_idempotency_keys()
            saved_states = self._store.load_risk_runtime_states()
            for mode, state in saved_states.items():
                self._daily_pnl_by_mode[mode] = state["daily_pnl"]
                self._peak_equity_by_mode[mode] = state["peak_equity"]
                self._current_equity_by_mode[mode] = state["current_equity"]
                self._consecutive_losses_by_mode[mode] = state["consecutive_losses"]
                self._cooldown_until_ts = max(self._cooldown_until_ts, state["cooldown_until_ts"])
                self._open_positions_by_mode[mode] = state["open_positions"]
                self._open_exposure_by_mode[mode] = state["open_exposure"]

    def _persist_state(self, mode: AccountMode) -> None:
        if self._store is None:
            return
        self._store.save_risk_runtime_state(
            mode=mode,
            daily_pnl=self._daily_pnl_by_mode[mode],
            peak_equity=self._peak_equity_by_mode[mode],
            current_equity=self._current_equity_by_mode[mode],
            consecutive_losses=self._consecutive_losses_by_mode[mode],
            cooldown_until_ts=self._cooldown_until_ts,
            open_positions=self._open_positions_by_mode[mode],
            open_exposure=self._open_exposure_by_mode[mode],
        )

    def get_config(self) -> RiskConfig:
        return self._config

    def update_config(self, new_config: RiskConfig) -> RiskConfig:
        self._config = new_config
        if self._store is not None:
            self._store.save_risk_config(self._config)
        return self._config

    def trigger_emergency_stop(self, active: bool) -> RiskConfig:
        self._config = self._config.model_copy(update={"emergency_stop_active": active})
        if self._store is not None:
            self._store.save_risk_config(self._config)
        return self._config

    def register_open_position(self, mode: AccountMode, stake: float) -> None:
        self._open_positions_by_mode[mode] += 1
        self._open_exposure_by_mode[mode] += stake
        self._persist_state(mode)

    def record_settlement(self, mode: AccountMode, stake: float, pnl: float, is_win: bool) -> None:
        self._open_positions_by_mode[mode] = max(0, self._open_positions_by_mode[mode] - 1)
        self._open_exposure_by_mode[mode] = max(0.0, self._open_exposure_by_mode[mode] - stake)
        self._daily_pnl_by_mode[mode] += pnl
        self._current_equity_by_mode[mode] += pnl
        if self._current_equity_by_mode[mode] > self._peak_equity_by_mode[mode]:
            self._peak_equity_by_mode[mode] = self._current_equity_by_mode[mode]

        if is_win:
            self._consecutive_losses_by_mode[mode] = 0
        else:
            self._consecutive_losses_by_mode[mode] += 1
            if self._consecutive_losses_by_mode[mode] >= self._config.max_consecutive_losses:
                self._cooldown_until_ts = time.time() + (self._config.cooldown_minutes_after_losses * 60)
        self._persist_state(mode)

    def current_metrics(self, mode: AccountMode) -> Dict[str, float]:
        peak = max(1.0, self._peak_equity_by_mode[mode])
        curr = self._current_equity_by_mode[mode]
        drawdown_pct = max(0.0, (peak - curr) / peak * 100.0)
        daily_loss_pct = max(0.0, -self._daily_pnl_by_mode[mode] / peak * 100.0)
        cooldown_rem = max(0, int(self._cooldown_until_ts - time.time()))
        return {
            "daily_loss_pct": round(daily_loss_pct, 2),
            "current_drawdown_pct": round(drawdown_pct, 2),
            "consecutive_losses": float(self._consecutive_losses_by_mode[mode]),
            "open_positions": float(self._open_positions_by_mode[mode]),
            "cooldown_remaining_seconds": float(cooldown_rem),
        }

    def evaluate(
        self,
        req: RiskEvaluationRequest,
        volatility_pct: float,
        is_otc: bool,
        broker_verified_for_real: bool,
        commit_idempotency: bool = True,
    ) -> RiskEvaluationResult:
        metrics = self.current_metrics(req.account_mode)
        reasons: list[str] = []

        if self._config.emergency_stop_active:
            return RiskEvaluationResult(
                decision=RiskDecision.EMERGENCY_STOP,
                reasons=["Emergency Stop ถูกเปิดใช้งาน — หยุดคำสั่งเทรดทั้งหมด"],
                risk_score=1.0,
                daily_loss_pct=metrics["daily_loss_pct"],
                current_drawdown_pct=metrics["current_drawdown_pct"],
                consecutive_losses=int(metrics["consecutive_losses"]),
                open_positions=int(metrics["open_positions"]),
                cooldown_remaining_seconds=int(metrics["cooldown_remaining_seconds"]),
            )

        if req.idempotency_key in self._seen_idempotency_keys:
            reasons.append("พบ Duplicate Order (Idempotency Key ซ้ำ)")
            return self._reject(reasons, 1.0, metrics)

        if req.signal.decision == TradeDecision.NO_TRADE:
            reasons.append("AI Signal คืนค่า NO_TRADE — ไม่อนุญาตเปิดออเดอร์")

        if req.account_mode == AccountMode.REAL:
            if not self._config.allow_real_trading:
                reasons.append("ปิดการใช้งาน REAL Trading ใน Risk Config")
            if not broker_verified_for_real:
                reasons.append("ยังไม่ได้ยืนยัน Broker Session สำหรับบัญชี REAL")

        if is_otc and not self._config.allow_otc_24_7:
            reasons.append("การเทรดสินทรัพย์ OTC 24/7 ถูกปิดไว้ใน Risk Config")

        if not req.data_quality.is_valid or req.data_quality.is_stale or req.data_quality.quality_score < self._config.min_data_quality_threshold:
            reasons.append(
                f"คุณภาพข้อมูลตลาดไม่ผ่านเกณฑ์ ({req.data_quality.quality_score:.2f} < {self._config.min_data_quality_threshold:.2f})"
            )

        if req.signal.probability < self._config.min_probability_threshold:
            reasons.append(
                f"Probability ({req.signal.probability*100:.1f}%) ต่ำกว่าเกณฑ์ขั้นต่ำ ({self._config.min_probability_threshold*100:.1f}%)"
            )

        if volatility_pct > self._config.max_volatility_pct:
            reasons.append(
                f"ความผันผวน ({volatility_pct:.3f}%) สูงเกิน Max Volatility ({self._config.max_volatility_pct:.3f}%)"
            )

        risk_pct = (req.stake_amount / max(1.0, req.account_balance)) * 100.0
        if risk_pct > self._config.max_risk_per_trade_pct:
            reasons.append(
                f"ขนาดไม้ ({risk_pct:.2f}%) เกิน Max Risk/Trade ({self._config.max_risk_per_trade_pct:.2f}%)"
            )

        exposure_pct = ((self._open_exposure_by_mode[req.account_mode] + req.stake_amount) / max(1.0, req.account_balance)) * 100.0
        if exposure_pct > self._config.max_exposure_pct:
            reasons.append(
                f"Exposure รวม ({exposure_pct:.2f}%) เกินเพดาน ({self._config.max_exposure_pct:.2f}%)"
            )

        if self._open_positions_by_mode[req.account_mode] >= self._config.max_open_positions:
            reasons.append("จำนวน Open Positions เต็มเพดานแล้ว")

        cooldown_rem = int(metrics["cooldown_remaining_seconds"])
        if cooldown_rem > 0:
            reasons.append(f"อยู่ในช่วง Cooldown หลังแพ้ติดกัน ({cooldown_rem} วินาที)")
            return RiskEvaluationResult(
                decision=RiskDecision.PAUSED,
                reasons=reasons,
                risk_score=0.85,
                daily_loss_pct=metrics["daily_loss_pct"],
                current_drawdown_pct=metrics["current_drawdown_pct"],
                consecutive_losses=int(metrics["consecutive_losses"]),
                open_positions=int(metrics["open_positions"]),
                cooldown_remaining_seconds=cooldown_rem,
            )

        if metrics["daily_loss_pct"] >= self._config.max_daily_loss_pct:
            reasons.append(f"ขาดทุนรายวันถึงลิมิต ({metrics['daily_loss_pct']:.2f}%)")
            return RiskEvaluationResult(
                decision=RiskDecision.PAUSED,
                reasons=reasons,
                risk_score=0.95,
                daily_loss_pct=metrics["daily_loss_pct"],
                current_drawdown_pct=metrics["current_drawdown_pct"],
                consecutive_losses=int(metrics["consecutive_losses"]),
                open_positions=int(metrics["open_positions"]),
                cooldown_remaining_seconds=0,
            )

        if metrics["current_drawdown_pct"] >= self._config.max_drawdown_pct:
            reasons.append(f"Drawdown ถึงขีดจำกัด ({metrics['current_drawdown_pct']:.2f}%)")
            return RiskEvaluationResult(
                decision=RiskDecision.PAUSED,
                reasons=reasons,
                risk_score=0.95,
                daily_loss_pct=metrics["daily_loss_pct"],
                current_drawdown_pct=metrics["current_drawdown_pct"],
                consecutive_losses=int(metrics["consecutive_losses"]),
                open_positions=int(metrics["open_positions"]),
                cooldown_remaining_seconds=0,
            )

        if reasons:
            return self._reject(reasons, max(0.6, req.signal.risk_score), metrics)

        if commit_idempotency:
            self._seen_idempotency_keys.add(req.idempotency_key)
            if self._store is not None:
                self._store.save_idempotency_key(req.idempotency_key)

        return RiskEvaluationResult(
            decision=RiskDecision.APPROVED,
            reasons=["ผ่านเกณฑ์การบริหารความเสี่ยงทุกข้อ"],
            risk_score=req.signal.risk_score,
            daily_loss_pct=metrics["daily_loss_pct"],
            current_drawdown_pct=metrics["current_drawdown_pct"],
            consecutive_losses=int(metrics["consecutive_losses"]),
            open_positions=int(metrics["open_positions"]),
            cooldown_remaining_seconds=0,
        )

    @staticmethod
    def _reject(reasons: list[str], risk_score: float, metrics: Dict[str, float]) -> RiskEvaluationResult:
        return RiskEvaluationResult(
            decision=RiskDecision.REJECTED,
            reasons=reasons,
            risk_score=risk_score,
            daily_loss_pct=metrics["daily_loss_pct"],
            current_drawdown_pct=metrics["current_drawdown_pct"],
            consecutive_losses=int(metrics["consecutive_losses"]),
            open_positions=int(metrics["open_positions"]),
            cooldown_remaining_seconds=int(metrics["cooldown_remaining_seconds"]),
        )
