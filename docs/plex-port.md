# Porting notes: Plex from NuvioTV into Nuvio KE

Record what we copy, from which commit, and what we had to change, so a later upstream merge
or re-port is easy to reason about.

## Repo setup

- `origin` = github.com/coryjreid/Nuvio-KE (our fork, push here).
- `upstream` = github.com/Arshad-Kamal/Nuvio-KE (pull only; push set to `DISABLED`).
- NuvioTV is read from a separate checkout as reference only; never edited. It lives next to
  this repo at `../NuvioTV` (github.com/NuvioMedia/NuvioTV, branch `dev`, push set to `DISABLED`).
  Run `git pull` there to see newer Plex changes.
- Branches: `main` is our working app and always builds; `plex/0-foundation`, `plex/1-signin`,
  `plex/2-playback`, `plex/3-browse`, `plex/4-sync` are one per porting step, merged into `main`
  when each works. Details per phase are in [plex-implementation-plan.md](plex-implementation-plan.md).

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
| 0. Foundation | Server layer and Plex provider compile in KE, nothing visible | Not started |
| 1. Sign-in | Plex under Settings > Integration, PIN sign-in | Not started |
| 2. Play from Plex | Plex copies in the stream list, playback reported to Plex | Not started |
| 3. Browse libraries | Plex rows on Home, Library, Search | Not started |
| 4. Watched sync | Watched state both ways | Not started |

Decided 2026-11-27: sign-in comes before playback; syncing the server list through the Nuvio
account (`core/sync/MediaServerSyncService.kt`) is left out, so sign in on each TV.

Not needed for Plex: `data/mediaserver/jellyfin/`, `emby/`, `mediabrowser/`, `silo/`.

Missing in KE that the server layer imports (recreate or stub): `core.profile.ProfileScopedCredentialStore`,
`core.profile.ProtectedProfilePreferences`, `core.streams.supportsResource`,
`core.tracking.TrackingExternalIds` / `parseTrackingExternalIds` (in NuvioTV's `TrackingMedia.kt`),
`core.network.NoDelaySocketFactory`, and `ServerClientIdentity` / `buildUrl` / `pathSegment` from
`mediabrowser/MediaBrowserClient.kt`. (`enabledAddons` already exists in KE.)

## Log

| Date | Change | NuvioTV files | Notes |
| --- | --- | --- | --- |
