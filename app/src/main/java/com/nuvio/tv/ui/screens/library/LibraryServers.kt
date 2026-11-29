package com.nuvio.tv.ui.screens.library

import androidx.compose.runtime.Immutable
import com.nuvio.tv.data.mediaserver.ServerFailure
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.screens.home.HeroCarouselRow
import com.nuvio.tv.ui.screens.home.catalogCarouselItem
import com.nuvio.tv.ui.util.asStable

// Plex: the Library's Plex tab (Phase 3). NuvioTV draws server libraries as a Library section
// (LibraryServersViewModel, LibraryServerContent); in KE they are one more tab whose shelves
// are the first page of each chosen Plex library, drawn by the same shelf band.

/** One chosen Plex library: its first page as [row], or why it failed to load. */
@Immutable
data class LibraryServerShelf(
    val key: String,
    val title: String,
    val row: CatalogRow? = null,
    val failure: ServerFailure? = null
)

/** The library's tabs with the Plex tab before History (History is always the last tab). */
internal fun List<LibraryTypeTab>.withPlexTab(): List<LibraryTypeTab> {
    val plex = LibraryTypeTab(LibraryTypeTab.PLEX_KEY, count = 0)
    val historyIndex = indexOfFirst { it.key == LibraryTypeTab.HISTORY_KEY }
    return if (historyIndex < 0) this + plex else take(historyIndex) + plex + drop(historyIndex)
}

/**
 * The Plex shelves as band rows: the library's name ("My Server · Movies") with its loaded
 * count, one card per title keyed by shelf + title. A library that failed or is empty has no row.
 */
internal fun libraryServerRows(shelves: List<LibraryServerShelf>): List<LibraryShelfRow> =
    shelves.mapNotNull { shelf -> shelf.row?.takeIf { it.items.isNotEmpty() }?.let { shelf to it } }
        .mapIndexed { index, (shelf, row) ->
            val entries = LinkedHashMap<String, LibraryEntry>(row.items.size)
            val seen = HashSet<String>()
            val items = row.items
                .filter { seen.add("${it.apiType}:${it.id}") }
                .map { item ->
                    catalogCarouselItem(
                        item = item,
                        rowKey = shelf.key,
                        addonBaseUrl = row.addonBaseUrl,
                        useLandscapePosters = false,
                        occurrence = 0
                    ).copy(key = "${shelf.key}|${item.apiType}:${item.id}")
                        .also { entries[it.key] = item.toServerLibraryEntry(row.addonBaseUrl) }
                }
            LibraryShelfRow(
                row = HeroCarouselRow(
                    key = shelf.key,
                    title = shelf.title,
                    titleSuffix = items.size.toString(), // Plex: the loaded count, as on the See all tile
                    globalRowIndex = index,
                    items = items.asStable()
                ),
                entries = entries
            )
        }

/** Why no Plex shelf shows: the first library's failure, when every library failed. */
internal fun List<LibraryServerShelf>.allFailedWith(): ServerFailure? =
    takeIf { shelves -> shelves.isNotEmpty() && shelves.all { it.failure != null } }?.first()?.failure

private fun MetaPreview.toServerLibraryEntry(addonBaseUrl: String) = LibraryEntry(
    id = id,
    type = apiType,
    name = name,
    poster = poster,
    posterShape = posterShape,
    background = background,
    logo = logo,
    description = description,
    releaseInfo = releaseInfo,
    imdbRating = imdbRating,
    genres = genres,
    addonBaseUrl = addonBaseUrl
)
