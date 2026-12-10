package com.example.domain

enum class AccountMode {
    PRACTICE,
    REAL,
}

enum class TradeDecision {
    CALL,
    PUT,
    NO_TRADE,
}

enum class MarketRegime {
    STRONG_TREND,
    WEAK_TREND,
    SIDEWAYS,
    HIGH_VOLATILITY,
    LOW_VOLATILITY,
    BREAKOUT,
    REVERSAL,
    UNKNOWN,
}

enum class RiskDecision {
    APPROVED,
    REJECTED,
    PAUSED,
    EMERGENCY_STOP,
}

enum class OrderLifecycle {
    CREATED,
    VALIDATED,
    AUTHORIZED,
    SUBMITTED,
    ACCEPTED,
    REJECTED,
    PENDING,
    SETTLED,
    FAILED,
    UNKNOWN,
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class VaultSnapshot(
    val serverUrl: String = "",
    val hasServerToken: Boolean = false,
    val maskedServerToken: String = "",
    val hasTelegramToken: Boolean = false,
    val maskedTelegramToken: String = "",
    val telegramChatId: String = "",
    val telegramAlertsEnabled: Boolean = true,
    val hasGithubPat: Boolean = false,
    val maskedGithubPat: String = "",
    val githubOwner: String = "",
    val githubRepo: String = "",
    val githubBranch: String = "main",
    val brokerAccountLabel: String = "",
)

data class RealModeChecklist(
    val serverConnected: Boolean = false,
    val brokerSessionVerified: Boolean = false,
    val riskConfigValid: Boolean = false,
    val emergencyStopClear: Boolean = false,
    val userExplicitlyConfirmed: Boolean = false,
) {
    val canActivateRealMode: Boolean
        get() = serverConnected && brokerSessionVerified && riskConfigValid && emergencyStopClear && userExplicitlyConfirmed
}
