package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.OrderEntity
import com.example.data.local.TradingDatabase
import com.example.security.IqSessionEncryptedStore
import com.example.security.KeystoreVault
import com.example.ui.IqQuantAppShell
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `app name matches IQ Quant`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("IQ Quant", context.getString(R.string.app_name))
    }

    @Test
    fun `room database persists and separates practice vs real orders`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TradingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val practiceOrder = OrderEntity(
                orderId = "ord-p1",
                correlationId = "corr-1",
                idempotencyKey = "idem-1",
                symbol = "EURUSD-OTC",
                timeframe = "1m",
                accountMode = "PRACTICE",
                decision = "CALL",
                strategy = "EMA Trend Following",
                stakeAmount = 10.0,
                payoutPercent = 89.0,
                entryPrice = 1.0845,
                exitPrice = 1.0850,
                expirySeconds = 60,
                probability = 0.64,
                confidence = 0.82,
                lifecycle = "SETTLED",
                pnl = 8.90,
                isWin = true,
                errorMessage = null,
                pipelineTraceSummary = "DATA:COMPLETED -> SETTLE:COMPLETED",
                createdAt = "2026-12-09T12:00:00Z",
                settledAt = "2026-12-09T12:01:00Z",
            )
            db.orderDao().insertOrder(practiceOrder)
            val practiceOrders = db.orderDao().observeOrdersByMode("PRACTICE").first()
            val realOrders = db.orderDao().observeOrdersByMode("REAL").first()
            assertEquals(1, practiceOrders.size)
            assertEquals(0, realOrders.size)
            assertEquals("EURUSD-OTC", practiceOrders.first().symbol)
        } finally {
            db.close()
        }
    }

    @Test
    fun `keystore vault encrypts and masks secret tokens`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = KeystoreVault(context)
        val rawToken = "ghp_superSecretTokenValue123"
        val encrypted = vault.encrypt(rawToken)
        assertNotEquals(rawToken, encrypted)
        assertEquals(rawToken, vault.decryptOrEmpty(encrypted))
        assertEquals("ghp••••123", KeystoreVault.maskSecret(rawToken))
    }

    @Test
    fun `iqSessionEncryptedStore saves email session and biometric toggle without password keys`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = IqSessionEncryptedStore(context)
        store.clearSession()
        store.setBiometricUnlockEnabled(false)

        store.saveSession("trader@iqoption.com", "sess_live_token_abc123")
        store.setBiometricUnlockEnabled(true)

        val saved = store.getSavedSession()
        assertEquals("trader@iqoption.com", saved?.email)
        assertEquals("tr***@iqoption.com", saved?.maskedEmail)
        assertTrue(store.hasSavedSession())
        assertTrue(store.isBiometricUnlockEnabled())

        val rawFallback = context.getSharedPreferences("iq_option_encrypted_session_fallback", Context.MODE_PRIVATE).all
        assertTrue(rawFallback.keys.none { it.contains("password", ignoreCase = true) })

        store.clearSession()
        assertNull(store.getSavedSession())
        assertFalse(store.hasSavedSession())
        assertTrue(store.isBiometricUnlockEnabled())
    }

    @Test
    fun `terminal shell renders fail closed disconnected state and navigates tabs`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                IqQuantAppShell()
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("header_account_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("top_broker_shortcut").assertIsDisplayed()
        composeTestRule.onNodeWithTag("open_connection_setup_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ws_status_strip").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_risk_control").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("emergency_stop_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_real_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_assets_backtest").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("refresh_allocations_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("filter_otc_only").assertIsDisplayed()
        composeTestRule.onNodeWithTag("filter_all_assets").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scan_all_tf_button").assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("run_backtest_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("top_broker_shortcut").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("biometric_unlock_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("broker_sign_in_button").performScrollTo().assertIsDisplayed()
        assertTrue(true)
    }
}
