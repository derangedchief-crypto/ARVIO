# Hub TV: StreamGuide 0.3.4 source integration

Imported from `/home/studio/REE/streamguide`, supplied by the
“TiviMate Reverse Engineering” chat (`ses_d6a887fd5ffege4GP5pnh3ToIo`).
The standalone source remains untouched.

This is an Android **library**, compiled directly into Hub's one APK. It has
no Application, Activity, launcher, credential vault, APK asset or classloader.
Hub's existing TV navigation route mounts `StreamGuideController.view` in its
existing Activity and disposes its player when leaving the route.

## Source retained

The guide screen, category menus, canvas EPG grid, timeline, theme, playback
overlay, channel model, logos, Xtream client, streamed XMLTV parser and their
original tests are imported from StreamGuide 0.3.4. The new TV route does not
use Hub's old `LiveTvScreen`, `TvViewModel`, guide index or EPG parser.
Guide fetching, channel matching, time navigation and rendering all use
StreamGuide code.

## Host adaptations

- The former Activity controller is a themed view controller with explicit
  lifecycle ownership, preserving its preview/fullscreen player and controls.
- Hub supplies the verified primary activation in memory; no additional login
  or credential copy is stored. Revocation and account rebinding stop playback.
- Preferences are scoped by Hub profile and account. The standalone migration
  that deleted generic cache filenames is removed.
- Home in the existing left navigation rail returns directly to Hub. On phones,
  the existing Menu button opens the same rail.
  Back closes fullscreen or open navigation panels first, then returns directly
  from the guide to Hub, without an exit/keep-watching prompt. Holding Back no
  longer sends the user into fullscreen. The original settings panel is preserved;
  Sign out clears Hub's primary activation and returns to its activation gate.
- `GuideScreen.kt` adds Hub branding, a persistent icon rail with expanded
  labels, mobile-only Menu and category focus retention. Remote Up/Down stays
  within the rail through Settings. `EpgGridView.kt` adds hold-OK favourites;
  short OK plays on release. EPG parsing remains unchanged.
  `Models.kt` exposes existing guide
  entries/aliases for cache persistence without changing guide matching.
  `UPSTREAM.sha256` covers two unmodified files. `HUB.sha256` separately
  pins the reviewed Hub changes to playback controls, XMLTV metadata, provider integration,
  TV styling and logo caching. Verify both with `sha256sum -c UPSTREAM.sha256 HUB.sha256`.
- Search is now a dedicated full-screen page based on the original TiviMate
  reference captures: search entry, voice action, history, horizontal channel
  cards and matching programmes. It searches the StreamGuide library, not
  another provider/guide engine. Back from search playback restores results;
  Back again restores the guide.
- Loaded channels/EPG are retained across TV visits and saved in an app-private
  metadata cache for process restarts. Credentials and live stream URLs are not
  saved; URLs are rebuilt using Hub's verified credentials. Fresh metadata is
  reused for 30 minutes; stale data is shown while refreshing. On a cold load,
  channels are shown before the XMLTV fetch finishes. Manual Refresh forces a
  provider update, and Sign out removes the scoped cache.
- The TV viewport is immersive landscape on phones as in StreamGuide, without
  Hub's mobile bottom bar; leaving restores Hub's requested orientation.
- Media3 is aligned with Hub's version so both VOD and live TV share one set of
  classes and resources.

## Verification

Run `:streamguide:testDebugUnitTest :streamguide:lintDebug` and
`:app:assembleSideloadDebug` after reserving a heavy-job slot.
The imported tests render TV guide and player-control images under
`build/visual-checks/`. Compare these with the original app's captures.
Provider/device playback and production-signed upgrades require separate
runtime verification; a rendered UI test is not evidence of those.
