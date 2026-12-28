package com.example.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.GranthaViewModel
import com.example.ui.MainViewModel
import com.example.ui.screens.AutomationsScreen
import com.example.ui.screens.CameraTactileScreen
import com.example.ui.screens.CommunityEntryScreen
import com.example.ui.screens.DemoPhoneScreen
import com.example.ui.screens.DirectTouchSettingsScreen
import com.example.ui.screens.ExtensionBuilderScreen
import com.example.ui.screens.FocusDetailScreen
import com.example.ui.screens.GestureTestScreen
import com.example.ui.screens.GesturesScreen
import com.example.ui.screens.GranthaLibraryScreen
import com.example.ui.screens.GranthaPreviewScreen
import com.example.ui.screens.GranthaReaderScreen
import com.example.ui.screens.GuidedSetupScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PermissionsScreen
import com.example.ui.screens.ScreenOverviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SoundFeedbackScreen
import com.example.ui.screens.VerbositySettingsScreen
import com.example.ui.screens.VoiceEngineScreen

object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val GESTURES = "gestures"
    const val AUTOMATIONS = "automations"
    const val CAMERA = "camera"
    const val SETTINGS = "settings"
    const val PERMISSIONS = "permissions"
    const val SOUND_FEEDBACK = "sound_feedback"
    const val FOCUS_DETAIL = "focus_detail"
    const val VOICE_ENGINE = "voice_engine"
    const val SCREEN_OVERVIEW = "screen_overview"
    const val GESTURE_TEST = "gesture_test"
    const val GRANTHA_PREVIEW = "grantha_preview"
    const val GRANTHA_READER = "grantha_reader"
    const val DEMO_PHONE = "demo_phone"
    const val COMMUNITY = "community"
    const val VERBOSITY = "verbosity"
    const val EXTENSION_BUILDER = "extension_builder"
    const val DIRECT_TOUCH = "direct_touch"
    const val GUIDED_SETUP = "guided_setup"
}

private val secondaryRoutes = setOf(
    Routes.PERMISSIONS,
    Routes.SOUND_FEEDBACK,
    Routes.FOCUS_DETAIL,
    Routes.VOICE_ENGINE,
    Routes.SCREEN_OVERVIEW,
    Routes.GESTURE_TEST,
    Routes.GRANTHA_PREVIEW,
    Routes.GRANTHA_READER,
    Routes.DEMO_PHONE,
    Routes.COMMUNITY,
    Routes.VERBOSITY,
    Routes.EXTENSION_BUILDER,
    Routes.DIRECT_TOUCH,
    Routes.GUIDED_SETUP
)

private data class NavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val primaryTabs = listOf(
    NavTab(Routes.HOME, "Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    NavTab(Routes.LIBRARY, "Granthalu", Icons.Rounded.MenuBook, Icons.Outlined.MenuBook, "nav_library"),
    NavTab(Routes.GESTURES, "Gestures", Icons.Rounded.TouchApp, Icons.Outlined.TouchApp, "nav_gestures"),
    NavTab(Routes.AUTOMATIONS, "Routines", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_routines"),
    NavTab(Routes.CAMERA, "Explore", Icons.Rounded.CameraAlt, Icons.Outlined.CameraAlt, "nav_explore"),
    NavTab(Routes.SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun AppNavigation(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val granthaViewModel: GranthaViewModel = viewModel()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }
    val speechSettings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val speechSettingsLoaded by viewModel.speechSettingsLoaded.collectAsStateWithLifecycle()
    var autoGuidedShown by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(speechSettingsLoaded, speechSettings.guidedSetupCompleted) {
        if (speechSettingsLoaded && !speechSettings.guidedSetupCompleted && !autoGuidedShown) {
            autoGuidedShown = true
            navController.navigate(Routes.GUIDED_SETUP) {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.feedbackMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        granthaViewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Open camera tactile modes automatically when triggered by gesture or voice
    LaunchedEffect(Unit) {
        viewModel.openCameraModeEvents.collect { mode ->
            viewModel.setActiveCameraMode(mode)
            navController.navigate(Routes.CAMERA) {
                launchSingleTop = true
            }
        }
    }

    // Open interactive Screen Overview list when triggered by gesture or voice
    LaunchedEffect(Unit) {
        viewModel.openScreenOverviewEvents.collect {
            navController.navigate(Routes.SCREEN_OVERVIEW) {
                launchSingleTop = true
            }
        }
    }

    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && currentDestination?.route !in secondaryRoutes) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        primaryTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = {
                                    Text(
                                        tab.label,
                                        maxLines = 1,
                                        softWrap = false,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.testTag(tab.testTag)
                            )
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
                if (useRail && currentDestination?.route !in secondaryRoutes) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        primaryTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        composable(Routes.HOME) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                HomeScreen(
                                    viewModel = viewModel,
                                    onOpenCameraMode = { mode ->
                                        viewModel.setActiveCameraMode(mode)
                                        navigateTab(Routes.CAMERA)
                                    },
                                    onOpenPermissions = { navController.navigate(Routes.PERMISSIONS) },
                                    onOpenGestures = { navigateTab(Routes.GESTURES) },
                                    onOpenDemoPhone = { navController.navigate(Routes.DEMO_PHONE) },
                                    onOpenCommunity = { navController.navigate(Routes.COMMUNITY) },
                                    onOpenExtensionBuilder = { navController.navigate(Routes.EXTENSION_BUILDER) },
                                    onOpenDirectTouch = { navController.navigate(Routes.DIRECT_TOUCH) },
                                    onOpenGuidedSetup = { navController.navigate(Routes.GUIDED_SETUP) }
                                )
                            }
                        }
                        composable(Routes.LIBRARY) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                GranthaLibraryScreen(
                                    granthaViewModel = granthaViewModel,
                                    onOpenPreview = { navController.navigate(Routes.GRANTHA_PREVIEW) },
                                    onOpenReader = { navController.navigate(Routes.GRANTHA_READER) }
                                )
                            }
                        }
                        composable(Routes.GRANTHA_PREVIEW) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                GranthaPreviewScreen(
                                    granthaViewModel = granthaViewModel,
                                    onBack = { navController.popBackStack() },
                                    onOpenReader = {
                                        navController.navigate(Routes.GRANTHA_READER) {
                                            popUpTo(Routes.LIBRARY) { inclusive = false }
                                        }
                                    }
                                )
                            }
                        }
                        composable(Routes.GRANTHA_READER) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                GranthaReaderScreen(
                                    granthaViewModel = granthaViewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.GESTURES) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                GesturesScreen(
                                    viewModel = viewModel,
                                    onOpenGestureTest = { navController.navigate(Routes.GESTURE_TEST) }
                                )
                            }
                        }
                        composable(Routes.AUTOMATIONS) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                AutomationsScreen(
                                    viewModel = viewModel,
                                    onOpenExtensionBuilder = { navController.navigate(Routes.EXTENSION_BUILDER) }
                                )
                            }
                        }
                        composable(Routes.CAMERA) {
                            CameraTactileScreen(viewModel = viewModel)
                        }
                        composable(Routes.SETTINGS) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                SettingsScreen(
                                    viewModel = viewModel,
                                    onOpenPermissions = { navController.navigate(Routes.PERMISSIONS) },
                                    onOpenSoundFeedback = { navController.navigate(Routes.SOUND_FEEDBACK) },
                                    onOpenFocusDetail = { navController.navigate(Routes.FOCUS_DETAIL) },
                                    onOpenVerbosity = { navController.navigate(Routes.VERBOSITY) },
                                    onOpenDirectTouch = { navController.navigate(Routes.DIRECT_TOUCH) },
                                    onOpenVoiceEngine = { navController.navigate(Routes.VOICE_ENGINE) },
                                    onOpenScreenOverview = { navController.navigate(Routes.SCREEN_OVERVIEW) },
                                    onOpenGestureTest = { navController.navigate(Routes.GESTURE_TEST) },
                                    onOpenGuidedSetup = { navController.navigate(Routes.GUIDED_SETUP) }
                                )
                            }
                        }
                        composable(Routes.PERMISSIONS) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                PermissionsScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.SOUND_FEEDBACK) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                SoundFeedbackScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.FOCUS_DETAIL) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                FocusDetailScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.VOICE_ENGINE) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                VoiceEngineScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.SCREEN_OVERVIEW) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                ScreenOverviewScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.GESTURE_TEST) {
                            GestureTestScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Routes.DEMO_PHONE) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                DemoPhoneScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.COMMUNITY) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                CommunityEntryScreen(
                                    mainViewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.VERBOSITY) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                VerbositySettingsScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.EXTENSION_BUILDER) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                ExtensionBuilderScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.DIRECT_TOUCH) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                DirectTouchSettingsScreen(
                                    viewModel = viewModel,
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(Routes.GUIDED_SETUP) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                GuidedSetupScreen(
                                    viewModel = viewModel,
                                    onFinish = {
                                        navController.navigate(Routes.HOME) {
                                            popUpTo(Routes.HOME) { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenExtensionBuilder = {
                                        navController.navigate(Routes.EXTENSION_BUILDER) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
