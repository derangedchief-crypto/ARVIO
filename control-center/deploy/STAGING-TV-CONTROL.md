# Staging TV command integration

Target APK: `2.0.146-test` (version code 487), based on remote
`staging/testing` at `ef320581`, including the approved Hub TV refresh.

The `staging/testing` TV route hosts `HubStreamGuideScreen` and the `streamguide`
module. Its channel/EPG cache and favourites are independent of the retired Hub
Live TV repository.

## Command destinations

- Category snapshots and layout writes use the StreamGuide provider catalogue.
  Changes are observed by Home, guide, search, and sports channel selection.
- Favourites backup/preview/restore uses the same profile/account-scoped store
  as the TV's favourite button. Old-engine source references are distinct and
  are not silently restored into the new engine.
- Playlist refresh reloads provider channels into StreamGuide's cache and keeps
  saved guide listings. EPG reload imports into that cache and only reports
  success after the import is saved.
- Sort order is observed from Hub's existing profile settings.
- Live prebuffer is observed from the installation setting and sampled at the
  next channel tune. An edit does not interrupt current playback.
- Audio/subtitle language and subtitle size are passed to StreamGuide's player.
- Diagnostics count StreamGuide channels and favourites. Playback events from
  the new player enter the existing redacted support event stream.
- Clear-cache asks the active TV artwork/logo cache owners to evict expendable
  images, retaining the TV library, profile choices, and favourites.

Enrollment, device policies, foreground messaging, screenshots, and restart
remain host-level operations. The primary activation gate still authorizes
provider requests and playback.

## Verification

Exercise a fresh category read before pushing a layout; snapshots from the old
engine deliberately have different source references. Test local favourite edits
between preview and restore, profile/account switches, unavailable provider/guide,
and leaving TV while a command runs. Validate the updated APK on a device before
calling its rollout confirmed.
