// Plex: copied from NuvioTV ui/screens/settings/MediaServersViewModel.kt (10ce212e1) and trimmed to Plex:
// no password sign-in (Jellyfin/Emby), no Silo. The catalog-metadata and watch-state switches came back in Phase 4.
package com.nuvio.tv.ui.screens.settings.plex

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.mediaserver.ServerFailure
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.ServersUiState
import com.nuvio.tv.data.mediaserver.plex.PlexProvider
import com.nuvio.tv.data.mediaserver.serverFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The Plex rows in Settings › Integration: the signed-in Plex servers of this Nuvio profile, and the sign-in flow. */
@HiltViewModel
class PlexSettingsViewModel @Inject constructor(
    private val repository: ServerRepository
) : ViewModel() {
    /** Only Plex connections; the repository could hold other kinds if more providers are ported later. */
    val uiState: StateFlow<ServersUiState> = repository.uiState
        .map(::plexOnly)
        .stateIn(viewModelScope, SharingStarted.Eagerly, plexOnly(repository.uiState.value))

    private val mutableRefreshing = MutableStateFlow<String?>(null)

    /** The connection whose libraries are being fetched again, if any. */
    val refreshing: StateFlow<String?> = mutableRefreshing.asStateFlow()

    val signIn: PlexSignInFlow by lazy { PlexSignInFlow(repository, viewModelScope) }

    init {
        repository.ensureLoaded()
    }

    fun refreshLibraries(connectionId: String, onFailure: (ServerFailure) -> Unit) {
        if (mutableRefreshing.value != null) return
        mutableRefreshing.value = connectionId
        viewModelScope.launch {
            try {
                repository.refreshLibraries(connectionId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onFailure(error.serverFailure())
            } finally {
                mutableRefreshing.value = null
            }
        }
    }

    fun setEnabled(connectionId: String, enabled: Boolean) = repository.setEnabled(connectionId, enabled)

    fun setCatalogMetadata(connectionId: String, enabled: Boolean) = repository.setCatalogMetadata(connectionId, enabled)

    fun setImportWatchState(connectionId: String, enabled: Boolean) = repository.setImportWatchState(connectionId, enabled)

    fun setLibrarySelected(connectionId: String, libraryId: String, selected: Boolean) =
        repository.setLibrarySelected(connectionId, libraryId, selected)

    fun remove(connectionId: String) = repository.remove(connectionId)

    override fun onCleared() {
        signIn.close()
    }

    private fun plexOnly(state: ServersUiState): ServersUiState {
        val connections = state.connections.filter { it.providerId == PlexProvider.ID }
        val ids = connections.mapTo(HashSet()) { it.id }
        return state.copy(connections = connections, failures = state.failures.filterKeys { it in ids })
    }
}
