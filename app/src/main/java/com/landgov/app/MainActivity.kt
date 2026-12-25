package com.landgov.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.landgov.app.data.auth.authStateFlow
import com.landgov.app.data.device.DeviceHelpers
import com.landgov.app.data.model.UserRole
import com.landgov.app.data.remote.FirestoreBlockchainRepository
import com.landgov.app.data.remote.FirestoreLandGovRepository
import com.landgov.app.ui.components.OfflineStatusBanner
import com.landgov.app.ui.navigation.*
import com.landgov.app.ui.screens.*
import com.landgov.app.ui.theme.LandGovTheme
import com.landgov.app.ui.viewmodel.BlockchainViewModel
import com.landgov.app.ui.viewmodel.LandGovViewModel
import com.landgov.app.ui.viewmodel.ThemeViewModel
import com.landgov.app.ui.viewmodel.UiState

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val context = LocalContext.current
            val windowSizeClass = calculateWindowSizeClass(this@MainActivity)
            val useNavRail = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact

            val themeViewModel: ThemeViewModel = viewModel(
                factory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T =
                        ThemeViewModel(context.applicationContext) as T
                }
            )
            val isDarkMode by themeViewModel.isDarkMode.collectAsStateWithLifecycle()

            val currentUser by remember { Firebase.auth.authStateFlow() }
                .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

            LandGovTheme(darkTheme = isDarkMode) {
                var unauthStep by remember { mutableStateOf("SPLASH") }

                LaunchedEffect(currentUser) {
                    if (currentUser != null && unauthStep == "SPLASH") {
                        unauthStep = "ONBOARDING"
                    }
                }

                if (currentUser == null) {
                    when (unauthStep) {
                        "SPLASH" -> SplashScreen(onFinished = { unauthStep = "ONBOARDING" })
                        "ONBOARDING" -> OnboardingScreen(
                            onGetStarted = { unauthStep = "AUTH" },
                            onLogin = { unauthStep = "AUTH" }
                        )
                        else -> AuthScreen(
                            onAuthSuccess = { /* authStateFlow updates automatically */ },
                            onBackToOnboarding = { unauthStep = "ONBOARDING" }
                        )
                    }
                } else {
                    val uid = currentUser!!.uid
                    key(uid) {
                        val landGovViewModel: LandGovViewModel = viewModel(
                            key = "landgov_$uid",
                            factory = object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                                    LandGovViewModel(
                                        repository = FirestoreLandGovRepository(context.applicationContext),
                                        currentUserId = uid
                                    ) as T
                            }
                        )
                        val blockchainViewModel: BlockchainViewModel = viewModel(
                            key = "blockchain_$uid",
                            factory = object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                                    BlockchainViewModel(
                                        repository = FirestoreBlockchainRepository(context.applicationContext)
                                    ) as T
                            }
                        )

                        LandGovSignedInShell(
                            landGovViewModel = landGovViewModel,
                            blockchainViewModel = blockchainViewModel,
                            isDarkMode = isDarkMode,
                            useNavRail = useNavRail,
                            onToggleTheme = { themeViewModel.toggleDarkMode() }
                        )
                    }
                }
            }
        }
    }
}

private data class TopNavItem(
    val labelRes: Int,
    val icon: ImageVector,
    val route: Any,
    val testTag: String
)

@Composable
private fun LandGovSignedInShell(
    landGovViewModel: LandGovViewModel,
    blockchainViewModel: BlockchainViewModel,
    isDarkMode: Boolean,
    useNavRail: Boolean,
    onToggleTheme: () -> Unit
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val isConnected by remember { DeviceHelpers.observeNetworkConnectivity(context) }
        .collectAsStateWithLifecycle(initialValue = true)

    val userProfileState by landGovViewModel.userProfile.collectAsStateWithLifecycle()
    val landRecordsState by landGovViewModel.landRecordsState.collectAsStateWithLifecycle()
    val applications by landGovViewModel.applications.collectAsStateWithLifecycle()
    val documents by landGovViewModel.documents.collectAsStateWithLifecycle()
    val complaints by landGovViewModel.complaints.collectAsStateWithLifecycle()
    val bannerMessage by landGovViewModel.bannerMessage.collectAsStateWithLifecycle()

    LaunchedEffect(userProfileState) {
        val profile = (userProfileState as? UiState.Success)?.data
        blockchainViewModel.setActiveUser(profile)
    }

    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            landGovViewModel.clearBanner()
        }
    }

    val role = (userProfileState as? UiState.Success)?.data?.role ?: UserRole.CITIZEN
    val navItems = remember(role) {
        buildList {
            add(TopNavItem(R.string.nav_home, Icons.Filled.Home, HomeRoute, "nav_home"))
            add(TopNavItem(R.string.nav_map, Icons.Filled.Map, GisMapRoute(), "nav_map"))
            add(TopNavItem(R.string.nav_search, Icons.Filled.Search, SearchRoute, "nav_search"))
            if (role != UserRole.OFFICIAL) {
                add(TopNavItem(R.string.nav_services, Icons.Filled.VerifiedUser, CitizenServicesRoute(), "nav_services"))
            }
            add(TopNavItem(R.string.nav_ledger, Icons.Filled.AccountTree, BlockchainLedgerRoute, "nav_ledger"))
            if (role == UserRole.OFFICIAL) {
                add(TopNavItem(R.string.nav_official, Icons.Filled.AdminPanelSettings, OfficialPortalRoute, "nav_official"))
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination
    val isDetailOrProfile = currentDest?.hasRoute<LandDetailRoute>() == true ||
        currentDest?.hasRoute<ProfileRoute>() == true

    fun navigateTopLevel(destRoute: Any) {
        fun matchesRoute(dest: androidx.navigation.NavDestination?): Boolean = when (destRoute) {
            is HomeRoute -> dest?.hasRoute<HomeRoute>() == true
            is GisMapRoute -> dest?.hasRoute<GisMapRoute>() == true
            is SearchRoute -> dest?.hasRoute<SearchRoute>() == true
            is CitizenServicesRoute -> dest?.hasRoute<CitizenServicesRoute>() == true
            is BlockchainLedgerRoute -> dest?.hasRoute<BlockchainLedgerRoute>() == true
            is OfficialPortalRoute -> dest?.hasRoute<OfficialPortalRoute>() == true
            else -> false
        }

        if (matchesRoute(currentDest)) return

        // Only pop when the destination is genuinely present in the back stack; calling
        // popBackStack<T>() when absent causes Navigation 2.9 to pass its hashed route ID
        // to Resources.getResourceName(), logging "No package ID .. found for resource ID".
        val isInBackStack = navController.currentBackStack.value.any { matchesRoute(it.destination) }
        if (isInBackStack) {
            val poppedToExisting = when (destRoute) {
                is HomeRoute -> navController.popBackStack<HomeRoute>(inclusive = false)
                is GisMapRoute -> navController.popBackStack<GisMapRoute>(inclusive = false)
                is SearchRoute -> navController.popBackStack<SearchRoute>(inclusive = false)
                is CitizenServicesRoute -> navController.popBackStack<CitizenServicesRoute>(inclusive = false)
                is BlockchainLedgerRoute -> navController.popBackStack<BlockchainLedgerRoute>(inclusive = false)
                is OfficialPortalRoute -> navController.popBackStack<OfficialPortalRoute>(inclusive = false)
                else -> false
            }
            if (poppedToExisting) return
        }

        // Never restore stale child routes (like a pushed GIS Map or Detail screen) when switching tabs.
        navController.navigate(destRoute) {
            popUpTo<HomeRoute> {
                saveState = false
            }
            launchSingleTop = true
            restoreState = false
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (!useNavRail && !isDetailOrProfile) {
                NavigationBar {
                    navItems.forEach { item ->
                        val selected = when (item.route) {
                            is HomeRoute -> currentDest?.hasRoute<HomeRoute>() == true
                            is GisMapRoute -> currentDest?.hasRoute<GisMapRoute>() == true
                            is SearchRoute -> currentDest?.hasRoute<SearchRoute>() == true
                            is CitizenServicesRoute -> currentDest?.hasRoute<CitizenServicesRoute>() == true
                            is BlockchainLedgerRoute -> currentDest?.hasRoute<BlockchainLedgerRoute>() == true
                            is OfficialPortalRoute -> currentDest?.hasRoute<OfficialPortalRoute>() == true
                            else -> false
                        }
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateTopLevel(item.route) },
                            icon = { Icon(item.icon, contentDescription = stringResource(item.labelRes)) },
                            label = { Text(stringResource(item.labelRes), maxLines = 1) },
                            modifier = Modifier.testTag(item.testTag)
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
            if (useNavRail && !isDetailOrProfile) {
                NavigationRail {
                    navItems.forEach { item ->
                        val selected = when (item.route) {
                            is HomeRoute -> currentDest?.hasRoute<HomeRoute>() == true
                            is GisMapRoute -> currentDest?.hasRoute<GisMapRoute>() == true
                            is SearchRoute -> currentDest?.hasRoute<SearchRoute>() == true
                            is CitizenServicesRoute -> currentDest?.hasRoute<CitizenServicesRoute>() == true
                            is BlockchainLedgerRoute -> currentDest?.hasRoute<BlockchainLedgerRoute>() == true
                            is OfficialPortalRoute -> currentDest?.hasRoute<OfficialPortalRoute>() == true
                            else -> false
                        }
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(item.route) },
                            icon = { Icon(item.icon, contentDescription = stringResource(item.labelRes)) },
                            label = { Text(stringResource(item.labelRes), maxLines = 1) },
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                OfflineStatusBanner(isOffline = !isConnected)

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    enterTransition = { fadeIn(animationSpec = tween(150)) },
                    exitTransition = { fadeOut(animationSpec = tween(120)) },
                    popEnterTransition = { fadeIn(animationSpec = tween(150)) },
                    popExitTransition = { fadeOut(animationSpec = tween(120)) },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    composable<HomeRoute> {
                        HomeDashboardScreen(
                            userProfileState = userProfileState,
                            landRecordsState = landRecordsState,
                            applicationsCount = applications.size,
                            documentsCount = documents.size,
                            complaintsCount = complaints.size,
                            recentApplications = applications,
                            recentDocuments = documents,
                            isDarkMode = isDarkMode,
                            onToggleTheme = onToggleTheme,
                            onOpenGisMap = { parcelId ->
                                navController.navigate(GisMapRoute(focusedParcelId = parcelId))
                            },
                            onOpenSearch = { navigateTopLevel(SearchRoute) },
                            onOpenServicesTab = { tabIdx ->
                                navController.navigate(CitizenServicesRoute(initialTab = tabIdx))
                            },
                            onOpenOfficialPortal = { navigateTopLevel(OfficialPortalRoute) },
                            onOpenBlockchainLedger = { navigateTopLevel(BlockchainLedgerRoute) },
                            onOpenProfile = { navController.navigate(ProfileRoute) },
                            onOpenDetail = { id -> navController.navigate(LandDetailRoute(id)) }
                        )
                    }

                    composable<GisMapRoute>(
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None }
                    ) { entry ->
                        val args = entry.toRoute<GisMapRoute>()
                        GisMapScreen(
                            landRecordsState = landRecordsState,
                            focusedParcelId = args.focusedParcelId,
                            onOpenDetail = { id -> navController.navigate(LandDetailRoute(id)) }
                        )
                    }

                    composable<SearchRoute> {
                        LandRecordSearchScreen(
                            landRecordsState = landRecordsState,
                            onOpenDetail = { id -> navController.navigate(LandDetailRoute(id)) },
                            onOpenMap = { parcelId ->
                                navController.navigate(GisMapRoute(focusedParcelId = parcelId))
                            }
                        )
                    }

                    composable<LandDetailRoute> { entry ->
                        val args = entry.toRoute<LandDetailRoute>()
                        LandDetailsScreen(
                            recordId = args.recordId,
                            viewModel = landGovViewModel,
                            onBack = { navController.popBackStack() },
                            onOpenMap = { id -> navController.navigate(GisMapRoute(focusedParcelId = id)) },
                            onOpenServicesTab = { tab, propId ->
                                navController.navigate(CitizenServicesRoute(initialTab = tab, initialPropertyId = propId))
                            }
                        )
                    }

                    composable<CitizenServicesRoute> { entry ->
                        val args = entry.toRoute<CitizenServicesRoute>()
                        CitizenServicesScreen(
                            initialTab = args.initialTab,
                            initialPropertyId = args.initialPropertyId,
                            viewModel = landGovViewModel
                        )
                    }

                    composable<OfficialPortalRoute> {
                        OfficialPortalScreen(viewModel = landGovViewModel)
                    }

                    composable<BlockchainLedgerRoute> {
                        BlockchainRegistryScreen(
                            viewModel = blockchainViewModel
                        )
                    }

                    composable<ProfileRoute> {
                        ProfileScreen(
                            viewModel = landGovViewModel,
                            isDarkMode = isDarkMode,
                            onToggleTheme = onToggleTheme,
                            onOpenSearch = { navigateTopLevel(SearchRoute) },
                            onOpenServicesTab = { tab -> navController.navigate(CitizenServicesRoute(initialTab = tab)) },
                            onOpenOfficialPortal = { navigateTopLevel(OfficialPortalRoute) },
                            onOpenOnboarding = { navController.navigate(OnboardingTourRoute) },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<OnboardingTourRoute> {
                        OnboardingScreen(
                            onGetStarted = { navController.popBackStack() },
                            onLogin = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
