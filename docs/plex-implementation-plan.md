# Plex in Nuvio KE: implementation plan

This is the step-by-step plan for bringing NuvioTV's Plex support into our fork of Nuvio KE.
It sits next to [plex-port.md](plex-port.md), which records repo setup, baselines and a log of
what we actually changed. This file says what we *intend* to do and why; `plex-port.md` says
what we *did*.

Baselines used for every file count and line number below:

- NuvioTV `dev` at `10ce212e1` (read-only reference, `../NuvioTV`).
- Nuvio KE `main` at `67b6eb2` (our fork, based on upstream 1.2.2).

All Kotlin paths are under `app/src/main/java/com/nuvio/tv/` unless they start with `app/`.

---

## Part 1. Concepts you need first

This section is for someone new to Android. Skip it once it feels familiar.

### 1.1 How the app is put together

- **Kotlin** is the language. A file can hold several classes and loose functions. Files in the
  same *package* (the `package com.nuvio.tv.…` line at the top) can see each other's
  `internal` things.
- **Gradle** is the build tool. `./gradlew assembleFullDebug` turns the source into an installable
  `.apk`. Android Studio runs the same thing when you press Run.
- **Jetpack Compose** draws the screens. A screen is a function marked `@Composable` that
  describes what should be on screen for a given state; Compose redraws it when that state
  changes. Compose functions must not block (no network calls inside them).
- **ViewModel** holds a screen's state and logic, and survives screen rotation. The pattern is
  always: the screen (Composable) reads `uiState` from the ViewModel and calls ViewModel
  functions when the user presses something.
- **Coroutines** are Kotlin's way of doing slow work (network, disk) without freezing the screen.
  A function marked `suspend` can pause while it waits. You can only call a `suspend` function
  from inside a coroutine, which you start with `viewModelScope.launch { … }` or similar.
  This matters in Phase 2.
- **Flow** is a stream of values over time (for example "the list of signed-in servers").
  Screens `collect` a Flow and redraw on each new value.

### 1.2 Hilt (dependency injection)

Most classes in both apps don't create the things they need. They declare them in their
constructor and **Hilt** hands them over:

```kotlin
class ServerStreams @Inject constructor(
    private val repository: ServerRepository,   // Hilt supplies this
    private val matcher: ServerMatcher
)
```

- `@Inject constructor` means "Hilt may build this class".
- `@Singleton` means "build only one for the whole app".
- A `@Module` (like NuvioTV's `core/di/MediaServerModule.kt`) is a recipe for things Hilt can't
  build by itself, for example something that needs a custom `OkHttpClient`.

Why you care: when you add `serverStreams: ServerStreams` to a KE class's constructor, Hilt
wires it up. If Hilt can't find a recipe for something, the **build fails** with a long
`[Dagger/MissingBinding]` error. That error names the missing type; it's usually a file we
forgot to copy.

### 1.3 How the Plex code is layered in NuvioTV

NuvioTV doesn't talk to Plex directly from screens. It has a general **media-server layer** in
`data/mediaserver/` that knows about "a server" in the abstract, and one **provider** per server
type (Plex, Jellyfin, Emby, Silo). We only bring the Plex provider.

```
 screens / player / stream list
            │
            ▼
 data/mediaserver/        (general layer, "a server")
   ServerRepository  ── which servers are signed in, per profile; calls providers
   ServerStreams     ── "give me playable copies of movie X"  → stream list
   ServerMatcher     ── finds movie X on the server by IMDb/TMDB id
   ServerPlayback    ── prepares a play URL, reports progress back to the server
   ServerCatalog     ── shows server libraries as if they were addons (home rows, search)
   ServerWatched     ── marks items watched on the server
   ServerUserStateProjection ── imports the server's watched/progress state
   ServerModels, ServerProvider, ServerMessages, ServerStore ── shared types and storage
            │
            ▼
 data/mediaserver/plex/   (Plex provider: HTTP calls to plex.tv and your server)
   PlexProvider, PlexClient, PlexAccountClient, PlexModels, PlexMapper, PlexArtwork
```

Two ideas carry most of the integration:

1. **A Plex copy is just another `Stream`.** NuvioTV added one field to the `Stream` model,
   `serverTarget: ServerPlaybackTarget?`. A normal addon stream has a URL; a Plex stream instead
   has a `serverTarget` saying "this item on this server". Right before playing, the app asks
   `ServerPlayback.prepare(target)` to turn that into a real URL (Plex decides direct play vs.
   transcode at that moment).
2. **A Plex library is just another addon.** `ServerCatalog` exposes each server library as a
   fake `Addon` with catalogs, so the existing home-row and search code shows them without
   knowing about Plex. Ids for these items look like a special server id, and
   `ServerItemRef.isServerId(id)` tells them apart.

### 1.4 How Plex sign-in works

Plex uses a **PIN link** flow, built for TVs without keyboards:

1. The app asks plex.tv for a short code (a "PIN").
2. The TV shows the code (and a QR code) and tells you to visit plex.tv/link on your phone.
3. The app polls plex.tv until you approve; it then gets an account token.
4. With that token it lists your Plex servers and Plex Home users, and you pick one.

This all lives in `PlexAccountClient.kt` (network) and `ui/screens/settings/PlexSignInFlow.kt`
(the screen logic). The token is stored encrypted, per Nuvio profile, using
`core/profile/ProtectedProfilePreferences.kt` (Android Keystore + AES-GCM).

### 1.5 What "porting" means here

For each file we either:

- **Copy**: bring it over byte-for-byte (paths and package names are the same in both apps,
  because KE is a fork). Note it in the log in `plex-port.md` with the NuvioTV commit.
- **Copy and trim**: bring it over, then delete the parts for Jellyfin/Emby/Silo or for NuvioTV
  features KE doesn't have.
- **Hand edit**: add a few lines to an existing KE file so it calls the copied code. These are the
  places where merges with upstream KE can conflict later, so we keep them small and mark them
  with a `// Plex:` comment so they are easy to find with a search.

---

## Part 2. What I found when comparing the two apps

These findings change the earlier rough plan, so they come first.

1. **KE's player is closer to NuvioTV's than we thought.** Earlier notes said KE has no
   `PlayerRuntimeController`. It does: KE moved it to `core/player/` and split it into 25 files
   (`PlayerRuntimeController*.kt`, ~18,000 lines). `PlayerViewModel` creates it as `controller`.
   That means NuvioTV's `PlayerRuntimeControllerServer.kt` (216 lines of extension functions)
   can be copied into `core/player/` and adjusted, instead of being rewritten. The player is
   still the riskiest phase, but it is less work.
2. **`enabledAddons()` already exists in KE** (`domain/model/Addon.kt`). Remove it from the
   "missing" list in `plex-port.md`.
3. **Plex needs a little of the Jellyfin/Emby code.** `PlexClient.kt`, `PlexProvider.kt` and
   `PlexAccountClient.kt` import `ServerClientIdentity`, `buildUrl` and `pathSegment` from
   `data/mediaserver/mediabrowser/MediaBrowserClient.kt`. We copy just those helpers into a new
   small file rather than the whole Jellyfin/Emby client.
4. **KE starts playback synchronously.** In KE, pressing a stream calls
   `StreamScreenViewModel.playbackInfoFor(stream)` directly from the screen (`StreamScreen.kt`
   lines 196 and 353) and it returns immediately. Plex needs a network call before it knows the
   URL. We need a new suspend path for Plex streams only (details in Phase 2).
5. **KE's stream repository has no "plugin" sources.** NuvioTV's `StreamRepositoryImpl` mixes
   addons, plugins and servers. KE's only has addons, so the server hook is a smaller, cleaner
   edit, but the NuvioTV code can't be pasted as-is.
6. **Account sync of servers needs a backend table we don't control.** NuvioTV's
   `core/sync/MediaServerSyncService.kt` uploads your server list to Nuvio's Supabase so other
   devices get it. KE talks to a Supabase too, but whether it has a `media_servers` table is
   unknown and outside our control. I recommend **leaving this out**: sign in on each TV. It can
   be revisited later.
7. **Sign-in has to come before playback.** You can't test "play a Plex copy" without a signed-in
   server, and the only other way to get one in is to hard-code a token. So I swapped the first
   two steps from the earlier order and added a "foundation" step that only makes the code
   compile.

### Revised order and branches

| Phase | Goal | Branch | Rough size |
| --- | --- | --- | --- |
| 0 | Server layer compiles inside KE, nothing visible | `plex/0-foundation` | ~4,000 lines copied, ~5 edits |
| 1 | Sign in to Plex from Settings | `plex/1-signin` | ~1,000 lines copied/redrawn, ~4 edits |
| 2 | Plex copies show in the stream list and play, progress reported to Plex | `plex/2-playback` | ~250 copied, ~15 edits |
| 3 | Plex libraries on Home, Library and Search | `plex/3-browse` | ~300 copied, ~12 edits |
| 4 | Watched state goes both ways between Nuvio and Plex | `plex/4-sync` | ~0 copied, ~10 edits |

Each phase branches from `main` after the previous one is merged, and each one must leave `main`
building and the app usable. This replaces the branch names in `plex-port.md`
(`plex/1-playback` … `plex/4-sync`); update that file when this plan is approved.

---

## Part 3. Working rules for every phase

- **Start a phase:**
  ```powershell
  git switch main
  git pull
  git switch -c plex/0-foundation
  ```
- **Build often.** After each group of copied files, run:
  ```powershell
  ./gradlew :app:compileFullDebugKotlin
  ```
  This only compiles (faster than building an APK) and shows every error. Fix errors from the top
  of the list down; later errors are often caused by earlier ones.
- **Run the unit tests** for anything we copied tests for:
  ```powershell
  ./gradlew :app:testFullDebugUnitTest --tests "com.nuvio.tv.data.mediaserver.*"
  ```
- **Install on the TV or emulator:** `./gradlew :app:installFullDebug` (the device must show up in
  `adb devices`). Our app id is `com.nuvio.tv.ke.plex`, so it installs next to normal KE.
- **Watch the logs** while testing: `adb logcat -s ServerPlayback PlexProvider ServerRepository`
  (the tags NuvioTV logs under). If nothing appears, `adb logcat | Select-String -Pattern Plex`.
- **Mark hand edits** with `// Plex:` so `git grep "// Plex:"` lists every place we touched KE.
- **Log what you copied** in the table at the bottom of `plex-port.md` (date, files, NuvioTV
  commit, what changed).
- **Strings.** Copied UI code refers to text like `R.string.servers_subtitle_switch_failed`. Those
  live in `app/src/main/res/values/strings.xml` in NuvioTV (42 server/Plex strings). Copy the
  ones each phase needs into KE's `strings.xml`, English only. A missing string shows up as
  "Unresolved reference: servers_…" at compile time.

---

## Phase 0. Foundation: the server layer compiles

**Goal:** all the non-UI Plex code lives in KE and compiles. Nothing changes on screen. This is
mostly copying, and it gets the big, low-risk part out of the way.

**Branch:** `plex/0-foundation`

### Files to copy (from NuvioTV, same path in KE)

General layer, `data/mediaserver/`:

| File | Lines | Notes |
| --- | --- | --- |
| `ServerModels.kt` | 224 | Shared data types (server, library, item, track). Copy. |
| `ServerProvider.kt` | 123 | The interface each provider implements. Copy. |
| `ServerMessages.kt` | 32 | Maps errors to strings. Copy, plus its strings. |
| `ServerStore.kt` | 35 | Encrypted storage of signed-in servers. Copy. |
| `ServerRepository.kt` | 427 | Central list of servers, per profile. Copy. |
| `ServerMatcher.kt` | 368 | Finds an addon movie/episode on the server by ids. Copy. |
| `ServerStreams.kt` | 94 | Turns matches into `Stream`s. Copy. |
| `ServerPlayback.kt` | 211 | Prepare URL, report progress, switch tracks. Copy. |
| `ServerCatalog.kt` | 283 | Libraries as fake addons. Copy now, used in Phase 3. |
| `ServerWatched.kt` | 162 | Mark watched on server. Copy now, used in Phase 4. |
| `ServerUserStateProjection.kt` | 118 | Import server watched state. Copy now, used in Phase 4. |
| `ServerSync.kt` | 153 | Types for account sync. Copy only if something imports it; otherwise skip (see Part 2, item 6). |

Plex provider, `data/mediaserver/plex/`: copy all six files (`PlexProvider.kt` 524,
`PlexModels.kt` 232, `PlexMapper.kt` 257, `PlexAccountClient.kt` 205, `PlexClient.kt` 138,
`PlexArtwork.kt` 102).

Helpers the layer needs:

| NuvioTV file | Where in KE | Notes |
| --- | --- | --- |
| `core/profile/ProtectedProfilePreferences.kt` (73) | same | Encrypted per-profile preferences. Copy. |
| `core/profile/ProfileScopedCredentialStore.kt` (6) | same | Tiny interface: "forget credentials for profile N". Copy. |
| `core/network/NoDelaySocketFactory.kt` (29) | same | Turns off Nagle's algorithm for snappier HTTP. Copy. |
| `core/tracking/TrackingMedia.kt` (149) | `core/tracking/TrackingExternalIds.kt` | Only `TrackingExternalIds` and `parseTrackingExternalIds` are needed. Copy those two pieces, not the whole file. |
| `core/streams/PlaybackAvailability.kt` | `core/streams/PlaybackAvailability.kt` | Only the `Addon.supportsResource(...)` function (line 12). Copy that one function. |
| `data/mediaserver/mediabrowser/MediaBrowserClient.kt` | `data/mediaserver/ServerHttp.kt` (new) | Only `ServerClientIdentity`, `buildUrl`, `pathSegment`. Then fix the three Plex imports to point at `com.nuvio.tv.data.mediaserver`. |

Dependency injection: copy `core/di/MediaServerModule.kt` and **trim** it: remove the Jellyfin,
Emby and Silo imports and their entries in `providers = listOf(...)`, leaving only
`PlexProvider(http, clientIdentity)`. Also remove the `profileClientIdentity` block if nothing else
uses it.

Tests (into `app/src/test/java/com/nuvio/tv/data/mediaserver/`): `ServerMatcherTest.kt`,
`ServerPlaybackTest.kt`, `ServerRepositoryTest.kt`, `ServerItemRefTest.kt`, `ServerCatalogTest.kt`,
`ServerWatchedTest.kt`, `ServerUserStateProjectionTest.kt`, `ServerTokenRenewalTest.kt` and
`plex/PlexTestHttp.kt`. Skip the Silo tests and `RefusedServerTypesTest.kt`. Some tests may build
fake Jellyfin servers; delete those cases rather than porting Jellyfin.

### Files to edit in KE

1. `domain/model/Stream.kt`: add `val serverTarget: ServerPlaybackTarget? = null` to the
   `Stream` data class (NuvioTV line 44), and add `?: serverTarget?.key()` to the identity key
   built around NuvioTV line 168. Because the new field has a default of `null`, no other KE code
   has to change.
2. `NuvioApplication.kt`: add the two Plex artwork interceptors to the image loader's
   `OkHttpClient` (NuvioTV lines 61 and 125 to 126). Plex poster URLs need your token added;
   these interceptors do that so Coil can load Plex posters. Not visible until Phase 3, but small
   and safe to do now.
3. `core/profile/ProfileManager.kt`: when a profile is deleted, call every
   `ProfileScopedCredentialStore` so Plex tokens for that profile are wiped. NuvioTV's
   `ProfileManager.kt` injects `Set<@JvmSuppressWildcards ProfileScopedCredentialStore>` (its
   line 26; the `@IntoSet` in `MediaServerModule` adds the repository to that set). Copy that
   pattern.
4. `app/src/main/res/values/strings.xml`: the strings referenced by `ServerMessages.kt`.

### Risks

- **Hidden dependencies.** A copied file may import something else KE doesn't have. The
  compiler will name it. For each one, decide: copy it, copy one function, or replace the call
  with a KE equivalent. Note every decision in `plex-port.md`.
- **Models that drifted.** KE and NuvioTV split years ago. `Meta`, `MetaPreview`, `Video`,
  `WatchProgress`, `CatalogDescriptor` may have different fields. `PlexMapper.kt` and
  `ServerCatalog.kt` construct these, so expect "No value passed for parameter …" or
  "Cannot find a parameter with this name" errors. Fix by matching KE's field names, never by
  changing KE's models.
- **`kotlinx.serialization`.** `ServerStore.kt` uses `@Serializable`. KE must have the
  serialization Gradle plugin enabled (it uses it for Supabase, so it should).

### How to test

- `./gradlew :app:compileFullDebugKotlin` passes.
- The copied unit tests pass.
- Install and open the app. Everything should look and behave exactly like before. If the app
  crashes at startup, it's almost always Hilt; `adb logcat` shows the stack trace.

**Done when:** it builds, tests pass, the app runs unchanged. Merge into `main`.

---

## Phase 1. Sign in to Plex from Settings

**Goal:** a "Plex" entry in KE's Settings where you can sign in with the PIN flow, pick a
server and Plex Home user, choose which libraries to use, and sign out.

**Branch:** `plex/1-signin`

### Files to copy

| NuvioTV file | Lines | Where in KE | Notes |
| --- | --- | --- | --- |
| `ui/screens/settings/PlexSignInFlow.kt` | 246 | `ui/screens/settings/plex/` | The PIN polling and server picking logic. Mostly copy. |
| `ui/screens/settings/PlexSignInDialog.kt` | 204 | `ui/screens/settings/plex/` | The UI. Redraw in KE's style (see Risks). |
| `ui/screens/settings/MediaServersViewModel.kt` | 115 | `ui/screens/settings/plex/PlexSettingsViewModel.kt` | Lists signed-in servers, sign out. Trim to Plex only. |
| `ui/screens/settings/MediaServersSettingsScreen.kt` | 171 | `ui/screens/settings/plex/PlexSettingsContent.kt` | List of servers. Redraw. |
| `ui/screens/settings/MediaServerSettingsScreen.kt` | 210 | `ui/screens/settings/plex/PlexServerSettings.kt` | One server: libraries, toggles, sign out. Redraw. |

Do not copy `ServerSignInDialog.kt` (Jellyfin/Emby address + password) or the Silo files.

The `plex/` subfolder is a different package (`com.nuvio.tv.ui.screens.settings.plex`), so the
copied files need their `package` line changed, and `internal` items from the parent settings
package won't be visible. That's fine; it keeps our code apart from upstream's.

### Files to edit in KE

1. `ui/screens/settings/SettingsNavigation.kt`: KE's settings are a fixed list of categories
   (`SettingsCategory`: Account, Profiles, Appearance, Layout, Content discovery, Integration,
   Playback, About, Advanced, Debug). Add Plex as a row under **INTEGRATION** (where the TMDB
   key lives), rather than a new category. A new `SettingsEntry` value may be needed if the row
   opens a panel, like `TMDB_KEY` does.
2. `ui/screens/settings/SettingsScreen.kt`, which draws the Integration category, to add the row.
3. `app/src/main/res/values/strings.xml`: sign-in strings.
4. Possibly `ui/navigation/NuvioNavHost.kt` if the server-detail screen is a full screen rather
   than a panel. Prefer a panel, to avoid touching the nav host.

### Risks

- **KE's look is different.** KE has its own settings kit (`SettingsKit.kt`, `SettingsPanels.kt`)
  and dialog style. Reusing NuvioTV's Composables will look out of place and may not compile
  (NuvioTV uses `ui.components.NuvioDialog`). Plan to keep NuvioTV's *logic* (ViewModel,
  `PlexSignInFlow`) and rewrite the *drawing* with KE's components. Open an existing KE
  integration row (TMDB key) and copy its structure.
- **TV remote focus.** On Android TV every control must be reachable with the D-pad. Test that
  you can move to every button and back out with the Back key without getting stuck.
- **QR code.** NuvioTV may draw the plex.tv/link QR with its own helper. KE has `core/qr/`; use
  KE's.
- **Profiles.** Servers are stored per Nuvio profile. Sign in on profile A, switch to profile B:
  B should show no servers. This is intended.

### How to test

1. Settings, Integration, Plex, Sign in. A code and QR appear.
2. On your phone go to plex.tv/link and enter the code. Within a few seconds the TV moves to
   the server list.
3. Pick your server (and Plex Home user if you have several). It shows your libraries.
4. Force-close the app (`adb shell am force-stop com.nuvio.tv.ke.plex`) and reopen: still signed
   in.
5. Switch Nuvio profile: other profile has no Plex server. Switch back: still there.
6. Sign out: server removed.
7. Try with the TV on a different network from the server (or server off): sensible error,
   no crash.

**Done when:** all of the above works. Nothing else in the app has changed yet. Merge.

---

## Phase 2. Play Plex copies from the stream list

**Goal:** when you open a movie or episode that is also in your Plex library, Plex copies appear
in the stream list (with a "Plex" or server-name label). Choosing one plays it, Plex shows it as
"now playing", and your position is saved to Plex. Audio and subtitle switching work for Plex
transcodes.

**Branch:** `plex/2-playback`

This is the hardest phase because it touches KE's core screens. Do it in three slices and build
and test after each.

Deferred from Phase 0: two `ServerPlaybackTest` cases (`catalogMetadataListsServerFilesFirst`,
`autoplayCanChooseServerCandidates`) need KE's `StreamAutoPlaySelector` to accept `preferredNames` and
`selectedPlugins`. Restore them from NuvioTV when the autoplay changes land.

### Slice A: Plex copies appear in the stream list

Edit `data/repository/StreamRepositoryImpl.kt` (KE, 635 lines):

- Inject `serverStreams: ServerStreams`.
- In `fetchStreamsFromAllSources` (around KE line 168), get
  `serverStreams.sources(type, videoId, season, episode, forceRefresh)` and treat each source
  as one more job next to the addons: count it in `totalJobs` (KE line 198), and for each source
  launch `source.load()` and send its streams into the same result channel the addons use.
  Copy the shape from NuvioTV lines 254 to 400, but skip everything about plugins.
- Add server source names to the "which sources were tried" list used for the empty/failed
  message.
- Use `serverTarget?.key()` in the dedup key (`dedupKey`, KE line 450) so two Plex copies of the
  same file don't merge with each other or with addon streams.
- `core/player/StreamAutoPlaySelector.kt` (exists in KE too): NuvioTV treats
  `serverTarget != null` streams as always eligible for auto-play (NuvioTV lines 44, 123, 127).
  Add the same three checks to KE's copy.

Test: open a movie you own in Plex. A Plex entry appears in the list. Nothing plays yet.

### Slice B: pressing a Plex copy plays it

Edit `ui/screens/stream/StreamScreenViewModel.kt` and `StreamScreen.kt`:

- KE's `playbackInfoFor(stream)` is a normal function the screen calls on press. For Plex we
  need to call `serverPlayback.prepare(target)` first, which is `suspend` (network). Add a new
  ViewModel function, for example `fun onServerStreamPressed(stream: Stream)`, that launches a
  coroutine, calls `prepare`, builds the `StreamPlaybackInfo` with the returned URL and headers,
  and emits it through whatever KE uses to navigate to the player.
- In `StreamScreen.kt` at the two call sites (lines 196 and 353), branch: if
  `stream.serverTarget != null` call the new function, otherwise keep the existing call. Keep the
  existing path untouched for every non-Plex stream.
- Show a short loading state while preparing (Plex can take a second to decide on transcoding),
  and an error toast using `serverPlaybackMessageRes()` if it fails. NuvioTV's version is
  `prepareServerStream` around line 1674 of its `StreamScreenViewModel.kt`.
- Check `core/stream/PrefetchSelectionSupplier.kt` (its comment at line 137 mentions
  `playbackInfoFor`). KE pre-opens likely streams to start faster; Plex streams must be excluded
  from prefetch, because their URL doesn't exist until `prepare` runs.

Test: press the Plex copy. It plays. Seek, pause, back out.

### Slice C: the player tells Plex what's happening

Copy NuvioTV `ui/screens/player/PlayerRuntimeControllerServer.kt` to
`core/player/PlayerRuntimeControllerServer.kt` and change its `package` line. Then:

- `core/player/PlayerRuntimeController.kt`: add `serverPlayback` and `serverStreams` as
  constructor parameters, plus a `reportedServerUrl: String?` field the server file uses.
- `ui/screens/player/PlayerViewModel.kt` (around line 124, where `controller` is built): inject
  `ServerPlayback` and `ServerStreams` and pass them in.
- `core/player/PlayerRuntimeControllerPlaybackEvents.kt`: call `reportServerPlayback()` where
  playback state changes (NuvioTV calls it at its lines 474 and 563: on each progress tick and on
  play/pause/buffer changes). In KE, `startProgressUpdates()` (line 199) is the natural tick.
  Call `stopServerPlayback()` when playback ends or the player is released (find KE's release in
  `PlayerRuntimeControllerLifecycle.kt`).
- Resume position: `newerServerProgress(saved)` lets Plex's resume point win if it's newer than
  Nuvio's. Hook it where KE loads the saved position at start-up
  (`PlayerRuntimeControllerStartup.kt` or `Initialization.kt`; search for `WatchProgress`).
- Next episode and source switching from inside the player (KE
  `PlayerRuntimeControllerStreams.kt`): where KE reloads streams for the next episode or the
  in-player source list, add server sources the same way as in Slice A, and route Plex picks
  through `prepare` (NuvioTV's `prepareServerTarget`-style helper in the server file).
- Fallback: if a Plex direct play fails, `serverPlayback.canFallback(url)` / `fallback(url)` asks
  Plex for a transcode instead. Hook into KE's error path
  (`PlayerRuntimeControllerErrorRecovery.kt`) *before* KE moves on to the next source.
- Audio/subtitle switching for transcodes: when Plex is transcoding, changing tracks means asking
  Plex for a new stream (`switchAudio`, `switchSubtitle`). Hook into
  `PlayerRuntimeControllerTrackSelection.kt` only when `isServerStream` is true. This is the
  most fiddly hook; it's fine to ship Slice C without it and add it as a follow-up.
- Stats overlay: `serverPlaybackSummary()` shows "Direct play" or "Transcode · reason". Optional;
  KE has its own `PlaybackStatsOverlay.kt`.

### Risks

- **KE's player is heavily customised** (engine failover between ExoPlayer and MPV, freeze
  recovery, placeholder rejection, stream limits). Some of those may fight Plex. For example,
  engine failover might retry the same Plex URL in MPV after Plex already ended the session.
  Watch for this in testing; the fix is usually "if `isServerStream`, skip that behaviour" or
  "call `fallback` first".
- **Matching misses.** `ServerMatcher` finds items by IMDb/TMDB/TVDB id from Plex's metadata
  agents. Items with old Plex agents or bad matches won't show up. That's the same as NuvioTV;
  not our bug.
- **Timeline reports.** If progress reporting is wrong, Plex shows the item stuck as "playing"
  on other devices. Make sure `stopServerPlayback()` runs on every exit path (Back, next episode,
  error, app backgrounded).
- **Merge conflicts later.** This phase edits the busiest upstream files. Keep each edit to a few
  lines that call into our own files, and mark them `// Plex:`.

### How to test

1. A movie you own: Plex copy appears, plays, seeks, pauses.
2. Open Plex Web on a computer, Dashboard: the TV appears as playing, with the right position
   and pause state. Stop on the TV: it disappears from the dashboard within a few seconds.
3. Watch 10 minutes, back out, open the same movie in Plex Web: resume point is about right.
4. An episode: Plex copy appears; finish it; next-episode flow offers and plays the next episode's
   Plex copy.
5. A 4K HEVC or high-bitrate file on a slow Wi-Fi: Plex transcodes; dashboard shows "Transcode".
6. Turn the Plex server off and press a Plex copy: an error message, no crash, other sources still
   play.
7. A movie *not* in Plex: stream list looks exactly like before.
8. Auto-play enabled: Plex copies are eligible.

**Done when:** 1 to 4, 6 and 7 pass. 5 and 8 can be follow-ups if they misbehave. Merge.

---

## Phase 3. Browse Plex libraries

**Goal:** your Plex libraries appear as rows on Home, in Library, and their contents in Search.
Opening a Plex-only item (not on any addon) shows its details and plays from Plex.

**Branch:** `plex/3-browse`

### Files to copy

| NuvioTV file | Lines | Where in KE | Notes |
| --- | --- | --- | --- |
| `ui/screens/ServerCatalogViewModel.kt` | 67 | same | Screen for a server collection / "see all". |
| `ui/screens/library/LibraryServersViewModel.kt` | 72 | same | Library tab section for servers. |
| `ui/screens/library/LibraryServerContent.kt` | 94 | same | Its UI. Redraw in KE's library style. |
| the `ServerCatalogDestination` composable | ? | same | Find with `git grep -n "fun ServerCatalogDestination"` in NuvioTV. |

### Files to edit in KE

1. `ui/screens/home/HomeViewModelCatalogPipeline.kt` (KE line 110): KE collects
   `addonRepository.getInstalledAddons()`. Combine it with `serverCatalog.addons` so server
   libraries are treated as more addons (NuvioTV `HomeViewModelCatalogPipeline.kt` line 133 does
   exactly this). Inject `ServerCatalog` into `HomeViewModel`.
2. Home catalog ordering (`core/sync/HomeCatalogOrdering.kt`, `HomeCatalogSettingsSyncService.kt`):
   make sure server rows can be reordered/hidden in KE's catalog order settings and don't get
   uploaded to the account as if they were real addons. Check how NuvioTV's
   `HomeCatalogSyncSupport.kt` filters them.
3. `ui/screens/search/SearchViewModel.kt` (KE line 367) and `DiscoverViewModel.kt` (line 131):
   add `serverCatalog.searchAddons.first()` to the addon list used for searching.
4. `ui/navigation/NuvioNavHost.kt`: two branches NuvioTV added (its lines 379 and 1524): if a
   detail id is a server collection, or a "see all" is for a server addon, go to
   `ServerCatalogDestination` instead.
5. `ui/screens/detail/MetaDetailsViewModel.kt`: detail pages for Plex-only items (id is a server
   id). NuvioTV uses `ServerItemRef` here; search its file for `ServerItemRef` to see the hooks.
6. Library screen (`ui/screens/library/LibraryScreen.kt` / `LibraryViewModel.kt`): add the server
   section.
7. Stream list for Plex-only items: `serverStreams.isNativeRequest(videoId)` is true for these,
   and NuvioTV then skips addons entirely (no point asking Torrentio about a Plex id). Add that
   check in `StreamRepositoryImpl` and the player's next-episode loader.

### Risks

- **Home is KE's most customised screen** (Marquee home, prefetch, hero backdrops, continue
  watching rules). Fake addons may trip assumptions, for example code that calls an addon's URL
  directly. Search KE's home code for `transportUrl` or `baseUrl` uses that would break on a
  server addon.
- **Poster loading.** Plex artwork needs the token interceptor added in Phase 0. If posters are
  blank, check that interceptor is on the image loader KE actually uses
  (`core/di/ImageLoaderModule.kt` in KE may build its own client rather than the one in
  `NuvioApplication.kt`).
- **Performance.** Large Plex libraries can be slow to page. NuvioTV pages them; keep its paging.

### How to test

1. Home shows rows such as "Movies (My Plex)". Posters load.
2. Open a Plex-only home video or something your addons don't know: details page, Play, it plays.
3. Search a title that's only in Plex: it appears.
4. Library tab shows the Plex section.
5. Hide or reorder a Plex row in catalog settings; it sticks after restart.
6. Sign out of Plex: rows disappear, nothing crashes.

**Done when:** all pass. Merge.

---

## Phase 4. Watched state sync

**Goal:** marking something watched in Nuvio marks it watched on Plex, and things you watched
in Plex elsewhere show as watched in Nuvio.

**Branch:** `plex/4-sync`

Copy `data/mediaserver/ServerUserStateProjection.kt` and its test now (deferred from Phase 0: it needs
`WatchProgressRepository.saveProgressBatch` and profile-aware `WatchedItemsPreferences` reads that KE lacks;
add those or adapt the file to KE's APIs). `ServerWatched.kt` came in Phase 0.

### Files to edit in KE

1. `data/repository/WatchProgressRepositoryImpl.kt`: NuvioTV injects `serverWatched` and calls
   a `syncServerWatched(...)` helper when items are marked watched/unwatched or completed (its
   lines 998, 1079, 1177, 1239, helper at 1244). Add the same helper and calls at KE's matching
   places.
2. `core/sync/WatchedItemsSyncService.kt`: NuvioTV uses `ServerItemRef` here so server-only ids
   aren't pushed to the Nuvio account as if they were IMDb ids. Copy that filter.
3. Where KE builds "watched" and "continue watching" state (`data/local/WatchedItemsPreferences.kt`,
   `WatchProgressPreferences.kt`, home `HomeViewModelContinueWatching.kt`): plug in
   `ServerUserStateProjection` so Plex's watched/in-progress flags appear. Follow NuvioTV's usages
   (`git grep -n "ServerUserStateProjection" -- app/src/main` in NuvioTV).
4. The per-server "Import watch state" toggle from Phase 1 should control step 3.

### Left out on purpose

- `core/sync/MediaServerSyncService.kt` (syncing your *server list* through the Nuvio account).
  See Part 2, item 6. If you want it later, first confirm KE's Supabase has the table NuvioTV
  writes to.

### Risks

- **Loops.** Nuvio marks watched, pushes to Plex, Plex state comes back, Nuvio treats it as a new
  change, pushes again. NuvioTV avoids this; port its guards exactly and test for it.
- **Trakt and others.** KE may also sync watched state to Trakt or Simkl. Make sure a Plex import
  doesn't trigger a flood of Trakt scrobbles. Test with a small library first.
- **Two profiles, one Plex user.** Watched state from Plex lands in whichever Nuvio profile is
  signed in to that server.

### How to test

1. Mark a movie watched in Nuvio: within a minute it shows watched in Plex Web.
2. Mark it unwatched: same.
3. In Plex Web mark a different movie watched; reopen the app: it shows watched (with the import
   toggle on), not watched (toggle off).
4. Finish an episode in Nuvio playing from an addon source (not Plex): Plex marks it watched
   too, if Plex has that episode.
5. Leave the app idle 10 minutes with logcat open: no repeating sync traffic.

**Done when:** all pass. Merge. Plex port complete.

---

## Part 4. After the port

- **Upstream KE updates.** Follow the steps in `plex-port.md`. Conflicts will be at the
  `// Plex:` lines; keep both sides.
- **NuvioTV Plex updates.** `git pull` in `../NuvioTV`, then
  `git log --oneline 10ce212e1..HEAD -- app/src/main/java/com/nuvio/tv/data/mediaserver` lists
  Plex changes since our baseline. Copied files can usually be re-copied; re-apply our trims
  (noted in the log).
- **Possible follow-ups:** server-list account sync, transcode track switching (if deferred from
  Phase 2), Jellyfin/Emby (the layer supports them; it would be mostly copying their provider
  folders).

## Decisions (2026-11-27)

1. Sign-in before playback, with a Phase 0 foundation branch: yes.
2. Leave out syncing the server list through the Nuvio account: yes.
3. Plex lives under Settings, Integration: yes.
