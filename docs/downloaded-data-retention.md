# Downloaded-data retention

## Replacement order

Download to a temporary file, finish/validate it, atomically install the replacement,
then remove obsolete data. Failed requests or failed imports keep the last usable
guide. Temporary extra disk space for old + new is necessary during replacement.

## Current owners

- Server EPG snapshots: keep the verified gzip download after a usable import.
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
- Image/HTTP/playback caches: size-limited eviction (image disk 40 MiB,
  HTTP 16 MiB, Media3 playback 64 MiB). Each cache trims as its owner uses it.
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
