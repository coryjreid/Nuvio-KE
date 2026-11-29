# Backlog

Work still to do in Nuvio KE Plex, so we can plan it together with other tasks. The Plex port's planned
phases (0 to 4) are done; see [plex-implementation-plan.md](plex-implementation-plan.md) and
[plex-port.md](plex-port.md).

The file has two parts: **Fixes and follow-ups** (mostly loose ends from the Plex port) and **New features**
(larger pieces of work that need their own design first). Each item, once agreed, gets its own branch.

Status values: **Open** (not planned yet), **Planned**, **In progress**, **Done**, **Parked**.

# Part 1: Fixes and follow-ups

| # | Task | Size | Status |
| --- | --- | --- | --- |
| 1 | Live Plex updates, plus a log line for every Plex read | Medium | Open |
| 2 | Plex score shown as "IMDb" with odd values | Small | Open |
| 3 | Plex copies first in the stream list when "Use addon metadata" is on | Small | Open |
| 4 | Playback leftovers from Phase 2 | Medium | Open |
| 5 | "Next up" picks the furthest watched episode, not the paused one | Small to medium | Open (question below) |
| 6 | Take the newest upstream KE release (1.3.0) | Medium | Done (2026-11-28) |
| 7 | Titles that are not in Plex | - | Moved to F1 (Seerr) |
| 8 | QR code for setting up the Nuvio account does not work | Small | Planned (decision to revisit later) |
| 9 | Plex library titles missing from Library > All | Medium | Planned (all questions decided) |
| 10 | "See all" shows the row's count, not the total | Small | Planned (all questions decided) |

## 1. Live Plex updates and Plex read logging

**Problem.** A change made in Plex (marking an episode watched or unwatched, watching on another device) only
reaches Nuvio when that title's details page opens, or when the Library hero loads it
(`ServerUserStateProjection.refresh`, called from `MetaDetailsViewModel.applyLoadedMeta`). Home, Continue watching
and the watched ticks stay out of date until then.

**Idea.**

1. Test first. Plex servers have an undocumented notifications websocket (a connection the server keeps open and
   pushes messages down, at `/:/websockets/notifications`). Connect to it on Cory's server, mark things watched and
   unwatched in Plex, and record which messages arrive. It is not documented, so we must see what it really sends.
2. If it reports watched and unwatched changes, listen while the app is open and run the existing import for the
   titles it names.
3. If it does not, fall back to polling: ask Plex every few minutes for recently changed items (for example
   recently viewed or "On Deck") and import those. No whole-library scans.
4. Add a log line for every Plex read (which request, which server, how many items, how long it took), so testing
   shows exactly what was read and when.

**Open questions.** How fresh is fresh enough (seconds or minutes)? Should it run only while the app is in the
foreground? (It should, to save the TV's resources.)

## 2. Plex score shown as "IMDb" with odd values

**Problem.** Plex titles show a score labelled "IMDb" with values that don't match IMDb (seen: 9.1). Not
investigated yet. Likely cause: Plex sends several ratings (its own audience rating, Rotten Tomatoes, TMDB, IMDb),
and our mapping puts whichever one comes first into KE's IMDb slot.

**Idea.** Check what Plex sends for a few titles, use the IMDb value only when Plex says it is IMDb, and either show
the other rating under its real name or hide it.

## 3. Plex copies first in the stream list

**Problem.** With **Use addon metadata** on, an addon title can be played from Plex, but Plex's copies sit wherever
KE's normal source order puts them. NuvioTV lists them first (`preferredServerNames` in
`StreamAutoPlaySelector.orderAddonStreams`). Noted as not ported in plex-port.md, Phase 4.

**Idea.** Port NuvioTV's ordering. This also lets the two deferred `ServerPlaybackTest` cases
(`catalogMetadataListsServerFilesFirst`, `autoplayCanChooseServerCandidates`) come in, if they fit KE.

## 4. Playback leftovers from Phase 2

Noted as "not cosmetic, for later" in plex-port.md, Phase 2.1:

- Plex titles resume only past KE's 2% threshold, while Plex's own apps resume from almost any point. Consider a
  lower threshold for Plex items.
- A long seek is reported to Plex as a PAUSE followed by a RESUME at the new position.
- Switching audio or subtitle tracks during a transcode, and the stats line (`serverPlaybackSummary`), are not
  ported yet.
- Known gap: the automatic failover never picks a Plex copy as the next source.

These can be one branch or split up; decide when planning.

## 5. "Next up" picks the furthest watched episode

**Problem.** Nuvio's "Next up" chooses the episode after the furthest one watched, not the episode you paused
part-way through.

**Question for Cory.** This is how Nuvio (and KE) behaves for every show, not only Plex ones. Change it for all
shows, or only for Plex shows? Changing it for all shows touches KE code that upstream also changes, so it may cause
merge conflicts with future KE releases.

## 6. Upstream KE release

`feature/plex` was merged into `main` on 2026-11-28 (`03ccc4e`), so that half is done.

Upstream KE 1.3.0 (`29c70d5`, versionCode 1475) is merged on branch `sync/upstream-ke` (merge `df293c4`), 19
conflicts resolved. Built and tested on the emulator, then merged into `develop`. The test found that a Plex copy the TV
cannot decode (10-bit HEVC) failed when Plex's conversion was HEVC too; fixed by asking Plex for H.264 as a last step
(`6d2d164`).

**Checks after 1.3.0:**

- Simkl can match Plex-only titles by title and year, so they may be scrobbled or marked there, and unmarking may
  not reach Simkl.
- Content filters judge Plex-only titles on words and genres only.
- A failed hand-picked Plex copy now tries transcoding, then stops at the error instead of trying another source
  (upstream's new hand-pick rule).
- Upstream now passes episode video ids when unmarking, and our Plex unmark could use them.

## 7. Titles that are not in Plex

Moved into feature F1: a title Nuvio shows that is not in Plex gets a **Request** button that requests it in Seerr.
Until F1 is built, the current "no streams" error for those titles stays as it is.

## 8. QR code for setting up the Nuvio account does not work

The QR code shown for setting up the Nuvio account does not work and needs fixing (Cory, 2026-11-29).

**What happens:** the screen shows "QR unavailable. Refresh to retry." and "An unexpected error occurred". Logcat:

```
QR_LOGIN[1] startTvLoginSession failed elapsedMs=2 error=IllegalArgumentException:
Expected URL scheme 'http' or 'https' but no scheme was found for /rest/...
  at com.nuvio.tv.core.auth.AuthManager.executeSupabaseJsonRequestAttempt(AuthManager.kt:592)
  at com.nuvio.tv.core.auth.AuthManager.startTvLoginSessionRpc(AuthManager.kt:460)
  at com.nuvio.tv.ui.screens.account.AccountViewModel.startQrSession(AccountViewModel.kt:214)
```

**Likely cause:** the Nuvio account server's address is empty in our build, so the app asks for `/rest/...` with no
server in front of it. Nuvio accounts run on Supabase, and `app/build.gradle.kts` reads the address and key from
`NUVIO_SUPABASE_URL`, `NUVIO_SUPABASE_ANON_KEY` and `NUVIO_SUPABASE_FALLBACK_URL` in `local.properties` (or the dev
properties file). Cory's `local.properties` has none of these, so they build as empty strings. Official Nuvio builds
have them filled in.

**Decided (Cory, 2026-11-29):**

- **Do not use the official Nuvio account server.** The repo's `local.example.properties` gives its address
  (`https://api.nuvio.tv`) but only a placeholder for its key, which upstream does not publish.
- **Hide the QR code sign-in unless a custom account server is set.** With no server address, the QR option does not
  appear, so the user never sees "QR unavailable" or "An unexpected error occurred".
- **Revisit later.** This is a for-now decision. Cory wants to come back to it (official server or our own, and how
  accounts should work in this app) before it is treated as final.

**Open questions:**

- Where a custom server is set: in `local.properties` when building (works today, Claude's assumption), or as a
  setting inside the app.
- Whether the other Nuvio account features that need the same server (email sign-in, sync, account profiles) should
  also be hidden when no server is set.

## 9. Plex library titles missing from Library > All

Nuvio's **Library** tab has an **All** sub-tab. Titles from the Plex libraries should appear there, and today they
do not (Cory, 2026-11-29). Phase 3 gave Plex its own tab in Library; **All** should include those titles too.

**Decided (Cory, 2026-11-29):**

- **Show each title once**, even when it is both in Nuvio's library and in Plex.
- **Include every Plex library** on the server.
- **Show which Plex library a title comes from** with a tag or another small indicator on its tile. Keep it subtle:
  the grid must stay easy to read and enjoy, not cluttered.

## 10. "See all" shows the row's count, not the total

The **See all** item at the end of a movie or TV row should show the **total** number of titles, not the number in
the row. For example, the Plex movie library has more than 50 movies, but See all says "50" (Cory, 2026-11-29).
This matters more once F2 makes rows shorter (default 15).

**Decided (Cory, 2026-11-29):** show the true total where it is known (Plex reports a library's total size). Where
the total isn't known (addon catalogs usually don't report one), See all shows **no number**.

# Part 2: New features

| # | Feature | Size | Status |
| --- | --- | --- | --- |
| F1 | Seerr: request movies and shows from inside the app | Large | Planned (all questions decided) |
| F2 | Setting for how many titles a row shows before "View all" | Small | Planned (all questions decided) |
| F3 | Sort and filter options on "View all" screens | Medium | Planned (all questions decided) |
| F4 | More score sources on the details page (IMDb, Rotten Tomatoes and others) | Medium | Planned (all questions decided) |

## F1. Seerr integration: request movies and shows

**Goal.** Request a movie or show from inside Nuvio and have it arrive in Plex, live, without leaving the TV.

**Background.** Seerr (the merged successor of Overseerr and Jellyseerr) is a request manager that runs next to a
Plex server. A user requests a title, Seerr passes it to Radarr (movies) or Sonarr (shows) to download, and Plex
picks it up when it lands. Seerr has a documented REST API (requests are made over HTTP with an API key or a
signed-in user).

**Decided (Cory, 2026-11-28):**

- Cory already runs **Seerr** (the current version, not Overseerr or Jellyseerr), so we build against Seerr's API only.
- **Each Nuvio profile signs in as its own Seerr user**, and Seerr's logins are Plex sign-ins. So a profile signs in
  to Seerr with the Plex account it already uses, and requests are credited to that person (with their own
  request limits).
- A title Nuvio shows that is **not in Plex** gets a **Request** button. Requests can start from the **details
  page** and from **Search results**. This replaces the parked item 7.
- **How we know a title is "not in Plex"**, in this order (Seerr manages the libraries, so it is the primary
  source):
  1. Ask Seerr. If Seerr says it is available, we have it.
  2. If Seerr says it is not available, check Plex (Phase 4's matcher, `ServerMatcher.matchTitle`, already looks
     addon titles up on Plex). If Plex has it, we have it.
  3. Only when both say it is not available is the title "not in Plex".

  If either one has it, no Request button is shown.
- **A profile not signed in to Seerr sees no Request button.**
- **When a request needs approval or hits the user's limit**, show Seerr's message as it is.
- **A new Requests page** is part of this feature (Cory, 2026-11-29). It shows active requests from Seerr. The layout
  and anything beyond the basics will be worked out later. Still to decide: whether it shows only this profile's
  requests or everyone's, and where the page is opened from.

**What it could look like (to design together):**

- **Settings > Integration:** a Seerr section with the Seerr server's address. Each profile signs in with its Plex
  account (Seerr's Plex sign-in), so there is no separate password or shared API key.
- **Details page:** on titles that are not in Plex, a **Request** button showing Seerr's status (not requested,
  requested, approved, downloading, available). For shows, pick which seasons to request.
- **Search results:** the same Request action on results that are not in Plex.
- **Requests page:** a new page that shows active requests from Seerr (decided by Cory, 2026-11-29; see above).
- **When it lands:** once Plex has the title, the details page plays it from Plex (Phase 2 playback), so the
  live-updates work (item 1) helps here.

## F2. Setting for how many titles a row shows before "View all"

**Goal.** Today a row of movies or shows holds 50 titles before its **View all** item, which is too much scrolling.
Make that number a setting.

**Decided (Cory, 2026-11-29):**

- The number of titles a row shows before **View all** becomes a configurable setting instead of a fixed 50.
- **Choices:** 10, 15, 20, 25 and 50. **Default: 15.**
- **One setting for the whole app**, not per profile, because not every profile can open Settings.
- **Which rows:** change the limit where it is set today. If one shared piece of code caps every row at 50 and then
  adds **View all**, the setting replaces that cap and covers every row that uses it. Check how this is built when
  the work starts, and raise any row that sets its own limit separately.
- **Where:** Settings > **Layout**.

## F3. Sort and filter options on "View all" screens

**Goal.** The **View all** screen for a row of movies or shows has no sort or filter options, which makes a long list
nearly impossible to get around (Cory, 2026-11-29). Add sort and filter options there.

**Decided (Cory, 2026-11-29):**

- **Sorts:** title # to Z, title Z to #, and release year.
- **Filters:** genre, release year, watched or unwatched, and available or unavailable (in Plex or not).
- **Jump to letter:** yes, add one.
- **Reuse what exists, don't reinvent it.** Other screens probably already have sort, filter or jump-to-letter
  controls. When the work starts, look at those screens and reuse their controls and code, so the View all screens
  look and behave the same as the rest of the app. Where an option can't work on a screen (for example an addon
  catalog that can't be filtered by a value), raise it with Cory instead of inventing a new pattern.
- **Remember the choice per row.** Each row keeps its own sort and filter. Opening a title's details and pressing
  Back must return to the same sort, filter and position in the list, never a reset view.
  This lasts only while the app is running; after the app is closed and reopened, rows start with the default view.

## F4. More score sources on the details page

**Goal.** Show scores from more sources on a title's details page, such as IMDb and Rotten Tomatoes (Cory,
2026-11-29).

**Related:**

- Item 2 (the Plex score shown as "IMDb" with odd values) touches the same score display, so plan the two together.
- The IMDb rating sources are switched off in Cory's builds because `local.properties` lacks their addresses
  (`IMDB_RATINGS_API_BASE_URL`, `IMDB_TAPFRAME_API_BASE_URL`; see item 8). The code also has MDBList support,
  which may already cover several sources. Check what exists before adding anything new.

**Decided (Cory, 2026-11-29):**

- **Sources:** the standard ones: IMDb, Rotten Tomatoes (critics and audience) and TMDB.
- **A free API key from a ratings service (for example MDBList) is fine.**
- **Also offer Metacritic and Letterboxd.**
- **Show up to 5 scores at once by default, and make that number configurable.**
- **Where:** Settings > **Layout** (same place as F2).
