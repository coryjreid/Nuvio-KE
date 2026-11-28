package com.nuvio.tv.ui.screens

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.WatchedSeriesStateHolder
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.mergeCatalogPage
import com.nuvio.tv.domain.model.nextCatalogSkip
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.components.MetaFocusPrefetcher
import com.nuvio.tv.ui.components.posteroptions.PosterOptionsController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Plex: one whole Plex library or collection as a grid (Phase 3). From NuvioTV
 * ui/screens/ServerCatalogViewModel.kt; KE additions: the card shape setting, the watched
 * ticks, poster options and the focus prefetch, which KE's grid band takes.
 *
 * Opened two ways (see NuvioNavHost): a Plex collection's Details route (itemId is a server
 * id, itemType "collection"), or a Plex shelf's See all (addonId "server.<connection>",
 * catalogId the library).
 */
@HiltViewModel
class ServerCatalogViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val serverCatalog: ServerCatalog,
    layoutPreferenceDataStore: LayoutPreferenceDataStore,
    watchProgressRepository: WatchProgressRepository,
    watchedSeriesStateHolder: WatchedSeriesStateHolder,
    private val metaPrefetcher: MetaFocusPrefetcher,
    val posterOptions: PosterOptionsController
) : ViewModel() {
    private val collection = ServerItemRef.parse(savedStateHandle.get<String>("itemId"))
    private val connectionId = savedStateHandle.get<String>("addonId")?.let(ServerCatalog::connectionIdFromAddonId)
    private val catalogId = savedStateHandle.get<String>("catalogId")
    private val _row = MutableStateFlow<CatalogRow?>(null)
    private val _failed = MutableStateFlow(false)
    val row: StateFlow<CatalogRow?> = _row.asStateFlow()
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    val landscapePostersEnabled: StateFlow<Boolean> = layoutPreferenceDataStore.modernLandscapePostersEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val watchedMovieIds: StateFlow<Set<String>> = watchProgressRepository.observeWatchedMovieIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val watchedSeriesIds: StateFlow<Set<String>> = watchedSeriesStateHolder.fullyWatchedSeriesIds

    init {
        posterOptions.bind(viewModelScope)
        metaPrefetcher.bind(viewModelScope)
        viewModelScope.launch {
            _row.value = loadOrNull {
                when {
                    collection != null -> serverCatalog.collectionRow(collection)
                    connectionId != null && catalogId != null -> serverCatalog.row(connectionId, catalogId)
                    else -> null
                }
            }
            _failed.value = _row.value == null
        }
    }

    fun prefetchMetaOnFocus(id: String, type: String) = metaPrefetcher.prefetchOnFocus(id, type)

    fun loadMore() {
        val current = _row.value ?: return
        if (current.isLoading || !current.hasMore) return
        _row.value = current.copy(isLoading = true)
        viewModelScope.launch {
            val page = loadOrNull { serverCatalog.page(current, current.nextCatalogSkip()) }
            _row.update { row ->
                row ?: return@update null
                page?.let(row::mergeCatalogPage)?.copy(isLoading = false) ?: row.copy(isLoading = false, hasMore = false)
            }
        }
    }

    private suspend fun loadOrNull(block: suspend () -> CatalogRow?): CatalogRow? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
}
