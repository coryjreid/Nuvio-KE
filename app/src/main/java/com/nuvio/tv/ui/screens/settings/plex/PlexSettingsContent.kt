// Plex: the Plex rows of Settings › Integration. The logic follows NuvioTV's MediaServersSettingsScreen.kt and
// MediaServerSettingsScreen.kt (10ce212e1); the drawing is KE's settings kit (rows in the pane, side panels).
package com.nuvio.tv.ui.screens.settings.plex

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.data.mediaserver.ServerConnection
import com.nuvio.tv.data.mediaserver.ServerFailure
import com.nuvio.tv.data.mediaserver.ServersUiState
import com.nuvio.tv.data.mediaserver.messageRes
import com.nuvio.tv.ui.components.PanelEyebrow
import com.nuvio.tv.ui.components.marquee.LocalMarqueeToast
import com.nuvio.tv.ui.components.marquee.MarqueeGlassTextButton
import com.nuvio.tv.ui.components.marquee.MarqueePanelActions
import com.nuvio.tv.ui.components.marquee.MarqueeSidePanelDialog
import com.nuvio.tv.ui.screens.collection.CollectionsHeaderButton
import com.nuvio.tv.ui.screens.settings.SettingsChecklistPanel
import com.nuvio.tv.ui.screens.settings.SettingsPanelCaption
import com.nuvio.tv.ui.screens.settings.SettingsPickerOption
import com.nuvio.tv.ui.screens.settings.SettingsSectionLabel
import com.nuvio.tv.ui.screens.settings.SettingsSwitchRow
import com.nuvio.tv.ui.screens.settings.SettingsValueRow
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme

/** The provider name in the switch descriptions (NuvioTV passes the provider's display name). */
private const val PLEX_NAME = "Plex"

/** Row key of the first Plex row (Sign in to Plex, or the first server's switch). */
internal const val PLEX_FIRST_ROW_KEY = "plex_first"

/** Which Plex side panel is open over the Integration pane. */
internal sealed interface PlexPanel {
    data object SignIn : PlexPanel
    data class Libraries(val connectionId: String) : PlexPanel
    data class Remove(val connectionId: String) : PlexPanel
}

/** What the Plex rows and panels draw from; [rememberPlexSettings] makes a fresh one each composition. */
internal class PlexSettings(
    val viewModel: PlexSettingsViewModel,
    val servers: ServersUiState,
    val refreshing: String?,
    private val panelState: MutableState<PlexPanel?>
) {
    var panel: PlexPanel?
        get() = panelState.value
        set(value) {
            panelState.value = value
        }
}

@Composable
internal fun rememberPlexSettings(viewModel: PlexSettingsViewModel = hiltViewModel()): PlexSettings {
    val servers by viewModel.uiState.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val panel = remember { mutableStateOf<PlexPanel?>(null) }
    return PlexSettings(viewModel, servers, refreshing, panel)
}

/**
 * The Plex section of the Integration pane: per signed-in server a switch (the server's name; off hides it
 * everywhere), Use addon metadata, Import watch progress, Libraries (opens a checklist), Refresh libraries,
 * Sign in again and Remove server; then Sign in to Plex (Add another Plex server once one is there). Servers
 * belong to the active Nuvio profile.
 */
internal fun LazyListScope.plexSettingsItems(plex: PlexSettings) {
    val connections = plex.servers.connections
    item(key = "plex_section") { SettingsSectionLabel(text = stringResource(R.string.plex_settings_section)) }
    connections.forEachIndexed { index, connection ->
        val failure = plex.servers.failures[connection.id]
        item(key = if (index == 0) PLEX_FIRST_ROW_KEY else "plex_server_${connection.id}") {
            SettingsSwitchRow(
                title = connection.name,
                subtitle = connection.statusText(failure),
                checked = connection.enabled,
                onCheckedChange = { plex.viewModel.setEnabled(connection.id, it) }
            )
        }
        // Phase 4: NuvioTV's two per-server switches (MediaServerSettingsScreen.kt). Plex supports both.
        item(key = "plex_catalog_metadata_${connection.id}") {
            SettingsSwitchRow(
                title = stringResource(R.string.servers_catalog_metadata),
                subtitle = stringResource(R.string.servers_catalog_metadata_description, PLEX_NAME),
                checked = connection.useCatalogMetadata,
                enabled = connection.enabled,
                onCheckedChange = { plex.viewModel.setCatalogMetadata(connection.id, it) }
            )
        }
        item(key = "plex_import_watch_state_${connection.id}") {
            SettingsSwitchRow(
                title = stringResource(R.string.servers_import_watch_state),
                subtitle = stringResource(R.string.servers_import_watch_state_description, PLEX_NAME),
                checked = connection.importWatchState,
                enabled = connection.enabled,
                onCheckedChange = { plex.viewModel.setImportWatchState(connection.id, it) }
            )
        }
        item(key = "plex_libraries_${connection.id}") {
            val selected = connection.selectedLibraries
            SettingsValueRow(
                title = stringResource(R.string.servers_libraries),
                subtitle = when {
                    connection.libraries.isEmpty() -> stringResource(R.string.servers_no_libraries)
                    selected.isEmpty() -> stringResource(R.string.plex_settings_libraries_none_selected)
                    else -> selected.joinToString(", ") { it.name }
                },
                value = stringResource(R.string.plex_settings_libraries_value, selected.size, connection.libraries.size),
                enabled = connection.enabled,
                leadingIcon = Icons.Default.VideoLibrary,
                onClick = { plex.panel = PlexPanel.Libraries(connection.id) }
            )
        }
        item(key = "plex_refresh_${connection.id}") {
            val context = LocalContext.current
            val toast = LocalMarqueeToast.current
            val busy = plex.refreshing == connection.id
            SettingsValueRow(
                title = stringResource(R.string.servers_refresh_libraries),
                value = if (busy) stringResource(R.string.plex_settings_refreshing) else null,
                enabled = connection.enabled && plex.refreshing == null,
                trailingIcon = null,
                leadingIcon = Icons.Default.Sync,
                onClick = {
                    plex.viewModel.refreshLibraries(connection.id) { failure ->
                        toast?.show(context.getString(failure.messageRes()))
                    }
                }
            )
        }
        item(key = "plex_sign_in_again_${connection.id}") {
            SettingsValueRow(
                title = stringResource(R.string.servers_sign_in_again),
                subtitle = stringResource(R.string.plex_settings_sign_in_again_description),
                value = null,
                leadingIcon = Icons.Default.Lock,
                onClick = { plex.panel = PlexPanel.SignIn }
            )
        }
        item(key = "plex_remove_${connection.id}") {
            SettingsValueRow(
                title = stringResource(R.string.servers_remove),
                value = null,
                destructive = true,
                trailingIcon = null,
                leadingIcon = Icons.Default.Delete,
                onClick = { plex.panel = PlexPanel.Remove(connection.id) }
            )
        }
    }
    item(key = if (connections.isEmpty()) PLEX_FIRST_ROW_KEY else "plex_add") {
        SettingsValueRow(
            title = stringResource(
                if (connections.isEmpty()) R.string.plex_settings_sign_in else R.string.plex_settings_add_another
            ),
            subtitle = stringResource(R.string.plex_add_description),
            value = null,
            leadingIcon = Icons.Default.Add,
            onClick = { plex.panel = PlexPanel.SignIn }
        )
    }
}

/** The side panel [PlexSettings.panel] names, if any. Put it after the pane, outside the LazyColumn. */
@Composable
internal fun PlexSettingsPanels(plex: PlexSettings) {
    val toast = LocalMarqueeToast.current
    val context = LocalContext.current
    when (val panel = plex.panel) {
        null -> Unit
        PlexPanel.SignIn -> PlexSignInPanel(
            flow = plex.viewModel.signIn,
            onConnected = { connection ->
                plex.panel = null
                toast?.show(context.getString(R.string.plex_settings_connected_toast, connection.name), success = true)
            },
            onDismiss = { plex.panel = null }
        )
        is PlexPanel.Libraries -> {
            val connection = plex.servers.connections.firstOrNull { it.id == panel.connectionId }
            if (connection == null) {
                // Gone meanwhile (another profile, or removed): close the panel.
                LaunchedEffect(Unit) { plex.panel = null }
            } else {
                PlexLibrariesPanel(
                    connection = connection,
                    onSelect = { libraryId, selected -> plex.viewModel.setLibrarySelected(connection.id, libraryId, selected) },
                    onDismiss = { plex.panel = null }
                )
            }
        }
        is PlexPanel.Remove -> {
            val connection = plex.servers.connections.firstOrNull { it.id == panel.connectionId }
            if (connection == null) {
                // Gone meanwhile (another profile, or removed): close the panel.
                LaunchedEffect(Unit) { plex.panel = null }
            } else {
                PlexRemovePanel(
                    connection = connection,
                    onRemove = {
                        plex.panel = null
                        plex.viewModel.remove(connection.id)
                        toast?.show(context.getString(R.string.plex_settings_removed_toast, connection.name))
                    },
                    onDismiss = { plex.panel = null }
                )
            }
        }
    }
}

/** Which libraries Plex rows, search and stream results use; each tick saves at once. */
@Composable
private fun PlexLibrariesPanel(
    connection: ServerConnection,
    onSelect: (libraryId: String, selected: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val options = connection.libraries.map { SettingsPickerOption(value = it.id, title = it.name) }
    SettingsChecklistPanel(
        title = "${stringResource(R.string.servers_libraries)} · ${connection.name}",
        options = options,
        checked = connection.selectedLibraries.mapTo(HashSet()) { it.id },
        onCheckedChange = { next ->
            connection.libraries.forEach { library ->
                val selected = library.id in next
                if (selected != library.selected) onSelect(library.id, selected)
            }
        },
        onDismiss = onDismiss,
        emptyText = stringResource(R.string.servers_no_libraries)
    )
}

/** Remove a server: Cancel (focused) or Remove server, in red. */
@Composable
private fun PlexRemovePanel(connection: ServerConnection, onRemove: () -> Unit, onDismiss: () -> Unit) {
    val marquee = NuvioTheme.marquee
    val cancelFocus = remember { FocusRequester() }
    MarqueeSidePanelDialog(
        onDismissRequest = onDismiss,
        width = marquee.collections.sidePanelWidth,
        insetVertical = marquee.collections.sidePanelInset,
        initialFocus = cancelFocus,
        fillHeight = false
    ) {
        PanelEyebrow(text = stringResource(R.string.servers_remove_confirm_title))
        SettingsPanelCaption(stringResource(R.string.servers_remove_confirm_message, connection.name))
        MarqueePanelActions {
            CollectionsHeaderButton(
                label = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.focusRequester(cancelFocus)
            )
            MarqueeGlassTextButton(
                label = stringResource(R.string.servers_remove),
                onClick = onRemove,
                height = marquee.primaryButton.compactHeight,
                horizontalPadding = marquee.collections.headerButtonPaddingHorizontal,
                textStyle = NuvioTheme.textStyles.panelButtonSmall,
                restingLabelColor = NuvioPrimitives.errorOnImage
            )
        }
    }
}

@Composable
private fun ServerConnection.statusText(failure: ServerFailure?): String {
    val identity = stringResource(R.string.plex_settings_signed_in_as, userName)
    val status = when {
        !enabled -> stringResource(R.string.servers_status_disabled)
        failure == ServerFailure.AUTH_REQUIRED -> stringResource(R.string.servers_status_auth)
        failure == ServerFailure.UNREACHABLE -> stringResource(R.string.servers_status_unreachable)
        else -> null
    }
    return listOfNotNull(identity, status).joinToString(" · ")
}
