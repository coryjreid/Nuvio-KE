// Plex: trimmed copy of NuvioTV core/tracking/TrackingMedia.kt (only the pieces the server layer uses).
package com.nuvio.tv.core.tracking

data class TrackingExternalIds(
    val imdb: String? = null,
    val tmdb: Long? = null,
    val tvdb: String? = null,
    val trakt: Long? = null,
    val simkl: Long? = null,
    val mal: Long? = null,
    val anidb: Long? = null,
    val anilist: Long? = null,
    val kitsu: Long? = null,
    val mdblist: String? = null
) {
    val hasAny: Boolean
        get() = listOf(imdb, tmdb, tvdb, trakt, simkl, mal, anidb, anilist, kitsu, mdblist).any { it != null }

    fun mergeMissing(other: TrackingExternalIds): TrackingExternalIds = TrackingExternalIds(
        imdb = imdb ?: other.imdb,
        tmdb = tmdb ?: other.tmdb,
        tvdb = tvdb ?: other.tvdb,
        trakt = trakt ?: other.trakt,
        simkl = simkl ?: other.simkl,
        mal = mal ?: other.mal,
        anidb = anidb ?: other.anidb,
        anilist = anilist ?: other.anilist,
        kitsu = kitsu ?: other.kitsu,
        mdblist = mdblist ?: other.mdblist
    )
}

fun parseTrackingExternalIds(rawValue: String?): TrackingExternalIds {
    if (rawValue.isNullOrBlank()) return TrackingExternalIds()
    val full = rawValue.trim()
    if (full.startsWith("tt", ignoreCase = true)) {
        return TrackingExternalIds(imdb = full.substringBefore(':'))
    }
    val prefix = full.substringBefore(':').lowercase()
    val value = full.substringAfter(':', "").substringBefore(':').trim()
    return when (prefix) {
        "imdb" -> TrackingExternalIds(imdb = value.takeIf(String::isNotBlank))
        "tmdb" -> TrackingExternalIds(tmdb = value.toLongOrNull())
        "tvdb" -> TrackingExternalIds(tvdb = value.takeIf(String::isNotBlank))
        "trakt" -> TrackingExternalIds(trakt = value.toLongOrNull())
        "simkl" -> TrackingExternalIds(simkl = value.toLongOrNull())
        "mal" -> TrackingExternalIds(mal = value.toLongOrNull())
        "anidb" -> TrackingExternalIds(anidb = value.toLongOrNull())
        "anilist" -> TrackingExternalIds(anilist = value.toLongOrNull())
        "kitsu" -> TrackingExternalIds(kitsu = value.toLongOrNull())
        "mdblist" -> TrackingExternalIds(mdblist = value.takeIf(String::isNotBlank))
        else -> TrackingExternalIds(trakt = full.toLongOrNull())
    }
}
