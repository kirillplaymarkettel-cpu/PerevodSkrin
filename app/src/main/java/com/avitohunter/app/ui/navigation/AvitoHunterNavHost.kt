package com.avitohunter.app.ui.navigation

import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.avitohunter.app.R
import com.avitohunter.app.domain.logic.MarketplaceRegistry
import com.avitohunter.app.ui.components.CapsuleNavItem
import com.avitohunter.app.ui.components.FloatingCapsuleNavBar
import com.avitohunter.app.ui.screens.FiltersBlacklistScreen
import com.avitohunter.app.ui.screens.MonitorScreen
import com.avitohunter.app.ui.screens.SettingsScreen
import com.avitohunter.app.ui.screens.TemplatesScreen
import com.avitohunter.app.ui.screens.TrashScreen
import com.avitohunter.app.ui.viewmodel.AvitoBrowserViewModel
import com.avitohunter.app.ui.viewmodel.AvitoWebViewViewModel
import com.avitohunter.app.ui.viewmodel.BrowserMode
import com.avitohunter.app.ui.viewmodel.FiltersBlacklistViewModel
import com.avitohunter.app.ui.viewmodel.MonitorViewModel
import com.avitohunter.app.ui.viewmodel.SettingsViewModel
import com.avitohunter.app.ui.viewmodel.TemplatesViewModel
import com.avitohunter.app.ui.viewmodel.TrashViewModel
import com.avitohunter.app.ui.webview.AvitoBrowserScreen
import com.avitohunter.app.ui.webview.AvitoWebViewScreen

private const val ROUTE_MONITOR = "tab_monitor"
private const val ROUTE_FILTERS = "tab_filters"
private const val ROUTE_TEMPLATES = "tab_templates"
private const val ROUTE_SETTINGS = "tab_settings"
private const val ROUTE_TRASH = "trash"

private const val ARG_LISTING_ID = "listingId"
private const val ROUTE_WEBVIEW_PATTERN = "avito_webview?$ARG_LISTING_ID={$ARG_LISTING_ID}"

private const val ARG_BROWSER_MODE = "mode"
private const val ARG_BROWSER_URL_B64 = "urlB64"
private const val ROUTE_BROWSER_PATTERN = "avito_browser?$ARG_BROWSER_MODE={$ARG_BROWSER_MODE}&$ARG_BROWSER_URL_B64={$ARG_BROWSER_URL_B64}"

private fun webViewRoute(listingId: Long?): String {
    val safeId = listingId?.takeIf { it > 0L } ?: -1L
    return "avito_webview?$ARG_LISTING_ID=$safeId"
}

private fun browserRoute(mode: BrowserMode, rawUrl: String): String {
    val encoded = Base64.encodeToString(
        rawUrl.toByteArray(Charsets.UTF_8),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    )
    return "avito_browser?$ARG_BROWSER_MODE=${mode.name}&$ARG_BROWSER_URL_B64=$encoded"
}

private fun decodeUrl(encoded: String?): String {
    if (encoded.isNullOrBlank()) return MarketplaceRegistry.defaultAdapter().startBrowseUrl
    return runCatching {
        String(Base64.decode(encoded, Base64.URL_SAFE), Charsets.UTF_8)
            .takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }.getOrNull() ?: MarketplaceRegistry.defaultAdapter().startBrowseUrl
}

data class PickedSearchResult(
    val url: String,
    val suggestedTitle: String
)

@Composable
fun AvitoHunterNavHost(
    viewModelFactory: ViewModelProvider.Factory,
    pendingReplyListingId: Long?,
    onPendingReplyConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val monitorViewModel: MonitorViewModel = viewModel(factory = viewModelFactory)
    val filtersViewModel: FiltersBlacklistViewModel = viewModel(factory = viewModelFactory)
    val templatesViewModel: TemplatesViewModel = viewModel(factory = viewModelFactory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = viewModelFactory)
    val trashViewModel: TrashViewModel = viewModel(factory = viewModelFactory)

    var pendingPickedSearch by remember { mutableStateOf<PickedSearchResult?>(null) }

    val navItems = remember {
        listOf(
            CapsuleNavItem(ROUTE_MONITOR, R.string.nav_monitor, Icons.Default.ManageSearch),
            CapsuleNavItem(ROUTE_FILTERS, R.string.nav_filters, Icons.Default.Tune),
            CapsuleNavItem(ROUTE_TEMPLATES, R.string.nav_templates, Icons.Default.ChatBubbleOutline),
            CapsuleNavItem(ROUTE_SETTINGS, R.string.nav_settings, Icons.Default.Settings)
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = navItems.any { it.route == currentRoute }

    LaunchedEffect(pendingReplyListingId) {
        val listingId = pendingReplyListingId ?: return@LaunchedEffect
        onPendingReplyConsumed()
        monitorViewModel.handleNotificationListingId(
            context = context,
            listingId = listingId,
            onOpenWebView = { targetId ->
                navController.navigate(webViewRoute(targetId))
            }
        )
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                FloatingCapsuleNavBar(
                    items = navItems,
                    currentRoute = currentRoute,
                    onSelect = { targetRoute ->
                        if (currentRoute != targetRoute) {
                            navController.navigate(targetRoute) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = ROUTE_MONITOR
            ) {
                composable(ROUTE_MONITOR) {
                    MonitorScreen(
                        viewModel = monitorViewModel,
                        pickedSearchResult = pendingPickedSearch,
                        onPickedSearchConsumed = { pendingPickedSearch = null },
                        onOpenWebViewForListing = { listingId ->
                            navController.navigate(webViewRoute(listingId))
                        },
                        onOpenListingInBrowser = { listingUrl ->
                            navController.navigate(browserRoute(BrowserMode.VIEW_LISTING, listingUrl))
                        },
                        onOpenSearchUrlPicker = {
                            navController.navigate(
                                browserRoute(
                                    BrowserMode.PICK_SEARCH_URL,
                                    MarketplaceRegistry.defaultAdapter().startBrowseUrl
                                )
                            )
                        },
                        onOpenCaptchaSolver = { captchaUrl ->
                            navController.navigate(browserRoute(BrowserMode.SOLVE_CAPTCHA, captchaUrl))
                        },
                        onOpenTrash = {
                            navController.navigate(ROUTE_TRASH)
                        }
                    )
                }

                composable(ROUTE_FILTERS) {
                    FiltersBlacklistScreen(
                        viewModel = filtersViewModel,
                        onOpenTrash = { navController.navigate(ROUTE_TRASH) }
                    )
                }

                composable(ROUTE_TEMPLATES) {
                    TemplatesScreen(
                        viewModel = templatesViewModel,
                        onOpenTrash = { navController.navigate(ROUTE_TRASH) }
                    )
                }

                composable(ROUTE_SETTINGS) {
                    SettingsScreen(
                        viewModel = settingsViewModel,
                        onOpenAvitoLoginWebView = {
                            navController.navigate(webViewRoute(null))
                        },
                        onOpenTrash = { navController.navigate(ROUTE_TRASH) }
                    )
                }

                composable(ROUTE_TRASH) {
                    TrashScreen(
                        viewModel = trashViewModel,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = ROUTE_WEBVIEW_PATTERN,
                    arguments = listOf(
                        navArgument(ARG_LISTING_ID) {
                            type = NavType.LongType
                            defaultValue = -1L
                        }
                    )
                ) { backStackEntry ->
                    val rawId = backStackEntry.arguments?.getLong(ARG_LISTING_ID) ?: -1L
                    val webViewModel: AvitoWebViewViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = viewModelFactory
                    )
                    AvitoWebViewScreen(
                        listingId = rawId.takeIf { it > 0L },
                        viewModel = webViewModel,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = ROUTE_BROWSER_PATTERN,
                    arguments = listOf(
                        navArgument(ARG_BROWSER_MODE) {
                            type = NavType.StringType
                            defaultValue = BrowserMode.VIEW_LISTING.name
                        },
                        navArgument(ARG_BROWSER_URL_B64) {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    )
                ) { backStackEntry ->
                    val modeName = backStackEntry.arguments?.getString(ARG_BROWSER_MODE)
                    val mode = runCatching { BrowserMode.valueOf(modeName.orEmpty()) }
                        .getOrDefault(BrowserMode.VIEW_LISTING)
                    val url = decodeUrl(backStackEntry.arguments?.getString(ARG_BROWSER_URL_B64))
                    val browserVm: AvitoBrowserViewModel = viewModel(
                        viewModelStoreOwner = backStackEntry,
                        factory = viewModelFactory
                    )

                    AvitoBrowserScreen(
                        mode = mode,
                        initialUrl = url,
                        viewModel = browserVm,
                        onSearchUrlPicked = { pickedUrl, suggestedTitle ->
                            pendingPickedSearch = PickedSearchResult(pickedUrl, suggestedTitle)
                            navController.popBackStack()
                        },
                        onCaptchaCookiesCollected = { rawCookies ->
                            monitorViewModel.onCaptchaCookiesCollected(context, rawCookies)
                            navController.popBackStack()
                        },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
