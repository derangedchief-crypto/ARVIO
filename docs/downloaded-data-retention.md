# Downloaded-data retention

## Replacement order

Download to a temporary file, finish/validate it, atomically install the replacement,
then remove obsolete data. Failed requests or failed imports keep the last usable
guide. Temporary extra disk space for old + new is necessary during replacement.

## Current owners

- Standard primary activation: StreamGuide owns the complete Live TV guide. Hub
  no longer runs a second full import at startup, in the periodic worker or when
  refreshing settings. Home keeps Favourite TV schedules. Background maintenance
  filters the old index by profile, source and saved favourite IDs, and retires
  shared snapshots only when every recorded source has moved to Home-only use.
  A custom guide, extra playlist or portal still uses the full import path.
- Server EPG snapshots for full imports: keep the verified gzip download after a usable import.
  Expand SQLite only inside the reader mutex; the callback must not retain its path.
  Earlier uncompressed snapshots remain readable offline until a new guide is accepted.
  An empty/rejected import, exception or cancellation retains fallback. Temporary
  files are removed on completion/failure and interrupted ones on next use.
- Live TV: stream each profile's library through gzip inside AtomicFile. A successful
  read of legacy JSON with the correct account triggers a best-effort migration.
- Indexed EPG: existing generation replacement is transactional; partial channel
  updates preserve unrelated schedules and prune expired history. The primary key
  stores the programme directly (WITHOUT ROWID); its prefix supports window reads.
  After guide refresh, the worker can convert existing v4 tables transactionally
  and vacuum substantial free space. It skips playback and defers on low space.
- Channel/compact IPTV snapshots: same filenames replaced atomically after the new
  compressed payload is written and synced, rather than truncating the old file.
- Movie/series/category catalogues: existing CatalogueDiskFile already streams a
  compressed replacement to a temporary file, syncs it and atomically replaces the
  old file. These are scoped by provider credentials, not downloaded once per refresh.
- Image and HTTP caches: 16 MiB and 4 MiB. Startup trims oversized caches via
  their owners. Media3 streams without a disk cache; startup retires the old
  playback segments and their index through Media3, preserving matched subtitles,
  playback memory buffers, personal data and pending installers.
- Update APKs: completed files for this installed package at the installed or older
  version are removed on app startup in the background, from only the two owned
  update directories. Newer/unrecognized/different-package archives are retained.
  Downloads now stage and atomically replace instead of deleting the old target
  before downloading. Failed/cancelled staging is removed; interrupted staging is
  cleaned once per directory on first use. Cleanup and promotion share a lock.

This is retention for these owned download caches, not a global delete sweep or a
fixed upper bound on all app storage. Profile/account state, user downloads and
third-party stores (e.g. Telegram) have their own lifecycles. A provider's current
guide/catalogue can itself grow; a device needs enough free space for a replacement.

## Storage checks

Settings → Provider device management → Storage usage reports local byte counts
separately for playback, per-profile Live TV guides, the searchable index and server
snapshots. Compare after an upgrade, after a successful guide refresh while idle,
and after reopening each profile and playing video. Avoid measuring during a
download or migration. Android's installed app size is separate.

2026-12-24 size experiment (desktop SQLite, not a customer device): the production
guide archive was 28,247,369 bytes versus 110,948,352 expanded. Importing all valid
rows with one representative `default|` + 64-character source key, feed channel
IDs and 200-character description cap yielded 514,513 unique rows. The previous
table plus two indexes used 268,419,072 bytes; after copying to the compact table
and vacuuming, 118,419,456 bytes. Row counts and aggregate title/description
lengths matched, `quick_check` passed and window queries used the primary key.
Actual mappings, time windows and profile counts vary.

Repeating the test with the first 40 distinct channel IDs as Home favourites
and reclaiming freed pages reduced that old Hub table to 856,064 bytes. All
3,760 favourite rows compared equal, including descriptions. This exercise
excluded the separate StreamGuide library; the latter still serves all TV channels.
