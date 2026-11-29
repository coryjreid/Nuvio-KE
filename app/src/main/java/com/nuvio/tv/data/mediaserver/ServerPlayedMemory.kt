// Plex: KE-only. Not in NuvioTV.
package com.nuvio.tv.data.mediaserver

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers, per profile and addon title, which movie or episodes a media server last reported as watched. An
 * addon title's mark can come from addon viewing or the Nuvio account as well as from the server, so a server
 * "unwatched" clears it only when the server reported "watched" for it before (an unwatch made on the server).
 */
@Singleton
class ServerPlayedMemory @Inject constructor(
    @ApplicationContext context: Context
) {
    private val preferences = context.getSharedPreferences("server_played_memory", Context.MODE_PRIVATE)

    /** Keys are "season:episode" for an episode and "movie" for a movie. */
    @Synchronized
    fun played(profileId: Int, contentId: String): Set<String> =
        preferences.getStringSet(key(profileId, contentId), null)?.toSet().orEmpty()

    @Synchronized
    fun update(profileId: Int, contentId: String, played: Set<String>, unplayed: Set<String>) {
        val current = played(profileId, contentId)
        val next = (current - unplayed) + played
        if (next == current) return
        preferences.edit().apply {
            if (next.isEmpty()) remove(key(profileId, contentId)) else putStringSet(key(profileId, contentId), next)
        }.apply()
    }

    private fun key(profileId: Int, contentId: String) = "$profileId|$contentId"
}
