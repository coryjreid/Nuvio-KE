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

# Part 2: New features

| # | Feature | Size | Status |
| --- | --- | --- | --- |
| F1 | Seerr: request movies and shows from inside the app | Large | Planned (all questions decided) |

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

**What it could look like (to design together):**

- **Settings > Integration:** a Seerr section with the Seerr server's address. Each profile signs in with its Plex
  account (Seerr's Plex sign-in), so there is no separate password or shared API key.
- **Details page:** on titles that are not in Plex, a **Request** button showing Seerr's status (not requested,
  requested, approved, downloading, available). For shows, pick which seasons to request.
- **Search results:** the same Request action on results that are not in Plex.
- **"My requests" view:** this profile's requests and their status.
- **When it lands:** once Plex has the title, the details page plays it from Plex (Phase 2 playback), so the
  live-updates work (item 1) helps here.
