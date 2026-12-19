# Extreme Hub + TiviMate candidate

## Build 479 — repeated TV entry on remotes

The onn 4K report narrowed the loop to TV → Home → TV. Hub navigation starts on
key-down; after a quick cached playlist check, native Home focus is restored
before key-up. The old native Home handler accepted that orphan key-up and
immediately reopened the Hub. It now requires a matching native Home press
(key, device and down-time); Hub TV requests are also single-flight.

Run `50531403310` reproduces the orphan-release failure on build 478.
Build 479 run `50533451983` passes orphan-release rejection, a physical-style
paired Home press, Hub video first-frame playback and existing native smoke
checks. Both updater hops passed on API 30/35; automatic reopening remains the
user-accepted failure. APK artifact: `17329320078`. The onn box round trip still
needs user confirmation. No merge or publication.

## Build 478 — Hub playback classloader fix

The December 19 device report shows `AspectRatioFrameLayout cannot be cast to
AspectRatioFrameLayout` while constructing `FullViewportSubtitlePlayerView`.
The cloned native inflater reused a parent-loader Media3 constructor from
Android's global cache. `EmbeddedLayoutInflater` now builds qualified custom
views with the embedded loader and does not inherit the native activity factory.

The regression primes the native constructor cache before constructing the Hub
player and requires a rendered video frame. It reproduces the exact exception
on build 477 (`50525216895`) and passes on build 478 (`50525244881`).
Native import, EPG repair, category/Home and upgrade-preservation smoke checks
also passed. Both updater hops passed on API 30/35 with manual reopening; the
overall workflow stays red for the accepted automatic-reopen limitation.

APK artifact: `17326040068`. Phone/TV confirmation with real Hub VOD, debrid and
CloudStream sources is still required; the regression uses a local video fixture.
No merge or publication.

## Private customer updater verification — builds 473–477

Active branch: `integration/private-inplace-upgrade`. Nothing merged or published.

- Build 473 (`50176512503`) restored exact customer launcher/banner artwork;
  packaging verifies the copied assets byte-for-byte.
- The customer publisher and unpublished candidate now both call
  `integration/tivimate/customer-package.sh`. The final artifact is the combined
  host, production-signed `com.arvio.tv.beta`, with an updater-compatible numeric
  release version and the installed `-beta` suffix.
- Customer-generation rehearsal `50209434959` passed for build 476, artifact
  `17188861984`. This verifies generation and packaging, not release readiness.
- Its exact output was exercised in `50211559449`. Android 15 completed the
  current-customer-to-combined update through the real mandatory gate, download
  and system installer, retaining UID and a private sentinel file. Opening from
  the launcher worked; automatic reopening failed. The next update stopped at
  the app's signature-conflict preflight.
- Independent `apksigner` checks in `50208207709` verified the candidate and
  next-version fixture have the same production certificate. Build 476's
  archive-based preflight still reported a conflict. Build 477 delegates that
  advisory check to Android PackageInstaller in the embedded runtime, retaining
  the package-name guard and Android's mandatory signer/downgrade enforcement.
  Run `50212258568` verified both update hops on Android 11 and Android 15,
  including cancellation/retry, mandatory-gate exit after installation, UID and
  sentinel retention, and successful manual launcher recovery. The signature
  preflight blocker is resolved. Automatic reopening failed on both platforms,
  so the workflow correctly remains red. Android 15 logs explicitly show
  background-activity launch rejection for the installer callback and the
  package-replaced fallback, despite their launch opt-ins.
- Earlier build 475 completed both hops on Android 11 with manual launcher
  reopening (`50206686067`), including cancellation/retry. Build 476 added
  signing checks for API 28–32 and also reproduced the preflight blocker there.

The HTTPS fixture affects only disposable emulators. No release/feed is changed.
Automatic reopen failures keep the test red even when manual recovery succeeds.
These checks prove sentinel/UID retention, not complete real-account state parity.
Build 477 customer generation passed in `50216120691`, artifact `17192150382`.
The exact generated APK passed both update hops on Android 11 and Android 15 in
`50216700328`: metadata, forced gate, download, system installation, cancellation/
retry, retained UID/sentinel, and usable app after reopening. Android 11 reopened
automatically on the first hop only; its second hop and both Android 15 hops
required manual launcher reopening. Automatic reopening is therefore unreliable,
not verified fixed. The workflow remains red for this reason. No release approved.

Branch: `integration/tivimate-graphite-theme`.

## Graphite theme experiment — candidate 460

### Private upgrade candidate 472

Branch `integration/private-inplace-upgrade` only; no merge or customer release.
Run `50170810829` passed on retry after a Gradle plugin resolution failure.
Private APK artifact: `17171652701`; evidence: `17170583840`.

The candidate retains customer package `com.arvio.tv.beta` and the production
signer. Emulator installation replaced the published customer APK with `-r`,
retained its UID and a private sentinel file, and passed the existing native
import, EPG repair, category and Home checks. This does not yet establish
retention of a real customer's activation/settings; the user's phone is the
next validation step.

The embedded entry point now attaches RequiredUpdateGate and refreshes its
controller on resume. A host installer callback and legacy component alias
support update-result delivery across the classloader/package replacement.
No customer update metadata was changed. Discovery/download/mandatory-update/
installer completion still require an end-to-end update-flow test.

Includes defensive category discovery across native grid configurations,
nonempty shortcut fallback, stranded-scroll recovery and compact header text.
The missing filter row reported on the user's phone is not confirmed fixed
until they test this APK.

### Candidate 470 — player presentation

Run `50161262384` passed. The player information card now has a subtle border,
consistent secondary text, dark quality badges and a rounded channel-logo
surface. Native action icons use matching dark tiles and medium-weight labels.
Long OK opens the original action menu; screenshots include
`graphite-player-info.png` and `graphite-player-actions.png`.

Instrumentation verified the information card stays within the app, guide
preview transforms are restored in fullscreen, and existing category, EPG
repair and Home-return checks pass. Playback uses the local generated fixture;
real-provider/device validation remains outstanding. The disposable emulator's
Pixel Launcher is disabled in the smoke runner to prevent its unrelated ANR
dialog from intercepting remote input.

### Candidate 469 — balanced whole-tab boundaries

Run `50156793685` passed on retry (the first emulator run was interrupted by
a Pixel Launcher ANR dialog). The filter viewport follows the visible guide
area when native left menus open. Partial edge tabs are hidden and the complete
visible run is centred with equal outer spacing. Remote scrolling still uses
the original tab layout positions.

Instrumentation checks visible tab bounds and equal edge gaps, plus original
category-menu selection, long-list navigation, EPG repair and Home return.
Actual screenshots are `graphite-filter-overflow.png` and
`original-left-categories.png` in the smoke evidence. Both original left menus
retain their existing behaviour.

### Candidate 466 — help card and longer category lists

Run `50152210384` passed. The native guide help card keeps its original
instructions but uses smaller type, a dark bordered surface and footer clearance.
The fixture now has 14 channels across 11 provider categories. Emulator checks
scrolled the original left category list to International documentaries,
verified its channel and selected shortcut, and returned to All channels.
Existing EPG repair, import, filter/navigation and Home checks passed.
Device/provider testing remains deferred at the user's request.

### Candidate 465 — original menu/filter synchronisation

Run `50150409116` passed. The user explicitly requested keeping both left
menus and their existing behaviour; do not implement a persistent-rail change.
Horizontal tabs remain extra shortcuts.

Active filter styling now follows the native group grid's selected position,
including changes made through the original left category menu. Up returns
to the active filter; footer hints reflect whether focus is in tabs or guide.
Tests opened the original menu through “All groups”, selected News there,
verified NEWS 24 in the guide and the News shortcut highlight, then restored
All channels. Existing EPG repair, provisioning and Home checks passed.
Screenshots: `original-left-categories.png`, `graphite-news-synced.png`.

### Candidate 464 — category shortcuts and header/footer

Run `50147829638` passed; APK artifact `17159611875`, evidence `17160936598`.
`GraphiteGuideHeader` adds a branded heading/clock, horizontal category
shortcuts, reserved preview space and a remote-hint footer. Tabs come from
currently bound native group rows and activate those native rows; they are not
a separate playlist implementation. “All groups” retains access to the native
selector for categories outside the current bound window. Large category lists
and selection persistence still need broader device coverage.

Emulator tests verified Up into tabs, Right across tabs, Back to guide,
Sport filtering to SPORT ONE, and All channels restoring six channels.
Existing activation/EPG/repair/Home checks also passed. Screenshots are actual
1080p captures; the native first-run tutorial callout remains visible in them.
The full-guide persistent compact rail from the design remains a future pass.

### Candidate 463 — first guide styling pass

Run `50143666018` passed (APK artifact `17158637487`, evidence `17158657456`).
`GraphiteGuide` adapts the pinned native programme paints, keeps native
selection/timing logic, clips cards with small inset rounded corners, adds
channel-logo tiles, and colours the actual current-time marker cyan.
Tests now use six local channels and 1080p screenshots; provisioning, guide
repair, duplicate prevention and Home navigation passed without mapping errors.
The guide screenshot confirms ivory selected-programme contrast.

This is the card/channel/ruler portion of the approved design. The concept's
horizontal category tabs, persistent compact rail in the full guide and new
header/footer arrangement are not implemented. Existing native group navigation
is retained pending a separate layout pass. The user is reviewing appearance
and has explicitly deferred device installation/testing.

### Candidate 461 — Hub chrome

Run `50137373431` passed; APK artifact `17155167413`, screenshot/test
evidence artifact `17155172332`. `GraphiteChrome` styles existing native
sidebar rows with outline icons, inset ivory focus, a compact blue X and
expanded Hub wordmark. Tagged native player layouts get a charcoal information
card with Hub branding and blue progress. Native handlers and binding IDs remain.

The disposable emulator now plays a locally generated colour test pattern.
Screenshots verified expanded/collapsed sidebar, focused Search icon contrast,
Home visibility and the player information card. Navigation tests now require
the sidebar to be shown, rather than accepting focus on a hidden row.
EPG provisioning, missing-assignment repair, changed-line update and duplicate
prevention also passed. Real provider playback and device layout need user checks.

Forked from working build 459 (`47558bd7`). The working
`integration/tivimate-native-ui` branch remains unchanged.

This experiment installs separately as **Hub Graphite Test**
(`com.arvio.tv.graphite`, native process `com.arvio.tv.g`).
Its activation and player data are separate from the working installation.
The workflow builds only this experiment branch and publishes Actions artifacts.

`graphite_theme.py` patches typed native palette resources to charcoal surfaces,
ivory focus and dark selected text, retaining resource IDs and native layouts.
This first pass tests the palette rather than recreating the mockup's layout.
Native palette options intentionally resolve to the experimental palette.
The embedded Hub payload remains the SHA-pinned verified 457 UI.
Device appearance and playback still need validation after emulator checks.

## Current result: candidate 458

Run 50110401984 passed; candidate artifact 17141098836. This is a host-only
update using the SHA-pinned, previously verified 457 embedded UI payload.

- Home mirrors the native Search label's visibility/alpha while the sidebar
  animates; the Hub logo switches to a compact X image when collapsed.
- Original logo ImageViews retain their binding identities but have their
  drawables cleared, preventing native expansion from restoring “iimate”.
- A narrowly scoped Window.Callback handles Search-Up -> Home, Home-Down ->
  Search, and Home-OK/Enter. It delegates other keys to the native player and
  remains underneath the embedded Hub's own input callback.
- Activation imports now supply the authenticated XMLTV endpoint. Existing
  imports gain a native EPG source/assignment, followed by native WorkManager
  guide refresh. Changed activation lines replace the owned guide assignment.
- All database reads use the player's bundled SQLite/Room pool; opening live
  files through Android's separate SQLite library caused query failures during
  concurrent guide updates. `NativePlayerDatabase` uses the native coroutine
  body because its optimized public wrapper narrows Function2 to SuspendLambda.

Emulator checks include actual programme download and channel assignment,
repair after removing the guide assignment, changed-line update, no duplicate
playlist, Search-Up/Home-Down navigation and keyboard Enter returning to Hub.
Screenshots show guide programme titles. The attempted expanded/collapsed
screenshots still show the guide rather than the visible sidebar, so final
sidebar appearance needs phone/TV confirmation. Do not describe those captures
as visual sidebar verification.

## Current result: candidate 457

The user confirmed candidate 456 starts and plays successfully on their phone,
and confirmed the separate production recovery restored normal operation.

Candidate 457 adds Home to the actual native sidebar constraint chain, uses the
Hub logo, removes the embedded activation message/padding wrapper, and applies
mobile Hub / immersive player system-bar policies.

After successful activation, the embedded Hub passes its canonical primary line
in-process to `PlayerLineProvisioner`. The pinned player's own load/add/update
ViewModels import Xtream channels. A read-only database lookup prevents duplicate
imports; a stored owned-row ID lets a changed activation update that row. No
credentials are written to logs by the adapter. TV handoff waits for import
success and rechecks the activation binding.

Run 50078777329 passed signing/package/payload verification and an API 35 x86_64
instrumentation smoke test using a disposable local Xtream fixture: initial
import, repeat import, changed-line update with one playlist remaining, and native
Home row/click handling. The activation screenshot confirms the extra message
and padding are gone. The player screenshot was obscured by Android's initial
fullscreen hint; it is not proof of final sidebar appearance. Phone verification
of layout, actual provider playback and preview/fullscreen/Back is still needed.

The smoke instrumentation and fixture are separate emulator-only inputs, not
included in the delivered APK. The candidate artifact is 17131171164, SHA-256
`e3fd8d9b5cfd8f60df73c55475414e66a12bdb2c4f87d44ad043e56833e4c8aa`.

## Identity and workflow

The shipped **Extreme Hub** customer artifact is `sideloadStaging`, whose
application ID is **com.arvio.tv.beta**, not the separate My TV or My Hub apps.
The installed testing app is `com.arvio.tv.test`.

The next candidate is **com.arvio.tv.integration**, labelled **Hub + TV Test**.
It cannot update production Hub or the existing Hub Test app. The workflow
passes `-PembeddedIntegration=true`; ordinary staging retains its original ID.

Run **Build Optimized Test APK** (`build-staging-apk.yml`) on this branch. It:

- Builds the actual ARVIO sideload staging payload with the repository's TMDB,
  CloudStream entitlement-manifest, Sentry and Supabase secrets. Optional Trakt
  and APP_ANON_KEY inputs follow production configuration; APP_ANON_KEY falls
  back to SUPABASE_ANON_KEY.
- Checks that required values reached generated BuildConfig, rather than
  accepting the checked-in placeholders.
- Packages the payload with the pinned v3 player and current Java host loader.
- Sets the installed identity to `com.arvio.tv.integration`, using ARVIO's version.
- Signs the **outer APK**, not only the embedded payload, with the release key.
- Downloads the customer APK and verifies the candidate has a distinct package,
  the stable signing certificate, valid ZIP/alignment and embedded payload.
- Uploads `extreme-hub-tivimate-candidate` as an Actions artifact. It does not
  publish a release, update either rolling channel or trigger reseller rollout.

Expected production signing certificate SHA-256:
`3273d0b0294a689565ab4b0c8ef7e1887e2ca680240718f5521628b5c46328b7`.

## Player input

`host/player-v3.apk` is the user-confirmed in-activity 5.3.3 baseline, SHA-256:
`83358d1299bf28148424ab1031e223ea85315f7d7c989917d3b110305e2c4428`.

It includes the working Cockpit URL `https://extrtv.org/cockpit/api/tivimate/`.
All original native libraries, images and non-signature META-INF payloads are
preserved. The binary manifest changes identity, version, minimum API and label.
The compiled resource table changes only its package-name header. DEX relocation
changes package-valued strings, not Java class descriptors. The helper DEX is
replaced by source-built loader/playback-gate code.

The baseline has no repository credentials or production signing key. Do not
commit generated payloads, `secrets.properties` or signing files.

## Embedded behavior and remaining device verification

The production identity reads existing ARVIO activation/profile/plugin storage
directly. Local TiviMate-package prototypes retain their test namespace.
The embedded CloudStream runtime receives application and activity setup;
source entitlement checks remain the existing production checks.

Install alongside Hub, then verify:
login/profiles, activation-line refresh, entitled CloudStream sources
and playback, VOD sources, phone orientation, TV preview/fullscreen/Back, Home
return and background audio. Package relocation and R8 are new relative to v10
and require device confirmation. Signing/structural checks do not establish
runtime parity.

## December 16, 15:04 report

The production-identity candidate fails in player `libavutil.so` JNI_OnLoad.
The main thread waits on Runtime.loadLibrary0 for 12.561 seconds, before the
embedded UI reports attachment. Two processes crash with UnsatisfiedLinkError.
This is not evidence of TMDB/authentication failure.

The next candidate waits for the player's existing native-ready CountDownLatch
on the background loader thread before attaching ARVIO. This removes concurrent
native initialization of the two runtimes, while leaving the main looper free.
It times out explicitly instead of silently waiting indefinitely. This addresses
the observed contention; whether package relocation also causes a separate native
failure is unresolved and requires device verification. No native error or
validation result is suppressed.

## December 16, 15:35 report

December 17: user confirmed production Hub recovery works normally. Continue
only on the integration branch with isolated test identity.

The earlier "manifest-only" diagnostic used the full manifest rewriter, which
also changes label, minimum SDK, authorities, and component names. It did not
strictly isolate the package attribute. The next controls normalize relative
component names equally, then compare original identity, metadata changes only,
and package attribute only. Native libraries and DEX stay unchanged.

Run 49952685478 confirms the package-only control stalls in JNI_OnLoad+10870,
while normalized-original and metadata-only controls have no native-init wait
frame. The next diagnostic reads the stalled frame's APK path and intermediate
buffer lengths in the disposable emulator to locate the failing stage.
The diagnostic does not change native validation or application state.

Run 49955069955 located the stalled frame: retry count 5, APK path null,
no archive read. The x86_64 disassembly compares strlen(/proc/self/cmdline)
against 14 at 0x44bc2; a different length skips APK discovery. With an accepted
process name, mapped APK paths are searched for that name. Thus the original
process-name control also failed because renamed APK paths do not contain it.
The next emulator control sets android:process="com.arvio.tv.i" (14 characters,
a prefix of the isolated installed package). Both host-only and combined
controls retain com.arvio.tv.integration; native libraries remain unchanged.

Run 49956535295: the process-prefix host and combined candidate have no blocked
JNI_OnLoad frames. Combined logs explicitly report native initialization complete
and source-built ARVIO attached; screenshot shows the activation form behind the
Android fullscreen hint. Candidate 456 applies this manifest-only compatibility
setting to normal packaging and verification. No native-library bytes change.
This is verified on x86_64; ARM64 phone startup and playback remain to be checked.

The isolated package also fails JNI_OnLoad. The loader reports the native-ready
latch timeout at 15:34:40; the player reports fatal UnsatisfiedLinkError at
15:35:05. ARVIO was not loaded, so the earlier two-runtime contention hypothesis
does not explain this failure. The startup sequencing change is not a fix.

`diagnose-native-startup.yml` compares the pinned host without embedded ARVIO
on an ephemeral x86_64 emulator: unchanged baseline, production-signer-only,
renamed package with original version, and renamed package with Hub version.
It uploads logs/screenshots only, never APKs or release-channel changes.
Emulator findings must be distinguished from the user's ARM64 phone results.

Run 49899769175: all four host-only variants log x86_64 libavutil opening
and attach the v3 overlay. This is NOT proof that JNI_OnLoad returned successfully.
The next comparison adds the exact combined
APK from run 49894533226. Its embedded payload is ARM-focused, so any later
embedded native-library failure on x86 must be distinguished from host JNI_OnLoad.

Run 49903978579: combined APK's worker stack is inside JNI_OnLoad+10870, calling
poll. Main thread is idle. Disassembly at that address shows poll(NULL,0,-1),
reached after five unsuccessful initialization retries. No native bypass was
attempted. The next diagnostic captures baseline and renamed-host-only stacks
as controls; earlier statements of successful host-only initialization were
premature because nativeloader "ok" reports library opening, not JNI completion.

The embedded runtime still needs additional wiring for OS-launched activities,
providers, background workers, file-picking and casting. This branch is a
test candidate, not a completed production-parity implementation.
