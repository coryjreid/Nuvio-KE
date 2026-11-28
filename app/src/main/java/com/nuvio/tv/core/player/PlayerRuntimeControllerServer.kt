package com.nuvio.tv.core.player

import android.widget.Toast
import com.nuvio.tv.R
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.data.mediaserver.ServerPlaybackSession
import com.nuvio.tv.data.mediaserver.serverPlaybackMessageRes
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.enabledAddons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Plex: the player's side of media-server playback. From NuvioTV
// ui/screens/player/PlayerRuntimeControllerServer.kt (10ce212e1), trimmed for Phase 2:
// reporting, resume point, preparing in-player picks, direct-play fallback. The audio and
// subtitle switching for transcodes and the stats line are not ported yet.
//
// A stream is a server stream when ServerPlayback prepared its url ([isServerStream]); nothing
// else in the player has to carry a flag.

/**
 * Reports the player to its server once a second for the player's lifetime. Its own loop, not KE's
 * progress job: KE stops that job while paused (mpv), which hid every pause and resume from Plex.
 * Does nothing while the stream isn't a server stream.
 */
internal fun PlayerRuntimeController.startServerReporting() {
    if (serverReportJob != null) return
    serverReportJob = scope.launch {
        while (isActive) {
            reportServerPlayback()
            delay(SERVER_REPORT_INTERVAL_MS)
        }
    }
}

/** Sends the player's state to the server: now playing, pause, seek, progress, stop at the end. */
internal fun PlayerRuntimeController.reportServerPlayback() {
    val url = currentStreamUrl
    if (url != reportedServerUrl) {
        serverPlayback.stop(reportedServerUrl)
        reportedServerUrl = url.takeIf(serverPlayback::isServerSource)
    }
    val reported = reportedServerUrl ?: return
    val state = _uiState.value
    serverPlayback.onPlaybackSnapshot(
        url = reported,
        positionMs = _playbackTimeline.value.currentPosition,
        isPlaying = state.isPlaying,
        isLoading = state.isBuffering,
        isEnded = state.playbackEnded
    )
}

/** Tells the server playback stopped, so it leaves "now playing". Every exit path must reach this. */
internal fun PlayerRuntimeController.stopServerPlayback() {
    serverPlayback.stop(reportedServerUrl ?: currentStreamUrl)
    reportedServerUrl = null
}

internal val PlayerRuntimeController.isServerStream: Boolean
    get() = serverPlayback.isServerSource(currentStreamUrl)

/**
 * The resume point: the server's, when it is newer than Nuvio's [saved] one (watched on another
 * Plex app since). Waits at most [SERVER_RESUME_TIMEOUT_MS] for the server.
 */
internal suspend fun PlayerRuntimeController.newerServerProgress(saved: WatchProgress?): WatchProgress? {
    if (!isServerStream) return saved
    val state = try {
        withTimeoutOrNull(SERVER_RESUME_TIMEOUT_MS) { serverPlayback.resumeState(currentStreamUrl) }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    } ?: return saved
    val lastPlayed = state.lastPlayedEpochMs
        ?.takeIf { !state.played && state.positionMs > 0L && state.durationMs > 0L }
        ?: return saved
    if (saved != null && saved.lastWatched >= lastPlayed) return saved
    val parentContentId = contentId ?: return saved
    val base = saved ?: WatchProgress(
        contentId = parentContentId,
        contentType = contentType ?: "movie",
        name = contentName ?: title,
        poster = poster,
        backdrop = backdrop,
        logo = logo,
        videoId = currentVideoId ?: parentContentId,
        season = currentSeason,
        episode = currentEpisode,
        episodeTitle = null,
        position = 0L,
        duration = 0L,
        lastWatched = lastPlayed
    )
    return base.copy(position = state.positionMs, duration = state.durationMs, lastWatched = lastPlayed, progressPercent = null)
}

/** [stream] with the url the server made for it, or null (after a message) when the server refused. */
internal suspend fun PlayerRuntimeController.prepareServerStream(stream: Stream): Stream? {
    val target = stream.serverTarget ?: return stream
    val session = try {
        serverPlayback.prepare(target)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Toast.makeText(context, context.getString(error.serverPlaybackMessageRes()), Toast.LENGTH_SHORT).show()
        return null
    }
    val hints = stream.behaviorHints ?: StreamBehaviorHints(null, null, null, null)
    return stream.copy(
        url = session.url,
        subtitles = session.subtitles + stream.subtitles,
        behaviorHints = hints.copy(
            proxyHeaders = session.headers.takeIf { it.isNotEmpty() }?.let { ProxyHeaders(request = it, response = null) }
        )
    )
}

/**
 * A server copy picked inside the player (Sources or Episodes panel) has no url yet: prepare it,
 * then hand the prepared stream to [play]. Returns false for every other stream.
 */
internal fun PlayerRuntimeController.switchToServerStreamIfNeeded(
    stream: Stream,
    fromEpisodePanel: Boolean,
    play: (Stream) -> Unit
): Boolean {
    if (stream.serverTarget == null || !stream.getStreamUrl().isNullOrBlank()) return false
    serverPrepareJob?.cancel()
    _uiState.update {
        if (fromEpisodePanel) it.copy(isLoadingEpisodeStreams = true, episodeStreamsError = null)
        else it.copy(isLoadingSourceStreams = true, sourceStreamsError = null)
    }
    serverPrepareJob = scope.launch {
        val prepared = prepareServerStream(stream)
        serverPrepareJob = null
        _uiState.update {
            if (fromEpisodePanel) it.copy(isLoadingEpisodeStreams = false) else it.copy(isLoadingSourceStreams = false)
        }
        if (prepared != null) play(prepared)
    }
    return true
}

/**
 * A direct play the player could not open: ask the server for a transcode of the same item at the
 * same position, before the player gives up on the source. True when that was started.
 */
internal fun PlayerRuntimeController.tryServerFallback(): Boolean {
    val failedUrl = currentStreamUrl
    if (!serverPlayback.canFallback(failedUrl)) return false
    val positionMs = _playbackTimeline.value.currentPosition
    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        showRecoveryOverlay()
        val session = serverPlayback.fallback(failedUrl)
        if (session == null) {
            _uiState.update {
                it.copy(
                    error = playbackFailure(
                        cause = com.nuvio.tv.core.stream.FailureCause.UNKNOWN,
                        message = context.getString(R.string.servers_playback_failed)
                    ),
                    isBuffering = false,
                    showLoadingOverlay = false,
                    showPauseOverlay = false
                )
            }
            return@launch
        }
        restartServerSession(session, positionMs)
    }
    return true
}

private fun PlayerRuntimeController.restartServerSession(session: ServerPlaybackSession, positionMs: Long) {
    currentStreamUrl = session.url
    currentHeaders = session.headers
    currentStreamMimeType = PlayerMediaSourceFactory.inferMimeType(
        url = session.url,
        filename = null,
        responseHeaders = emptyMap()
    )
    currentStreamResponseHeaders = emptyMap()
    currentStreamSubtitles = session.subtitles
    _uiState.update { it.copy(currentStreamUrl = session.url) }
    scheduleDeferredPlayerReinitialize("server transcode fallback", fromPositionMs = positionMs, clearResumeProgress = true)
}

/**
 * Phase 3: the enabled addons the in-player Sources and Episodes panels and the next-episode
 * pick list for [videoId]; none for a server-only title, whose streams come only from its
 * server (NuvioTV PlayerRuntimeControllerServer, same rule as StreamRepositoryImpl).
 */
internal suspend fun PlayerRuntimeController.installedAddonsFor(videoId: String): List<Addon> =
    if (ServerItemRef.isServerId(videoId)) emptyList() else addonRepository.getInstalledAddons().first().enabledAddons()

private const val SERVER_RESUME_TIMEOUT_MS = 2_000L
private const val SERVER_REPORT_INTERVAL_MS = 1_000L
