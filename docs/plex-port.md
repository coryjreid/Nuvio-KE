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
git switch main
git merge upstream/main
```

Conflicts only appear where we added Plex hooks. Build, then `git push`.

## Baselines

| Repo | Commit | Date | Version |
| --- | --- | --- | --- |
| NuvioTV (source of the Plex code) | `10ce212e1` | 2026-11-27 | 1.2.0-beta.4+ (dev) |
| Nuvio KE upstream (our fork's base) | `36f601f` | 2026-11-19 | 1.2.2 (versionCode 1442) |

## Fork-level changes (not Plex)

- `app/build.gradle.kts`: `applicationId` `com.nuvio.tv.ke` -> `com.nuvio.tv.ke.plex`, app name
  "Nuvio KE Plex". Installs beside upstream KE. KE's update check only runs for `com.nuvio.tv.ke`
  (`core/update/UpdateRelease.kt`), so it is off in our build.

## What we port (plan)

| Step | Goal | Status |
| --- | --- | --- |
| 0. Foundation | Server layer and Plex provider compile in KE, nothing visible | Done, merged into `feature/plex` |
| 1. Sign-in | Plex under Settings > Integration, PIN sign-in | Not started |
| 2. Play from Plex | Plex copies in the stream list, playback reported to Plex | Not started |
| 3. Browse libraries | Plex rows on Home, Library, Search | Not started |
| 4. Watched sync | Watched state both ways | Not started |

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
