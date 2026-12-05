package com.family.guard.parent.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.family.guard.di.ServiceLocator
import com.family.guard.parent.ui.detail.DeviceDetailScreen
import com.family.guard.parent.ui.devices.DevicesScreen
import com.family.guard.parent.ui.login.LoginScreen
import com.family.guard.parent.ui.profile.ProfileScreen
import com.family.guard.parent.ui.rules.RulesScreen
import com.family.guard.ui.components.LoadingState

/** 底部 Tab：只在两个一级页出现，二级页自动隐藏。 */
private val TAB_ROUTES = listOf("devices", "profile")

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

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (currentRoute in TAB_ROUTES) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    NavigationBarItem(
                        selected = currentRoute == "devices",
                        onClick = {
                            navController.navigate("devices") {
                                popUpTo("devices") { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        icon = { Text("⌂", fontSize = 18.sp) },
                        label = { Text("设备", fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = Color.Transparent,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                    NavigationBarItem(
                        selected = currentRoute == "profile",
                        onClick = {
                            navController.navigate("profile") {
                                popUpTo("devices") { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        icon = { Text("☺", fontSize = 18.sp) },
                        label = { Text("我的", fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = Color.Transparent,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = route,
            modifier = Modifier.padding(padding),
        ) {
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
            composable("profile") {
                ProfileScreen(
                    onLoggedOut = {
                        navController.navigate("login") {
                            popUpTo(0) { inclusive = true }
                        }
                    },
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
    }

    com.family.guard.ui.update.UpdatePrompt("parent")
}
