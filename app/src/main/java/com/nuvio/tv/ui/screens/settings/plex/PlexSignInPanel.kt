// Plex: the Plex sign-in side panel. The steps and wording follow NuvioTV's PlexSignInDialog.kt and
// ServerSignInSteps.kt (10ce212e1); the drawing is KE's (MarqueeSidePanelDialog, panel rows, marquee buttons).
package com.nuvio.tv.ui.screens.settings.plex

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.mediaserver.ServerConnection
import com.nuvio.tv.data.mediaserver.messageRes
import com.nuvio.tv.data.mediaserver.plex.PlexAccountClient
import com.nuvio.tv.data.mediaserver.plex.PlexHomeUser
import com.nuvio.tv.data.mediaserver.plex.PlexReach
import com.nuvio.tv.data.mediaserver.plex.PlexServer
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.PanelEyebrow
import com.nuvio.tv.ui.components.PlayerPanelRow
import com.nuvio.tv.ui.components.marquee.MarqueeNameField
import com.nuvio.tv.ui.components.marquee.MarqueePanelActions
import com.nuvio.tv.ui.components.marquee.MarqueePrimaryButton
import com.nuvio.tv.ui.components.marquee.MarqueeSidePanelDialog
import com.nuvio.tv.ui.components.marquee.rememberQrCode
import com.nuvio.tv.ui.screens.collection.CollectionsHeaderButton
import com.nuvio.tv.ui.screens.settings.SettingsPanelCaption
import com.nuvio.tv.ui.screens.settings.SettingsPanelErrorLine
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Signing in to Plex: a code to enter at plex.tv/link (and its QR), then one of the account's servers, then a
 * Plex Home user and their PIN (each step only when there is a choice). The flow stops asking plex.tv while the
 * app is in the background and starts a fresh code when it comes back. Back closes, except while signing in.
 */
@Composable
internal fun PlexSignInPanel(
    flow: PlexSignInFlow,
    onConnected: (ServerConnection) -> Unit,
    onDismiss: () -> Unit
) {
    val state by flow.state.collectAsStateWithLifecycle()
    LaunchedEffect(flow) { flow.start(onConnected) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, flow) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> flow.pause()
                Lifecycle.Event.ON_START -> flow.resume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            flow.close()
        }
    }
    val busy = state.busy || state.step == PlexSignInStep.SIGNING_IN
    // A new requester per page moves focus to that page's first control (the panel refocuses on a change).
    val focus = remember(state.step, state.codePhase, state.serversLoading) { FocusRequester() }
    val marquee = NuvioTheme.marquee
    MarqueeSidePanelDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        width = marquee.collections.sidePanelWidth,
        insetVertical = marquee.collections.sidePanelInset,
        initialFocus = focus,
        fillHeight = false
    ) {
        PanelEyebrow(text = state.title())
        state.subtitle()?.let { SettingsPanelCaption(it) }
        when (state.step) {
            PlexSignInStep.CODE -> CodeStep(state, focus, onNewCode = flow::newCode, onCancel = onDismiss)
            PlexSignInStep.SERVERS -> ServersStep(state, focus, onPick = flow::pickServer, onCancel = onDismiss)
            PlexSignInStep.USERS -> UsersStep(state, focus, onPick = flow::pickUser, onBack = flow::back)
            PlexSignInStep.PIN -> PinStep(state, focus, onSubmit = flow::submitPin, onBack = flow::back)
            PlexSignInStep.SIGNING_IN -> StatusLine(stringResource(R.string.servers_signing_in), loading = true)
            PlexSignInStep.FAILED -> {
                ErrorLine(state)
                MarqueePanelActions {
                    CollectionsHeaderButton(label = stringResource(R.string.action_cancel), onClick = onDismiss)
                    PrimaryButton(stringResource(R.string.action_retry), focus, onClick = flow::newCode)
                }
            }
        }
    }
}

@Composable
private fun PlexSignInState.title(): String = when (step) {
    PlexSignInStep.SERVERS -> stringResource(R.string.plex_servers_title)
    PlexSignInStep.USERS -> stringResource(R.string.plex_users_title)
    PlexSignInStep.PIN -> stringResource(R.string.servers_pin_title, pinFor?.name.orEmpty())
    else -> stringResource(R.string.servers_sign_in_title, "Plex")
}

@Composable
private fun PlexSignInState.subtitle(): String? = when (step) {
    PlexSignInStep.CODE, PlexSignInStep.FAILED -> stringResource(R.string.plex_sign_in_subtitle)
    PlexSignInStep.SERVERS -> accountName?.let { stringResource(R.string.plex_servers_subtitle, it) }
    PlexSignInStep.USERS -> stringResource(R.string.plex_users_subtitle, server?.name.orEmpty())
    else -> server?.name
}

/** The code, its QR and the page to enter it on; Cancel, and New code once it has run out. */
@Composable
private fun CodeStep(state: PlexSignInState, focus: FocusRequester, onNewCode: () -> Unit, onCancel: () -> Unit) {
    val pin = state.pin
    val expired = state.codePhase == PlexCodePhase.EXPIRED
    when {
        expired -> StatusLine(stringResource(R.string.servers_code_expired))
        state.codePhase == PlexCodePhase.STARTING || pin == null ->
            StatusLine(stringResource(R.string.servers_code_starting), loading = true)
        else -> CodeBlock(code = pin.code, link = "https://${PlexAccountClient.LINK_PAGE}?pin=${pin.code}")
    }
    MarqueePanelActions {
        if (expired) {
            CollectionsHeaderButton(label = stringResource(R.string.action_cancel), onClick = onCancel)
            PrimaryButton(stringResource(R.string.servers_new_code), focus, onClick = onNewCode)
        } else {
            CollectionsHeaderButton(
                label = stringResource(R.string.action_cancel),
                onClick = onCancel,
                modifier = Modifier.focusRequester(focus)
            )
        }
    }
}

@Composable
private fun CodeBlock(code: String, link: String) {
    val marquee = NuvioTheme.marquee
    val tokens = marquee.settings
    val qr = rememberQrCode(link)
    Column(
        // The screen stays on while someone types the code on their phone.
        modifier = Modifier
            .fillMaxWidth()
            .keepScreenOn()
            .padding(horizontal = tokens.panelTextInset),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.plex_code_instructions, PlexAccountClient.LINK_PAGE),
            style = NuvioTheme.textStyles.settingsNote,
            color = marquee.onImage2,
            textAlign = TextAlign.Center
        )
        Box(
            modifier = Modifier
                .size(tokens.qrSize)
                .clip(RoundedCornerShape(tokens.keyQrRadius))
                .background(NuvioPrimitives.white),
            contentAlignment = Alignment.Center
        ) {
            qr?.let { bitmap ->
                Image(
                    bitmap = bitmap,
                    contentDescription = stringResource(R.string.cd_qr_code),
                    modifier = Modifier.size(tokens.qrSize * tokens.keyQrFill)
                )
            }
        }
        Text(
            text = code,
            style = NuvioTheme.textStyles.settingsTitle.copy(fontSize = 34.sp, letterSpacing = 6.sp),
            fontWeight = FontWeight.SemiBold,
            color = NuvioPrimitives.white,
            textAlign = TextAlign.Center
        )
        Text(
            text = PlexAccountClient.LINK_PAGE,
            style = NuvioTheme.textStyles.caption.copy(fontWeight = FontWeight.SemiBold),
            color = marquee.onImage2
        )
        StatusLine(stringResource(R.string.plex_code_waiting), loading = true)
    }
}

/** The account's servers, reachable ones first; offline ones can't be picked. */
@Composable
private fun ColumnScope.ServersStep(
    state: PlexSignInState,
    focus: FocusRequester,
    onPick: (PlexServer) -> Unit,
    onCancel: () -> Unit
) {
    val servers = state.servers
    val loading = state.serversLoading
    val focusIndex = if (loading) -1 else servers.indexOfFirst { it.reach != PlexReach.OFFLINE }
    when {
        loading && servers.isEmpty() -> StatusLine(stringResource(R.string.plex_servers_finding), loading = true)
        servers.isEmpty() -> StatusLine(stringResource(R.string.plex_servers_none))
        else -> PickerList {
            servers.forEachIndexed { index, server ->
                val pickable = !state.busy && !loading && server.reach != PlexReach.OFFLINE
                PlayerPanelRow(
                    title = server.name,
                    selected = false,
                    onClick = { if (pickable) onPick(server) },
                    subtitle = server.description(loading),
                    titleEnd = if (loading) null else server.reach.label(),
                    focusRequester = focus.takeIf { index == focusIndex },
                    enabled = pickable,
                    subtitleMaxLines = 2
                )
            }
            if (loading) StatusLine(stringResource(R.string.plex_servers_checking), loading = true)
        }
    }
    ErrorLine(state)
    MarqueePanelActions {
        CollectionsHeaderButton(
            label = stringResource(R.string.action_cancel),
            onClick = onCancel,
            modifier = if (focusIndex < 0) Modifier.focusRequester(focus) else Modifier
        )
    }
}

@Composable
private fun PlexServer.description(checking: Boolean): String {
    val owner = stringResource(if (owned) R.string.plex_server_owned else R.string.plex_server_shared)
    if (checking) return owner
    return when (reach) {
        PlexReach.RELAY -> "$owner · ${stringResource(R.string.plex_reach_relay_detail)}"
        PlexReach.OFFLINE -> "$owner · ${stringResource(R.string.plex_reach_offline_detail)}"
        else -> owner
    }
}

@Composable
private fun PlexReach.label(): String = stringResource(
    when (this) {
        PlexReach.LOCAL -> R.string.plex_reach_local
        PlexReach.REMOTE -> R.string.plex_reach_remote
        PlexReach.RELAY -> R.string.plex_reach_relay
        PlexReach.OFFLINE -> R.string.plex_reach_offline
    }
)

/** The Plex Home users; one with a PIN asks for it next. */
@Composable
private fun ColumnScope.UsersStep(
    state: PlexSignInState,
    focus: FocusRequester,
    onPick: (PlexHomeUser) -> Unit,
    onBack: () -> Unit
) {
    PickerList {
        state.users.forEachIndexed { index, user ->
            PlayerPanelRow(
                title = user.name,
                selected = false,
                onClick = { onPick(user) },
                subtitle = user.tags().takeIf { it.isNotEmpty() },
                focusRequester = focus.takeIf { index == 0 },
                enabled = !state.busy
            )
        }
    }
    ErrorLine(state)
    MarqueePanelActions {
        CollectionsHeaderButton(label = stringResource(R.string.action_back), onClick = onBack)
    }
}

@Composable
private fun PlexHomeUser.tags(): String = listOfNotNull(
    stringResource(R.string.plex_user_admin).takeIf { admin },
    stringResource(R.string.plex_user_managed).takeIf { restricted && !admin },
    stringResource(R.string.servers_has_pin).takeIf { hasPin }
).joinToString(" · ")

/** A Plex Home user's PIN: digits only, emptied after a wrong one. OK on the field opens the keyboard. */
@Composable
private fun PinStep(state: PlexSignInState, focus: FocusRequester, onSubmit: (String) -> Unit, onBack: () -> Unit) {
    var pin by remember(state.pinFor?.uuid) { mutableStateOf("") }
    val connectFocus = remember { FocusRequester() }
    LaunchedEffect(state.pinWrong) { if (state.pinWrong) pin = "" }
    val submit = { if (!state.busy && pin.isNotBlank()) onSubmit(pin) }
    Column(
        modifier = Modifier.padding(horizontal = NuvioTheme.marquee.settings.panelTextInset),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MarqueeNameField(
            value = pin,
            onValueChange = { value -> pin = value.filter(Char::isDigit).take(PIN_LENGTH) },
            maxLength = PIN_LENGTH,
            placeholder = stringResource(R.string.servers_pin_hint),
            focusRequester = focus,
            onDone = {
                submit()
                connectFocus.requestFocus()
            },
            keyboardType = KeyboardType.NumberPassword,
            showCounter = false,
            isError = state.pinWrong,
            keyboardOnOk = true
        )
        if (state.pinWrong) SettingsPanelErrorLine(stringResource(R.string.servers_pin_wrong))
    }
    ErrorLine(state)
    MarqueePanelActions {
        CollectionsHeaderButton(label = stringResource(R.string.action_back), onClick = { if (!state.busy) onBack() })
        MarqueePrimaryButton(
            label = stringResource(if (state.busy) R.string.servers_connecting else R.string.servers_connect),
            icon = null,
            onClick = submit,
            modifier = if (state.busy) Modifier.alpha(NuvioTheme.marquee.settings.busyAlpha) else Modifier,
            focusRequester = connectFocus,
            compact = true
        )
    }
}

/** A list of rows that scrolls when it is taller than the panel. */
@Composable
private fun ColumnScope.PickerList(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        content = content
    )
}

@Composable
private fun PrimaryButton(label: String, focus: FocusRequester, onClick: () -> Unit) {
    MarqueePrimaryButton(label = label, icon = null, onClick = onClick, focusRequester = focus, compact = true)
}

/** A quiet status line, with a spinner while [loading]. */
@Composable
private fun StatusLine(text: String, loading: Boolean = false) {
    val tokens = NuvioTheme.marquee.settings
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = tokens.panelTextInset, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) LoadingIndicator(modifier = Modifier.size(16.dp), color = NuvioTheme.marquee.onImage2)
        Text(
            text = text,
            style = NuvioTheme.textStyles.settingsNote,
            color = NuvioTheme.marquee.onImage2,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ErrorLine(state: PlexSignInState) {
    val failure = state.error ?: return
    SettingsPanelErrorLine(stringResource(failure.messageRes()))
}

private const val PIN_LENGTH = 4
