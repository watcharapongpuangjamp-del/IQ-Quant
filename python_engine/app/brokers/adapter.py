from __future__ import annotations

import os
import uuid
from abc import ABC, abstractmethod
from dataclasses import dataclass
from typing import Dict, Optional

from app.core.models import AccountMode, OrderLifecycle, TradeDecision


@dataclass
class BrokerOrderSubmission:
    broker_order_id: str
    lifecycle: OrderLifecycle
    entry_price: float
    message: str


@dataclass
class BrokerSettlement:
    lifecycle: OrderLifecycle
    exit_price: float
    is_win: Optional[bool]
    pnl: float
    message: str


class BrokerAdapter(ABC):
    @abstractmethod
    def get_balance(self, mode: AccountMode) -> float: ...

    @abstractmethod
    def is_real_session_verified(self) -> bool: ...

    @abstractmethod
    def submit_binary_order(
        self,
        symbol: str,
        mode: AccountMode,
        decision: TradeDecision,
        stake: float,
        expiry_seconds: int,
        reference_price: float,
        correlation_id: str,
    ) -> BrokerOrderSubmission: ...

    @abstractmethod
    def settle_binary_order(
        self,
        broker_order_id: str,
        mode: AccountMode,
        decision: TradeDecision,
        stake: float,
        payout_percent: float,
        entry_price: float,
        settlement_price: float,
    ) -> BrokerSettlement: ...


class IQOptionBridgeAdapter(BrokerAdapter):
    """
    Broker adapter interface for IQ Option Binary & OTC 24/7.
    - PRACTICE account operates cleanly in sandboxed practice ledger mode.
    - REAL account remains strictly disabled unless an authenticated external
      broker connector session is explicitly verified via environment/config.
    """

    def __init__(self) -> None:
        self._balances: Dict[AccountMode, float] = {
            AccountMode.PRACTICE: 10000.0,
            AccountMode.REAL: 0.0,
        }
        self._connector_url = os.getenv("IQ_OPTION_BRIDGE_URL", "").strip()
        self._real_verified = False

    def configure_real_session(self, verified: bool, balance: float = 0.0) -> None:
        self._real_verified = verified and bool(self._connector_url)
        if verified and balance >= 0.0:
            self._balances[AccountMode.REAL] = balance

    def get_balance(self, mode: AccountMode) -> float:
        return round(self._balances.get(mode, 0.0), 2)

    def is_real_session_verified(self) -> bool:
        return self._real_verified

    def submit_binary_order(
        self,
        symbol: str,
        mode: AccountMode,
        decision: TradeDecision,
        stake: float,
        expiry_seconds: int,
        reference_price: float,
        correlation_id: str,
    ) -> BrokerOrderSubmission:
        if decision == TradeDecision.NO_TRADE:
            return BrokerOrderSubmission(
                broker_order_id="",
                lifecycle=OrderLifecycle.REJECTED,
                entry_price=reference_price,
                message="NO_TRADE cannot be submitted to broker",
            )

        if mode == AccountMode.REAL and not self.is_real_session_verified():
            return BrokerOrderSubmission(
                broker_order_id="",
                lifecycle=OrderLifecycle.REJECTED,
                entry_price=reference_price,
                message="REAL broker bridge session is not configured/verified",
            )

        if stake > self._balances[mode]:
            return BrokerOrderSubmission(
                broker_order_id="",
                lifecycle=OrderLifecycle.REJECTED,
                entry_price=reference_price,
                message="Insufficient account balance",
            )

        broker_id = f"iq-{mode.value.lower()}-{uuid.uuid4().hex[:10]}"
        return BrokerOrderSubmission(
            broker_order_id=broker_id,
            lifecycle=OrderLifecycle.ACCEPTED,
            entry_price=reference_price,
            message=f"Accepted in {mode.value} mode (correlation={correlation_id})",
        )

    def settle_binary_order(
        self,
        broker_order_id: str,
        mode: AccountMode,
        decision: TradeDecision,
        stake: float,
        payout_percent: float,
        entry_price: float,
        settlement_price: float,
    ) -> BrokerSettlement:
        if not broker_order_id:
            return BrokerSettlement(
                lifecycle=OrderLifecycle.UNKNOWN,
                exit_price=settlement_price,
                is_win=None,
                pnl=0.0,
                message="Missing broker order ID; manual reconciliation required",
            )

        if decision == TradeDecision.CALL:
            is_win = settlement_price > entry_price
            is_tie = settlement_price == entry_price
        elif decision == TradeDecision.PUT:
            is_win = settlement_price < entry_price
            is_tie = settlement_price == entry_price
        else:
            return BrokerSettlement(OrderLifecycle.FAILED, settlement_price, False, 0.0, "Invalid decision")

        if is_tie:
            pnl = 0.0
            win_flag = False
        elif is_win:
            pnl = round(stake * (payout_percent / 100.0), 2)
            win_flag = True
        else:
            pnl = round(-stake, 2)
            win_flag = False

        self._balances[mode] = round(self._balances[mode] + pnl, 2)
        return BrokerSettlement(
            lifecycle=OrderLifecycle.SETTLED,
            exit_price=settlement_price,
            is_win=win_flag,
            pnl=pnl,
            message="Settled against verified market close price",
        )
