package com.example.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.AdBlockScreen
import com.example.ui.screens.AiSettingsScreen
import com.example.ui.screens.BookmarksScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.PasswordVaultScreen
import com.example.ui.screens.PermissionsScreen
import com.example.ui.screens.QrScannerScreen
import com.example.ui.screens.ReadingListScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SpacesScreen
import com.example.ui.screens.SyncScreen
import com.example.ui.screens.TabsScreen
import com.example.ui.screens.UserscriptsScreen
import com.example.ui.shell.BrowserShellScreen
import kotlinx.serialization.Serializable

@Serializable object RouteBrowser
@Serializable object RouteTabs
@Serializable object RouteSpaces
@Serializable object RouteBookmarks
@Serializable object RouteHistory
@Serializable object RouteDownloads
@Serializable object RouteReadingList
@Serializable object RouteUserscripts
@Serializable object RouteSettings
@Serializable object RouteSync
@Serializable object RouteAiSettings
@Serializable object RoutePermissions
@Serializable object RouteAdBlock
@Serializable object RouteQrScanner
@Serializable object RoutePasswordVault

@Composable
fun AppNavHost(
    viewModel: BrowserViewModel,
    onVoiceSearch: () -> Unit,
    onRequestDefaultBrowser: () -> Unit
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = RouteBrowser,
        enterTransition = { fadeIn(animationSpec = tween(220)) },
        exitTransition = { fadeOut(animationSpec = tween(180)) },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None }
    ) {
        composable<RouteBrowser> {
            BrowserShellScreen(
                viewModel = viewModel,
                onVoiceSearch = onVoiceSearch,
                onNavigateTabs = { navController.navigate(RouteTabs) },
                onNavigateSpaces = { navController.navigate(RouteSpaces) },
                onNavigateBookmarks = { navController.navigate(RouteBookmarks) },
                onNavigateHistory = { navController.navigate(RouteHistory) },
                onNavigateDownloads = { navController.navigate(RouteDownloads) },
                onNavigateReadingList = { navController.navigate(RouteReadingList) },
                onNavigateUserscripts = { navController.navigate(RouteUserscripts) },
                onNavigateSettings = { navController.navigate(RouteSettings) },
                onNavigateAdBlock = { navController.navigate(RouteAdBlock) },
                onNavigateScanQr = { navController.navigate(RouteQrScanner) },
                onNavigatePasswordVault = { navController.navigate(RoutePasswordVault) }
            )
        }
        composable<RouteTabs> {
            TabsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onOpenSpaces = { navController.navigate(RouteSpaces) }
            )
        }
        composable<RouteSpaces> {
            SpacesScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RouteBookmarks> {
            BookmarksScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onOpenUrl = { url -> viewModel.createNewTab(url) }
            )
        }
        composable<RouteHistory> {
            HistoryScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onOpenUrl = { url -> viewModel.createNewTab(url) }
            )
        }
        composable<RouteDownloads> {
            DownloadsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RouteReadingList> {
            ReadingListScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RouteUserscripts> {
            UserscriptsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RouteSettings> {
            SettingsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onOpenUserscripts = { navController.navigate(RouteUserscripts) },
                onOpenAiSettings = { navController.navigate(RouteAiSettings) },
                onOpenAdBlock = { navController.navigate(RouteAdBlock) },
                onOpenPermissions = { navController.navigate(RoutePermissions) },
                onOpenSync = { navController.navigate(RouteSync) },
                onOpenPasswordVault = { navController.navigate(RoutePasswordVault) },
                onRequestDefaultBrowser = onRequestDefaultBrowser
            )
        }
        composable<RouteSync> {
            SyncScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RouteAiSettings> {
            AiSettingsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RoutePermissions> {
            PermissionsScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RouteAdBlock> {
            AdBlockScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<RouteQrScanner> {
            QrScannerScreen(
                onBack = { navController.popBackStack() },
                onResultUrl = { url -> viewModel.createNewTab(url, select = true) },
                onResultSearch = { q -> viewModel.submitAddressInput(q, forceSearch = true) },
                onShowBanner = { msg -> viewModel.showBanner(msg) }
            )
        }
        composable<RoutePasswordVault> {
            PasswordVaultScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
