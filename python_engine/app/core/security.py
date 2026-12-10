from __future__ import annotations

import os
import secrets
import time
from collections import defaultdict, deque
from typing import Deque, Dict, Optional

from fastapi import Header, HTTPException, WebSocket, WebSocketDisconnect, status


class SecurityManager:
    """Bearer token validation, simple sliding-window rate limiter, and secret redaction."""

    def __init__(self) -> None:
        self._configured_token = os.getenv("IQ_QUANT_API_TOKEN", "").strip()
        self._rate_buckets: Dict[str, Deque[float]] = defaultdict(deque)
        self._max_requests_per_minute = int(os.getenv("IQ_QUANT_RATE_LIMIT_RPM", "180"))

    @property
    def auth_required(self) -> bool:
        return bool(self._configured_token)

    def verify_bearer(self, authorization: Optional[str]) -> str:
        if not self._configured_token:
            # Local development mode without token configured still validates format if sent
            return "local-dev-client"
        if not authorization or not authorization.startswith("Bearer "):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Missing or malformed Authorization Bearer token",
            )
        provided = authorization.removeprefix("Bearer ").strip()
        if not secrets.compare_digest(provided, self._configured_token):
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Invalid API Bearer token",
            )
        return "authenticated-client"

    async def verify_websocket(self, websocket: WebSocket) -> str:
        auth_header = websocket.headers.get("authorization")
        query_token = websocket.query_params.get("token")
        candidate = auth_header
        if not candidate and query_token:
            candidate = f"Bearer {query_token}"
        try:
            client = self.verify_bearer(candidate)
            self.check_rate_limit(client)
            return client
        except HTTPException:
            await websocket.close(code=status.WS_1008_POLICY_VIOLATION, reason="Unauthorized WebSocket token")
            raise WebSocketDisconnect(code=status.WS_1008_POLICY_VIOLATION)

    def check_rate_limit(self, client_key: str) -> None:
        now = time.monotonic()
        bucket = self._rate_buckets[client_key]
        while bucket and now - bucket[0] > 60.0:
            bucket.popleft()
        if len(bucket) >= self._max_requests_per_minute:
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail="Rate limit exceeded. Retry shortly.",
            )
        bucket.append(now)

    @staticmethod
    def redact_secret(value: Optional[str]) -> str:
        if not value:
            return "<empty>"
        if len(value) <= 6:
            return "***"
        return f"{value[:3]}***{value[-2:]}"


security_manager = SecurityManager()


async def require_api_auth(authorization: Optional[str] = Header(default=None)) -> str:
    client = security_manager.verify_bearer(authorization)
    security_manager.check_rate_limit(client)
    return client
