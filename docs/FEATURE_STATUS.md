# Feature status

Honest status of every area in the spec. "Written" means the code exists and has unit tests where logic is pure,
but the project has not been compiled or run on a device in the authoring environment. Statuses follow the
spec vocabulary: implemented, partially implemented, not supported.

## Implemented (written, unverified on device)
- Camera management: add, edit, delete, enable, per-camera TCP or UDP, audio off by default, encrypted password
- RTSPS (RTSP over TLS): per-camera Secure switch, paste a full rtsp:// or rtsps:// address to fill the fields. The test accepts self-signed
  certificates only for local-network cameras. Tested against a local self-signed TLS server only; recording over RTSPS needs a
  TLS-capable ffmpeg build (ffmpeg-kit-lts-tls-16kb), not verified on a device.
- RTSP connection test (Basic and Digest authentication, SDP codec detection) and live preview (Media3, plain RTSP only)
- Recording Engine A: stream-copy segments (15, 30, 45, 60 minutes) through an ffmpeg executable, reconnect with
  backoff, crash recovery of leftover segments, faststart MP4 remux, checksum, thumbnail, clock-change flag
- Storage: SD card or internal, no fallback unless allowed, free-space guard, safe cleanup (only files verified
  in both groups, not kept, not in use), leases for playback, downloads and uploads
- Upload queue: persistent, idempotent (finds an earlier upload before retrying), progress, retry and cancel,
  backoff, Wi-Fi only, charging only, minimum battery, thermal pause, one or two parallel uploads
- Clean up after upload (optional, off by default): deletes the phone copy once Telegram has confirmed the upload. Written, not run on a device.
- Backup copy: server-side copy to the backup group, verified by reading the message back, with a re-upload
  fallback when the primary message vanished
- Topics: four strategies, independent primary and backup topic ids, recreation when a topic disappears
- Captions with a machine-readable last line; no secrets in captions
- Global FloodWait gate shared by every Telegram call
- Daily database export to both groups with monthly and latest manifests; two separate history databases (main group
  and backup group), "Back up now" full snapshot, restore of either or both, with a time range, reading every monthly
  manifest, checksum validation and a merge that never overwrites newer local data
- Optional backup bot (Bot API): the user account uploads to the main group, the bot copies each file into the backup
  group server-side (no size limit), creates the same topics there, and sends the database exports to it. Falls back to
  the user account if the bot is missing rights. See BOT_BACKUP.md. Tested against a local fake Bot API only.
- English only
- Health monitor with hysteresis, emergency pause of recording, upload throttling, low-storage warnings,
  upload backlog warning with estimated time to full
- Heartbeat status message; viewer role that raises an alert when the status goes stale
- Gallery by day with camera filter, keep (pin), player, download from primary or backup with checksum check,
  save to Movies/BondCam and share
- Event center, notifications, honest foreground notification, boot restart
- Capacity planner, diagnostics screen
- App lock (PIN, biometric, timeout, throttling), secure screen, encrypted secret store, log redaction
- Material 3 themes (light, dark, AMOLED, Material You), adaptive navigation (bar and rail); back arrow and no bottom bar on
  every screen except the five tabs; grouped Settings with one page per topic; separate Groups and Backup bot screens;
  confirmation before logout, Telegram data reset and bot token removal

## Partially implemented
- Telegram client: complete surface through TDLib JSON, but not run against a live account. See TELEGRAM_RISKS.md.
- Hybrid engine switching: safety policy, hysteresis and the engine contract exist. No camera adapter supports
  Engine B, so an emergency pauses recording instead of switching.
- Restore: manifest-based only. Rebuilding the index by scanning captions when there is no manifest is not built. A bot cannot read
  history, so restore needs the user account to be a member of the group it reads.
- Mirroring topics: names created by BondCam or existing in the main group are mirrored. Reading the main group's topic list uses a TDLib
  call that has not been run against a live account.
- Playback of remote files: whole-file download then play.
- Upload speed measurement: measured from completed uploads, not from a dedicated speed test.

## Not supported (not built)
- Engine B camera adapters (pulling recordings from a camera's own storage) and ONVIF discovery
- Live preview for RTSPS cameras, and cameras that need proprietary protocols
- Remote commands, clip export, timeline and calendar gallery views
- Progressive "play while downloading" and the localhost streaming gateway
- Client-side encryption of uploaded recordings
- User-selected storage folder (Storage Access Framework)
- ktlint, detekt, Compose UI tests, WorkManager (long-running loops live in the foreground service instead),
  CI configuration, migration tests (the database is at schema version 2; the 1 to 2 migration adds cameras.secure and has no automated test yet)
