package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.ModelRegistry
import com.example.ui.components.WordlyIntroSplash
import com.example.ui.home.HomeScreen
import com.example.ui.lab.ModelLabScreen
import com.example.ui.lab.ModelLabViewModel
import com.example.ui.onboarding.OnboardingScreen
import com.example.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable data object OnboardingRoute
@Serializable data object HomeRoute
@Serializable data object ModelLabRoute
@Serializable data object SettingsRoute

private data class NavTab(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TopLevelTabs = listOf(
    NavTab(HomeRoute, "Home", Icons.Filled.Home, Icons.Outlined.Home),
    NavTab(ModelLabRoute, "Model Lab", Icons.Filled.Science, Icons.Outlined.Science),
    NavTab(SettingsRoute, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
)

@Composable
fun WordlyAppShell(
    viewModel: ModelLabViewModel,
    openSetupRequested: Boolean,
    onSetupRequestHandled: () -> Unit,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val installStates by viewModel.installStates.collectAsStateWithLifecycle()
    val activeInstallState by viewModel.activeInstallState.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val resolvedStartAtHome by viewModel.resolvedStartAtHome.collectAsStateWithLifecycle()

    if (resolvedStartAtHome == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }

    val startDestination: Any = remember {
        if (!openSetupRequested && resolvedStartAtHome == true) {
            HomeRoute
        } else {
            OnboardingRoute
        }
    }

    LaunchedEffect(openSetupRequested) {
        if (openSetupRequested) {
            navController.navigate(OnboardingRoute) {
                launchSingleTop = true
            }
            onSetupRequestHandled()
        }
    }

    LaunchedEffect(uiState.actionMessage) {
        val msg = uiState.actionMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearActionMessage()
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val isOnboarding = currentDest?.hasRoute<OnboardingRoute>() == true

    var showIntroSplash by rememberSaveable { mutableStateOf(!openSetupRequested) }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!isOnboarding) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        TopLevelTabs.forEach { tab ->
                            val selected = when (tab.route) {
                                HomeRoute -> currentDest?.hasRoute<HomeRoute>() == true
                                ModelLabRoute -> currentDest?.hasRoute<ModelLabRoute>() == true
                                SettingsRoute -> currentDest?.hasRoute<SettingsRoute>() == true
                                else -> false
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                ) {
                    composable<OnboardingRoute> {
                        OnboardingScreen(
                            selectedModelId = settings.selectedModelId,
                            installState = activeInstallState,
                            onSelectModel = { viewModel.setSelectedModel(it) },
                            onDownloadModel = { allowCellular ->
                                viewModel.startOrResumeDownload(settings.selectedModelId, allowCellular)
                            },
                            onPauseDownload = { viewModel.pauseDownload(settings.selectedModelId) },
                            onImportModelFiles = { uris ->
                                viewModel.importOfflineFiles(settings.selectedModelId, uris)
                            },
                            onFinishOnboarding = {
                                viewModel.setOnboardingCompletedOnce(true)
                                navController.navigate(HomeRoute) {
                                    popUpTo<OnboardingRoute> { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                        )
                    }

                    composable<HomeRoute> {
                        HomeScreen(
                            activeSpec = ModelRegistry.byId(settings.selectedModelId),
                            installState = activeInstallState,
                            onOpenOnboarding = {
                                navController.navigate(OnboardingRoute) { launchSingleTop = true }
                            },
                            onGoToModelLab = {
                                navController.navigate(ModelLabRoute) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                    }

                    composable<ModelLabRoute> {
                        ModelLabScreen(
                            viewModel = viewModel,
                            snackbarHostState = snackbarHostState,
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            settings = settings,
                            installStates = installStates,
                            onSelectedModelChange = { viewModel.setSelectedModel(it) },
                            onMicTriggerModeChange = { viewModel.setMicTriggerMode(it) },
                            onHapticsChange = { viewModel.setHapticsEnabled(it) },
                            onSilenceTimeoutChange = { viewModel.setSilenceTimeoutSeconds(it) },
                            onAutoCapitalizeChange = { viewModel.setAutoCapitalize(it) },
                            onFillerCleanupChange = { viewModel.setFillerCleanupEnabled(it) },
                            onGradientPresetChange = { viewModel.setGradientPreset(it) },
                            onThemeModeChange = { viewModel.setThemeMode(it) },
                            onWifiOnlyChange = { viewModel.setWifiOnly(it) },
                            onReverifyModel = { viewModel.reverifyModel(settings.selectedModelId) },
                            onDeleteModel = { viewModel.deleteModel(settings.selectedModelId) },
                            onImportFiles = { uris ->
                                viewModel.importOfflineFiles(settings.selectedModelId, uris)
                            },
                            onOpenModelLab = {
                                navController.navigate(ModelLabRoute) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                    }
                }
            }
        }

        if (showIntroSplash) {
            WordlyIntroSplash(
                onFinished = { showIntroSplash = false },
            )
        }
    }
}
