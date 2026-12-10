package io.github.mfachri820.backupper.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import io.github.mfachri820.backupper.data.TraySummary
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.settings.SettingsScreen
import io.github.mfachri820.backupper.ui.trash.TrashScreen
import io.github.mfachri820.backupper.ui.tray.TrayScreen
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import io.github.mfachri820.backupper.storage.AllFilesAccess
import io.github.mfachri820.backupper.ui.browse.BrowseScreen
import io.github.mfachri820.backupper.ui.browse.FolderScreen
import io.github.mfachri820.backupper.ui.browse.GroupScreen
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.ui.navigation.GroupRoute
import io.github.mfachri820.backupper.ui.triage.TriageScreen
import io.github.mfachri820.backupper.ui.viewer.ViewerScreen
import io.github.mfachri820.backupper.ui.browse.KindScreen
import io.github.mfachri820.backupper.ui.home.HomeScreen
import io.github.mfachri820.backupper.ui.navigation.BackupRoute
import io.github.mfachri820.backupper.ui.navigation.BrowseRoute
import io.github.mfachri820.backupper.ui.navigation.ExploreRoute
import io.github.mfachri820.backupper.ui.explore.ExploreScreen
import io.github.mfachri820.backupper.ui.navigation.FolderRoute
import io.github.mfachri820.backupper.ui.navigation.HomeRoute
import io.github.mfachri820.backupper.ui.navigation.KindRoute
import io.github.mfachri820.backupper.ui.navigation.SettingsRoute
import io.github.mfachri820.backupper.ui.navigation.TopLevelDestination
import io.github.mfachri820.backupper.ui.navigation.TrashRoute
import io.github.mfachri820.backupper.ui.navigation.TrayRoute
import io.github.mfachri820.backupper.ui.navigation.TriageRoute
import io.github.mfachri820.backupper.ui.navigation.ViewerRoute
import io.github.mfachri820.backupper.ui.onboarding.OnboardingScreen
import io.github.mfachri820.backupper.ui.backup.BackupScreen
import io.github.mfachri820.backupper.ui.backup.DriveBrowseScreen
import io.github.mfachri820.backupper.ui.navigation.DriveBrowseRoute

@Composable
fun BackupperAppRoot(appViewModel: AppViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val hasAccess by appViewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        appViewModel.onResume()
        onPauseOrDispose { }
    }

    if (!hasAccess) {
        OnboardingScreen(onGrantClick = { AllFilesAccess.openSettings(context) })
    } else {
        MainShell(appViewModel)
    }
}

@Composable
private fun MainShell(appViewModel: AppViewModel, shellViewModel: ShellViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val showBottomBar = TopLevelDestination.entries.any { currentDestination.isInHierarchy(it) }
    val traySummary by shellViewModel.traySummary.collectAsStateWithLifecycle()
    val onTrayScreen = currentDestination?.hasRoute(TrayRoute::class) == true
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        appViewModel.openBackup.collect {
            navController.navigate(BackupRoute) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(Unit) {
        // A newer message replaces the current one; each disappears after its own duration.
        shellViewModel.messages.collectLatest { message ->
            val result = withTimeoutOrNull(message.durationMs) {
                snackbarHostState.showSnackbar(
                    message = message.text,
                    actionLabel = message.actionLabel,
                    withDismissAction = message.actionLabel == null,
                    duration = SnackbarDuration.Indefinite,
                )
            }
            if (result == SnackbarResult.ActionPerformed) shellViewModel.runAction(message)
        }
    }

    Scaffold(
        // Screens handle the status-bar inset themselves (TopAppBar does it automatically);
        // the NavigationBar handles the bottom inset.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                if (!traySummary.isEmpty && !onTrayScreen) {
                    TrayBar(
                        summary = traySummary,
                        padForNavigationBar = !showBottomBar,
                        onReview = { navController.navigate(TrayRoute) { launchSingleTop = true } },
                    )
                }
                if (showBottomBar) {
                    BottomBar(navController = navController, currentDestination = currentDestination)
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            modifier = Modifier.padding(innerPadding),
        ) {
            val openFile: (FileSource, Long) -> Unit = { source, id -> navController.navigate(ViewerRoute(source.encode(), id)) }
            val openTriage: (FileSource) -> Unit = { source -> navController.navigate(TriageRoute(source.encode())) }
            composable<HomeRoute> {
                HomeScreen(
                    onNavigate = { route -> navController.navigate(route) },
                    onOpenKind = { kind -> navController.navigate(KindRoute(kind.name)) },
                    onReview = { source -> navController.navigate(GroupRoute(source.encode())) },
                    onTriage = openTriage,
                )
            }
            composable<ExploreRoute> {
                ExploreScreen(onOpenFile = openFile)
            }
            composable<BrowseRoute> {
                BrowseScreen(
                    onOpenFolder = { path -> navController.navigate(FolderRoute(path)) },
                    onOpenKind = { kind -> navController.navigate(KindRoute(kind.name)) },
                    onOpenFile = openFile,
                )
            }
            composable<FolderRoute> {
                FolderScreen(
                    onOpenFolder = { path -> navController.navigate(FolderRoute(path)) },
                    onOpenFile = openFile,
                    onBack = navController::navigateUp,
                )
            }
            composable<KindRoute> {
                KindScreen(onOpenFile = openFile, onBack = navController::navigateUp)
            }
            composable<GroupRoute> {
                GroupScreen(onOpenFile = openFile, onTriage = openTriage, onBack = navController::navigateUp)
            }
            composable<BackupRoute> {
                BackupScreen(onBrowseDrive = { driveId -> navController.navigate(DriveBrowseRoute(driveId, "Backupper")) })
            }
            composable<DriveBrowseRoute> {
                DriveBrowseScreen(onBack = navController::navigateUp)
            }
            composable<SettingsRoute> {
                SettingsScreen(onOpenTrash = { navController.navigate(TrashRoute) })
            }
            composable<TriageRoute> {
                TriageScreen(
                    onClose = navController::navigateUp,
                    onOpenTray = {
                        navController.navigate(TrayRoute) {
                            popUpTo<TriageRoute> { inclusive = true }
                        }
                    },
                )
            }
            composable<ViewerRoute> {
                ViewerScreen(onBack = navController::navigateUp)
            }
            composable<TrayRoute> {
                TrayScreen(onBack = navController::navigateUp)
            }
            composable<TrashRoute> {
                TrashScreen(onBack = navController::navigateUp)
            }
        }
    }
}

/** Always visible while the Tray holds decisions (brief 5.1): "38 items · 4.2 GB to free · Review". */
@Composable
private fun TrayBar(summary: TraySummary, padForNavigationBar: Boolean, onReview: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onReview)
                .then(if (padForNavigationBar) Modifier.navigationBarsPadding() else Modifier)
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                pluralStringResource(
                    R.plurals.tray_bar,
                    summary.itemCount,
                    formatCount(summary.itemCount),
                    ByteFormat.format(summary.bytesToFree),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onReview) { Text(stringResource(R.string.action_review)) }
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
