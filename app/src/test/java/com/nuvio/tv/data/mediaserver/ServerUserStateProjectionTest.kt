// Plex: copied from NuvioTV (10ce212e1); KE's projection writes progress through WatchProgressPreferences and
// reads watched items with getAllItems(profileId).
package com.nuvio.tv.data.mediaserver

import com.nuvio.tv.core.tracking.TrackingExternalIds
import com.nuvio.tv.data.local.WatchProgressPreferences
import com.nuvio.tv.data.local.WatchedItemsPreferences
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import io.mockk.coEvery
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerUserStateProjectionTest {
    private val server = fakeServerRepository()
    private val connection = server.second
    private val progressPreferences = mockk<WatchProgressPreferences>(relaxed = true) {
        coEvery { getAllRawEntries(any()) } returns emptyMap()
    }
    private val watchedPreferences = mockk<WatchedItemsPreferences>(relaxed = true)
    private val projection = ServerUserStateProjection(
        catalog = mockk(relaxed = true),
        repository = server.first,
        matcher = mockk(relaxed = true),
        watchProgressPreferences = progressPreferences,
        watchedItemsPreferences = watchedPreferences,
        profileManager = mockk { every { activeProfileId } returns MutableStateFlow(1) },
        playedMemory = mockk(relaxed = true)
    )

    private val seriesId = ServerItemRef(connection.id, FakeServerProvider.SHOW_ID).encode()

    private fun state(episode: Int, played: Boolean, positionMs: Long = 0L, lastPlayed: Long? = 1_000L) = ServerUserState(
        videoId = ServerItemRef(connection.id, "ep$episode").encode(),
        positionMs = positionMs,
        durationMs = 60_000L,
        played = played,
        lastPlayedEpochMs = lastPlayed,
        season = 1,
        episode = episode,
        title = "Episode $episode"
    )

    @Test
    fun importsNothingUntilEnabled() = runBlocking {
        val details = ServerItemDetails(
            meta = meta(seriesId, ServerMediaKind.SERIES, "Show"),
            externalIds = TrackingExternalIds(),
            userStates = listOf(state(1, played = true), state(2, played = false, positionMs = 30_000L))
        )

        projection.apply(details)

        coVerify(exactly = 0) { watchedPreferences.markAsWatchedBatch(any(), any()) }
        coVerify(exactly = 0) { progressPreferences.saveProgressBatch(any(), any()) }
    }

    @Test
    fun mirrorsServerStateIntoLocalHistory() = runBlocking {
        server.first.setImportWatchState(connection.id, true)
        coEvery { watchedPreferences.getAllItems(1) } returns listOf(
            WatchedItem(seriesId, "series", "Show", 1, 2, 1L),
            WatchedItem(seriesId, "series", "Show", 1, 3, 1L),
            WatchedItem("tt1", "series", "Other", 1, 1, 1L)
        )
        every { progressPreferences.getEpisodeProgress(seriesId, 1, 4, 1) } returns flowOf(null)
        every { progressPreferences.getEpisodeProgress(seriesId, 1, 5, 1) } returns flowOf(
            WatchProgress(seriesId, "series", "Show", null, null, null, "v", 1, 5, null, 1L, 2L, lastWatched = 9_000L)
        )
        val details = ServerItemDetails(
            meta = meta(seriesId, ServerMediaKind.SERIES, "Show"),
            externalIds = TrackingExternalIds(),
            userStates = listOf(
                state(1, played = true),
                state(2, played = true),
                state(3, played = false),
                state(4, played = false, positionMs = 30_000L),
                state(5, played = false, positionMs = 10_000L),
                state(6, played = false, positionMs = 10_000L, lastPlayed = null)
            )
        )

        projection.apply(details)

        val marked = slot<List<WatchedItem>>()
        coVerify { watchedPreferences.markAsWatchedBatch(capture(marked), 1) }
        assertEquals(listOf(1 to 1), marked.captured.map { it.season to it.episode })
        coVerify { watchedPreferences.unmarkAsWatchedBatch(seriesId, listOf(1 to 3), 1) }

        val saved = slot<List<WatchProgress>>()
        coVerify { progressPreferences.saveProgressBatch(capture(saved), 1) }
        assertEquals(listOf(4), saved.captured.map { it.episode })
        assertEquals(30_000L, saved.captured.single().position)
        assertEquals(ServerCatalog.baseUrl(connection.id), saved.captured.single().addonBaseUrl)
    }

    @Test
    fun ignoresItemsFromUnknownConnections() = runBlocking {
        val details = ServerItemDetails(
            meta = meta(ServerItemRef("missing", "1").encode(), ServerMediaKind.MOVIE, "Film"),
            externalIds = TrackingExternalIds(),
            userStates = listOf(state(1, played = true))
        )

        projection.apply(details)

        coVerify(exactly = 0) { watchedPreferences.markAsWatchedBatch(any(), any()) }
        coVerify(exactly = 0) { progressPreferences.saveProgressBatch(any(), any()) }
    }
}
