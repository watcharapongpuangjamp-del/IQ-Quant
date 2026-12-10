package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.domain.AccountMode
import com.example.domain.ConnectionState
import com.example.ui.screens.AssetsBacktestScreen
import com.example.ui.screens.JournalGithubScreen
import com.example.ui.screens.RiskControlScreen
import com.example.ui.screens.StrategyAiScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.AiCyan
import com.example.ui.theme.AiCyanDim
import com.example.ui.theme.AmberPractice
import com.example.ui.theme.AmberPracticeDim
import com.example.ui.theme.CallEmerald
import com.example.ui.theme.CallEmeraldDim
import com.example.ui.theme.ElevatedCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PutCrimson
import com.example.ui.theme.PutCrimsonDim
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TerminalSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingViewModel

object Routes {
    const val TERMINAL = "terminal"
    const val ASSETS_BACKTEST = "assets_backtest"
    const val STRATEGY_AI = "strategy_ai"
    const val RISK_CONTROL = "risk_control"
    const val JOURNAL_GITHUB = "journal_github"
}

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String,
)

private val NAV_TABS = listOf(
    NavTab(Routes.TERMINAL, "Terminal", Icons.Filled.CandlestickChart, "nav_terminal"),
    NavTab(Routes.ASSETS_BACKTEST, "Backtest", Icons.Filled.Analytics, "nav_assets_backtest"),
    NavTab(Routes.STRATEGY_AI, "Strategy", Icons.Filled.Psychology, "nav_strategy_ai"),
    NavTab(Routes.RISK_CONTROL, "Risk", Icons.Filled.Shield, "nav_risk_control"),
    NavTab(Routes.JOURNAL_GITHUB, "Hub", Icons.Filled.FolderCopy, "nav_journal_github"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IqQuantAppShell(viewModel: TradingViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val vault by viewModel.vaultSnapshot.collectAsStateWithLifecycle()
    val localOrders by viewModel.localOrders.collectAsStateWithLifecycle()
    val localBacktests by viewModel.localBacktests.collectAsStateWithLifecycle()
    val auditEvents by viewModel.auditEvents.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: Routes.TERMINAL
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.actionMessage) {
        state.actionMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(ObsidianCanvas)) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            containerColor = ObsidianCanvas,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = TerminalSurface),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(
                                        when (state.connectionState) {
                                            ConnectionState.CONNECTED -> CallEmerald
                                            ConnectionState.CONNECTING -> AmberPractice
                                            else -> PutCrimson
                                        },
                                        CircleShape,
                                    ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("IQ Quant", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                val balance = if (state.accountMode == AccountMode.PRACTICE) {
                                    state.marketStatus?.practiceBalance
                                } else {
                                    state.marketStatus?.realBalance
                                }
                                Text(
                                    text = balance?.let { "Bal: $${"%.2f".format(it)}" } ?: "FastAPI: ${state.connectionState.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = TextSecondary,
                                )
                            }
                        }
                    },
                    actions = {
                        val brokerStatus = state.brokerAuth.status
                        val brokerLocked = state.brokerAuth.sessionLocked
                        val (brokerLabel, brokerColor, brokerBg) = when {
                            brokerStatus == "VERIFIED" -> Triple("IQ: VERIFIED", CallEmerald, CallEmeraldDim)
                            brokerLocked -> Triple("IQ: LOCKED", AiCyan, AiCyanDim)
                            brokerStatus == "AWAITING_2FA" -> Triple("IQ: 2FA", AmberPractice, AmberPracticeDim)
                            else -> Triple("IQ: OFFLINE", TextMuted, ElevatedCard)
                        }
                        Surface(
                            onClick = {
                                navController.navigate(Routes.JOURNAL_GITHUB) {
                                    popUpTo(Routes.TERMINAL) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            color = brokerBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (brokerBg == ElevatedCard) SubtleBorder else brokerColor),
                            modifier = Modifier.padding(end = 8.dp).testTag("top_broker_shortcut"),
                        ) {
                            Text(
                                text = brokerLabel,
                                color = brokerColor,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                        val isReal = state.accountMode == AccountMode.REAL
                        Surface(
                            onClick = { navController.navigate(Routes.RISK_CONTROL) { launchSingleTop = true } },
                            color = if (isReal) PutCrimsonDim else AmberPracticeDim,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (isReal) PutCrimson else AmberPractice),
                            modifier = Modifier.padding(end = 12.dp).testTag("header_account_badge"),
                        ) {
                            Text(
                                text = if (state.riskConfig.emergencyStopActive) "STOPPED" else state.accountMode.name,
                                color = if (isReal || state.riskConfig.emergencyStopActive) PutCrimson else AmberPractice,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = TerminalSurface) {
                        NAV_TABS.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(Routes.TERMINAL) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = TerminalSurface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        NAV_TABS.forEach { tab ->
                            NavigationRailItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(Routes.TERMINAL) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(modifier = Modifier.widthIn(max = 920.dp).fillMaxSize()) {
                        NavHost(navController = navController, startDestination = Routes.TERMINAL) {
                            composable(Routes.TERMINAL) {
                                TerminalScreen(
                                    state = state,
                                    onSelectAsset = viewModel::selectAsset,
                                    onSelectTimeframe = viewModel::selectTimeframe,
                                    onSelectAssetAndTimeframe = viewModel::selectAssetAndTimeframe,
                                    onRefresh = viewModel::refreshTerminal,
                                    onUpdateStake = viewModel::updateOrderParams,
                                    onExecuteOrder = viewModel::executeTrade,
                                    onOpenConnectionSetup = {
                                        navController.navigate(Routes.JOURNAL_GITHUB) { launchSingleTop = true }
                                    },
                                    onOpenOtcScanner = {
                                        navController.navigate(Routes.ASSETS_BACKTEST) {
                                            popUpTo(Routes.TERMINAL) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                )
                            }
                            composable(Routes.ASSETS_BACKTEST) {
                                AssetsBacktestScreen(
                                    state = state,
                                    savedBacktests = localBacktests,
                                    onRefreshAllocations = viewModel::refreshRecommendedAssets,
                                    onToggleOtcFilter = viewModel::setOtcOnlyFilter,
                                    onSelectAssetForTerminal = { sym, tf ->
                                        viewModel.selectAssetAndTimeframe(sym, tf)
                                        navController.navigate(Routes.TERMINAL) { launchSingleTop = true }
                                    },
                                    onRunBacktest = viewModel::runBacktest,
                                )
                            }
                            composable(Routes.STRATEGY_AI) {
                                StrategyAiScreen(
                                    state = state,
                                    onToggleStrategy = viewModel::toggleStrategy,
                                    onTrainMl = viewModel::trainMlModel,
                                    onRollbackMl = viewModel::rollbackMlModel,
                                )
                            }
                            composable(Routes.RISK_CONTROL) {
                                RiskControlScreen(
                                    state = state,
                                    onSwitchAccountMode = viewModel::setAccountMode,
                                    onToggleEmergencyStop = viewModel::toggleEmergencyStop,
                                    onSaveRiskConfig = viewModel::updateRiskConfig,
                                )
                            }
                            composable(Routes.JOURNAL_GITHUB) {
                                JournalGithubScreen(
                                    state = state,
                                    vault = vault,
                                    localOrders = localOrders,
                                    auditEvents = auditEvents,
                                    onSaveServer = viewModel::saveServerAndConnect,
                                    onSaveTelegram = viewModel::saveTelegramAndTest,
                                    onExportGithub = viewModel::saveGithubAndExport,
                                    onSignInBroker = viewModel::signInBroker,
                                    onVerifyBroker2Fa = viewModel::verifyBroker2Fa,
                                    onSetBiometricUnlock = viewModel::setBiometricUnlockEnabled,
                                    onRestoreBrokerBiometric = viewModel::restoreBrokerSessionAfterBiometrics,
                                    onRefreshBrokerSession = viewModel::refreshBrokerSession,
                                    onSignOutBroker = viewModel::signOutBroker,
                                    onReconcileOrder = viewModel::reconcileOrder,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
