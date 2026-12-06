package com.ak.akonvert.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ak.akonvert.AppContainer
import com.ak.akonvert.IncomingShareRequest
import com.ak.akonvert.ui.components.LiquidGlassBackground
import com.ak.akonvert.ui.components.ShareToConvertDialog
import com.ak.akonvert.ui.components.UpdateDialog
import com.ak.akonvert.ui.screens.files.MyFilesScreen
import com.ak.akonvert.ui.screens.files.MyFilesViewModel
import com.ak.akonvert.ui.screens.history.HistoryScreen
import com.ak.akonvert.ui.screens.history.HistoryViewModel
import com.ak.akonvert.ui.screens.home.HomeScreen
import com.ak.akonvert.ui.screens.home.HomeViewModel
import com.ak.akonvert.ui.screens.settings.SettingsScreen
import com.ak.akonvert.ui.screens.settings.SettingsViewModel
import com.ak.akonvert.ui.screens.splash.SplashIntroScreen
import com.ak.akonvert.ui.screens.tools.ToolDetailScreen
import com.ak.akonvert.ui.screens.tools.ToolsScreen
import com.ak.akonvert.ui.screens.tools.ToolsViewModel
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.update.UpdateViewModel

@Composable
fun AkonvertAppShell(
    appContainer: AppContainer,
    shouldPlayIntro: Boolean,
    incomingShare: IncomingShareRequest? = null,
    onConsumeIncomingShare: () -> Unit = {},
    navController: NavHostController = rememberNavController()
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showChrome = currentRoute != null &&
        currentRoute != AkonvertRoutes.SPLASH &&
        !currentRoute.startsWith("tool_detail")

    val navigateToTab: (TopLevelDestination) -> Unit = { dest ->
        val targetRoute = when (dest) {
            TopLevelDestination.TOOLS -> TopLevelDestination.toolsRoute(null)
            else -> dest.route
        }
        navController.navigate(targetRoute) {
            popUpTo(TopLevelDestination.HOME.route) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors

    val updateViewModel: UpdateViewModel = viewModel(
        factory = UpdateViewModel.Factory(
            updateChecker = appContainer.updateChecker,
            downloadManager = appContainer.apkDownloadManager,
            securityVerifier = appContainer.apkSecurityVerifier,
            apkInstaller = appContainer.apkInstaller,
            settingsRepository = appContainer.settingsRepository,
            installedVersionProvider = { appContainer.installedVersion() }
        )
    )
    val updateUiState by updateViewModel.uiState.collectAsStateWithLifecycle()
    val showUpdateDialog by updateViewModel.showUpdateDialog.collectAsStateWithLifecycle()

    val toolsViewModel: ToolsViewModel = viewModel(
        factory = ToolsViewModel.Factory(
            toolCatalogRepository = appContainer.toolCatalogRepository,
            matchToolsForSharedFilesUseCase = appContainer.matchToolsForSharedFilesUseCase,
            localFileManager = appContainer.localFileManager,
            engineRegistry = appContainer.engineRegistry,
            pdfConversionEngine = appContainer.pdfConversionEngine,
            conversionQueueManager = appContainer.conversionQueueManager
        )
    )
    val sharedPrompt by toolsViewModel.sharedPrompt.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        updateViewModel.checkOnStartup()
    }

    LaunchedEffect(incomingShare?.requestId) {
        val share = incomingShare ?: return@LaunchedEffect
        if (currentRoute == AkonvertRoutes.SPLASH) {
            navController.navigate(TopLevelDestination.HOME.route) {
                popUpTo(AkonvertRoutes.SPLASH) { inclusive = true }
                launchSingleTop = true
            }
        }
        toolsViewModel.handleIncomingShare(share)
        onConsumeIncomingShare()
    }

    val activeSharePrompt = sharedPrompt
    if (activeSharePrompt != null) {
        ShareToConvertDialog(
            prompt = activeSharePrompt,
            onSelectTool = { tool ->
                if (toolsViewModel.selectToolForSharedFiles(tool.id)) {
                    navController.navigate(AkonvertRoutes.toolDetail(tool.id)) {
                        launchSingleTop = true
                    }
                }
            },
            onDismiss = toolsViewModel::dismissSharedPrompt
        )
    }

    if (showUpdateDialog && currentRoute != AkonvertRoutes.SPLASH) {
        val installed = updateViewModel.installedVersion
        UpdateDialog(
            uiState = updateUiState,
            installedVersionName = installed.versionName,
            installedVersionCode = installed.versionCode,
            onUpdateNow = updateViewModel::startUpdateDownload,
            onRetryInstall = updateViewModel::retryInstall,
            onCancelOrLater = updateViewModel::cancelDownloadOrDismiss,
            buildUnknownSourcesIntent = updateViewModel::buildManageUnknownSourcesIntent,
            onPermissionReturned = updateViewModel::onInstallPermissionReturned
        )
    }

    LiquidGlassBackground(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .then(
                            if (currentRoute != null && currentRoute != AkonvertRoutes.SPLASH) {
                                Modifier.statusBarsPadding()
                            } else {
                                Modifier
                            }
                        )
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (showChrome && useRail) {
                            NavigationRail(
                                containerColor = appColors.glassNavSurface,
                                modifier = Modifier
                                    .navigationBarsPadding()
                                    .border(
                                        width = 1.dp,
                                        color = appColors.glassBorderTop.copy(alpha = 0.25f)
                                    )
                            ) {
                                TopLevelDestination.entries.forEach { dest ->
                                    val selected = isTopLevelSelected(navBackStackEntry?.destination, dest)
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateToTab(dest) },
                                        icon = {
                                            Icon(
                                                imageVector = dest.icon,
                                                contentDescription = dest.label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = dest.label,
                                                style = AkonvertTheme.typography.fileMetadata
                                            )
                                        },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = colorScheme.primary,
                                            selectedTextColor = colorScheme.primary,
                                            indicatorColor = colorScheme.primary.copy(alpha = 0.22f),
                                            unselectedIconColor = appColors.textSecondary,
                                            unselectedTextColor = appColors.textSecondary
                                        )
                                    )
                                }
                            }
                        }

                        AkonvertNavHost(
                            navController = navController,
                            appContainer = appContainer,
                            shouldPlayIntro = shouldPlayIntro,
                            updateViewModel = updateViewModel,
                            toolsViewModel = toolsViewModel,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showChrome && !useRail,
                        enter = fadeIn(animationSpec = tween(durationMillis = 240, delayMillis = 180)),
                        exit = fadeOut(animationSpec = tween(durationMillis = 120)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        LiquidGlassFloatingNavBar(
                            currentDestination = navBackStackEntry?.destination,
                            onSelect = navigateToTab
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassFloatingNavBar(
    currentDestination: androidx.navigation.NavDestination?,
    onSelect: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val shapes = AkonvertTheme.shapes

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (appColors.isDark) 18.dp else 12.dp,
                shape = shapes.navDock,
                ambientColor = colorScheme.primary.copy(alpha = 0.22f),
                spotColor = appColors.cyanAccent.copy(alpha = 0.18f)
            )
            .clip(shapes.navDock)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        appColors.glassNavSurface.copy(alpha = 0.94f),
                        appColors.glassSurface.copy(alpha = 0.92f)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        appColors.glassBorderTop,
                        colorScheme.primary.copy(alpha = 0.35f),
                        appColors.cyanAccent.copy(alpha = 0.30f)
                    )
                ),
                shape = shapes.navDock
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TopLevelDestination.entries.forEach { dest ->
            val selected = isTopLevelSelected(currentDestination, dest)
            val tintColor by animateColorAsState(
                targetValue = if (selected) colorScheme.primary else appColors.textSecondary,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "navTint"
            )
            val pillColor by animateColorAsState(
                targetValue = if (selected) {
                    colorScheme.primary.copy(alpha = if (appColors.isDark) 0.22f else 0.14f)
                } else {
                    Color.Transparent
                },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "navPill"
            )
            val interaction = remember { MutableInteractionSource() }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(shapes.chip)
                    .background(pillColor)
                    .then(
                        if (selected) {
                            Modifier.border(
                                1.dp,
                                appColors.cyanAccent.copy(alpha = 0.35f),
                                shapes.chip
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = { onSelect(dest) }
                    )
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = dest.icon,
                    contentDescription = dest.label,
                    tint = if (selected) appColors.cyanAccent else tintColor,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(modifier = Modifier.size(2.dp))
                Text(
                    text = dest.label,
                    style = AkonvertTheme.typography.fileMetadata,
                    color = if (selected) appColors.textPrimary else tintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Clip
                )
            }
        }
    }
}

private fun isTopLevelSelected(
    destination: androidx.navigation.NavDestination?,
    tab: TopLevelDestination
): Boolean {
    return destination?.hierarchy?.any { navDest ->
        val route = navDest.route.orEmpty()
        when (tab) {
            TopLevelDestination.TOOLS -> route.startsWith("tools")
            else -> route == tab.route
        }
    } == true
}

@Composable
private fun AkonvertNavHost(
    navController: NavHostController,
    appContainer: AppContainer,
    shouldPlayIntro: Boolean,
    updateViewModel: UpdateViewModel,
    toolsViewModel: ToolsViewModel,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = AkonvertRoutes.SPLASH,
        modifier = modifier,
        enterTransition = { fadeIn(animationSpec = tween(220)) },
        exitTransition = { fadeOut(animationSpec = tween(220)) }
    ) {
        composable(AkonvertRoutes.SPLASH) {
            SplashIntroScreen(
                shouldPlayIntro = shouldPlayIntro,
                onFinished = {
                    navController.navigate(TopLevelDestination.HOME.route) {
                        popUpTo(AkonvertRoutes.SPLASH) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(TopLevelDestination.HOME.route) {
            val homeViewModel: HomeViewModel = viewModel(
                factory = HomeViewModel.Factory(
                    getHomeDashboardUseCase = appContainer.getHomeDashboardUseCase,
                    localFileManager = appContainer.localFileManager
                )
            )
            HomeScreen(
                viewModel = homeViewModel,
                onCategoryClick = { category ->
                    navController.navigate(TopLevelDestination.toolsRoute(category.id)) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                    }
                },
                onToolClick = { tool ->
                    navController.navigate(AkonvertRoutes.toolDetail(tool.id))
                },
                onOpenMyFiles = {
                    navController.navigate(TopLevelDestination.MY_FILES.route) {
                        launchSingleTop = true
                    }
                },
                onOpenHistory = {
                    navController.navigate(TopLevelDestination.HISTORY.route) {
                        launchSingleTop = true
                    }
                },
                onOpenTools = {
                    navController.navigate(TopLevelDestination.toolsRoute(null)) {
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(
            route = TopLevelDestination.TOOLS.route,
            arguments = listOf(
                navArgument("categoryId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val categoryId = backStackEntry.arguments?.getString("categoryId")
            ToolsScreen(
                viewModel = toolsViewModel,
                initialCategoryId = categoryId,
                onToolSelected = { tool ->
                    navController.navigate(AkonvertRoutes.toolDetail(tool.id))
                }
            )
        }

        composable(
            route = AkonvertRoutes.TOOL_DETAIL,
            arguments = listOf(navArgument("toolId") { type = NavType.StringType })
        ) { backStackEntry ->
            val toolId = backStackEntry.arguments?.getString("toolId").orEmpty()
            ToolDetailScreen(
                toolId = toolId,
                viewModel = toolsViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(TopLevelDestination.HISTORY.route) {
            val historyViewModel: HistoryViewModel = viewModel(
                factory = HistoryViewModel.Factory(
                    historyRepository = appContainer.historyRepository,
                    conversionQueueManager = appContainer.conversionQueueManager
                )
            )
            HistoryScreen(viewModel = historyViewModel)
        }

        composable(TopLevelDestination.MY_FILES.route) {
            val filesViewModel: MyFilesViewModel = viewModel(
                factory = MyFilesViewModel.Factory(appContainer.localFileManager)
            )
            MyFilesScreen(viewModel = filesViewModel)
        }

        composable(TopLevelDestination.SETTINGS.route) {
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    settingsRepository = appContainer.settingsRepository,
                    localFileManager = appContainer.localFileManager
                )
            )
            SettingsScreen(
                viewModel = settingsViewModel,
                updateViewModel = updateViewModel
            )
        }
    }
}
