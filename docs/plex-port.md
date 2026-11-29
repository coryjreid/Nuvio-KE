# Porting notes: Plex from NuvioTV into Nuvio KE

Record what we copy, from which commit, and what we had to change, so a later upstream merge
or re-port is easy to reason about.

## Repo setup

- `origin` = github.com/coryjreid/Nuvio-KE (our fork, push here).
- `upstream` = github.com/Arshad-Kamal/Nuvio-KE (pull only; push set to `DISABLED`).
- NuvioTV is read from a separate checkout as reference only; never edited. It lives next to
  this repo at `../NuvioTV` (github.com/NuvioMedia/NuvioTV, branch `dev`, push set to `DISABLED`).
  Run `git pull` there to see newer Plex changes.
- Branches: `main` is our working app and always builds. `feature/plex` collects the whole Plex
  port: each step gets its own branch (`plex/0-foundation`, `plex/1-signin`, `plex/2-playback`,
  `plex/3-browse`, `plex/4-sync`) made from `feature/plex` and merged back into it when it works.
  When all of Plex is done, `feature/plex` is merged into `main` once. (It can't be named just
  `plex`, because Git can't have a branch `plex` next to branches named `plex/...`.) Details per phase are in [plex-implementation-plan.md](plex-implementation-plan.md).

Taking a new upstream KE release:

```powershell
git fetch upstream
git switch -c sync/upstream-ke develop
git merge upstream/main
```

Then build, test on the emulator, and merge the branch into `develop`.

Conflicts only appear where we added Plex hooks. Build, then `git push`.

## Baselines

| Repo | Commit | Date | Version |
| --- | --- | --- | --- |
| NuvioTV (source of the Plex code) | `10ce212e1` | 2026-11-27 | 1.2.0-beta.4+ (dev) |
| Nuvio KE upstream (our fork's base) | `29c70d5` | 2026-11-27 | 1.3.0 (versionCode 1475) |

## Fork-level changes (not Plex)

- `app/build.gradle.kts`: `applicationId` `com.nuvio.tv.ke` -> `com.nuvio.tv.ke.plex`, app name
  "Nuvio KE Plex". Installs beside upstream KE. KE's update check only runs for `com.nuvio.tv.ke`
  (`core/update/UpdateRelease.kt`), so it is off in our build.

## What we port (plan)

| Step | Goal | Status |
| --- | --- | --- |
| 0. Foundation | Server layer and Plex provider compile in KE, nothing visible | Done, merged into `feature/plex` |
| 1. Sign-in | Plex under Settings > Integration, PIN sign-in | Done, merged into `feature/plex` (tested on the TV 2026-11-27) |
| 2. Play from Plex | Plex copies in the stream list, playback reported to Plex | Done, merged into `feature/plex` (tested on the Android TV emulator 2026-11-28; real-TV test pending) |
| 2.1 Plex playback polish | Cosmetic fixes found in Phase 2 testing (see Phase 2.1 below) | Done 2026-11-28 (emulator), branch plex/2.1-cosmetics |
| 3. Browse libraries | Plex rows on Home, Library, Search | Done 2026-11-28 (emulator), merged into `feature/plex` |
| 4. Watched sync | Watched state both ways | Done 2026-11-28 (emulator), merged into `feature/plex` |

Decided 2026-11-27: sign-in comes before playback; syncing the server list through the Nuvio
account (`core/sync/MediaServerSyncService.kt`) is left out, so sign in on each TV.

Not needed for Plex: `data/mediaserver/jellyfin/`, `emby/`, `mediabrowser/`, `silo/`.

Missing in KE that the server layer imports (resolved in Phase 0, see the log): `core.profile.ProfileScopedCredentialStore`,
`core.profile.ProtectedProfilePreferences`, `core.streams.supportsResource`,
`core.tracking.TrackingExternalIds` / `parseTrackingExternalIds` (in NuvioTV's `TrackingMedia.kt`),
`core.network.NoDelaySocketFactory`, and `ServerClientIdentity` / `buildUrl` / `pathSegment` from
`mediabrowser/MediaBrowserClient.kt`. (`enabledAddons` already exists in KE.)

## Log

| Date | Change | NuvioTV files | Notes |
| --- | --- | --- | --- |
| 2026-11-27 | Phase 0: server layer and Plex provider | see below | NuvioTV `10ce212e1`, branch `plex/0-foundation` |
| 2026-11-27 | Phase 1: Plex sign-in under Settings > Integration | see below | NuvioTV `10ce212e1`, branch `plex/1-signin` |
| 2026-11-28 | Phase 2: Plex copies in the stream list, playback, reporting | see below | NuvioTV `10ce212e1`, branch `plex/2-playback` |
| 2026-11-28 | Phase 2.1: cosmetic fixes found in Phase 2 testing | none | branch plex/2.1-cosmetics, see "Phase 2.1" below |
| 2026-11-28 | Phase 3: Plex libraries on Home, Library, Search, Discover; Plex-only titles | see "Phase 3" below | NuvioTV `10ce212e1`, branch `plex/3-browse` |
| 2026-11-29 | Phase 4: watched marks to Plex, Plex watch state into Nuvio, the two per-server switches | see "Phase 4" below | NuvioTV `10ce212e1`, branch `plex/4-sync` |

### Phase 0 details (2026-11-27, NuvioTV `10ce212e1`)

Copied unchanged (same path under `app/src/main/java/com/nuvio/tv/`):

- `data/mediaserver/`: `ServerCatalog.kt`, `ServerMatcher.kt`, `ServerMessages.kt`, `ServerModels.kt`,
  `ServerPlayback.kt`, `ServerProvider.kt`, `ServerRepository.kt`, `ServerStore.kt`, `ServerStreams.kt`,
  `ServerWatched.kt`, `ServerSync.kt`. `ServerSync.kt` was copied because `ServerRepository.kt` uses its types;
  it has no app dependencies and nothing calls the sync methods (account sync stays out).
- `data/mediaserver/plex/`: all six files. Only change: imports of `ServerClientIdentity`, `buildUrl`,
  `pathSegment` point at `com.nuvio.tv.data.mediaserver` instead of `...mediabrowser`.
- `core/profile/ProtectedProfilePreferences.kt`, `core/profile/ProfileScopedCredentialStore.kt`,
  `core/network/NoDelaySocketFactory.kt`.

Copied in part:

- `core/tracking/TrackingExternalIds.kt`: `TrackingExternalIds` and `parseTrackingExternalIds` from NuvioTV
  `core/tracking/TrackingMedia.kt`.
- `core/streams/PlaybackAvailability.kt`: only `Addon.supportsResource` from the NuvioTV file of the same name.
- `data/mediaserver/ServerHttp.kt` (new): `ServerClientIdentity`, `buildUrl`, `pathSegment` from NuvioTV
  `data/mediaserver/mediabrowser/MediaBrowserClient.kt`.
- `core/di/MediaServerModule.kt`: Plex provider only; the per-profile client identity used by Jellyfin/Emby is gone.
- `res/values/strings_plex.xml` (new, instead of editing `strings.xml`, so upstream KE merges never conflict):
  the 14 `servers_*` strings the layer uses, English only, from NuvioTV `res/values/strings_servers.xml`.

Changed in copied code (marked `// Plex:`):

- `plex/PlexProvider.kt`: dropped `isStreamProvided = true` on `Subtitle` (KE's `Subtitle` has no such field).

Deferred:

- `data/mediaserver/ServerUserStateProjection.kt` and its test: Phase 4. It needs KE APIs that don't exist
  yet (`WatchProgressRepository.saveProgressBatch`, `WatchedItemsPreferences.observeAllItems(profileId)`,
  `getWatchedEpisodesForContent(id, profileId)`). Nothing else uses it.
- Two cases in `ServerPlaybackTest.kt` (`catalogMetadataListsServerFilesFirst`,
  `autoplayCanChooseServerCandidates`): Phase 2. They need KE's `StreamAutoPlaySelector` to take
  `preferredNames` and `selectedPlugins`, which is the Phase 2 autoplay work.

Hand edits in KE (all marked `// Plex:`, list them with `git grep "// Plex:"`):

- `domain/model/Stream.kt`: `serverTarget` field; added to `stableKey`, and (KE-only) to `badgeMergeKey`
  so two Plex copies with the same name don't merge.
- `core/di/NetworkModule.kt`: the two Plex artwork interceptors on the `@Image` client. KE builds the image
  client here, not in `NuvioApplication.kt` as NuvioTV does. The signer is injected as `dagger.Lazy`, with a
  `null` default so KE's existing tests that call `provideImageOkHttpClient()` still work.
- `core/profile/ProfileManager.kt`: deleting a profile wipes its Plex sign-in.
- `core/auth/AccountLocalDataResetService.kt`: signing out of the Nuvio account wipes all Plex sign-ins
  (NuvioTV does the same).
- `core/tmdb/TmdbMetadataService.kt`: `cachedOriginalTitle` (4 lines from NuvioTV), used by `ServerMatcher`.

Tests copied into `app/src/test/java/com/nuvio/tv/data/mediaserver/`: `FakeServerProvider.kt`,
`ServerCatalogTest`, `ServerDeviceOnlySignInTest`, `ServerItemRefTest`, `ServerMatcherTest`, `ServerPlaybackTest`,
`ServerRepositoryTest`, `ServerTokenRenewalTest`, `ServerWatchedTest`, and `plex/` (`PlexAccountClientTest`,
`PlexArtworkTest`, `PlexProviderTest`, `PlexTestHttp`). Test-only change: KE's `TmdbService.ensureTmdbId`
takes two arguments, so the mocks do too. Skipped: Silo tests, `mediabrowser/` tests, `RefusedServerTypesTest`.

Build note: KE has a `full` product flavor, so Gradle task names include it, for example
`:app:compileFullDebugKotlin`, `:app:testFullDebugUnitTest`, `:app:installFullDebug`.

### Phase 1 details (2026-11-27, NuvioTV `10ce212e1`)

New package `ui/screens/settings/plex/` (`com.nuvio.tv.ui.screens.settings.plex`):

- `PlexSignInFlow.kt`: copied unchanged from NuvioTV `ui/screens/settings/PlexSignInFlow.kt` (package line only).
  It runs the code at plex.tv/link, the server pick, the Plex Home user pick and the PIN.
- `PlexSettingsViewModel.kt`: from NuvioTV `MediaServersViewModel.kt`, trimmed to Plex. Dropped the password
  sign-in (Jellyfin/Emby), Silo, and the catalog-metadata and import-watch-state switches; those come back in
  Phases 3 and 4, when something reads them. It shows only connections whose provider is Plex.
- `PlexSettingsContent.kt`: the Plex rows (`plexSettingsItems`) and the panels they open (`PlexSettingsPanels`).
  Replaces NuvioTV's `MediaServersSettingsScreen.kt` and `MediaServerSettingsScreen.kt`, redrawn with KE's
  settings kit. NuvioTV opened a separate screen per server; here each server's rows sit in the Integration pane
  (switch with the server name, Libraries, Refresh libraries, Sign in again, Remove server), so no new route or
  `NuvioNavHost.kt` edit was needed. Libraries use KE's `SettingsChecklistPanel`; Remove asks in a side panel.
- `PlexSignInPanel.kt`: replaces NuvioTV's `PlexSignInDialog.kt` and the Plex parts of `ServerSignInSteps.kt`,
  redrawn as a KE `MarqueeSidePanelDialog`. The QR uses KE's `rememberQrCode`.

Hand edits in KE (marked `// Plex:`):

- `ui/screens/settings/TmdbSettingsScreen.kt` (the Integration pane): `rememberPlexSettings()`, the Plex rows
  after the TMDB rows, the Plex panels after the pane, and the pane subtitle "TMDB · Plex". The plan expected
  `SettingsNavigation.kt` and `SettingsScreen.kt` edits; neither was needed, because the Integration pane is
  drawn entirely by `TmdbSettingsContent`.

Strings: 54 more in `res/values/strings_plex.xml`, NuvioTV's wording where it had one; the `plex_settings_*` ones
are new for KE's layout.

Not copied: `ServerSignInDialog.kt` (address and password, Jellyfin/Emby), the Silo files, and NuvioTV's
`R.raw.plex_logo` (KE rows use Material icons).

### Phase 2 details (2026-11-28, NuvioTV `10ce212e1`)

Copied and trimmed:

- `core/player/PlayerRuntimeControllerServer.kt` (new) from NuvioTV `ui/screens/player/PlayerRuntimeControllerServer.kt`:
  `reportServerPlayback`, `stopServerPlayback`, `isServerStream`, `newerServerProgress`, `prepareServerStream`,
  `tryServerFallback`, plus a KE-only helper `switchToServerStreamIfNeeded` for in-player picks. Left out for now:
  audio and subtitle switching for transcodes (`selectServerAudio`, `selectServerSubtitle`, `clearServerSubtitle`,
  the server track lists in the UI state), `serverPlaybackSummary` for the stats overlay, and the Usenet/plugin
  helpers. `newerServerProgress` builds its own `WatchProgress` when Nuvio has none (NuvioTV's `currentWatchProgress`
  doesn't exist in KE).

Hand edits in KE (marked `// Plex:`):

- `data/repository/StreamRepositoryImpl.kt`: injects `ServerStreams`; each server source is one more job feeding the
  addons' result channel (counted in `totalJobs`, named in the tried-sources list for the failure message); a server
  id (Phase 3) skips the addons; `serverStreams.revision` is part of the search-session key; `serverTarget?.key()` in
  `dedupKey`. The two tests that build the repository pass a relaxed `ServerStreams` mock.
- `core/player/StreamAutoPlaySelector.kt`: server copies always count as playable, as installed, and pass the addon
  allow-list (NuvioTV's three checks).
- `ui/screens/stream/StreamScreenViewModel.kt`: injects `ServerPlayback`; `serverPlaybackInfoFor(stream)` calls
  `prepare` and returns the playback info with the server's url, headers and subtitles. It shows KE's hand-off status
  ("Starting <server>…") while it waits, takes it down on failure or on return to the screen, and never puts the url in
  the reuse-last-link cache (it ends with the server session).
- `ui/screens/stream/StreamScreen.kt`: both press paths (auto-play and a manual pick) call it for streams with a
  `serverTarget`; a failure shows a toast and the list. Every other stream takes the old path unchanged.
- `ui/screens/player/PlayerViewModel.kt`, `core/player/PlayerRuntimeController.kt`: `ServerPlayback` passed into the
  controller; `reportedServerUrl` and `serverPrepareJob` fields; `onCleared` stops the report.
- `core/player/PlayerRuntimeControllerPlaybackEvents.kt`: no Plex hooks any more; reporting moved to its own loop (see the fixes below).
- `core/player/PlayerRuntimeControllerObservers.kt`: both saved-progress loads go through `newerServerProgress`; the
  player's own link-cache write skips server urls.
- `core/player/PlayerRuntimeControllerStreams.kt`: `switchToSourceStream` and `switchToEpisodeStream` prepare a server
  copy first (in-player Sources and Episodes panels, next episode); `persistSelectedStreamForReuse` skips server copies.
- `core/player/PlayerRuntimeControllerErrorRecovery.kt`: `advanceToNextLiveSource` tries `tryServerFallback()` first, so a
  failed Plex direct play becomes a transcode before KE moves to another source. Every failover rung goes through it.

Not needed in KE: `PrefetchSelectionSupplier` (it only pre-warms a url, and a server copy has none until it plays) and
a flag through navigation (the player knows a server url from `ServerPlayback` itself).

Still deferred: the two `ServerPlaybackTest` cases (`catalogMetadataListsServerFilesFirst`,
`autoplayCanChooseServerCandidates`). KE's `StreamAutoPlaySelector` has no plugins, so `selectedPlugins` will never
exist; `preferredNames` comes with Phase 3, when "use server metadata" exists.

Known gaps to watch in testing: the automatic failover never picks a Plex copy as the next source (its url is empty
until prepared); KE's engine failover may retry the same Plex url in mpv; the "Last played" marker doesn't mark Plex rows.

Fixes after the first emulator test (2026-11-28):

- Reporting runs in its own one-second loop (`startServerReporting`, started from `PlayerViewModel`) instead of
  KE's progress job, which KE stops while paused (mpv): PAUSE and RESUME never reached Plex.
- The direct-play fallback is a ladder: direct play, then direct stream (new container, same video), then a full
  transcode (`ServerPlayerCapabilities.allowDirectStream`, Plex `directStream=0`). A device that can't decode the video
  (the emulator and 10-bit HEVC) failed the direct stream too. Touches the Phase 0 files `ServerModels.kt`,
  `ServerPlayback.kt` and `plex/PlexProvider.kt` (marked `// Plex:`); new test
  `PlexProviderTest.aFullTranscodeTurnsDirectStreamOff`.
  A first fallback the server answers with a transcode (it may still be HEVC) takes the full-transcode step too, once;
  test `ServerPlaybackTest.failedTranscodeFallsBackOnceToAFullTranscode`.

Fixes after the second emulator test (2026-11-28, emulator at 1080p):

- `PlayerRuntimeController.stopAndRelease` sends the STOP before the player is released. Pressing Back twice
  quickly used to report the stop at 0 ms, because `releasePlayer` resets the position first.
- `PlayerNetworkTestHold.kt` and `PlayerRuntimeControllerInitialization.kt` (`withPerPlayNetwork`): Plex streams skip
  KE's per-service network test and the per-film network row. A `*.plex.direct` name looks like a public host to
  `qualifiesForNetworkRule`, so a large Plex file held the start for the 13-step speed sweep (about 35 s).
- `plex/PlexProvider.kt`: the full-transcode fallback sends `PROFILE_EXTRA_H264` (video H.264 only). With
  `h264,hevc` on offer, Plex re-encoded a 10-bit HEVC file to 10-bit HEVC, which the same decoder refused again.
  Direct stream keeps `PROFILE_EXTRA`. `PlexProviderTest.aFullTranscodeTurnsDirectStreamOff` checks the header.

Checked and working on the emulator: Plex rows in episode and movie stream lists, direct play, the fallback ladder
ending in an H.264 transcode, START / PAUSE / RESUME / STOP reports, resume from saved progress through every fallback
attempt, the next-episode prompt and its Plex copy, and no `X-Plex-Token` in logcat. Saved progress under 2% of the
runtime doesn't resume; that is KE's general `WatchProgress.STARTED_THRESHOLD`, not a Plex bug. A STOP logged at 0 ms
for a failed attempt is not sent to Plex (`PlexProvider.report` skips the timeline for a play that never started).
Not yet tested on the real TV (Cory, 2026-11-28: TV testing paused for now).

## Phase 2.1: cosmetic fixes (done 2026-11-28)

Found while testing Phase 2 on the emulator. Playback and reporting already work; these only change what the screen
shows. To do on a `plex/2.1-cosmetics` branch cut from `feature/plex`.

Result (emulator-tested; all hand edits marked `// Plex:`):

- 1 Player badges: `PlayerRuntimeControllerTracks.refreshOsdTechBadges` uses `serverOsdHdrType` (OsdTechInfo.kt) for Plex streams: the HDR badge comes from the received video's colour transfer, not KE's DV-handling default that called a stream with no colour info HDR10 (Dolby Vision kept). No file-size badge for a Plex direct stream or transcode. `resolutionLabel` reads 4:3 video by its short side, so 960x720 is 720p (was 480p); tests in OsdTechInfoTest. Emulator: S1E4 shows `720p | AAC STEREO · PCM | 23.976 | 99 MB`.
- 2 Episode title: `applyEpisodeSwitchState` skips blank titles in its fallback chain.
- 3 "Starting stream…" on a long seek: not reproduced in five 6–12 minute seeks over adb (no player error, no restart). Skipped (Cory, 2026-11-28). Likely the seek reached the end or a press landed on Next Episode.
- 4 File-name tag: `StreamSourceRow` drops `behaviorHints.filename` before `ReleaseFactsParser` for Plex rows. The stream screen also always clears the Plex hand-off overlay on resume.
- 5 Last played: `persistSelectedStreamForReuse` caches Plex picks with blank url + filename + videoSize (matched by `lastPlayedIndex`'s filename/size matcher). `StreamScreenViewModel` "Reuse last link" skips cache entries with no url and no info hash, so it never autoplays an empty url.

1. **Player badges describe the source file, not the stream.** During a transcode the badges still read
   "1080p · HDR10 · E-AC-3 5.1 · 2.1 GB" while the stream is H.264 SDR. Even in direct play, a 720p SDR Simpsons
   episode showed "480p" and "HDR10". The badges should come from the stream actually playing (resolution, codec,
   HDR, audio) and drop the file size for a transcode.
2. **Episode title missing in the player after a Plex pick from the next-episode prompt.** S1E1 showed
   "S1 E1 · Simpsons Roasting on an Open …"; S1E2 (picked from the next-episode prompt) showed only "S1 E2".
3. **"Starting stream…" screen during a long seek.** Seeking far ahead in a Plex direct play brought back the
   pre-play "Starting stream… · Plex · <server>" screen until the new position buffered, instead of the player's
   normal buffering spinner.
4. **A word from the file name shown as a stream-row tag.** Plex rows show a third chip taken from the file name
   ("Simpsons", "Bart", "Homer" for "The Simpsons - S01E03 - Homer's Odyssey.mkv"), presumably parsed as a release
   group. Plex rows should show no such tag.
5. **"Last played" marker doesn't mark Plex rows** (noted as a known gap in Phase 2).

Not cosmetic, noted for later (not part of 2.1 unless Cory decides otherwise):

- A long seek is reported to Plex as a PAUSE followed by a RESUME at the new position.
- Plex titles resume only past KE's 2% threshold; Plex's own apps resume from almost any point. Consider a lower
  threshold for Plex items.
- Audio and subtitle switching during a transcode, and the stats line (`serverPlaybackSummary`), are not ported yet.

## Phase 3: browse Plex libraries (2026-11-28, NuvioTV `10ce212e1`)

Each signed-in Plex server is a fake addon (`ServerCatalog.addons`, base URL `nuvio-server://<connection>`, id
`server.<connection>`) whose catalogs are the chosen libraries, plus "Continue watching" and two search catalogs.
Titles keep Plex ids (`srv1:<connection>:<item>`) because "use catalog metadata" stays off (Phase 1 left that
switch out), so a Plex title opens a Plex details page and plays only from Plex.

New files:

- `ui/screens/ServerCatalogViewModel.kt` from NuvioTV (same path), plus what KE's grid takes: the card shape
  setting, watched ticks, poster options and the focus prefetch.
- `ui/screens/ServerCatalogScreen.kt` (KE-only): a copy of KE's `CatalogSeeAllScreen` fed by that view model.
  NuvioTV passes a `serverCatalog` into its See All screen instead; KE's See All screen belongs to Search.
- `ui/navigation/ServerCatalogDestination.kt` from NuvioTV, pointed at `ServerCatalogScreen`.
- `ui/screens/library/LibraryServers.kt` (KE-only): the Library's Plex tab rows. Replaces NuvioTV's
  `LibraryServersViewModel.kt` / `LibraryServerContent.kt` (its loading moved into `LibraryViewModel`).

Hand edits in KE (marked `// Plex:`):

- `data/repository/CatalogRepositoryImpl.kt`: a server addon's pages come from `ServerCatalog.catalog`, before
  KE's cache tiers (NuvioTV does it in `getCatalog`; KE's is in `fetchCatalog` so the rating cap still applies).
  `ServerCatalog` injected as `dagger.Lazy`; the three tests that build the repository pass a relaxed mock.
- `data/repository/MetaRepositoryImpl.kt`: server ids load their details from the server (`serverMeta`, 60 s cache,
  from NuvioTV) in `getMeta`, `getMetaFromAllAddons`, `getMetaFromPrimaryAddon`, `getCachedMeta`; a non-server id
  opened from a server row looks itself up in the addons. `ServerCatalog` is a nullable `dagger.Lazy` so KE's
  tests that build the repository with four arguments still compile.
- `ui/screens/home/HomeViewModel.kt`, `HomeViewModelCatalogPipeline.kt`: installed addons + server addons (NuvioTV
  line 133).
- `ui/screens/addon/CatalogOrderViewModel.kt`: Plex rows can be reordered and hidden (nullable `ServerCatalog`
  for the existing test).
- `core/sync/HomeCatalogSyncSupport.kt` (`withLocalServerKeys`, from NuvioTV) and
  `data/local/LayoutPreferenceDataStore.applyCatalogSettingsFromRemote`: the account never holds Plex rows (the
  upload lists installed addons only), so a download keeps this device's order, hidden flags and titles for them.
- `ui/screens/search/SearchViewModel.kt`, `DiscoverViewModel.kt`: `serverCatalog.searchAddons` added to the addons
  searched and browsed (nullable for the existing tests).
- `ui/navigation/NuvioNavHost.kt`: a Plex collection's Details route and a See All for a server addon (not from
  Search) open `ServerCatalogDestination` (NuvioTV lines 379, 1524); Library passes `onNavigateToServerCatalog`.
- `ui/screens/detail/MetaDetailsViewModel.kt`: `isServerItem`; no More like this, TMDB facts, episode ratings or
  trailer lookup for a server-only title.
- `ui/screens/library/LibraryShelves.kt`, `LibraryViewModel.kt`, `LibraryScreen.kt`: a Plex tab before History,
  shown while a server with libraries is signed in. Its shelves are each library's first page (50 titles);
  See all opens the whole library in `ServerCatalogScreen`. No Sort & filter grid on that tab.
- `ui/screens/stream/StreamScreenViewModel.kt`, `core/player/PlayerRuntimeControllerStreams.kt` (three places),
  `PlayerRuntimeControllerServer.installedAddonsFor`: no addons listed for a server-only title (the stream
  repository already skipped them in Phase 2).
- `data/repository/SubtitleRepositoryImpl.kt`, `data/trailer/TrailerService.kt`: nothing for server ids.
- `core/sync/LibrarySyncService.kt`, `domain/model/LibrarySyncReducer.kt`, `WatchProgressSyncService.kt`,
  `WatchedItemsSyncService.kt`: server ids are never pushed to the Nuvio account, and a library download keeps
  local server titles (NuvioTV's filters). The pull-side keeps for progress and watched marks
  (`WatchProgressPreferences`, `WatchedItemsPreferences` in NuvioTV) are left for Phase 4.

Strings: 6 more in `strings_plex.xml`.

Fixes after the first emulator test (2026-11-28):

- Settings > Content & Discovery: the "Home catalog order" row counts Plex rows too, like the screen it opens
  (`ContentDiscoveryViewModel`). With Plex rows and no addon rows the entry now shows as well.
- The Plex "Continue watching" row has no " - Movie" suffix on Home or on the catalog order screen
  (`ServerCatalog.isResumeCatalog`). The descriptor's type, and so its saved key, is unchanged.
- Library's Plex tab: the shelf header shows the loaded count without "+", as its See all tile does.
- Library's Plex tab: Back from a shelf's See all returns to the See all tile (`LibraryShelvesBand.saveSeeAllFocus`;
  the tile's focus index is the row's item count).

Not ported: NuvioTV's `AmbientSlideLoader` (KE has no ambient screen), "use catalog metadata" switch (titles
stay Plex-only; could come later), `preferredNames` autoplay (comes with that switch).

## Phase 4: watched state sync (2026-11-29, NuvioTV `10ce212e1`)

How it fits together:

- **Nuvio to Plex.** Every watched or unwatched mark in Nuvio (finishing in the player, the details page
  toggles, poster options, Home's mark watched) goes through `WatchProgressRepositoryImpl`, which now hands it
  to `ServerWatched`. `apply` writes marks of Plex titles (`srv1:` ids) to their server; if Plex refuses, the
  local mark is undone and a toast says so. `mirror` handles addon titles (IMDb/TMDB ids): on each server with
  **Use addon metadata** on, it finds the same movie or episode and marks it there.
- **Plex to Nuvio.** `ServerUserStateProjection` runs each time a Plex title's details load (its details page
  opens). With **Import watch progress** on, it copies Plex's watched marks (both ways) and newer in-progress
  positions into this profile's local history. It writes local storage only, so nothing is pushed back to Plex or
  the Nuvio account and no loop can start. It does not scan whole libraries.
- **Same show, one progress.** With **Use addon metadata** on, Plex rows show titles under their addon ids, so a
  show watched from Plex and from an addon shares one progress and one set of watched marks (the Phase 3 note).
  Off (the default, as in NuvioTV), Plex titles stay Plex-only (`srv1:` ids) with their own progress.

New file: `data/mediaserver/ServerUserStateProjection.kt` (and its test) from NuvioTV. Changes: progress goes into
`WatchProgressPreferences.saveProgressBatch` (KE's repository has no batch save; NuvioTV's call used
`syncRemote = false`, which also only wrote local storage), watched items are read with `getAllItems(profileId)`.

Hand edits in KE (marked `// Plex:`):

- `NuvioApplication.kt`: injects and starts `ServerUserStateProjection` (NuvioTV line 103).
- `data/repository/WatchProgressRepositoryImpl.kt`: `serverWatched` (nullable `dagger.Lazy`, so KE's four tests that
  build the repository still compile); `syncServerWatched` and `restoreServerWatched` from NuvioTV; calls in
  `markAsCompleted`, `markAsCompletedBatch`, `removeFromHistory`, `removeFromHistoryBatch`. KE's unwatch calls carry
  no episode video id, so `serverWatchMarks` takes a Plex episode's id from the cached Plex details or its saved
  progress (read before the progress is removed); an episode with neither is skipped and logged.
- `data/local/WatchProgressPreferences.kt` (`mergeRemoteEntries`, `replaceWithRemoteEntries`) and
  `data/local/WatchedItemsPreferences.kt` (`replaceWithRemoteItems`): an account download keeps this device's Plex-only
  entries (NuvioTV's keeps). The push side was filtered in Phase 3.
- `ui/screens/settings/plex/PlexSettingsViewModel.kt`, `PlexSettingsContent.kt`: per server, **Use addon metadata**
  and **Import watch progress** switches after the server's on/off switch (NuvioTV `MediaServerSettingsScreen.kt`).

Fix after the first emulator test (2026-11-28, Cory: "changes in Plex are not seen in Nuvio"), KE-only:

- `ServerUserStateProjection.refresh`, called once from `MetaDetailsViewModel.applyLoadedMeta` each time a details
  page opens. A Plex title is read from Plex again (the page may come from the 60-second details cache, which skipped
  the import). An addon title is looked up (`ServerMatcher.matchTitle`, new) on each server with **Use addon
  metadata** and **Import watch progress** on, and Plex's marks and newer progress are imported under the addon id.
  For addon titles an unwatched Plex item clears the local mark only when Plex reported it watched on an earlier
  open (`ServerPlayedMemory`, new, a small SharedPreferences store per profile and title), so a mark that came from
  addon viewing or the Nuvio account and never reached Plex is kept. When several Plex items match one title, an item
  counts as watched if any match is. The first open after updating can't clear a mark yet: Plex has to be seen
  "watched" once first.
- For all Plex titles: an unwatch from Plex also removes a completed progress entry (KE shows a title as watched if it
  has a watched item or a completed progress entry, and marking watched in Nuvio writes both), and an unplayed Plex
  item that has a resume position (a rewatch in progress) doesn't clear a mark.
- Plex changes still show when a title's details open (or the Library hero loads them), not on Home by themselves.

Emulator test with Cory (2026-11-28, **Use addon metadata** and **Import watch progress** on):

- Plex to Nuvio: marking and unmarking a movie (icon changed on screen) and an episode (log), a paused episode's
  resume position (log).
- Nuvio to Plex: marking and unmarking an episode (Cory checked in Plex); the unmark did not come back on reopening.
- A Plex unwatch of a mark made in Nuvio (log).
- Short idle check, about 5 minutes: no repeated marks or imports, no crash. This build logs no Plex requests, so it
  doesn't prove there was no traffic.
- "Log" means the import line was logged; the episode card was not confirmed on screen in the session log checks.
- Not tested: a rewatch in progress in Plex, Plex-only titles with the final build, a real TV.

Possible next step: live updates, so Plex changes show without reopening a title (a Plex websocket, or a periodic
re-check while a details page is open).

Strings: 4 more in `strings_plex.xml` (NuvioTV's wording).

Not ported: Plex-first ordering of the stream list when **Use addon metadata** is on (NuvioTV's
`preferredServerNames` in `StreamAutoPlaySelector.orderAddonStreams`); Plex rows sit where KE's normal source order
puts them. (Importing Plex's watch state for addon-id titles is KE-only: NuvioTV's projection reads Plex-only titles.)

