# Extreme Hub + TiviMate candidate

Branch: `integration/tivimate-native-ui`.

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

The embedded runtime still needs additional wiring for OS-launched activities,
providers, background workers, file-picking and casting. This branch is a
test candidate, not a completed production-parity implementation.
