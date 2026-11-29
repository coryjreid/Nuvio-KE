// Plex: helpers copied from NuvioTV data/mediaserver/mediabrowser/MediaBrowserClient.kt,
// which is the Jellyfin/Emby client and is otherwise not ported.
package com.nuvio.tv.data.mediaserver

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull


class ServerClientIdentity(
    val device: String,
    val version: String,
    val deviceId: () -> String
)

internal fun buildUrl(baseUrl: String, path: String, query: Map<String, String?> = emptyMap()): String {
    require(path.startsWith('/'))
    val base = requireNotNull(baseUrl.toHttpUrlOrNull())
    return base.newBuilder()
        .encodedPath(base.encodedPath.trimEnd('/') + path)
        .query(null)
        .fragment(null)
        .apply { query.forEach { (key, value) -> if (value != null) addQueryParameter(key, value) } }
        .build()
        .toString()
}

internal fun pathSegment(value: String): String =
    HttpUrl.Builder().scheme("http").host("h").addPathSegment(value).build().encodedPath.removePrefix("/")
