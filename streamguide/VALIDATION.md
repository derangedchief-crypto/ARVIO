# StreamGuide integration — build 481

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
