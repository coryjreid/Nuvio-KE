// Plex: copied from NuvioTV data/mediaserver/ServerUserStateProjection.kt (10ce212e1), adapted to KE's stores:
// progress goes straight into WatchProgressPreferences.saveProgressBatch (KE's repository has no batch save,
// and NuvioTV's call passed syncRemote = false, which writes only local storage too), and the watched reads
// use WatchedItemsPreferences.getAllItems(profileId) (KE has no profile-aware flows for them).
package com.nuvio.tv.data.mediaserver

import android.util.Log
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.WatchProgressPreferences
import com.nuvio.tv.data.local.WatchedItemsPreferences
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Copies a server title's watched marks and in-progress positions into this profile's local history, when the
 * connection's "Import watch progress" switch is on: each time a Plex title's details load, and (KE-only,
 * [refresh]) each time any details page opens, including addon titles found on a server with "Use addon
 * metadata" on. It writes local storage only: nothing is pushed back to the server, so an import can't start a
 * sync loop.
 */
@Singleton
class ServerUserStateProjection @Inject constructor(
    private val catalog: ServerCatalog,
    private val repository: ServerRepository,
    private val matcher: ServerMatcher,
    private val watchProgressPreferences: WatchProgressPreferences,
    private val watchedItemsPreferences: WatchedItemsPreferences,
    private val profileManager: ProfileManager,
    private val playedMemory: ServerPlayedMemory
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {
        scope.launch {
            catalog.detailsLoaded.collect { details ->
                try {
                    apply(details)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Unable to apply server user state", error)
                }
            }
        }
    }

    suspend fun apply(details: ServerItemDetails) {
        val meta = details.meta
        val ref = ServerItemRef.parse(meta.id) ?: return
        val connection = repository.connection(ref.connectionId)?.takeIf { it.importWatchState } ?: return
        applyStates(meta, details.userStates, ServerCatalog.baseUrl(connection.id), canUnmark = { true }) { it.videoId }
    }

    /**
     * Plex: KE-only. Called once each time a details page opens. A Plex title is read from the server again (the
     * page itself may come from a 60-second cache, which would skip the import). An addon title is looked up on
     * every server with both "Use addon metadata" and "Import watch progress" on, and the match's state is
     * imported under the addon id. For addon titles a Plex "unwatched" clears the local mark only when Plex reported
     * that item watched before ([ServerPlayedMemory]), so a mark from addon viewing or the Nuvio account that never
     * reached Plex is kept. When several server items match, an item counts as watched if any of them is.
     * KE-only for both kinds of title: an unwatch also removes a completed progress entry, and an unplayed Plex item
     * with a resume position (a rewatch in progress) doesn't clear a mark.
     */
    suspend fun refresh(meta: Meta) {
        try {
            val ref = ServerItemRef.parse(meta.id)
            if (ref != null) {
                repository.connection(ref.connectionId)?.takeIf { it.enabled && it.importWatchState } ?: return
                apply(repository.call(ref.connectionId) { provider, session -> provider.details(session, ref.itemId) })
                return
            }
            refreshCatalogTitle(meta)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Refreshing server state for ${meta.id} failed", error)
        }
    }

    private suspend fun refreshCatalogTitle(meta: Meta) {
        val isSeries = meta.type == ContentType.SERIES
        val kind = when (meta.type) {
            ContentType.SERIES -> ServerMediaKind.SERIES
            ContentType.MOVIE -> ServerMediaKind.MOVIE
            else -> return
        }
        val connections = repository.enabledConnections()
            .filter { it.importWatchState && it.useCatalogMetadata && matcher.supports(it, kind) }
        if (connections.isEmpty()) return
        val request = (if (isSeries) matcher.request(meta.apiType, meta.id, 0, 0) else matcher.request(meta.apiType, meta.id, null, null))
            ?.copy(season = null, episode = null)
            ?: return
        val episodeVideoIds = meta.videos
            .filter { it.season != null && it.episode != null }
            .associate { (it.season!! to it.episode!!) to it.id }
        val matched = connections.flatMap { connection ->
            matcher.matchTitle(connection, request, forceRefresh = false).flatMap { ref ->
                repository.call(connection.id) { provider, session -> provider.details(session, ref.itemId) }.userStates
            }
        }
        if (matched.isEmpty()) return
        // One state per movie or episode: watched if any match is watched, else the most recently played one.
        val states = matched
            .filter { !isSeries || (it.season != null && it.episode != null) }
            .groupBy { it.memoryKey(isSeries) }
            .values
            .map { group -> group.firstOrNull { it.played } ?: group.maxBy { it.lastPlayedEpochMs ?: 0L } }
        val profileId = profileManager.activeProfileId.value
        val playedBefore = playedMemory.played(profileId, meta.id)
        applyStates(meta, states, addonBaseUrl = null, canUnmark = { it.memoryKey(isSeries) in playedBefore }) { state ->
            if (!isSeries) {
                meta.id
            } else {
                val season = state.season ?: 0
                val episode = state.episode ?: 0
                episodeVideoIds[season to episode] ?: "${meta.id}:$season:$episode"
            }
        }
        val (played, unplayed) = states.partition { it.played }
        playedMemory.update(
            profileId,
            meta.id,
            played = played.mapTo(HashSet()) { it.memoryKey(isSeries) },
            // A rewatch in progress (unplayed with a position) keeps what Plex reported before.
            unplayed = unplayed.filter { it.positionMs == 0L }.mapTo(HashSet()) { it.memoryKey(isSeries) }
        )
    }

    private fun ServerUserState.memoryKey(isSeries: Boolean) = if (isSeries) "$season:$episode" else "movie"

    private suspend fun applyStates(
        meta: Meta,
        userStates: List<ServerUserState>,
        addonBaseUrl: String?,
        canUnmark: (ServerUserState) -> Boolean,
        videoIdFor: (ServerUserState) -> String
    ) {
        val isSeries = meta.type == ContentType.SERIES
        val profileId = profileManager.activeProfileId.value

        val progress = userStates
            .filter { !it.played && it.positionMs > 0L && it.durationMs > 0L && it.lastPlayedEpochMs != null }
            .filter { !isSeries || (it.season != null && it.episode != null) }
            .map { it.toProgress(meta, isSeries, addonBaseUrl, videoIdFor(it)) }
            .filter { isNewer(it, isSeries, profileId) }
        watchProgressPreferences.saveProgressBatch(progress, profileId = profileId)

        val states = userStates.filter { !isSeries || (it.season != null && it.episode != null) }
        val localItems = watchedItemsPreferences.getAllItems(profileId).filter { it.contentId == meta.id }
        // Plex: KE marks a title watched with a watched item and a completed progress entry, and either one shows it
        // as watched, so both count here and an unwatch removes both.
        val completed = watchProgressPreferences.getAllRawEntries(profileId).values
            .filter { it.contentId == meta.id && it.isCompleted() }
        val watchedEpisodes = if (isSeries) {
            localItems.mapNotNullTo(HashSet()) { item -> item.season?.let { s -> item.episode?.let { e -> s to e } } }
        } else {
            emptySet()
        }
        val completedEpisodes = if (isSeries) {
            completed.mapNotNullTo(HashSet()) { entry -> entry.season?.let { s -> entry.episode?.let { e -> s to e } } }
        } else {
            emptySet()
        }
        val movieWatched = !isSeries && localItems.any { it.season == null && it.episode == null }
        val movieCompleted = !isSeries && completed.any { it.season == null && it.episode == null }
        fun ServerUserState.isCompletedLocally(): Boolean =
            if (isSeries) (season!! to episode!!) in completedEpisodes else movieCompleted
        fun ServerUserState.isWatchedLocally(): Boolean =
            (if (isSeries) (season!! to episode!!) in watchedEpisodes else movieWatched) || isCompletedLocally()

        val (played, unplayed) = states.partition { it.played }
        watchedItemsPreferences.markAsWatchedBatch(
            played.filterNot { it.isWatchedLocally() }.map { it.toWatchedItem(meta, isSeries) },
            profileId
        )
        // Plex reports an item with a resume position as unplayed even after it was watched (a rewatch in progress),
        // so only an item with no position counts as unwatched.
        val unwatched = unplayed.filter { it.positionMs == 0L && it.isWatchedLocally() && canUnmark(it) }
        if (isSeries) {
            watchedItemsPreferences.unmarkAsWatchedBatch(meta.id, unwatched.map { it.season!! to it.episode!! }, profileId)
            watchProgressPreferences.removeProgressBatch(
                meta.id,
                unwatched.filter { it.isCompletedLocally() }.map { it.season!! to it.episode!! },
                profileId
            )
        } else if (unwatched.isNotEmpty()) {
            watchedItemsPreferences.unmarkAsWatched(meta.id, profileId = profileId)
            if (movieCompleted) watchProgressPreferences.removeProgress(meta.id, profileId = profileId)
        }
        val marked = played.count { !it.isWatchedLocally() }
        if (progress.isNotEmpty() || marked > 0 || unwatched.isNotEmpty()) {
            Log.i(TAG, "Imported ${progress.size} in progress, $marked watched, ${unwatched.size} unwatched for ${meta.id}")
        }
    }

    private suspend fun isNewer(progress: WatchProgress, isSeries: Boolean, profileId: Int): Boolean {
        val existing = if (isSeries) {
            watchProgressPreferences.getEpisodeProgress(progress.contentId, progress.season ?: 0, progress.episode ?: 0, profileId).first()
        } else {
            watchProgressPreferences.getProgress(progress.contentId, profileId).first()
        }
        return existing == null || existing.lastWatched < progress.lastWatched
    }

    private fun ServerUserState.toProgress(meta: Meta, isSeries: Boolean, addonBaseUrl: String?, videoId: String) = WatchProgress(
        contentId = meta.id,
        contentType = meta.apiType,
        name = meta.name,
        poster = meta.poster,
        backdrop = meta.background,
        logo = meta.logo,
        videoId = videoId,
        season = season.takeIf { isSeries },
        episode = episode.takeIf { isSeries },
        episodeTitle = title.takeIf { isSeries },
        position = positionMs,
        duration = durationMs,
        lastWatched = lastPlayedEpochMs ?: 0L,
        addonBaseUrl = addonBaseUrl
    )

    private fun ServerUserState.toWatchedItem(meta: Meta, isSeries: Boolean) = WatchedItem(
        contentId = meta.id,
        contentType = meta.apiType,
        title = meta.name,
        season = season.takeIf { isSeries },
        episode = episode.takeIf { isSeries },
        watchedAt = lastPlayedEpochMs ?: System.currentTimeMillis(),
        poster = meta.poster
    )

    private companion object {
        const val TAG = "ServerUserState"
    }
}
