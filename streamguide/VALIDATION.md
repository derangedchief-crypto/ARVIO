# StreamGuide integration

## Build 485 — Hub branding and collapsed navigation

Version `2.0.144-beta` / code `485`.
Local verification passed: 40 StreamGuide tests and lint, including normal
image-baseline comparisons after the single-logo correction. Signed packaging
passed on attempt 2 (attempt 1 could not resolve the Kotlin plugin):
https://github.com/derangedchief-crypto/ARVIO/actions/runs/50845447581
The downloaded APK verifies as `com.arvio.tv.beta`, code 485,
`2.0.144-beta`, with the existing production signing certificate.

- Hub supplies its existing Extreme Hub logo drawable and device-mode decision
  to the integrated guide. Only the far-left rail contains the logo; the
  category pane has no duplicate logo or StreamGuide label.
- The touch Menu toolbar is restricted to mobile mode. The duplicate toolbar
  Search action is removed; Search remains in the navigation rail.
- Navigation stays visible as a narrow icon rail, expands to labels when
  focused, and collapses when returning to categories or the guide.
- Expanded navigation is 160dp wide and categories 180dp (previously
  220dp/256dp), leaving more room for the guide. Recently watched is labelled
  History.
- Explicit Up/Down handling keeps remote navigation in the rail, including
  Settings. Rail buttons also accept focus on touchscreen-reporting TV boxes.
- Holding OK toggles the highlighted channel's favourite once without tuning;
  short OK activates on release. Pending holds cancel on focus loss or detach.
- `EpgGridView.kt` now intentionally differs for hold-OK handling; seven
  unchanged implementation files remain covered by `UPSTREAM.sha256`.
- Reference reviewed: original `groups.png` (icon rail) and `navigation.png`
  (expanded navigation). Persistent icons intentionally change the closed
  guide layout; its new reference captures are separate from preserved
  StreamGuide 0.3.4 originals.
- Build 484 completed independently from its committed source.

## Build 484 — category selection focus

Version `2.0.143-beta` / code `484`.

- Selecting a category updates channels and EPG without closing the category
  pane or moving focus into the guide. Right closes the pane and focuses the
  guide; existing Back behavior is retained.
- Reviewed the original runtime `groups.png` and navigation notes.
- Local StreamGuide unit tests and lint passed, including a regression that
  selects two categories, verifies their channel/programme highlights while
  category focus remains, then checks Right restores the full-width guide.
- Signed candidate packaging passed:
  https://github.com/derangedchief-crypto/ARVIO/actions/runs/50839573915
  Physical TV confirmation remains needed.

## Build 483 — search and retained library

Code commit: `cd6bb8b3`; version `2.0.142-beta` / code `483`.

- Full-screen search based on the original TiviMate captures, with channel
  cards, programme results, search history and host-provided voice search.
  Exact on-device visual parity has not been established.
- Account/profile-scoped channel and EPG metadata survives TV re-entry and
  process restart. Fresh data is reused for 30 minutes; stale data is shown
  before refresh. Channels are delivered before XMLTV completes.
- Local verification passed: 36 StreamGuide tests, zero failures/errors,
  `:streamguide:lintDebug` and `:app:compileSideloadDebugKotlin`.
- Regression coverage includes cache persistence, credential rebinding,
  account/profile isolation, offline stale data, search results/history,
  Back from search, and two Left presses reaching the Home navigation rail.
- Existing guide/control image assertions remain passing. Eight unchanged
  implementation files remain covered by `UPSTREAM.sha256`.
- Production-signed candidate workflow passed, including the four activation
  tests and optimized APK packaging:
  https://github.com/derangedchief-crypto/ARVIO/actions/runs/50812221422
  No release or customer feed was published. Physical-device playback,
  voice recognition and real-provider re-entry timing remain unverified.

## Build 482 — Home and Back navigation

Code commit: `d9507220`; version `2.0.141-beta` / code `482`.
Private signed build passed:
https://github.com/derangedchief-crypto/ARVIO/actions/runs/50721436567

- Home is in the existing left navigation rail, above Search. On phones the
  existing Menu button opens that same rail; no extra top-toolbar Home button.
- Back leaves fullscreen for the guide, closes open panels, then returns
  directly to Hub. There is no exit/keep-watching confirmation.
- Returning Home releases the player immediately. Back key releases require
  a matching press; holding Back no longer reopens fullscreen.
- All 30 StreamGuide tests and lint passed locally and in CI, including the
  three new Home/Back regressions. CI also passed the four activation tests
  and the production-signed optimized APK build.
- Existing guide and fullscreen-overlay image comparisons still pass.
  The added Home control intentionally changes the left menu; the nine
  unchanged source implementation files still pass `UPSTREAM.sha256`.

## Build 481 — source integration

Source base: fresh clone of `main` at `ef241cf8`.
Integration: `integration/hub-streamguide`, code commit `d95cbd71`.
Version: `2.0.140` / versionCode `481`.

## Passed locally

- `:app:assembleSideloadDebug`.
- `:streamguide:testDebugUnitTest`: 27 tests, zero failures/errors.
- `:streamguide:lintDebug`: passed.
- `:app:testSideloadDebugUnitTest --tests com.arflix.tv.access.ActivationVaultTest`:
  four tests, zero failures/errors.
- All ten imported guide/UI/EPG implementation files match the original
  StreamGuide 0.3.4 bytes (`UPSTREAM.sha256`).
- Original app's `GuideUiTest` rerun successfully to regenerate the references.
  The integrated guide at 1920×1080, empty guide at 1280×720, and playback
  controls at 1920×1080 produce identical PNGs. Pixel equality is also asserted
  in the imported UI tests against the committed reference images.
- Synthetic-provider integration checks cover channel and guide loading from
  host credentials without another login, denied activation preventing
  requests, revocation releasing the player, repeated controller disposal,
  profile-scoped preferences and preservation of host-owned files.
- Debug package inspection: Extreme Hub, one launcher Activity
  (`com.arflix.tv.MainActivity`), no embedded APK files.

## Signed candidate

Private Actions run: https://github.com/derangedchief-crypto/ARVIO/actions/runs/50718024107

Passed: source verification, all 31 targeted tests, StreamGuide lint,
production certificate validation and optimized customer APK build/upload.

Uses the existing unpublished-customer workflow, including the production
certificate check, customer `.beta` application ID and release-grade build.
No merge, release publication, customer feed update or reseller deployment.

## Not established by these checks

These are build, host-rendered UI and synthetic-provider tests, not proof of
physical-device rendering or decoded provider video. Onn/phone playback,
first-launch after an actual customer upgrade, repeated TV↔Home transitions
with real media, and CloudStream/debrid playback still require device testing.
The original app's full-screen controls and guide are reused, but the entire
Hub Activity's on-device screenshot has not been pixel-compared.
