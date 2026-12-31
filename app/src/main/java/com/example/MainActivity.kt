package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShieldMoon
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShieldMoon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.system.PermissionHelper
import com.example.ui.AppDestination
import com.example.ui.MainViewModel
import com.example.ui.components.ZoneEditorSheet
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.MapPickerScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ZonesScreen
import com.example.ui.theme.QuietZoneTheme
import com.example.ui.theme.resolveIsDarkTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val isDarkTheme = resolveIsDarkTheme(preferences.themeMode)
            QuietZoneTheme(darkTheme = isDarkTheme) {
                QuietZoneApp(viewModel = viewModel, isDarkTheme = isDarkTheme)
            }
        }
    }
}

private data class NavTab(
    val destination: AppDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private val appTabs = listOf(
    NavTab(AppDestination.ZONES, R.string.nav_zones, Icons.Rounded.ShieldMoon, Icons.Outlined.ShieldMoon, "nav_zones"),
    NavTab(AppDestination.MAP, R.string.nav_map, Icons.Rounded.Map, Icons.Outlined.Map, "nav_map"),
    NavTab(AppDestination.ACTIVITY, R.string.nav_activity, Icons.Rounded.History, Icons.Outlined.History, "nav_activity"),
    NavTab(AppDestination.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun QuietZoneApp(
    viewModel: MainViewModel = viewModel(),
    isDarkTheme: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val preferencesLoaded by viewModel.preferencesLoaded.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val zones by viewModel.zones.collectAsStateWithLifecycle()
    val events by viewModel.recentEvents.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val editorDraft by viewModel.editorDraft.collectAsStateWithLifecycle()
    val searchState by viewModel.mapSearch.collectAsStateWithLifecycle()
    val cameraTarget by viewModel.mapCameraTarget.collectAsStateWithLifecycle()
    val userLocation by viewModel.userLocation.collectAsStateWithLifecycle()
    val userLocationAccuracyMeters by viewModel.userLocationAccuracyMeters.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isCheckingLocation by viewModel.isCheckingLocation.collectAsStateWithLifecycle()
    val dndDiagnostics by viewModel.dndDiagnostics.collectAsStateWithLifecycle()

    // Refresh permissions whenever user returns from system settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
                viewModel.refreshUserLocation()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Sequential permission launchers (foreground -> background -> notifications -> DND settings)
    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !PermissionHelper.snapshot(context).notificationsGranted
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!PermissionHelper.snapshot(context).dndPolicyGranted) {
            runCatching { context.startActivity(PermissionHelper.dndPolicySettingsIntent()) }
        }
    }

    val foregroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        viewModel.refreshPermissions()
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fineGranted || coarseGranted) {
            viewModel.refreshUserLocation(moveCamera = true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !PermissionHelper.snapshot(context).backgroundLocationGranted
            ) {
                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else if (!PermissionHelper.snapshot(context).dndPolicyGranted) {
                runCatching { context.startActivity(PermissionHelper.dndPolicySettingsIntent()) }
            }
        }
    }

    val requestForegroundAction: () -> Unit = {
        foregroundLocationLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    val requestBackgroundAction: () -> Unit = {
        if (!permissions.foregroundLocationGranted) {
            requestForegroundAction()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { context.startActivity(PermissionHelper.appDetailsSettingsIntent(context)) }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    val requestNotificationsAction: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching { context.startActivity(PermissionHelper.appDetailsSettingsIntent(context)) }
        }
    }

    val exportZonesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let(viewModel::exportZonesToUri)
    }

    val importZonesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(viewModel::importZonesFromUri)
    }

    if (!preferencesLoaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        )
        return
    }

    if (!preferences.hasCompletedOnboarding) {
        OnboardingScreen(
            onGrantPermissions = {
                viewModel.completeOnboarding()
                requestForegroundAction()
            },
            onSkip = {
                viewModel.completeOnboarding()
            }
        )
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.ZONES.route

    val navigateTo: (AppDestination) -> Unit = { dest ->
        if (currentRoute != dest.route) {
            navController.navigate(dest.route) {
                popUpTo(AppDestination.ZONES.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    androidx.compose.foundation.layout.Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            appTabs.forEach { tab ->
                                val selected = currentRoute == tab.destination.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(tab.destination) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    ) {
                        appTabs.forEach { tab ->
                            val selected = currentRoute == tab.destination.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(tab.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outline)
                }

                NavHost(
                    navController = navController,
                    startDestination = AppDestination.ZONES.route,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(AppDestination.ZONES.route) {
                        ZonesScreen(
                            zones = zones,
                            recentEvents = events,
                            preferences = preferences,
                            permissions = permissions,
                            userLocation = userLocation,
                            isDarkTheme = isDarkTheme,
                            isCheckingLocation = isCheckingLocation,
                            onToggleTheme = { viewModel.toggleLightDarkTheme(isDarkTheme) },
                            onToggleZone = viewModel::toggleZoneEnabled,
                            onEditZone = { zone ->
                                viewModel.focusZoneOnMap(zone)
                                navigateTo(AppDestination.MAP)
                                viewModel.openEditZoneEditor(zone)
                            },
                            onDeleteZone = viewModel::deleteZone,
                            onOpenMap = { navigateTo(AppDestination.MAP) },
                            onFixPermissions = { navigateTo(AppDestination.SETTINGS) },
                            onResumeAutomation = { viewModel.setAutomationPaused(false) },
                            onCheckLocationNow = viewModel::checkCurrentLocationNow,
                            onSnoozeDnd = viewModel::snoozeDnd,
                            onCancelSnooze = viewModel::cancelSnooze
                        )
                    }

                    composable(AppDestination.MAP.route) {
                        MapPickerScreen(
                            zones = zones,
                            editorDraft = editorDraft,
                            searchState = searchState,
                            permissions = permissions,
                            cameraTarget = cameraTarget,
                            userLocation = userLocation,
                            userLocationAccuracyMeters = userLocationAccuracyMeters,
                            isDarkTheme = isDarkTheme,
                            onCameraTargetConsumed = viewModel::consumeCameraTarget,
                            onMapTap = { latLng -> viewModel.openNewZoneEditor(latLng) },
                            onZoneMarkerTap = { zone -> viewModel.openEditZoneEditor(zone) },
                            onJumpToZone = { zone -> viewModel.focusZoneOnMap(zone) },
                            onSearchQueryChange = viewModel::onSearchQueryChanged,
                            onClearSearch = viewModel::clearSearch,
                            onSuggestionSelected = viewModel::selectSearchSuggestion,
                            onCenterOnUser = { viewModel.refreshUserLocation(moveCamera = true) },
                            onRequestLocationPermission = requestForegroundAction
                        )
                    }

                    composable(AppDestination.ACTIVITY.route) {
                        ActivityScreen(
                            events = events,
                            zones = zones,
                            onClearHistory = viewModel::clearActivityHistory
                        )
                    }

                    composable(AppDestination.SETTINGS.route) {
                        SettingsScreen(
                            preferences = preferences,
                            permissions = permissions,
                            dndDiagnostics = dndDiagnostics,
                            isSyncing = isSyncing,
                            onTogglePaused = viewModel::setAutomationPaused,
                            onToggleNotifications = viewModel::setShowTransitionNotifications,
                            onDefaultRadiusChange = viewModel::setDefaultRadiusMeters,
                            onDefaultDndLevelChange = viewModel::setDefaultDndLevel,
                            onDwellDelayChange = viewModel::setDwellDelaySeconds,
                            onExitGraceChange = viewModel::setExitGraceSeconds,
                            onThemeModeChange = viewModel::setThemeMode,
                            onResyncGeofences = viewModel::resyncAllGeofences,
                            onRunDndSelfTest = viewModel::runDndSelfTest,
                            onRefreshDiagnostics = viewModel::refreshDndDiagnostics,
                            onExportZones = { exportZonesLauncher.launch("quietzone_backup.json") },
                            onImportZones = { importZonesLauncher.launch(arrayOf("application/json", "*/*")) },
                            onRequestForegroundLocation = requestForegroundAction,
                            onRequestBackgroundLocation = requestBackgroundAction,
                            onOpenDndSettings = {
                                runCatching {
                                    context.startActivity(PermissionHelper.dndPolicySettingsIntent())
                                }.onFailure {
                                    scope.launch { snackbarHostState.showSnackbar("Could not open DND settings") }
                                }
                            },
                            onRequestNotifications = requestNotificationsAction,
                            onOpenBatterySettings = {
                                runCatching {
                                    context.startActivity(PermissionHelper.batteryOptimizationSettingsIntent())
                                }.onFailure {
                                    scope.launch { snackbarHostState.showSnackbar("Could not open battery settings") }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    editorDraft?.let { draft ->
        ZoneEditorSheet(
            draft = draft,
            onUpdateDraft = viewModel::updateEditorDraft,
            onSave = viewModel::saveEditorDraft,
            onDelete = {
                zones.firstOrNull { it.id == draft.existingId }?.let(viewModel::deleteZone)
            },
            onDismiss = viewModel::dismissEditor
        )
    }
}
