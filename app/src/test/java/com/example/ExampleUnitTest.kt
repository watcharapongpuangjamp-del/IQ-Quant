package com.example

import com.example.data.remote.AssetRecommendationDto
import com.example.data.remote.BacktestResultDto
import com.example.data.remote.BrokerSessionResponseDto
import com.example.data.remote.FastApiClientFactory
import com.example.data.remote.OrderRecordDto
import com.example.data.remote.OtcScanReportDto
import com.example.data.remote.SignalDto
import com.example.data.remote.WsMarketPayloadDto
import com.example.data.remote.WsSystemPayloadDto
import com.example.data.remote.WsTradingPayloadDto
import com.example.domain.RealModeChecklist
import com.example.security.IqSessionEncryptedStore
import com.example.security.KeystoreVault
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    @Test
    fun `real mode checklist blocks activation until all 5 gates pass`() {
        val incomplete = RealModeChecklist(
            serverConnected = true,
            brokerSessionVerified = false,
            riskConfigValid = true,
            emergencyStopClear = true,
            userExplicitlyConfirmed = true,
        )
        assertFalse(incomplete.canActivateRealMode)

        val complete = incomplete.copy(brokerSessionVerified = true)
        assertTrue(complete.canActivateRealMode)
    }

    @Test
    fun `normalizeHttpBaseUrl appends trailing slash and rejects invalid scheme`() {
        assertEquals("https://quant.example.com/", FastApiClientFactory.normalizeHttpBaseUrl("https://quant.example.com"))
        assertEquals("http://10.0.2.2:8000/", FastApiClientFactory.normalizeHttpBaseUrl("http://10.0.2.2:8000/"))
        var threw = false
        try {
            FastApiClientFactory.normalizeHttpBaseUrl("ftp://bad.host")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `keystore maskSecret redacts short and long credentials`() {
        assertEquals("", KeystoreVault.maskSecret(""))
        assertEquals("••••••", KeystoreVault.maskSecret("123456"))
        assertEquals("ghp••••xyz", KeystoreVault.maskSecret("ghp_secretTokenValue_xyz"))
    }

    @Test
    fun `moshi adapters parse python FastAPI JSON contracts accurately`() {
        val signalJson = """
            {
              "signal_id": "sig-abc123",
              "symbol": "EURUSD-OTC",
              "timeframe": "1m",
              "decision": "CALL",
              "strategy": "Market Regime Adaptive",
              "probability": 0.635,
              "confidence": 0.84,
              "market_regime": "STRONG_TREND",
              "supporting_evidence": ["EMA 9 > EMA 21 > EMA 50"],
              "contradicting_evidence": [],
              "risk_score": 0.22,
              "expiry_seconds": 60,
              "created_at": "2026-12-09T12:00:00Z",
              "model_version": "quant-lr-v1.0.0"
            }
        """.trimIndent()
        val signal = moshi.adapter(SignalDto::class.java).fromJson(signalJson)
        assertNotNull(signal)
        assertEquals("CALL", signal!!.decision)
        assertEquals("EURUSD-OTC", signal.symbol)
        assertEquals(0.635, signal.probability, 0.0001)

        val assetJson = """
            {
              "symbol": "BTCUSD-OTC",
              "display_name": "BTC/USD (OTC)",
              "market_type": "OTC_24_7",
              "is_otc": true,
              "is_open_24_7": true,
              "payout_percent": 85.0,
              "allocation_weight": 32.5,
              "suitability_score": 78.4,
              "recommended_strategy": "EMA Trend Following",
              "recommended_timeframe": "1m",
              "market_regime": "STRONG_TREND",
              "current_price": 94250.0,
              "signal_preview": "CALL",
              "probability": 0.61,
              "reason": "High trend alignment"
            }
        """.trimIndent()
        val asset = moshi.adapter(AssetRecommendationDto::class.java).fromJson(assetJson)
        assertNotNull(asset)
        assertTrue(asset!!.isOtc)
        assertTrue(asset.isOpen247)

        val orderJson = """
            {
              "order_id": "ord-1",
              "correlation_id": "corr-1",
              "idempotency_key": "idem-1",
              "symbol": "EURUSD-OTC",
              "timeframe": "1m",
              "account_mode": "PRACTICE",
              "decision": "CALL",
              "strategy": "Market Regime Adaptive",
              "stake_amount": 10.0,
              "payout_percent": 89.0,
              "entry_price": 1.0845,
              "exit_price": 1.0850,
              "expiry_seconds": 60,
              "probability": 0.63,
              "confidence": 0.80,
              "lifecycle": "SETTLED",
              "pnl": 8.9,
              "is_win": true,
              "pipeline_trace": [{"stage": "RISK_GATE", "status": "COMPLETED", "timestamp": "2026-12-09T12:00:00Z", "detail": "APPROVED"}],
              "created_at": "2026-12-09T12:00:00Z",
              "settled_at": "2026-12-09T12:01:00Z"
            }
        """.trimIndent()
        val order = moshi.adapter(OrderRecordDto::class.java).fromJson(orderJson)
        assertNotNull(order)
        assertEquals("SETTLED", order!!.lifecycle)
        assertEquals(1, order.pipelineTrace.size)

        val btJson = """
            {
              "run_id": "bt-1",
              "symbol": "EURUSD-OTC",
              "timeframe": "1m",
              "strategy_id": "regime_adaptive",
              "total_trades": 25,
              "winning_trades": 16,
              "losing_trades": 9,
              "win_rate": 0.64,
              "net_pnl": 52.4,
              "gross_profit": 142.4,
              "gross_loss": 90.0,
              "profit_factor": 1.58,
              "max_drawdown": 20.0,
              "expected_value": 0.21,
              "walk_forward_oos_win_rate": 0.60,
              "equity_curve": [0.0, 8.9, 17.8],
              "trades": [],
              "created_at": "2026-12-09T12:00:00Z"
            }
        """.trimIndent()
        val bt = moshi.adapter(BacktestResultDto::class.java).fromJson(btJson)
        assertNotNull(bt)
        assertEquals(0.64, bt!!.winRate, 0.0001)
    }

    @Test
    fun `iqSessionEncryptedStore maskEmail redacts emails consistently`() {
        assertEquals("", IqSessionEncryptedStore.maskEmail(""))
        assertEquals("***", IqSessionEncryptedStore.maskEmail("invalid"))
        assertEquals("a***@b.com", IqSessionEncryptedStore.maskEmail("a@b.com"))
        assertEquals("tr***@iqoption.com", IqSessionEncryptedStore.maskEmail("  trader@iqoption.com  "))
    }

    @Test
    fun `moshi adapter parses BrokerSessionResponseDto for 2FA verified and unconfigured states`() {
        val adapter = moshi.adapter(BrokerSessionResponseDto::class.java)

        val twoFa = adapter.fromJson(
            """
            {
              "status": "AWAITING_2FA",
              "email_masked": "tr***@iqoption.com",
              "challenge_id": "chl-991",
              "practice_balance": 0.0,
              "real_balance": 0.0,
              "real_verified": false,
              "message": "Enter 2FA code"
            }
            """.trimIndent(),
        )
        assertNotNull(twoFa)
        assertEquals("AWAITING_2FA", twoFa!!.status)
        assertEquals("chl-991", twoFa.challengeId)
        assertFalse(twoFa.realVerified)

        val verified = adapter.fromJson(
            """
            {
              "status": "VERIFIED",
              "email_masked": "tr***@iqoption.com",
              "session_token": "tok_secret_123456",
              "practice_balance": 10000.0,
              "real_balance": 250.5,
              "real_verified": true,
              "message": "Authenticated"
            }
            """.trimIndent(),
        )
        assertNotNull(verified)
        assertEquals("VERIFIED", verified!!.status)
        assertEquals("tok_secret_123456", verified.sessionToken)
        assertEquals(10000.0, verified.practiceBalance, 0.001)
        assertEquals(250.5, verified.realBalance, 0.001)
        assertTrue(verified.realVerified)

        val unconfigured = adapter.fromJson(
            """
            {
              "status": "BRIDGE_UNCONFIGURED",
              "message": "IQ_OPTION_BRIDGE_URL is not configured"
            }
            """.trimIndent(),
        )
        assertNotNull(unconfigured)
        assertEquals("BRIDGE_UNCONFIGURED", unconfigured!!.status)
        assertNull(unconfigured.sessionToken)
        assertFalse(unconfigured.realVerified)
    }

    @Test
    fun `moshi adapter parses OtcScanReportDto with volatility and session metrics`() {
        val json = """
            {
              "session_window": "12:00-18:00 ICT (London Overlap OTC)",
              "scanned_timeframes": ["1m", "2m", "5m", "15m"],
              "otc_only": true,
              "best_overall_symbol": "EURUSD-OTC",
              "best_overall_timeframe": "5m",
              "generated_at_utc": "2026-12-10T07:00:00Z",
              "recommendations": [
                {
                  "symbol": "EURUSD-OTC",
                  "display_name": "EUR/USD (OTC)",
                  "market_type": "OTC_24_7",
                  "is_otc": true,
                  "is_open_24_7": true,
                  "payout_percent": 89.0,
                  "allocation_weight": 38.5,
                  "suitability_score": 82.4,
                  "recommended_strategy": "EMA Trend Following",
                  "recommended_timeframe": "5m",
                  "market_regime": "STRONG_TREND",
                  "current_price": 1.0845,
                  "signal_preview": "CALL",
                  "probability": 0.64,
                  "reason": "Vol OPTIMAL | Hist WR 62.5%",
                  "atr_pct": 0.085,
                  "bb_width_pct": 0.24,
                  "wick_to_body_ratio": 1.15,
                  "volatility_zone": "OPTIMAL",
                  "volatility_score": 86.2,
                  "historical_win_rate": 0.625,
                  "historical_profit_factor": 1.68,
                  "historical_expectancy": 0.21,
                  "historical_sample_count": 24,
                  "session_window": "12:00-18:00 ICT (London Overlap OTC)",
                  "session_win_rate": 0.667
                }
              ]
            }
        """.trimIndent()
        val report = moshi.adapter(OtcScanReportDto::class.java).fromJson(json)
        assertNotNull(report)
        assertEquals("EURUSD-OTC", report!!.bestOverallSymbol)
        assertEquals("5m", report.bestOverallTimeframe)
        assertEquals(4, report.scannedTimeframes.size)
        val first = report.recommendations.first()
        assertEquals("OPTIMAL", first.volatilityZone)
        assertEquals(0.085, first.atrPct, 0.0001)
        assertEquals(0.625, first.historicalWinRate, 0.0001)
        assertEquals(0.667, first.sessionWinRate, 0.0001)
        assertEquals(24, first.historicalSampleCount)
    }

    @Test
    fun `moshi adapters parse WebSocket market trading and system payloads`() {
        val marketJson = """
            {
              "symbol": "EURUSD-OTC",
              "timeframe": "1m",
              "candle": {
                "timestamp": 1733800000,
                "open": 1.0840,
                "high": 1.0850,
                "low": 1.0835,
                "close": 1.0848,
                "volume": 0.0,
                "is_closed": false
              }
            }
        """.trimIndent()
        val market = moshi.adapter(WsMarketPayloadDto::class.java).fromJson(marketJson)
        assertNotNull(market)
        assertEquals("EURUSD-OTC", market!!.symbol)
        assertEquals(1.0848, market.candle!!.close, 0.00001)

        val tradingJson = """
            {
              "orders": [
                {
                  "order_id": "ord-real-9",
                  "correlation_id": "corr-9",
                  "idempotency_key": "idem-9",
                  "broker_order_id": "brk-live-998",
                  "symbol": "GBPUSD-OTC",
                  "timeframe": "1m",
                  "account_mode": "REAL",
                  "decision": "PUT",
                  "strategy": "RSI Reversal",
                  "stake_amount": 15.0,
                  "payout_percent": 87.0,
                  "entry_price": 1.2740,
                  "expiry_seconds": 60,
                  "probability": 0.61,
                  "confidence": 0.78,
                  "lifecycle": "PENDING",
                  "pnl": 0.0,
                  "pipeline_trace": [],
                  "created_at": "2026-12-10T08:00:00Z"
                }
              ]
            }
        """.trimIndent()
        val trading = moshi.adapter(WsTradingPayloadDto::class.java).fromJson(tradingJson)
        assertNotNull(trading)
        assertEquals(1, trading!!.orders.size)
        assertEquals("brk-live-998", trading.orders.first().brokerOrderId)
        assertEquals("PENDING", trading.orders.first().lifecycle)

        val systemJson = """
            {
              "status": "ok",
              "emergency_stop": false,
              "practice_balance": 9950.0,
              "real_balance": 420.5,
              "real_verified": true,
              "broker_status": "VERIFIED",
              "utc": "2026-12-10T08:00:01Z"
            }
        """.trimIndent()
        val sys = moshi.adapter(WsSystemPayloadDto::class.java).fromJson(systemJson)
        assertNotNull(sys)
        assertTrue(sys!!.realVerified)
        assertEquals("VERIFIED", sys.brokerStatus)
        assertEquals(420.5, sys.realBalance, 0.001)
    }
}
