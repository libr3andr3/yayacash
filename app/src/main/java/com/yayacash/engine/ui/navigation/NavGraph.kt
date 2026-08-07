package com.yayacash.engine.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.yayacash.engine.ui.screens.capabilities.CapabilitiesScreen
import com.yayacash.engine.ui.screens.dashboard.DashboardScreen
import com.yayacash.engine.ui.screens.logs.LogScreen
import com.yayacash.engine.ui.screens.onboarding.OnboardingScreen
import com.yayacash.engine.ui.screens.settings.SettingsScreen
import com.yayacash.engine.ui.screens.setup.SetupScreen
import com.yayacash.engine.ui.screens.whatsapp.WhatsAppScreen

enum class Screen(val route: String) {
    Setup("setup"),
    Onboarding("onboarding"),
    Dashboard("dashboard"),
    Logs("logs"),
    Settings("settings"),
    WhatsApp("whatsapp"),
    Capabilities("capabilities")
}

@Composable
fun YayaCashNavGraph(
    navController: NavHostController,
    isSetupComplete: Boolean
) {
    NavHost(
        navController = navController,
        startDestination = if (isSetupComplete) Screen.Dashboard.route else Screen.Onboarding.route
    ) {
        composable(Screen.Onboarding.route) {
            // Onboarding collects the business; setup grants the permissions.
            // These used to be one flow, and when onboarding was added in front
            // it jumped straight to the dashboard, orphaning setup entirely — so
            // a new merchant was never asked for notification-listener access and
            // ended up with a payment terminal that could not read a single
            // payment. Onboarding hands over to setup, which finishes the job.
            OnboardingScreen(onComplete = {
                navController.navigate(Screen.Setup.route) {
                    popUpTo(Screen.Onboarding.route) { inclusive = true }
                }
            })
        }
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
                onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
                onNavigateToWhatsApp = { navController.navigate(Screen.WhatsApp.route) },
                onNavigateToCapabilities = { navController.navigate(Screen.Capabilities.route) }
            )
        }
        composable(Screen.Logs.route) {
            LogScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Settings.route) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.WhatsApp.route) {
            WhatsAppScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Capabilities.route) {
            CapabilitiesScreen(onBack = { navController.popBackStack() })
        }
    }
}
