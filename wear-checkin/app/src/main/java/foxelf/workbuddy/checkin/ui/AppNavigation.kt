package foxelf.workbuddy.checkin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import foxelf.workbuddy.checkin.data.WbVariant

import foxelf.workbuddy.checkin.ui.screens.AboutScreen
import foxelf.workbuddy.checkin.ui.screens.AccountDetailScreen
import foxelf.workbuddy.checkin.ui.screens.AccountsScreen
import foxelf.workbuddy.checkin.ui.screens.AddAccountScreen
import foxelf.workbuddy.checkin.ui.screens.DeleteAccountScreen
import foxelf.workbuddy.checkin.ui.screens.HomeScreen
import foxelf.workbuddy.checkin.ui.screens.LogsScreen
import foxelf.workbuddy.checkin.ui.screens.NoteScreen
import foxelf.workbuddy.checkin.ui.screens.SettingsScreen
import foxelf.workbuddy.checkin.ui.screens.TransferScreen
import foxelf.workbuddy.checkin.ui.screens.TravelScreen
import foxelf.workbuddy.checkin.ui.screens.UpdateScreen
import kotlinx.coroutines.delay

@Composable
fun AppNavigation(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val navController = rememberSwipeDismissableNavController()
    val settings = vm.settingsStore

    var refreshOnOpen by remember { mutableStateOf(settings.refreshOnOpen) }
    var showTravel by remember { mutableStateOf(settings.showTravel) }
    var defaultVariant by remember { mutableStateOf(settings.defaultVariant) }
    var timeoutSeconds by remember { mutableStateOf(settings.timeoutSeconds) }
    var autoUpdateCheck by remember { mutableStateOf(settings.autoUpdateCheck) }

    Box(modifier = Modifier.fillMaxSize()) {
        SwipeDismissableNavHost(
            navController = navController,
            startDestination = "home",
        ) {
            composable("home") {
                HomeScreen(
                    state = state,
                    showTravel = showTravel,
                    onCheckinAll = vm::oneTapCheckin,
                    onTravelAll = vm::oneTapTravel,
                    onAccount = { navController.navigate("account/$it") },
                    onAccounts = { navController.navigate("accounts") },
                    onTransfer = { navController.navigate("transfer") },
                    onLogs = { navController.navigate("logs") },
                    onSettings = { navController.navigate("settings") },
                    onTravel = { navController.navigate("travel") },
                    onRefreshAll = { vm.syncAll(announce = true) },
                    updateInfo = state.updateInfo,
                    onUpdate = { navController.navigate("update") },
                )
            }

            composable("accounts") {
                WithBack(navController) {
                    AccountsScreen(
                        state = state,
                        onAdd = { navController.navigate("add") },
                        onTransfer = { navController.navigate("transfer") },
                        onAccount = { navController.navigate("account/$it") },
                    )
                }
            }

            composable(
                route = "account/{id}",
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                val account = state.account(id)
                if (account == null) {
                    LaunchedEffect(id) { navController.popBackStack() }
                } else {
                    WithBack(navController) {
                        AccountDetailScreen(
                            account = account,
                            state = state,
                            onRefresh = { vm.refreshCredits(id) },
                            onCheckin = { vm.checkin(id) },
                            onTravel = { vm.syncTravel(id) },
                            onNote = { navController.navigate("note/$id") },
                            onDelete = { navController.navigate("delete/$id") },
                            onDiagnose = { vm.diagnose(id) },
                        )
                    }
                }
            }

            composable("add") {
                WithBack(navController) {
                    AddAccountScreen(
                        defaultVariant = defaultVariant,
                        beginOAuth = vm::beginOAuth,
                        pollOAuth = vm::pollOAuth,
                        onAdded = { account ->
                            vm.addAccount(account)
                            if (!navController.popBackStack("accounts", inclusive = false)) {
                                navController.popBackStack()
                            }
                        },
                    )
                }
            }

            composable("transfer") {
                WithBack(navController) {
                    TransferScreen(
                        state = state,
                        onStartServer = vm::startImportServer,
                        onStopServer = vm::stopImportServer,
                        onImportText = vm::importJson,
                        onExport = vm::exportJson,
                        onNotify = vm::banner,
                    )
                }
            }

            composable("travel") {
                WithBack(navController) {
                    TravelScreen(
                        state = state,
                        onSyncAll = vm::oneTapTravel,
                        onSync = vm::syncTravel,
                    )
                }
            }

            composable("logs") {
                WithBack(navController) {
                    LogsScreen(logs = state.logs, onClear = vm::clearLogs)
                }
            }

            composable("settings") {
                WithBack(navController) {
                    SettingsScreen(
                        refreshOnOpen = refreshOnOpen,
                        showTravel = showTravel,
                        defaultVariantLabel = defaultVariant.label,
                        timeoutSeconds = timeoutSeconds,
                        onRefreshOnOpen = {
                            refreshOnOpen = it
                            settings.refreshOnOpen = it
                        },
                        onShowTravel = {
                            showTravel = it
                            settings.showTravel = it
                        },
                        onToggleVariant = {
                            val next = if (defaultVariant == WbVariant.CN) WbVariant.AI else WbVariant.CN
                            defaultVariant = next
                            settings.defaultVariant = next
                        },
                        onTimeout = {
                            val next = when (timeoutSeconds) {
                                20 -> 30
                                30 -> 60
                                else -> 20
                            }
                            // 立刻回显，同时说明需要重启（网络客户端是启动时按该值创建的）。
                            timeoutSeconds = next
                            settings.timeoutSeconds = next
                            vm.banner("已切换为 $next 秒，重启应用后生效")
                        },
                        autoUpdateCheck = autoUpdateCheck,
                        updateChecking = state.updateChecking,
                        lastUpdateCheckAt = state.lastUpdateCheckAt,
                        currentVersion = foxelf.workbuddy.checkin.BuildConfig.VERSION_NAME,
                        onToggleAutoUpdate = {
                            autoUpdateCheck = it
                            settings.autoUpdateCheck = it
                        },
                        onCheckUpdate = {
                            vm.checkUpdate(manual = true)
                            navController.navigate("update")
                        },
                        onAbout = { navController.navigate("about") },
                    )
                }
            }

            composable("update") {
                WithBack(navController) {
                    UpdateScreen(
                        currentVersion = foxelf.workbuddy.checkin.BuildConfig.VERSION_NAME,
                        info = state.updateInfo,
                        checking = state.updateChecking,
                        lastCheckAt = state.lastUpdateCheckAt,
                        onCheck = { vm.checkUpdate(manual = true) },
                    )
                }
            }

            composable("about") {
                WithBack(navController) { AboutScreen(state.accounts.size) }
            }

            composable(
                route = "note/{id}",
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                val account = state.account(id)
                if (account == null) {
                    LaunchedEffect(id) { navController.popBackStack() }
                } else {
                    WithBack(navController) {
                        NoteScreen(
                            account = account,
                            onSave = { note ->
                                vm.setNote(account, note)
                                vm.banner("备注已保存")
                                navController.popBackStack()
                            },
                        )
                    }
                }
            }

            composable(
                route = "delete/{id}",
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                val account = state.account(id)
                if (account == null) {
                    LaunchedEffect(id) { navController.popBackStack() }
                } else {
                    WithBack(navController) {
                        DeleteAccountScreen(
                            account = account,
                            onConfirm = {
                                vm.deleteAccount(id)
                                navController.navigate("home") {
                                    popUpTo("home") { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }
                }
            }
        }

        BannerOverlay(message = state.banner, onDismiss = vm::consumeBanner)
    }
}

@Composable
private fun WithBack(navController: androidx.navigation.NavHostController, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalWearBackAction provides { navController.popBackStack() },
        content = content,
    )
}

@Composable
private fun BannerOverlay(message: String?, onDismiss: () -> Unit) {
    if (message.isNullOrBlank()) return
    LaunchedEffect(message) {
        delay(3_200)
        onDismiss()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
    }
}
