package io.github.mfachri820.backupper.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.ui.home.HomeScreen
import io.github.mfachri820.backupper.ui.navigation.BackupRoute
import io.github.mfachri820.backupper.ui.navigation.BrowseRoute
import io.github.mfachri820.backupper.ui.navigation.HomeRoute
import io.github.mfachri820.backupper.ui.navigation.OnboardingRoute
import io.github.mfachri820.backupper.ui.navigation.SettingsRoute
import io.github.mfachri820.backupper.ui.navigation.TopLevelDestination
import io.github.mfachri820.backupper.ui.navigation.TrashRoute
import io.github.mfachri820.backupper.ui.navigation.TrayRoute
import io.github.mfachri820.backupper.ui.navigation.TriageRoute
import io.github.mfachri820.backupper.ui.navigation.ViewerRoute
import io.github.mfachri820.backupper.ui.placeholder.PlaceholderScreen

@Composable
fun BackupperAppRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val showBottomBar = TopLevelDestination.entries.any { currentDestination.isInHierarchy(it) }

    Scaffold(
        // Screens handle the status-bar inset themselves (TopAppBar does it automatically);
        // the NavigationBar handles the bottom inset.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                BottomBar(navController = navController, currentDestination = currentDestination)
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable<HomeRoute> {
                HomeScreen(onNavigate = { route -> navController.navigate(route) })
            }
            composable<BrowseRoute> {
                PlaceholderScreen(R.string.screen_browse, R.string.placeholder_browse)
            }
            composable<BackupRoute> {
                PlaceholderScreen(R.string.screen_backup, R.string.placeholder_backup)
            }
            composable<SettingsRoute> {
                PlaceholderScreen(R.string.screen_settings, R.string.placeholder_settings)
            }
            composable<OnboardingRoute> {
                PlaceholderScreen(R.string.screen_onboarding, R.string.placeholder_onboarding, navController::navigateUp)
            }
            composable<TriageRoute> {
                PlaceholderScreen(R.string.screen_triage, R.string.placeholder_triage, navController::navigateUp)
            }
            composable<ViewerRoute> {
                PlaceholderScreen(R.string.screen_viewer, R.string.placeholder_viewer, navController::navigateUp)
            }
            composable<TrayRoute> {
                PlaceholderScreen(R.string.screen_tray, R.string.placeholder_tray, navController::navigateUp)
            }
            composable<TrashRoute> {
                PlaceholderScreen(R.string.screen_trash, R.string.placeholder_trash, navController::navigateUp)
            }
        }
    }
}

@Composable
private fun BottomBar(navController: NavHostController, currentDestination: NavDestination?) {
    NavigationBar {
        TopLevelDestination.entries.forEach { destination ->
            NavigationBarItem(
                selected = currentDestination.isInHierarchy(destination),
                onClick = {
                    navController.navigate(destination.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                // The visible label already names the item, so the icon is decorative.
                icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                label = { Text(stringResource(destination.label)) },
            )
        }
    }
}

private fun NavDestination?.isInHierarchy(destination: TopLevelDestination): Boolean =
    this?.hierarchy?.any { it.hasRoute(destination.routeClass) } == true
