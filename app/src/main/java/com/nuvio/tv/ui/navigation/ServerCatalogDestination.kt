package com.nuvio.tv.ui.navigation

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import com.nuvio.tv.ui.screens.ServerCatalogScreen
import com.nuvio.tv.ui.screens.ServerCatalogViewModel
import com.nuvio.tv.ui.screens.home.HeroBackdropState

/**
 * Plex: the screen for a Plex collection or a whole Plex library (from NuvioTV
 * ui/navigation/ServerCatalogDestination.kt). It reuses an existing route (Details for a
 * collection, See All for a library), so no new route is registered; the view model reads
 * that route's arguments.
 */
@Composable
internal fun ServerCatalogDestination(
    navController: NavHostController,
    backStackEntry: NavBackStackEntry
) {
    val viewModel: ServerCatalogViewModel = hiltViewModel(backStackEntry)
    ServerCatalogScreen(
        viewModel = viewModel,
        onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
            val heroBackdrop = HeroBackdropState.consumeForTitle(itemId, itemType)
            navController.navigate(
                Screen.Detail.createRoute(itemId, itemType, addonBaseUrl.takeIf { it.isNotBlank() }, heroBackdropUrl = heroBackdrop)
            )
        },
        onBackPress = { navController.popBackStack() }
    )
}
