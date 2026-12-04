package com.family.guard.parent.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.family.guard.di.ServiceLocator
import com.family.guard.parent.ui.detail.DeviceDetailScreen
import com.family.guard.parent.ui.devices.DevicesScreen
import com.family.guard.parent.ui.login.LoginScreen
import com.family.guard.parent.ui.rules.RulesScreen
import com.family.guard.ui.components.LoadingState

@Composable
fun ParentApp() {
    val navController = rememberNavController()
    var startRoute by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        startRoute = if (ServiceLocator.policyStore.parentToken() != null) "devices" else "login"
    }

    val route = startRoute
    if (route == null) {
        LoadingState()
        return
    }

    NavHost(navController = navController, startDestination = route) {
        composable("login") {
            LoginScreen(
                onLoggedIn = {
                    navController.navigate("devices") {
                        popUpTo("login") { inclusive = true }
                    }
                },
            )
        }
        composable("devices") {
            DevicesScreen(
                onOpenDevice = { id -> navController.navigate("device/$id") },
            )
        }
        composable(
            route = "device/{deviceId}",
            arguments = listOf(navArgument("deviceId") { type = NavType.StringType }),
        ) { entry ->
            val deviceId = entry.arguments?.getString("deviceId").orEmpty()
            DeviceDetailScreen(
                deviceId = deviceId,
                onBack = { navController.popBackStack() },
                onOpenRules = { id -> navController.navigate("rules/$id") },
                onOpenApps = { id -> navController.navigate("apps/$id") },
                onOpenPolicy = { id -> navController.navigate("policy/$id") },
                onOpenSchedules = { id -> navController.navigate("schedules/$id") },
                onOpenEvents = { id -> navController.navigate("events/$id") },
            )
        }
        composable(
            route = "apps/{deviceId}",
            arguments = listOf(navArgument("deviceId") { type = NavType.StringType }),
        ) { entry ->
            val deviceId = entry.arguments?.getString("deviceId").orEmpty()
            com.family.guard.parent.ui.apps.AppListScreen(
                deviceId = deviceId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = "policy/{deviceId}",
            arguments = listOf(navArgument("deviceId") { type = NavType.StringType }),
        ) { entry ->
            val deviceId = entry.arguments?.getString("deviceId").orEmpty()
            com.family.guard.parent.ui.policy.PolicyEditScreen(
                deviceId = deviceId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = "schedules/{deviceId}",
            arguments = listOf(navArgument("deviceId") { type = NavType.StringType }),
        ) { entry ->
            val deviceId = entry.arguments?.getString("deviceId").orEmpty()
            com.family.guard.parent.ui.schedules.SchedulesScreen(
                deviceId = deviceId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = "events/{deviceId}",
            arguments = listOf(navArgument("deviceId") { type = NavType.StringType }),
        ) { entry ->
            val deviceId = entry.arguments?.getString("deviceId").orEmpty()
            com.family.guard.parent.ui.events.EventsScreen(
                deviceId = deviceId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = "rules/{deviceId}",
            arguments = listOf(navArgument("deviceId") { type = NavType.StringType }),
        ) { entry ->
            val deviceId = entry.arguments?.getString("deviceId").orEmpty()
            RulesScreen(
                deviceId = deviceId,
                onBack = { navController.popBackStack() },
            )
        }
    }

    com.family.guard.ui.update.UpdatePrompt("parent")
}
