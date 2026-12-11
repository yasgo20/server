package io.github.yassir.freemcserver.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.yassir.freemcserver.app.AppContainer
import io.github.yassir.freemcserver.ui.screens.cluster.VelocityClusterScreen
import io.github.yassir.freemcserver.ui.screens.create.CreateServerScreen
import io.github.yassir.freemcserver.ui.screens.home.HomeScreen
import io.github.yassir.freemcserver.ui.screens.map.WorldMapScreen
import io.github.yassir.freemcserver.ui.screens.modpacks.ModpacksScreen
import io.github.yassir.freemcserver.ui.screens.onboarding.OnboardingScreen
import io.github.yassir.freemcserver.ui.screens.quickstart.QuickStartScreen
import io.github.yassir.freemcserver.ui.screens.server.ServerDetailScreen
import io.github.yassir.freemcserver.ui.screens.settings.GlobalSettingsScreen
import kotlinx.serialization.Serializable

@Serializable object RouteOnboarding
@Serializable object RouteHome
@Serializable object RouteCreateServer
@Serializable object RouteQuickStart
@Serializable object RouteModpacks
@Serializable data class RouteWorldMap(val serverId: String)
@Serializable data class RouteServerDetail(
    val serverId: String,
    val initialTab: Int = 0,
    val openCrashHelper: Boolean = false
)
@Serializable object RouteGlobalSettings
@Serializable object RouteVelocityCluster

@Composable
fun BlockHostNavHost(
    container: AppContainer,
    initialOpenServerId: String? = null,
    initialOpenCrashHelper: Boolean = false
) {
    val settings by container.prefs.settingsFlow.collectAsStateWithLifecycle(initialValue = null)
    val currentSettings = settings ?: return
    val navController = rememberNavController()

    val startDestination: Any = if (currentSettings.onboardingDone && currentSettings.eulaAccepted) {
        RouteHome
    } else {
        RouteOnboarding
    }

    LaunchedEffect(initialOpenServerId, initialOpenCrashHelper) {
        if (!initialOpenServerId.isNullOrBlank() && currentSettings.onboardingDone) {
            navController.navigate(
                RouteServerDetail(
                    serverId = initialOpenServerId,
                    initialTab = if (initialOpenCrashHelper) 0 else 1,
                    openCrashHelper = initialOpenCrashHelper
                )
            ) {
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable<RouteOnboarding> {
            OnboardingScreen(
                prefs = container.prefs,
                onComplete = {
                    navController.navigate(RouteHome) {
                        popUpTo(RouteOnboarding) { inclusive = true }
                    }
                }
            )
        }

        composable<RouteHome> {
            HomeScreen(
                container = container,
                onCreateServer = { navController.navigate(RouteCreateServer) },
                onQuickStart = { navController.navigate(RouteQuickStart) },
                onOpenModpacks = { navController.navigate(RouteModpacks) },
                onOpenServer = { id -> navController.navigate(RouteServerDetail(id)) },
                onOpenSettings = { navController.navigate(RouteGlobalSettings) },
                onOpenCluster = { navController.navigate(RouteVelocityCluster) }
            )
        }

        composable<RouteQuickStart> {
            QuickStartScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onOpenServer = { id ->
                    navController.navigate(RouteServerDetail(id)) {
                        popUpTo(RouteHome)
                    }
                }
            )
        }

        composable<RouteModpacks> {
            ModpacksScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onServerCreated = { newId ->
                    navController.navigate(RouteServerDetail(newId)) {
                        popUpTo(RouteHome)
                    }
                }
            )
        }

        composable<RouteCreateServer> {
            CreateServerScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onOpenModpacks = { navController.navigate(RouteModpacks) },
                onCreated = { newId ->
                    navController.navigate(RouteServerDetail(newId)) {
                        popUpTo(RouteHome)
                    }
                }
            )
        }

        composable<RouteServerDetail> { backStackEntry ->
            val route = backStackEntry.toRoute<RouteServerDetail>()
            ServerDetailScreen(
                serverId = route.serverId,
                initialTab = route.initialTab,
                initialOpenCrashHelper = route.openCrashHelper,
                container = container,
                onBack = { navController.popBackStack() },
                onOpenWorldMap = { id -> navController.navigate(RouteWorldMap(id)) },
                onOpenGlobalSettings = { navController.navigate(RouteGlobalSettings) }
            )
        }

        composable<RouteWorldMap> { backStackEntry ->
            val route = backStackEntry.toRoute<RouteWorldMap>()
            WorldMapScreen(
                serverId = route.serverId,
                container = container,
                onBack = { navController.popBackStack() }
            )
        }

        composable<RouteGlobalSettings> {
            GlobalSettingsScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onServerImported = { id ->
                    navController.navigate(RouteServerDetail(id)) {
                        popUpTo(RouteHome)
                    }
                }
            )
        }

        composable<RouteVelocityCluster> {
            VelocityClusterScreen(
                container = container,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
