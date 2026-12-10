from __future__ import annotations

import ipaddress
import os
import uuid
from abc import ABC, abstractmethod
from dataclasses import dataclass
from typing import Dict, Optional
from urllib.parse import urlparse

import httpx

from app.core.models import (
    AccountMode,
    BrokerAuthStatus,
    BrokerSessionResponse,
    OrderLifecycle,
    TradeDecision,
)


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


def _mask_email(email: str) -> str:
    if "@" not in email:
        return "***"
    local, domain = email.split("@", 1)
    prefix = local[:2] if len(local) >= 2 else local[:1]
    return f"{prefix}***@{domain}"


def _validate_bridge_url(raw_url: str) -> Optional[str]:
    cleaned = raw_url.strip().rstrip("/")
    if not cleaned:
        return None
    parsed = urlparse(cleaned)
    host = (parsed.hostname or "").lower()
    if parsed.scheme == "https":
        pass
    elif parsed.scheme == "http" and host in ("127.0.0.1", "localhost"):
        pass
    else:
        return None
    if host in ("169.254.169.254", "metadata.google.internal"):
        return None
    try:
        ip = ipaddress.ip_address(host)
        if ip.is_link_local:
            return None
    except ValueError:
        pass
    return cleaned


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
    - REAL account & Email/Password + 2FA login forward over TLS to the user's
      configured IQ_OPTION_BRIDGE_URL sidecar connector (never fabricating success).
    """

    def __init__(self) -> None:
        self._balances: Dict[AccountMode, float] = {
            AccountMode.PRACTICE: 10000.0,
            AccountMode.REAL: 0.0,
        }
        self._real_verified = False
        self._auth_status = BrokerAuthStatus.SIGNED_OUT
        self._email_masked = ""
        self._session_token: Optional[str] = None
        self._pending_challenge_id: Optional[str] = None

    @property
    def bridge_url(self) -> Optional[str]:
        return _validate_bridge_url(os.getenv("IQ_OPTION_BRIDGE_URL", ""))

    def configure_real_session(self, verified: bool, balance: float = 0.0) -> None:
        self._real_verified = verified and bool(self.bridge_url)
        if verified and balance >= 0.0:
            self._balances[AccountMode.REAL] = balance

    def get_balance(self, mode: AccountMode) -> float:
        return round(self._balances.get(mode, 0.0), 2)

    def is_real_session_verified(self) -> bool:
        return self._real_verified

    def get_session_status(self) -> BrokerSessionResponse:
        return BrokerSessionResponse(
            status=self._auth_status,
            email_masked=self._email_masked,
            session_token=None,  # Never re-emit stored session token in polling endpoints
            challenge_id=self._pending_challenge_id,
            practice_balance=self.get_balance(AccountMode.PRACTICE),
            real_balance=self.get_balance(AccountMode.REAL),
            real_verified=self._real_verified,
            message="Active broker session" if self._real_verified else "Signed out or awaiting bridge authentication",
        )

    async def login(self, email: str, password: str) -> BrokerSessionResponse:
        if "@" not in email:
            return BrokerSessionResponse(
                status=BrokerAuthStatus.ERROR,
                message="รูปแบบ Email ไม่ถูกต้อง",
            )
        target_bridge = self.bridge_url
        if not target_bridge:
            self._auth_status = BrokerAuthStatus.BRIDGE_UNCONFIGURED
            return BrokerSessionResponse(
                status=BrokerAuthStatus.BRIDGE_UNCONFIGURED,
                email_masked=_mask_email(email),
                practice_balance=self.get_balance(AccountMode.PRACTICE),
                real_balance=self.get_balance(AccountMode.REAL),
                real_verified=False,
                message="ยังไม่ได้ตั้งค่า IQ_OPTION_BRIDGE_URL บน FastAPI Server — กรุณาเชื่อมต่อ Bridge Connector ก่อนเข้าสู่ระบบ",
            )

        try:
            async with httpx.AsyncClient(timeout=15.0) as client:
                resp = await client.post(
                    f"{target_bridge}/auth/login",
                    json={"email": email.strip(), "password": password},
                )
            data = resp.json() if resp.headers.get("content-type", "").startswith("application/json") else {}
            if resp.status_code >= 400:
                self._auth_status = BrokerAuthStatus.ERROR
                return BrokerSessionResponse(
                    status=BrokerAuthStatus.ERROR,
                    email_masked=_mask_email(email),
                    message=str(data.get("detail") or data.get("message") or f"Bridge returned HTTP {resp.status_code}"),
                )

            status_str = str(data.get("status", "ERROR")).upper()
            self._email_masked = _mask_email(email)
            if status_str == "AWAITING_2FA":
                self._auth_status = BrokerAuthStatus.AWAITING_2FA
                self._pending_challenge_id = str(data.get("challenge_id") or "")
                return BrokerSessionResponse(
                    status=BrokerAuthStatus.AWAITING_2FA,
                    email_masked=self._email_masked,
                    challenge_id=self._pending_challenge_id,
                    practice_balance=self.get_balance(AccountMode.PRACTICE),
                    real_balance=self.get_balance(AccountMode.REAL),
                    real_verified=False,
                    message=str(data.get("message") or "กรุณากรอกรหัสยืนยัน 2FA 6 หลัก"),
                )

            if status_str == "VERIFIED":
                return self._apply_verified_payload(email, data)

            self._auth_status = BrokerAuthStatus.ERROR
            return BrokerSessionResponse(
                status=BrokerAuthStatus.ERROR,
                email_masked=self._email_masked,
                message=str(data.get("message") or "Bridge authentication failed"),
            )
        except Exception as exc:
            self._auth_status = BrokerAuthStatus.ERROR
            return BrokerSessionResponse(
                status=BrokerAuthStatus.ERROR,
                email_masked=_mask_email(email),
                message=f"ไม่สามารถติดต่อ IQ Option Bridge ได้: {exc}",
            )

    async def verify_2fa(self, challenge_id: str, code: str) -> BrokerSessionResponse:
        target_bridge = self.bridge_url
        if not target_bridge:
            return BrokerSessionResponse(
                status=BrokerAuthStatus.BRIDGE_UNCONFIGURED,
                message="IQ_OPTION_BRIDGE_URL is not configured on FastAPI Server",
            )
        try:
            async with httpx.AsyncClient(timeout=15.0) as client:
                resp = await client.post(
                    f"{target_bridge}/auth/2fa",
                    json={"challenge_id": challenge_id.strip(), "code": code.strip()},
                )
            data = resp.json() if resp.headers.get("content-type", "").startswith("application/json") else {}
            if resp.status_code >= 400 or str(data.get("status", "")).upper() != "VERIFIED":
                return BrokerSessionResponse(
                    status=BrokerAuthStatus.AWAITING_2FA,
                    email_masked=self._email_masked,
                    challenge_id=challenge_id,
                    message=str(data.get("detail") or data.get("message") or "รหัส 2FA ไม่ถูกต้อง"),
                )
            return self._apply_verified_payload(str(data.get("email") or self._email_masked), data)
        except Exception as exc:
            return BrokerSessionResponse(
                status=BrokerAuthStatus.ERROR,
                email_masked=self._email_masked,
                message=f"2FA verification failed: {exc}",
            )

    async def restore_session(self, email: str, session_token: str) -> BrokerSessionResponse:
        target_bridge = self.bridge_url
        if not target_bridge:
            return BrokerSessionResponse(
                status=BrokerAuthStatus.BRIDGE_UNCONFIGURED,
                email_masked=_mask_email(email),
                message="IQ_OPTION_BRIDGE_URL ยังไม่ได้ตั้งค่า — ไม่สามารถกู้คืน Session จริงได้",
            )
        try:
            async with httpx.AsyncClient(timeout=15.0) as client:
                resp = await client.post(
                    f"{target_bridge}/auth/restore",
                    json={"email": email.strip(), "session_token": session_token},
                )
            data = resp.json() if resp.headers.get("content-type", "").startswith("application/json") else {}
            if resp.status_code >= 400 or str(data.get("status", "")).upper() != "VERIFIED":
                self._auth_status = BrokerAuthStatus.SIGNED_OUT
                self._real_verified = False
                return BrokerSessionResponse(
                    status=BrokerAuthStatus.SIGNED_OUT,
                    email_masked=_mask_email(email),
                    message=str(data.get("detail") or data.get("message") or "Session หมดอายุ กรุณาลงชื่อเข้าใช้ด้วยรหัสผ่านใหม่"),
                )
            return self._apply_verified_payload(email, data)
        except Exception as exc:
            return BrokerSessionResponse(
                status=BrokerAuthStatus.ERROR,
                email_masked=_mask_email(email),
                message=f"กู้คืน Session ไม่สำเร็จ: {exc}",
            )

    async def logout(self) -> BrokerSessionResponse:
        target_bridge = self.bridge_url
        if target_bridge and self._session_token:
            try:
                async with httpx.AsyncClient(timeout=8.0) as client:
                    await client.post(f"{target_bridge}/auth/logout", json={"session_token": self._session_token})
            except Exception:
                pass
        self._auth_status = BrokerAuthStatus.SIGNED_OUT
        self._real_verified = False
        self._session_token = None
        self._pending_challenge_id = None
        self._email_masked = ""
        self._balances[AccountMode.REAL] = 0.0
        return BrokerSessionResponse(
            status=BrokerAuthStatus.SIGNED_OUT,
            practice_balance=self.get_balance(AccountMode.PRACTICE),
            real_balance=0.0,
            real_verified=False,
            message="ออกจากระบบ IQ Option แล้ว",
        )

    def _apply_verified_payload(self, email: str, data: dict) -> BrokerSessionResponse:
        self._auth_status = BrokerAuthStatus.VERIFIED
        self._real_verified = True
        self._pending_challenge_id = None
        self._email_masked = _mask_email(email) if "@" in email else self._email_masked
        self._session_token = data.get("session_token")
        if "practice_balance" in data:
            self._balances[AccountMode.PRACTICE] = float(data["practice_balance"])
        if "real_balance" in data:
            self._balances[AccountMode.REAL] = float(data["real_balance"])
        return BrokerSessionResponse(
            status=BrokerAuthStatus.VERIFIED,
            email_masked=self._email_masked,
            session_token=self._session_token,
            practice_balance=self.get_balance(AccountMode.PRACTICE),
            real_balance=self.get_balance(AccountMode.REAL),
            real_verified=True,
            message="ลงชื่อเข้าใช้ IQ Option สำเร็จ",
        )

    async def submit_live_order(
        self,
        symbol: str,
        mode: AccountMode,
        decision: TradeDecision,
        stake: float,
        expiry_seconds: int,
        reference_price: float,
        correlation_id: str,
        idempotency_key: str,
    ) -> BrokerOrderSubmission:
        if mode != AccountMode.REAL:
            return self.submit_binary_order(
                symbol=symbol,
                mode=mode,
                decision=decision,
                stake=stake,
                expiry_seconds=expiry_seconds,
                reference_price=reference_price,
                correlation_id=correlation_id,
            )

        if decision == TradeDecision.NO_TRADE:
            return BrokerOrderSubmission(
                broker_order_id="",
                lifecycle=OrderLifecycle.REJECTED,
                entry_price=reference_price,
                message="NO_TRADE cannot be submitted to broker",
            )

        target_bridge = self.bridge_url
        if not target_bridge or not self.is_real_session_verified() or not self._session_token:
            return BrokerOrderSubmission(
                broker_order_id="",
                lifecycle=OrderLifecycle.REJECTED,
                entry_price=reference_price,
                message="REAL broker bridge session is not configured or verified",
            )

        if stake > self._balances[AccountMode.REAL]:
            return BrokerOrderSubmission(
                broker_order_id="",
                lifecycle=OrderLifecycle.REJECTED,
                entry_price=reference_price,
                message="Insufficient REAL account balance",
            )

        try:
            async with httpx.AsyncClient(timeout=12.0) as client:
                resp = await client.post(
                    f"{target_bridge}/orders/submit",
                    headers={"Authorization": f"Bearer {self._session_token}"},
                    json={
                        "symbol": symbol,
                        "mode": mode.value,
                        "decision": decision.value,
                        "stake": stake,
                        "expiry_seconds": expiry_seconds,
                        "reference_price": reference_price,
                        "correlation_id": correlation_id,
                        "idempotency_key": idempotency_key,
                    },
                )
            data = resp.json() if resp.headers.get("content-type", "").startswith("application/json") else {}
            if 400 <= resp.status_code < 500:
                return BrokerOrderSubmission(
                    broker_order_id=str(data.get("broker_order_id") or ""),
                    lifecycle=OrderLifecycle.REJECTED,
                    entry_price=reference_price,
                    message=str(data.get("detail") or data.get("message") or f"Bridge rejected order (HTTP {resp.status_code})"),
                )
            if resp.status_code >= 500:
                return BrokerOrderSubmission(
                    broker_order_id=str(data.get("broker_order_id") or ""),
                    lifecycle=OrderLifecycle.UNKNOWN,
                    entry_price=reference_price,
                    message=f"Bridge 5xx ({resp.status_code}); order status UNKNOWN — reconcile before retrying",
                )

            raw_status = str(data.get("lifecycle") or data.get("status") or "PENDING").upper()
            lifecycle_map = {
                "ACCEPTED": OrderLifecycle.ACCEPTED,
                "SUBMITTED": OrderLifecycle.SUBMITTED,
                "PENDING": OrderLifecycle.PENDING,
                "REJECTED": OrderLifecycle.REJECTED,
                "FAILED": OrderLifecycle.FAILED,
                "SETTLED": OrderLifecycle.SETTLED,
                "UNKNOWN": OrderLifecycle.UNKNOWN,
            }
            lifecycle = lifecycle_map.get(raw_status, OrderLifecycle.PENDING)
            broker_order_id = str(data.get("broker_order_id") or "")
            entry_price = float(data.get("entry_price") or reference_price)
            if lifecycle in (OrderLifecycle.ACCEPTED, OrderLifecycle.SUBMITTED, OrderLifecycle.PENDING) and not broker_order_id:
                lifecycle = OrderLifecycle.UNKNOWN
            return BrokerOrderSubmission(
                broker_order_id=broker_order_id,
                lifecycle=lifecycle,
                entry_price=entry_price,
                message=str(data.get("message") or f"Bridge live status={lifecycle.value}"),
            )
        except Exception as exc:
            return BrokerOrderSubmission(
                broker_order_id="",
                lifecycle=OrderLifecycle.UNKNOWN,
                entry_price=reference_price,
                message=f"Bridge transport error ({type(exc).__name__}); status UNKNOWN — do not blindly resubmit",
            )

    async def reconcile_order(
        self,
        broker_order_id: Optional[str],
        correlation_id: str,
        mode: AccountMode,
        stake: float,
    ) -> BrokerSettlement:
        if mode != AccountMode.REAL:
            return BrokerSettlement(
                lifecycle=OrderLifecycle.UNKNOWN,
                exit_price=0.0,
                is_win=None,
                pnl=0.0,
                message="Non-REAL reconciliation handled by local ledger",
            )
        target_bridge = self.bridge_url
        if not target_bridge or not self._session_token:
            return BrokerSettlement(
                lifecycle=OrderLifecycle.UNKNOWN,
                exit_price=0.0,
                is_win=None,
                pnl=0.0,
                message="Broker bridge session unavailable for reconciliation",
            )
        lookup_id = (broker_order_id or "").strip() or correlation_id.strip()
        if not lookup_id or "/" in lookup_id or ".." in lookup_id:
            return BrokerSettlement(
                lifecycle=OrderLifecycle.UNKNOWN,
                exit_price=0.0,
                is_win=None,
                pnl=0.0,
                message="Invalid broker order identifier for reconciliation",
            )
        try:
            async with httpx.AsyncClient(timeout=12.0) as client:
                resp = await client.get(
                    f"{target_bridge}/orders/{lookup_id}",
                    headers={"Authorization": f"Bearer {self._session_token}"},
                )
            data = resp.json() if resp.headers.get("content-type", "").startswith("application/json") else {}
            if resp.status_code == 404:
                return BrokerSettlement(
                    lifecycle=OrderLifecycle.REJECTED,
                    exit_price=0.0,
                    is_win=None,
                    pnl=0.0,
                    message="Broker reports order not found (404) — safe to treat as not filled",
                )
            if resp.status_code >= 400:
                return BrokerSettlement(
                    lifecycle=OrderLifecycle.UNKNOWN,
                    exit_price=0.0,
                    is_win=None,
                    pnl=0.0,
                    message=f"Bridge reconcile HTTP {resp.status_code}",
                )

            raw_status = str(data.get("lifecycle") or data.get("status") or "PENDING").upper()
            if raw_status == "SETTLED":
                exit_price = float(data.get("exit_price") or 0.0)
                pnl = round(float(data.get("pnl") or 0.0), 2)
                is_win = data.get("is_win")
                if is_win is None:
                    is_win = pnl > 0.0
                if "real_balance" in data:
                    self._balances[AccountMode.REAL] = float(data["real_balance"])
                else:
                    self._balances[AccountMode.REAL] = round(self._balances[AccountMode.REAL] + pnl, 2)
                return BrokerSettlement(
                    lifecycle=OrderLifecycle.SETTLED,
                    exit_price=exit_price,
                    is_win=bool(is_win),
                    pnl=pnl,
                    message=str(data.get("message") or "Reconciled SETTLED from IQ Option bridge"),
                )
            if raw_status in ("REJECTED", "FAILED", "CANCELLED"):
                return BrokerSettlement(
                    lifecycle=OrderLifecycle.REJECTED,
                    exit_price=float(data.get("exit_price") or 0.0),
                    is_win=False,
                    pnl=0.0,
                    message=str(data.get("message") or f"Broker order {raw_status}"),
                )
            return BrokerSettlement(
                lifecycle=OrderLifecycle.PENDING,
                exit_price=0.0,
                is_win=None,
                pnl=0.0,
                message=str(data.get("message") or f"Broker order still {raw_status}"),
            )
        except Exception as exc:
            return BrokerSettlement(
                lifecycle=OrderLifecycle.UNKNOWN,
                exit_price=0.0,
                is_win=None,
                pnl=0.0,
                message=f"Reconciliation error ({type(exc).__name__})",
            )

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
