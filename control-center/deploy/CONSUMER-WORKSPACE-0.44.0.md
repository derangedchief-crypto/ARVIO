# Consumer workspace 0.44.0

The workspace is organized around customer support, device connection, and service management.

- Task-based Home and customer/device search with Ctrl/Cmd K.
- Customer directories and individual account workspaces.
- Device directories with connection and access shown independently.
- Device support entry points for playback, channels, playlists, and troubleshooting.
- Connection review with explicit device identity confirmation, owner-only restore, and approval/check-in progress.
- Payment case cards with separate payment and renewal status.
- Trial contact cards, app artwork preview, and task-oriented tools navigation.
- Persistent desktop navigation, mobile drawer/bottom navigation, and light/dark appearance.

## Deployment

`install-consumer-workspace.py` requires the reviewed live baseline (`index.html` and `manifest.json`) and an installed 0.43.1 site. It checks the HTML shell and every captured active asset before changing anything.

Preflight is the default. `--apply` publishes assets to `/assets/consumer-0.44.0/`, backs up the previous HTML and version, then switches the entry page. Existing bundles remain available for cached sessions. Backend services, database contents, and routing configuration are not replaced by this installer.

Backups default to `/root/control-consumer-backups/<timestamp>`. To roll back, restore that backup's `index.html` to `public/index.html` and `VERSION` to the site root. Keep immutable asset directories available for already-open sessions.

## Validation

- `tests/browser-consumer-workspace.cjs`: desktop/mobile page review, navigation, customer/device drill-down, search, owner approval/restore, and reseller restrictions.
- Payment catalogue/orders and connection scenarios in that browser suite are explicitly synthetic UI fixtures. They are not evidence of a live payment or a physical device check-in.
- `tests/consumer-installer.py`: preflight, backup, immutable publication, existing-data preservation, and changed-baseline refusal.
- Existing backend recovery validation remains separate.

The Android retry improvements are separate from this website release. This deployment does not publish an APK.
