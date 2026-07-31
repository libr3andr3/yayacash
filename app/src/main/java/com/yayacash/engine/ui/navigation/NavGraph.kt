package com.yayacash.engine.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.yayacash.engine.ui.screens.dashboard.DashboardScreen
import com.yayacash.engine.ui.screens.logs.LogScreen
import com.yayacash.engine.ui.screens.settings.SettingsScreen
import com.yayacash.engine.ui.screens.setup.SetupScreen

enum class Screen(val route: String) {
    Setup("setup"),
    Dashboard("dashboard"),
    Logs("logs"),
    Settings("settings")
}

@Composable
fun YayaCashNavGraph(
    navController: NavHostController,
    isSetupComplete: Boolean
) {
    NavHost(
        navController = navController,
        startDestination = if (isSetupComplete) Screen.Dashboard.route else Screen.Setup.route
    ) {
        composable(Screen.Setup.route) {
            SetupScreen(onSetupComplete = {
                navController.navigate(Screen.Dashboard.route) {
                    popUpTo(Screen.Setup.route) { inclusive = true }
                }
            })
        }
        composable(Screen.Dashboard.route) {
            DashboardScreen(
                onNavigateToLogs = { navController.navigate(Screen.Logs.route) },
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) }
            )
        }
        composable(Screen.Logs.route) {
            LogScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Settings.route) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
