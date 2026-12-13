# BondCam - Your Private Cloud CCTV

BondCam turns an old Android phone into a small CCTV recorder. It connects to your IP cameras over RTSP or RTSPS,
records them in segments, uploads every segment to a private Telegram group, keeps a second copy in a backup group,
backs up its own history database every day, and lets you watch, download and restore later.

No server, no VPS, no Google Play Services, no analytics. Everything runs on the phone.

Native Android app: Kotlin, Jetpack Compose, Material 3, Hilt, Room, DataStore, TDLib, FFmpegKit.
Package `com.dparadox.bondcam` (debug builds add `.debug`). Made by Paradox.

> Telegram is not an officially supported CCTV backend. Read `docs/TELEGRAM_RISKS.md` before you rely on it.
>
> The project is written but has not been compiled or run on a device in the environment where it was authored
> (see `PROGRESS.md` and `docs/FEATURE_STATUS.md`). Expect to fix a few build errors on the first sync, and test with two
> small groups and one camera before trusting it.

---

## Contents
1. [How it works](#1-how-it-works)
2. [Features](#2-features)
3. [Quick start](#3-quick-start)
4. [Adding a camera (RTSP and RTSPS)](#4-adding-a-camera-rtsp-and-rtsps)
5. [Telegram setup, groups and topics](#5-telegram-setup-groups-and-topics)
6. [Backup bot (survive a banned main group)](#6-backup-bot-survive-a-banned-main-group)
7. [Database backup and restore](#7-database-backup-and-restore)
8. [Screens and settings map](#8-screens-and-settings-map)
9. [Safety rules the app follows](#9-safety-rules-the-app-follows)
10. [Security and privacy](#10-security-and-privacy)
11. [Troubleshooting](#11-troubleshooting)
12. [Known limits](#12-known-limits)
13. [Build](#13-build)
14. [Project layout and docs](#14-project-layout-and-docs)

---

## 1. How it works

```
 IP camera ──RTSP/RTSPS──> ffmpeg (stream copy, no re-encoding)
                               │  segments of 15/30/45/60 min  (.ts while recording)
                               ▼
                       Segment finalizer
          verify → faststart MP4 → SHA-256 → thumbnail → database row
                               ▼
                    Upload queue (persistent, retrying)
                               ▼
            ┌──────────────────┴───────────────────┐
   Primary Telegram group                 Backup Telegram group
   (uploaded by your account)             (copied server-side, by your account
                                           or by your bot)
            └──────────────────┬───────────────────┘
                               ▼
        Local file is deleted only after it is verified in BOTH groups
```

**Recording.** One supervised loop per enabled camera runs `ffmpeg` with stream copy, so the phone does almost no
video work and stays cool. If the camera drops, the loop reconnects with growing delays. Leftover segments after a
crash or reboot are recovered on the next start.

**Finalizing.** A closed segment is remuxed to a faststart MP4 (so Telegram can stream it), checksummed (SHA-256),
given a thumbnail, written to the Room database and put in the upload queue. A clock change on the phone is flagged
on the file instead of silently corrupting its time.

**Uploading.** The queue is stored in the database, so it survives app kills and reboots. Uploads are idempotent: before a
retry the app looks for an earlier successful upload so a file is never posted twice. Caption of every file ends with a
machine-readable line, so the archive can be rebuilt from Telegram history. Captions never contain passwords, URLs or
local paths.

**Topics.** Files go into Telegram forum topics. Four strategies: one topic per camera per day, per camera per month,
one topic per day for all cameras, or one permanent topic per camera. The primary and the backup group keep their own
topic ids, and a missing topic is recreated.

**Backup copy.** The second copy is made with Telegram's server-side copy, so nothing is downloaded or uploaded again.
With the optional backup bot the bot does this copy, so the backup group survives even if your account or the main
group is banned.

**Cleanup.** When storage fills up, only files that are verified in both groups, not kept (pinned), not in use and
with a checksum are deleted, oldest first. Nothing else is ever removed automatically.

**Runtime.** A foreground service (`RecordingService`) owns every long-running loop: recording, transfers, health
monitor, heartbeat and the daily database export. It restarts after reboot if you turned that on.

---

## 2. Features

### Cameras and recording
- Add, edit, delete, enable and disable cameras. Per camera: TCP (recommended) or UDP, audio on or off (off by default,
  with a legal warning), encrypted password.
- **RTSP and RTSPS (RTSP over TLS).** Paste a full address such as `rtsps://192.168.1.20:8554/live` and the fields fill
  themselves. Basic and Digest authentication.
- Connection test: shows status, video and audio codec from the camera's SDP, and plain-language errors (wrong
  password, wrong path, no answer, TLS problem). H.265 cameras get a note about how Telegram plays them.
- Live preview for plain RTSP cameras (not yet for RTSPS).
- Recording Engine A: stream-copy segments of 15, 30, 45 or 60 minutes, reconnect with backoff, crash recovery.

### Storage
- SD card or internal storage, SD first when present, optional fallback to internal.
- Free-space guard, storage warning level, safe cleanup (see above), leases so a file in use is never deleted.

### Telegram
- Telegram login with your own `api_id` and `api_hash` (phone, code, 2FA password). The session is kept on the phone and
  survives app restarts and updates. If Telegram ends a session, the app tells you why (Events and the login screen) and has a
  "Reset local Telegram data" button.
- Pick the primary and backup group from your own chat list. Both must be different forum groups.
- Upload queue with progress, retry, cancel, Wi-Fi only, charging only, minimum battery, thermal pause, one or two
  parallel uploads. One global flood-wait gate shared by every Telegram call.
- Optional backup bot for the backup group (see section 6).

### Backup and restore
- Daily export of the history database to both groups. Two separate history databases: one for the primary group and one
  for the backup group. "Back up now" sends a full snapshot.
- Restore either database or both, with a time range. Merge never overwrites newer local data.

### Watching
- Gallery grouped by day with a camera filter, thumbnails, keep (pin), player, download from primary or backup with a
  checksum check, save to `Movies/BondCam`, share.
- Files that were cleaned up locally are marked "only in Telegram" and are downloaded when opened.

### Health and alerts
- Health monitor: battery, temperature, free storage and upload backlog. Three safety levels: normal, throttle uploads,
  emergency pause of recording (with hysteresis so it does not flap).
- Event center, notifications, an honest always-on foreground notification, boot restart.
- Heartbeat status message in Telegram. A second phone with the **viewer** role raises an alert when the recorder goes
  silent.
- Capacity planner (how many days fit your storage and upload speed) and a diagnostics screen.

### Security
- App lock with PIN (throttled) and biometrics, lock timeout, hidden in screenshots and recents.
- Secrets in an Android Keystore-backed encrypted store. Logs are redacted.

### Interface
- Material 3 with the Obsidian Signal design: light, dark, AMOLED black, Material You colours, adaptive bar/rail
  navigation, liquid glass panels. English only.

---

## 3. Quick start

1. **Install** the app (build steps in section 13).
2. **Create the Telegram side** (section 5): a dedicated account, two private forum groups.
3. Open **Dashboard**. The "Finish setting up" card leads you through the **Setup** screen:
   - allow notifications,
   - exempt BondCam from battery optimization (and, on Xiaomi, Realme, Oppo, Vivo, Samsung and similar, set autostart
     and "no restrictions", then lock the app in recents),
   - check that the recording engine and the Telegram library are present,
   - log in to Telegram,
   - choose the primary and backup group,
   - add the first camera and test it.
4. Press **Start** on the Dashboard. Recording runs in the foreground with a notification.
5. Reboot the phone once and confirm recording resumes by itself.

Use a dedicated phone, always plugged in, ideally with an SD card, and give the camera a fixed IP address.

---

## 4. Adding a camera (RTSP and RTSPS)

**Cameras tab → Add**, or Dashboard → Add camera.

| Field | Meaning |
|---|---|
| Camera address (optional) | Paste a full `rtsp://` or `rtsps://` address and tap *Fill fields from address*. Host, port, path, login and the Secure switch are filled. |
| Name | Shown in the app and in captions. |
| Host | IP address or name of the camera. |
| Port | 554 for plain RTSP, 322 is the standard RTSPS port, but many apps use their own (for example 8554). |
| Stream path | For example `/stream1`, `/live`, `/h264`. See the camera manual. |
| Username / password | Leave blank if the camera has none. The password is stored encrypted. When editing, blank keeps the saved one. |
| RTSP transport | TCP is recommended. UDP only if TCP does not work. |
| **Secure connection (RTSPS)** | Turn on when the camera shows an address starting with `rtsps://`. |
| Record this camera / Record audio | Audio is off by default. Recording audio is illegal in some places. |

**Which one do I need?** Look at the address the camera or camera app shows. `rtsp://…` → leave Secure off.
`rtsps://…` → turn Secure on. Example from a phone used as a camera: `rtsps://192.168.10.141:8554/live` → host
`192.168.10.141`, port `8554`, path `/live`, Secure on.

If you test a secure camera with Secure off, the camera never answers and the test says "The camera did not answer in
time". The app then reminds you to try the Secure switch.

**Certificates.** Cameras on your own network (private IP such as 192.168.x.x, or a `.local` name) usually have a
self-signed certificate, and BondCam accepts it for those cameras. Cameras on a public host must have a valid
certificate.

Press **Test connection** before saving. Then Save.

---

## 5. Telegram setup, groups and topics

1. Use a **dedicated** Telegram account, not your personal one.
2. At my.telegram.org create an `api_id` and `api_hash` for it. You type them into the app. They are stored encrypted on the
   phone and are not part of the APK.
3. Create **two private supergroups** and turn **Topics** on in both. Make the dedicated account an admin who can post
   and manage topics. Add a trusted second admin to both, so the archive survives losing the account.
4. In the app: **Settings → Telegram and backup → Login**, accept the risk notice, enter `api_id`, `api_hash`, phone, code,
   and the 2FA password if you have one.
5. **Settings → Groups and topics → Load my groups.** Pick the primary and the backup group. The cards show whether
   each is a forum and, when a bot is set, whether the bot is in it.
6. Pick a topic strategy. The screen shows roughly how many topics per year each one creates.

If login keeps asking again, see `docs/TROUBLESHOOTING.md` ("Telegram asks me to log in again").

---

## 6. Backup bot (survive a banned main group)

Without a bot, your account makes both copies. If that account or the main group is banned, you can lose both. With
a bot, the bot fills the backup group, so the backup survives a ban of the main group.

- Your account uploads each file to the **main** group.
- The bot copies it into the **backup** group on Telegram's servers (no size limit, nothing is re-uploaded).
- The backup group gets the **same topics** as the main group.
- The bot also receives the database exports for the backup group.

**Setup**
1. In Telegram talk to @BotFather, create a bot, copy the token.
2. Add the bot to the main group (member is enough) and to the backup group as **admin with the Manage topics right**.
3. In BondCam: **Settings → Backup bot**.
   1. *Bot token*: paste it and Save. The screen shows "Saved for @yourbot" (the token field clears; the token is kept).
   2. *Check the bot*: tells you what is missing (not in a group, no admin rights, no topic right, group is not a forum).
   Then switch on *Use the bot to fill the backup group*.
   3. *Full test*: six steps, each reported as running, OK or failed: token works, bot is in both groups with the right rights,
   your account makes a topic in the main group, posts a test message, the same topic is made in the backup group, and the bot
   copies the message there.
   4. *More options*: mirror all existing main-group topics into the backup group at once, or set the backup group by
   its numeric ID (`-100…`) if your account is not a member of it.

If the bot is rejected or lacks rights, the app raises a warning and uses your account for the backup copy instead.
Details: `docs/BOT_BACKUP.md`.

---

## 7. Database backup and restore

Every day (and on demand) the app exports its history database as JSON files and posts them to the groups, with
monthly and "latest" manifests:

- `primary_db_*.json`: ids of messages in the main group
- `backup_db_*.json`: ids of messages in the backup group

Both groups receive both files, so either group alone is enough to rebuild the index.

**Settings → Telegram and backup → Backup and restore**
- *Back up both databases now*: full snapshot.
- *Restore*: choose which database (both, main only, backup only) and how far back, then Restore now.
  After a main-group ban, choose "Backup group database only". Your account must be a member of the group it reads
  (a bot cannot read history).
- Files are checksum-checked and merged without overwriting newer local data. Cameras are restored switched off and ask
  for their passwords again (passwords are never exported).

---

## 8. Screens and settings map

**Bottom tabs:** Dashboard · Cameras · Gallery · Events · Settings. Every other screen opens full screen with a back
arrow.

| Screen | What it does |
|---|---|
| Dashboard | Start or stop recording, setup progress, warnings (no engine, not logged in, blocked), camera status, device health, upload queue. |
| Cameras | List, add, open a camera: status, recent files, edit, live preview, delete. |
| Gallery | Recordings by day, camera filter, play, keep, download, save, share. |
| Events | Everything important that happened, with severity. |
| Settings | Grouped list; each row shows its current value. |

**Settings**
- *Telegram and backup:* Login · Groups and topics · Backup bot · Backup and restore
- *Recording and uploads:* Recording (segment length, start after reboot, H.265 as documents) · Storage (SD card first,
  fallback to internal) · Network and uploads (Wi-Fi only, charging only, parallel uploads) · Device role (recorder or
  viewer, status message interval)
- *App:* Security (hide in screenshots, app lock, PIN, biometrics, timeout) · Theme (system, light, dark, AMOLED, Material
  You, reduce motion)
- *Tools:* Downloads (files fetched back from Telegram) · Diagnostics and planner · Setup guide
- *About*

---

## 9. Safety rules the app follows

- Room is the source of truth. There is no destructive migration fallback; a schema change needs a real migration.
- A local recording is deleted only when it is verified in both groups, not kept and not in use.
- Safety levels: **throttle uploads** at battery below 15% (not charging) or temperature level 3; **emergency pause of
  recording** at temperature level 4 or higher, battery 5% or less (not charging), or less than 500 MB free. The level
  goes back to normal only after several better readings in a row.
- Secrets only go through the encrypted secret store. Logs go through a redacting filter.
- Every capability that is not built says so in the UI instead of pretending.

---

## 10. Security and privacy

- No analytics, no ads, no server of ours. The app talks to your cameras, to Telegram (TDLib) and, if you use a bot, to
  `api.telegram.org`.
- `api_id`, `api_hash`, camera passwords, the bot token and the PIN hash are stored with Android Keystore-backed
  encryption. They are never put in captions, exports or logs.
- Recordings in Telegram are not end-to-end encrypted (Telegram groups are not). Client-side encryption is not built.
- Keep camera passwords unique. Use RTSPS where your camera supports it.
- Telegram can limit or ban accounts. See `docs/TELEGRAM_RISKS.md` and `docs/SECURITY.md`.

---

## 11. Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| Camera test: "did not answer in time" | The camera may use `rtsps://`. Turn on Secure connection (RTSPS) and test again. Otherwise check IP, port, and that phone and camera are on the same network. |
| Camera test: secure connection failed | Wrong port, or the camera is not TLS. Check the address the camera shows. |
| Camera test: authentication failed | Wrong user or password. Some cameras need a separate stream account. |
| Camera test: path not found | Wrong stream path. Try `/stream1`, `/live`, `/h264`. |
| Recording keeps reconnecting | The camera allows few viewers. Close other viewers, try TCP. |
| Recording stops after a while | Phone maker battery limits. See Quick start step 3, then reboot-test. |
| Uploads wait | The Queue screen shows why: network, Wi-Fi only, charging only, battery, heat, login, or no group. |
| Telegram asks to log in again | See `docs/TROUBLESHOOTING.md`. |
| Bot test fails | The Backup bot screen lists the exact problem (not in group, not admin, no topic right, not a forum). |

More in `docs/TROUBLESHOOTING.md`. Diagnostics shows battery, temperature, network, free storage and the planner.

---

## 12. Known limits

- Not compiled or run on a device by the author. Telegram, bot and RTSPS paths were only tested against local fakes.
- RTSPS recording needs a TLS-capable ffmpeg. The project uses `ffmpeg-kit-lts-tls-16kb`; if recording an `rtsps://` camera
  fails while the test passes, the ffmpeg build lacks TLS (see `docs/BUILD_AND_SETUP.md`).
- Live preview does not support RTSPS yet. Recording does.
- Engine B (pulling recordings from a camera's own storage), ONVIF discovery, remote commands, clip export, timeline view,
  "play while downloading" and client-side encryption are not built.
- Restore works from the database manifests. Rebuilding the index by scanning captions when no manifest exists is not built.
- Storage folder is internal or SD only (no folder picker).
- English only.

Full list: `docs/FEATURE_STATUS.md`.

---

## 13. Build

Open the folder in a current Android Studio (JDK 17 or newer) and let Gradle sync. Gradle downloads everything:
FFmpegKit (`io.github.jamaismagic.ffmpeg:ffmpeg-kit-lts-tls-16kb`, Maven Central) and TDLib
(`com.github.fazilus:tdlib-android`, JitPack). No binary has to be added by hand.

```
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew lint
```

Release signing, your own ffmpeg or TDLib build, and phone preparation: `docs/BUILD_AND_SETUP.md`.
Database schema is version 2; commit the generated `core/database/schemas/*.json` after the first build.

---

## 14. Project layout and docs

- `app`: Hilt wiring (`di`), `domain`, `data`, `runtime` (service and loops), `storage`, `telegram`, `backup`, `rtsp`,
  `media`, `logic` (pure rules: safety, cleanup, captions, naming), `ui`
- `core:model` contracts and models · `core:common` time and redaction · `core:database` Room · `core:datastore` settings ·
  `core:security` Keystore, AES-GCM, PIN hashing · `core:designsystem` theme · `core:testing` fakes
- `docs`: `ARCHITECTURE.md`, `BUILD_AND_SETUP.md`, `BOT_BACKUP.md`, `FEATURE_STATUS.md`, `SECURITY.md`, `TELEGRAM_RISKS.md`,
  `TROUBLESHOOTING.md`, `PHASE0_FEASIBILITY.md`, `adr/`
- `CHANGELOG.md`, `PROGRESS.md`, `DESIGN_REFRESH.md`
