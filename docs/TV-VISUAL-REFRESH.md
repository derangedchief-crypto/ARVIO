# Live TV visual refresh

Branch: `design/tv-visual-refresh`, based on `integration/hub-streamguide`.

Reference: the user's Rogers Xfinity home-screen images and
https://www.rogers.com/tv (reviewed 21 December 2026).

The selected guide reference is the user's second image: full-width listings,
blue selection, and programme information below the grid. Home follows the
floating-navigation Rogers reference. All changes are confined to StreamGuide
and its host TV-route binding.

Home, guide details, search results and programme details now support actual
provider XMLTV imagery and title-matched TMDB artwork, using Hub's existing
network configuration. TVmaze supplies matching show backgrounds/posters when
TMDB is unavailable or lacks a backdrop. Unmatched titles retain channel-logo fallbacks. XMLTV
categories and imagery survive the metadata cache, which can still read v1 files.
V1 metadata is displayed immediately and refreshed to obtain the new image fields.

Sports is an event-first screen with league tabs, actual ESPN schedules and
scores, team badges, and team-specific fanart from TheSportsDB. Event channel
matching requires both team names and an overlapping programme time; an
unmatched event opens an availability message rather than an unrelated stream.
These are external public services; coverage and availability are not guaranteed.
Their artwork and schedules are independent of Rogers/Xfinity's editorial feeds.

Search includes an alphabet keyboard usable with a TV remote. Programme details
open over real programme artwork. Settings continues to expose the app's actual
refresh and sign-out controls.

## Desktop input in the mobile Live TV layout

- Arrow keys browse listings and cards. In the horizontal mobile Categories
  strip, Left/Right moves between categories and Down returns to listings.
  Up from the first listing returns to the visible category strip.
- Enter and numeric-keypad Enter select; holding either in listings retains
  the existing favorite action. Escape follows the same playback/guide Back
  behavior as Android Back.
- Page Up/Down browses a page of channels. Mouse wheel scrolls listings without
  tuning; horizontal wheel movement browses time.
- Physical-keyboard Enter in Search submits and focuses the first available
  result after the search completes. Typing and text-editing keys remain native.
- These controls retain the phone layout and existing touch gestures.
  BlueStacks-specific key interception still requires testing in BlueStacks.

## Visual research

- Rogers official interactive tutorial, version 202.0.2:
  https://www.rogers.com/support/device-guides/en/connected-home/tutorial/rogers-xfinity-tv-streaming-device/202.0.2/feature_settop_homescreen-getting-to-know-your-rogers-xfinity-tv-home-screen
- Rogers official guide walkthrough (downloaded and inspected as video frames):
  https://www.youtube.com/watch?v=Q70ikrtqFos
- Xfinity's guide information description:
  https://www.xfinity.com/support/articles/x1-guide-view-program-information-in-the-guide

Reference captures are research material, not bundled app assets.

Artwork services: [TMDB](https://www.themoviedb.org/),
[TVmaze](https://www.tvmaze.com/api) (CC BY-SA attribution appears on TV Home),
and [TheSportsDB](https://www.thesportsdb.com/).
Initial validation found no usable direct TMDB key and a proxy returning HTTP 502.
The user subsequently supplied a key through the private secret card; it is held
only in ignored local configuration. A direct request returned HTTP 200 and a
matching backdrop for “Long Lost Christmas.” TVmaze remains a show-artwork fallback.

Selecting a card opens live playback. Back returns to the TV landing page when
playback began there; guide-origin playback returns to the guide. Guide Home opens
the TV landing page, and Back from that page returns to Hub.

Unit-test visual baselines use fixtures and do not establish device playback.

## Initial version validation — 21 December 2026

- Full `:app:assembleSideloadDebug` build passed.
- All 41 StreamGuide unit tests passed; `:streamguide:lintDebug` passed.
- APK installed and launched on the Android 35 emulator with KVM acceleration.
- The supplied test subscription activated through the normal app screen and
  returned 28,851 live channels during Hub onboarding.
- Real logged-in runtime screenshots are in `screenshots/tv-visual-refresh/`:
  TV Home, TV Guide, and Search, captured with ADB from the installed APK.
- Provider channel logos and EPG titles/descriptions loaded successfully.
- The selected World Poker Tour stream remained buffering during capture.
  Video playback and the live backdrop are not yet runtime-verified.

## Revised X1-style version

- Home and Sports shelves move directly between cards on each D-pad press,
  including offscreen cards and unequal row lengths. Scroll containers are
  not focus targets. Home preserves the focused card across shelf refreshes.
- Playback actions use compact rounded pills, consistent drawn icons and
  cyan focus outlines. Recent-channel pills are separated and labelled rather
  than appearing as oversized action tiles.

- On Now has a dedicated worker so provider/XMLTV downloads cannot hold up
  selection. It restores up to 40 saved channel IDs from profile preferences as
  soon as the lineup is available, reuses channel classifications, and avoids
  rescanning unchanged submissions within the same minute. Programme lookup
  no longer builds an entire future schedule for each candidate.
- TV Home requests Home-tab focus after its first layout, preventing Android's
  initial first-child focus from highlighting Hub alongside selected Home.

- TV Categories now occupies at most 208dp / 24% of the screen, with 34dp
  rows, 13sp labels and borderless inactive entries. Mobile category chips
  retain their touch sizing.
- Removed the redundant TV Guide footer and divider from Categories; Right
  returns focus to listings and the category list uses the freed space.
- Sports channel selection uses a bounded dark picker with event heading,
  channel/group labels, recycled rows and cyan remote focus instead of the
  platform's grey alert list. Cancelling leaves Sports and playback untouched.
- Home and Guide branding is decorative, not a clickable or focusable control.
- Back from Guide opened over playback restores that same fullscreen stream;
  Back from fullscreen retains the existing stop-and-return behavior.

- Hub Home startup restores cached categories even when Continue Watching or
  placeholder rows arrive first. Fresh rows remain intact, and delayed skeleton
  setup no longer overwrites a restored feed. Regression coverage exercises both
  startup arrival orders.

- Mobile guide review: categories move to a horizontal strip above full-width
  listings, with Search/Settings in its heading and no duplicate Categories row.
  Phone programme cells use a 30-minute window, two-line titles, and larger touch
  rows. Short landscape layouts prioritize the grid over the details panel.
- Home's default artwork now uses the supplied ExFinity replacement (103 KB);
  the logo-to-captured-frame behavior is unchanged.
- The On Now scan runs on the controller worker rather than the UI thread,
  with generation checks to discard outdated lineup results. This addresses the
  startup ANR observed while capturing the mobile review.

- Categories stays open by default while browsing. Right returns focus to listings
  without hiding the panel; touch input reaches both sections. The profile-scoped
  “Keep Categories sidebar open” setting restores collapsible behavior when off.
  Back from listings can leave the guide without being trapped by the pinned panel.

- Approved Categories panel refresh: inset rounded outline, opaque dark gradient,
  cyan section rules, and distinct focused/selected rows with an accent marker.
  The guide continues to resize alongside the panel. Verified in the installed
  app in phone/touch and TV/remote modes; actual screenshots reviewed and approved.

- Before a video frame is available, Home uses solid black with the full
  Xtremfinity logo and tagline, fit without cropping beside TV details or above
  phone details. The single 114 KB image is bundled; captured frames remain
  RAM-only. A captured frame hides the logo, and clearing it restores the logo.

- Home uses a temporary last-watched video frame, replacing the proposed remote
  channel-art catalogue. The player's TextureView captures up to 960×540 into RAM
  (about 2 MiB), with no file writes. A SurfaceView uses PixelCopy as a fallback,
  with a 180 ms timeout. Back pauses audio before capture. Returning through Guide
  after fullscreen preserves the frame for Home. Explicitly opening Guide, tuning another channel, or
  leaving TV clears it. No rendered frame means no capture.

- Long guide channel names scroll within the focused row without tuning.
  Touch-and-hold opens the same favorites action as holding OK; dragging or
  canceling a touch cancels the hold and releasing after a hold does not play.

- Sports channel matching runs on a dedicated worker, prefetches highlighted
  events, and reuses matches while the lineup/guide is unchanged. Matching
  normalizes each channel name once and reuses a compiled separator pattern,
  avoiding repeated regex construction across large lineups on the UI thread.

- Home shows Favorites above On Now. Holding OK on a highlighted guide channel
  opens Add/Remove favorites without tuning that channel.
- Sports matching includes dedicated full-team-name channels without EPG, plus
  nickname channels with matching league context. EPG matches remain first.
  Back stops sports playback and restores the existing Sports screen; the
  explicit Guide action opens the guide while retaining playback.

- Categories occupies a dedicated side column, resizing the guide and video
  instead of covering listings. Mobile uses wrapped category labels and larger
  touch targets; compact split views prioritize listings over programme details.

- TV Home navigation begins with **Hub**, which returns to the main Hub and
  releases TV playback. Initial remote focus stays on Home; Left reaches Hub.

- On mobile, the guide header exposes a persistent, highlighted **Categories** button
  instead of hiding category access behind the guide title. It works with touch
  or remote selection, with or without video behind the guide. Selecting a
  category updates the filtered list while keeping the sidebar open and focused.
  Right returns to the guide; on phones, tap the guide area or Done to close it.
  TVs show a plain guide title and open the sidebar with Left instead.

- `Build Test APK` now builds the signed `sideloadInternalTest` variant with
  repository secrets (TMDB, Cloud Stream, cloud account configuration, signing).
  It uploads an Actions artifact only, with read-only repository permissions.
  It does not publish customer releases or change update feeds. Its `.test`
  application ID installs alongside the customer app.

- Guide hints use generic arrow-key, selection, and swipe language. Selecting
  the guide title opens navigation. Back stops and clears playback before returning
  to the previous screen, including when video is playing behind the guide.
  The on-screen TV Guide action keeps playback running and opens the guide.
  No dedicated STB Guide key is required.

- Artwork matching now excludes sports/news from entertainment-title lookup,
  uses programme type and description to disambiguate films, and keys cached
  matches by context. Provider artwork remains preferred; fallback logos fit
  their cards without cropping.
- Live TV permits phone rotation while retaining landscape on TVs. Narrow
  layouts use scrollable Home navigation, a one-hour swipeable guide with taller
  rows, and scrollable programme details. Mobile Search uses the system keyboard;
  television Search retains the D-pad alphabet keyboard.

- On Now uses a randomized, interleaved mix of popular Canadian/US sports, news,
  and entertainment networks with current EPG listings. CP24/CP42 are included
  when available; ATN, international groups, backup feeds, and duplicate quality
  variants are excluded. Each new Home instance gets a fresh shuffle, retained
  during that visit's metadata updates. There is no unfiltered channel fallback.

- Full APK build, 43 StreamGuide tests, and lint pass.
- Separate visual baselines live in `streamguide/src/test/resources/tv-visual-refresh/`.
- A real-device startup ANR exposed expensive per-byte channel-ID formatting.
  The replacement preserves existing IDs (covered by a compatibility test), and
  the grid no longer scans IDs when there is no previous selection.
- Sports date parsing covers ESPN's minute-precision timestamps.
- TMDB configuration is local and ignored; no key is stored in source.
- Real logged-in emulator captures under `screenshots/tv-visual-refresh/`:
  `x1-home-tmdb.png`, `x1-sports-events.png`, and `x1-guide-bottom-details.png`.
  These verify loaded movie/show artwork, team backgrounds/badges, actual sports
  schedules/scores, and populated guide details. They are not mockups.
- Pixel-for-pixel parity across every Xfinity screen and successful live playback
  are not established by these captures.
