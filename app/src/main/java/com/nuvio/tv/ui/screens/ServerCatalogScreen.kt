@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nuvio.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.legacyKey
import com.nuvio.tv.ui.components.marquee.FACT_SEPARATOR
import com.nuvio.tv.ui.components.marquee.MarqueeMessage
import com.nuvio.tv.ui.components.posteroptions.PosterOptionsHost
import com.nuvio.tv.ui.components.trailerpreview.LocalTrailerPreviewEnabled
import com.nuvio.tv.ui.screens.home.HeroBackdropState
import com.nuvio.tv.ui.screens.home.LocalFastScrollActive
import com.nuvio.tv.ui.screens.home.MarqueeBreadcrumb
import com.nuvio.tv.ui.screens.home.rememberMarqueeBandBringIntoViewSpec
import com.nuvio.tv.ui.screens.search.DiscoverRowTitle
import com.nuvio.tv.ui.screens.search.GridBandSkeleton
import com.nuvio.tv.ui.screens.search.MarqueeResultsHero
import com.nuvio.tv.ui.screens.search.catalogGridFastScroll
import com.nuvio.tv.ui.screens.search.catalogGridItems
import com.nuvio.tv.ui.screens.search.gridBandGeometry
import com.nuvio.tv.ui.screens.search.rememberCatalogGridBand
import com.nuvio.tv.ui.screens.search.rememberResultsHeroState
import com.nuvio.tv.ui.screens.search.rememberWatchedPredicate
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.localizedContentType

// The band lead is the list's item 0; grid row 0 follows.
private const val SERVER_CATALOG_FIRST_GRID_ITEM = 1

/**
 * Plex: a whole Plex library or a Plex collection as a grid (Phase 3). NuvioTV reuses its See
 * All screen with a ServerCatalogViewModel; KE's See All screen belongs to Search, so this is
 * a copy of it ([CatalogSeeAllScreen]) fed by [ServerCatalogViewModel]: the breadcrumb
 * (Plex › library), the focused title's hero, the row title and the grid band, which pages the
 * library 50 titles at a time as focus nears the end.
 */
@Composable
fun ServerCatalogScreen(
    viewModel: ServerCatalogViewModel,
    onNavigateToDetail: (String, String, String) -> Unit,
    onBackPress: () -> Unit
) {
    val row by viewModel.row.collectAsState()
    val failed by viewModel.failed.collectAsState()
    val landscapeSetting by viewModel.landscapePostersEnabled.collectAsState()
    val isItemWatched = rememberWatchedPredicate(viewModel.watchedMovieIds, viewModel.watchedSeriesIds)

    BackHandler { onBackPress() }

    val catalogRow = row
    val hasItems = catalogRow?.items?.isNotEmpty() == true
    val loading = !failed && (catalogRow == null || (catalogRow.isLoading && catalogRow.items.isEmpty()))

    val listState = rememberLazyListState()
    val band = rememberCatalogGridBand(
        row = catalogRow,
        rowKey = catalogRow?.legacyKey() ?: "server_catalog",
        loading = loading,
        landscapeSetting = landscapeSetting,
        listState = listState,
        firstGridItem = SERVER_CATALOG_FIRST_GRID_ITEM,
        active = hasItems,
        // No header: Back from the grid leaves the screen.
        headerFocusRequester = null,
        isItemWatched = isItemWatched,
        onLoadMore = viewModel::loadMore,
        onPrefetch = { viewModel.prefetchMetaOnFocus(it.id, it.apiType) },
        onLongPress = viewModel.posterOptions::show,
        onOpenDetail = { meta, addonBaseUrl ->
            HeroBackdropState.updateForTitle(meta.id, meta.apiType, meta.backdropUrl)
            onNavigateToDetail(meta.id, meta.apiType, addonBaseUrl)
        }
    )

    val marquee = NuvioTheme.marquee
    val form = band.grid.form
    val geometry = gridBandGeometry(listTop = marquee.topBar.contentTop, form = form, tabRow = false)
    val bandSpec = rememberMarqueeBandBringIntoViewSpec(listState, geometry.bandBottomInset)
    val anchorInsetPx = with(LocalDensity.current) { geometry.bandBottomInset.roundToPx() }
    val hero = rememberResultsHeroState(settledItem = band.settledItem.value)
    val rowTitle = catalogRow?.catalogName ?: stringResource(R.string.catalog_see_all_title_fallback)
    val breadcrumb = listOf(stringResource(R.string.library_tab_plex), rowTitle)

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            hasItems && catalogRow != null -> {
                MarqueeResultsHero(
                    hero = hero,
                    heroBottomInset = geometry.heroBottomInset,
                    heroMaxHeight = geometry.heroMaxHeight,
                    drawTopScrim = true
                )
                DiscoverRowTitle(
                    title = rowTitle,
                    subtitle = listOfNotNull(
                        localizedContentType(catalogRow.apiType).takeIf { it.isNotEmpty() },
                        catalogRow.addonName.takeIf { it.isNotBlank() }
                            ?.let { stringResource(R.string.catalog_see_all_from, it) }
                    ).joinToString(FACT_SEPARATOR),
                    modifier = Modifier.padding(start = NuvioTheme.layout.tvSafeHorizontal, top = geometry.rowTitleTop)
                )
            }
            loading -> GridBandSkeleton(form)
            failed -> MarqueeMessage(
                eyebrow = null,
                title = stringResource(R.string.server_catalog_failed_title),
                body = AnnotatedString(stringResource(R.string.server_catalog_failed_body))
            )
            else -> MarqueeMessage(
                eyebrow = null,
                title = stringResource(R.string.catalog_see_all_empty_title),
                body = AnnotatedString(stringResource(R.string.catalog_see_all_empty_subtitle))
            )
        }
        MarqueeBreadcrumb(breadcrumb)
        if (hasItems) {
            CompositionLocalProvider(
                LocalBringIntoViewSpec provides bandSpec,
                LocalFastScrollActive provides band.isFastScrolling,
                LocalTrailerPreviewEnabled provides true
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = geometry.listTop)
                        .catalogGridFastScroll(band, anchorInsetPx),
                    state = listState,
                    contentPadding = PaddingValues(bottom = geometry.bandBottomInset),
                    verticalArrangement = Arrangement.spacedBy(geometry.itemGap)
                ) {
                    item(key = "server_catalog_band_lead") { Spacer(modifier = Modifier.height(geometry.bandLeadHeight)) }
                    catalogGridItems(band, hero.accent)
                }
            }
        }
    }

    val posterOptionsState by viewModel.posterOptions.state.collectAsState()
    PosterOptionsHost(
        state = posterOptionsState,
        controller = viewModel.posterOptions,
        onNavigateToDetail = { id, itemType, addonBaseUrl ->
            band.onLeavingForDetail()
            onNavigateToDetail(id, itemType, addonBaseUrl)
        }
    )
}
