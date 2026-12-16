# TiviMate embedded UI experiment

Branch: `integration/tivimate-native-ui`.

The integration host loads this APK's classes/resources without installing a
second app. `EmbeddedArvio.show(Activity, Resources, ClassLoader)` mounts the
real `ArflixApp` composition inside TiviMate's existing activity. TV navigation
disposes the composition, releases its ViewModels and reveals the existing
player. The v3 player-startup hook is retained. The Hub candidate relocates the
outer package identity, provider authorities and package-valued DEX strings.

The standalone entry point still uses normal Hilt setup. `arvioViewModel`
selects the explicitly owned Hilt factory only when the embedded composition
provides one. Hilt adapters are pinned to the project's existing 2.59 runtime.

Embedded initialization sets up application injection, networking and profiles.
It does not invoke the standalone application's global crash handlers and
background-job scheduling. Providers, external activities, notification jobs,
file pickers, casting and background playback require additional host wiring;
this build is a foreground interface/TV integration experiment.

Under `com.arvio.tv.beta`, ARVIO reuses its production preferences, files and
databases so an in-place update retains activation and profiles. The earlier
`ar.tvplayer.tv` prototypes continue using their isolated ARVIO test storage.
Activation/management vaults retain their production no-backup paths. Only
WorkManager's embedded database is isolated from the host.
The outer player remains authoritative
for live-TV playback; selecting an ARVIO TV channel currently reveals the
existing player rather than translating channel IDs between databases.

Portable build/packaging scripts and the hash-pinned player input now live in
`integration/tivimate/`. The integration branch's `build-staging-apk.yml` uses
GitHub production configuration and release signing, verifies compatibility
against the latest published customer APK, and uploads an Actions artifact.
It does not publish to either update channel. See `integration/tivimate/README.md`.
Phone verification must cover ARVIO startup, TV transition, preview rendering,
select-to-fullscreen, and Back-to-menu.
